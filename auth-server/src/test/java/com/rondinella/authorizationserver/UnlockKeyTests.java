package com.rondinella.authorizationserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.rondinella.authorizationserver.unlock.UnlockKeyController;
import com.rondinella.authorizationserver.unlock.UnlockKeyRepository;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService;
import com.rondinella.authorizationserver.usermanaging.UserRepository;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The passkeys that unlock the wallet: only opaque data, per account, gone when the passphrase changes. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:unlock-keys;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class UnlockKeyTests {

  private static final String SALT = "c2FsdC1vZi10aGUtdGVzdC10aGF0LWlzLTMyLWJ5dGVzLTAx";
  private static final String IV = "aXYtb2YtMTItYnl0";
  private static final String CIPHER = "ZW5jcnlwdGVkLXBhc3NwaHJhc2UtYW5kLXRhZw";

  @Autowired MockMvc mvc;
  @Autowired CryptoUserDetailsService users;
  @Autowired UserRepository repository;
  @Autowired UnlockKeyRepository keys;

  private void register(String email, String password) {
    CryptoUserDatabase f = new CryptoUserDatabase();
    f.setEmail(email);
    f.setPassword(password);
    assertThat(users.register(f)).isNull();
  }

  private static RequestPostProcessor token(String email) {
    return jwt().jwt(j -> j.subject(email).claim("login", "zitadel")).authorities(new SimpleGrantedAuthority("SCOPE_wallet"));
  }

  private static MockHttpServletRequestBuilder add(String credentialId) {
    return post("/api/unlock-keys").param("label", "  iPhone  ").param("credentialId", credentialId)
        .param("prfSalt", SALT).param("iv", IV).param("ciphertext", CIPHER);
  }

  @Test
  void aPasskeyIsStoredOpaqueListedAndRemovedOnlyByItsOwner() throws Exception {
    register("keys@example.com", "the-passphrase");
    register("other@example.com", "other-passphrase");
    String body = mvc.perform(add("Y3JlZGVudGlhbC0x").with(token("keys@example.com")))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    String id = JsonPath.read(body, "$.id");
    mvc.perform(get("/api/unlock-keys").with(token("keys@example.com")))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].label").value("iPhone"))
        .andExpect(jsonPath("$[0].credentialId").value("Y3JlZGVudGlhbC0x"))
        .andExpect(jsonPath("$[0].prfSalt").value(SALT))
        .andExpect(jsonPath("$[0].ciphertext").value(CIPHER));
    mvc.perform(get("/api/unlock-keys").with(token("other@example.com"))).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(delete("/api/unlock-keys/" + id).with(token("other@example.com"))).andExpect(status().isNotFound());
    mvc.perform(delete("/api/unlock-keys/" + id).with(token("keys@example.com"))).andExpect(status().isNoContent());
    assertThat(keys.countByUserEmail("keys@example.com")).isZero();
  }

  @Test
  void onlyBase64UrlOfBoundedSizeAndAtMostTenPerAccount() throws Exception {
    register("bounds@example.com", "the-passphrase");
    var t = token("bounds@example.com");
    mvc.perform(add("not base64!").with(t)).andExpect(status().isBadRequest());
    mvc.perform(add("Y3JlZA").param("iv", "x".repeat(33)).with(t)).andExpect(status().isBadRequest());
    for (int i = 0; i < UnlockKeyController.MAX_PER_ACCOUNT; i++) {
      mvc.perform(add("Y3JlZA" + i).with(t)).andExpect(status().isOk());
    }
    mvc.perform(add("Y3JlZAzz").with(t)).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("TOO_MANY"));
  }

  @Test
  void noPasskeyWithoutAPassphraseNorForADemoNorWithoutToken() throws Exception {
    users.linkOrCreateFromIdp("sub-np", "nopass@example.com", true, "N", "P");
    mvc.perform(add("Y3JlZA").with(token("nopass@example.com"))).andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("NO_PASSPHRASE"));
    CryptoUserDatabase demo = new CryptoUserDatabase();
    demo.setEmail("demo-unlocktest@demo.invalid");
    demo.setPassword("hash");
    demo.setPasswordLogin(false);
    demo.setDemoExpiresAt(Instant.now().plusSeconds(3600));
    repository.save(demo);
    mvc.perform(add("Y3JlZA").with(token("demo-unlocktest@demo.invalid"))).andExpect(status().isForbidden());
    mvc.perform(add("Y3JlZA")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/unlock-keys").with(token("gone@example.com"))).andExpect(status().isUnauthorized());
  }

  @Test
  void aNewPassphraseRemovesThePasskeysAndTheAccountTakesThemAlong() throws Exception {
    register("change@example.com", "old-passphrase");
    var t = token("change@example.com");
    mvc.perform(add("Y3JlZDE").with(t)).andExpect(status().isOk());
    mvc.perform(post("/api/password").param("currentPassword", "old-passphrase").param("newPassword", "new-passphrase").with(t))
        .andExpect(status().isNoContent());
    assertThat(keys.countByUserEmail("change@example.com")).isZero();

    mvc.perform(add("Y3JlZDI").with(t)).andExpect(status().isOk());
    mvc.perform(post("/api/password/reset").param("newPassword", "reset-passphrase").with(t)).andExpect(status().isNoContent());
    assertThat(keys.countByUserEmail("change@example.com")).isZero();

    mvc.perform(add("Y3JlZDM").with(t)).andExpect(status().isOk());
    repository.deleteById("change@example.com");
    assertThat(keys.countByUserEmail("change@example.com")).isZero();
  }
}
