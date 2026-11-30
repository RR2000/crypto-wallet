package com.rondinella.authorizationserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rondinella.authorizationserver.demo.DemoService;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService;
import com.rondinella.authorizationserver.usermanaging.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * AUTH_MODE=oidc (only the single login, the old pages answer 404) and the one-click demo sandboxes.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:oidc-demo;DB_CLOSE_DELAY=-1",
    "wallet.github.client-id=test-client-id",
    "wallet.github.client-secret=test-client-secret",
    "wallet.mail.host=smtp.example.test", "wallet.mail.username=u", "wallet.mail.password=p",
    "wallet.mail.from=noreply@example.test",
    "wallet.single-login.mode=oidc",
    "wallet.single-login.issuer=https://auth.example.test",
    "wallet.single-login.client-id=wallet-test-client",
    "wallet.demo.enabled=true",
    "wallet.demo.per-ip=3",
    "wallet.demo.max-active=6",
    "wallet.demo.max-wallet-kb=1"})
@AutoConfigureMockMvc
class OidcOnlyAndDemoTests {

  private static final String WEB = "http://127.0.0.1:5173";

  @Autowired MockMvc mvc;
  @Autowired UserRepository repository;
  @Autowired CryptoUserDetailsService users;
  @Autowired DemoService demo;

  @Test
  void onlyTheSingleLoginAndTheDemoAreLeft() throws Exception {
    mvc.perform(get("/features"))
        .andExpect(jsonPath("$.zitadel").value(true))
        .andExpect(jsonPath("$.password").value(false))
        .andExpect(jsonPath("$.github").value(false))
        .andExpect(jsonPath("$.passwordReset").value(false))
        .andExpect(jsonPath("$.demo").value(true));
    String page = mvc.perform(get("/login")).andReturn().getResponse().getContentAsString();
    assertThat(page).contains("Continue with raoulrondinella.dev", "Try the demo", WEB + "/demo")
        .doesNotContain("name=\"password\"", "Sign in with GitHub", "/newUser", "forgotPassword");
    mvc.perform(get("/newUser")).andExpect(status().isNotFound());
    mvc.perform(post("/addUser").with(csrf()).param("email", "x@example.com").param("password", "long-enough"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/forgotPassword")).andExpect(status().isNotFound());
    assertThat(repository.existsById("x@example.com")).isFalse();
  }

  @Test
  void noPasswordSignInEvenWithTheRightPassword() throws Exception {
    CryptoUserDatabase f = new CryptoUserDatabase();
    f.setEmail("old@example.com");
    f.setPassword("old-account-password");
    users.register(f);
    MvcResult result = mvc.perform(post("/login").with(csrf())
            .param("username", "old@example.com").param("password", "old-account-password"))
        .andReturn();
    assertThat(result.getResponse().getStatus()).isNotEqualTo(302);
  }

  @Test
  void aDemoStartsOnlyFromTheWebApp() throws Exception {
    mvc.perform(post("/demo").header("X-Real-IP", "10.0.0.1")).andExpect(status().isForbidden());
    mvc.perform(post("/demo").header("Origin", "https://evil.example").header("X-Real-IP", "10.0.0.1"))
        .andExpect(status().isForbidden());
  }

  @Test
  void aDemoSandboxSignsInAndGetsACodeWithoutConsentPage() throws Exception {
    MockHttpSession session = new MockHttpSession();
    MvcResult started = mvc.perform(post("/demo").session(session).header("Origin", WEB).header("X-Real-IP", "10.0.1.1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hours").value(24))
        .andReturn();
    String passphrase = JsonPath.read(started.getResponse().getContentAsString(), "$.passphrase");
    assertThat(passphrase).matches("[a-z2-9]{4}(-[a-z2-9]{4}){3}");
    MockHttpSession signedIn = (MockHttpSession) started.getRequest().getSession(false);

    String verifier = "a-verifier-of-the-test-that-is-long-enough-for-pkce-0123456789";
    String challenge = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    // the authorization endpoint reads the query string: the parameters go in the URL, as a browser sends them
    String authorize = org.springframework.web.util.UriComponentsBuilder.fromPath("/oauth2/authorize")
        .queryParam("response_type", "code").queryParam("client_id", "wallet-web")
        .queryParam("redirect_uri", WEB + "/callback").queryParam("scope", "openid profile email wallet")
        .queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256").queryParam("state", "st")
        .encode().build().toUriString();
    String location = mvc.perform(get(java.net.URI.create(authorize)).session(signedIn))
        .andExpect(status().is3xxRedirection())
        .andReturn().getResponse().getRedirectedUrl();
    assertThat(location).startsWith(WEB + "/callback?code=").contains("state=st");

    // the web app exchanges the code (public client, PKCE) and reads the profile with the token
    String code = org.springframework.web.util.UriComponentsBuilder.fromUriString(location).build()
        .getQueryParams().getFirst("code");
    MvcResult tokens = mvc.perform(post("/oauth2/token")
            .param("grant_type", "authorization_code").param("client_id", "wallet-web")
            .param("code", code).param("redirect_uri", WEB + "/callback").param("code_verifier", verifier))
        .andExpect(status().isOk())
        .andReturn();
    String accessToken = JsonPath.read(tokens.getResponse().getContentAsString(), "$.access_token");
    mvc.perform(get("/userinfo").header("Authorization", "Bearer " + accessToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.wallet").value("[[],[],[]]"));

    CryptoUserDatabase sandbox = repository.findAll().stream()
        .filter(u -> u.isDemo() && users.passwordMatches(u.getEmail(), passphrase)).findFirst().orElseThrow();
    assertThat(sandbox.getEmail()).matches("demo-[a-z2-9]{10}@demo\\.invalid");
    assertThat(sandbox.isPasswordLogin()).isFalse();
    assertThat(sandbox.getDemoExpiresAt()).isAfter(Instant.now().plusSeconds(23 * 3600));
  }

  @Test
  void aSandboxCannotDoWhatReachesOutside() throws Exception {
    MvcResult started = mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.2.1"))
        .andExpect(status().isOk()).andReturn();
    String passphrase = JsonPath.read(started.getResponse().getContentAsString(), "$.passphrase");
    String email = repository.findAll().stream()
        .filter(u -> u.isDemo() && users.passwordMatches(u.getEmail(), passphrase)).findFirst().orElseThrow().getEmail();
    var token = jwt().jwt(j -> j.subject(email).claim("login", "demo"))
        .authorities(new SimpleGrantedAuthority("SCOPE_wallet"));
    // no new passphrase without the old one, no big wallet
    mvc.perform(post("/api/password/reset").param("newPassword", "another-passphrase").with(token))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/wallet").param("wallet", "x".repeat(2000)).with(token)).andExpect(status().isPayloadTooLarge());
    mvc.perform(post("/api/wallet").param("wallet", "[[],[],0]").with(token)).andExpect(status().isNoContent());
    // a sandbox does not get the password sign-in
    mvc.perform(post("/login").with(csrf()).param("username", email).param("password", passphrase))
        .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(302));
  }

  @Test
  void limitsPerAddressAndOpenSandboxesThenTheyExpire() throws Exception {
    for (int i = 0; i < 3; i++) {
      mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.3.1")).andExpect(status().isOk());
    }
    mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.3.1"))
        .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error").value("DEMO_LIMIT_IP"));
    // the cap of open sandboxes (6 in this test), whatever the address
    for (int i = 0; repository.countByDemoExpiresAtAfter(Instant.now()) < 6; i++) {
      mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.4." + i)).andExpect(status().isOk());
    }
    mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.5.1"))
        .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error").value("DEMO_FULL"));

    // all of them past their end: the hourly job deletes them, never a real account
    CryptoUserDatabase real = new CryptoUserDatabase();
    real.setEmail("real@example.com");
    real.setPassword("a-real-password");
    users.register(real);
    CryptoUserDatabase notASandbox = repository.findByEmail("real@example.com");
    notASandbox.setDemoExpiresAt(Instant.now().minusSeconds(60));
    repository.save(notASandbox);
    repository.findAll().stream().filter(CryptoUserDatabase::isDemo).forEach(u -> {
      u.setDemoExpiresAt(Instant.now().minusSeconds(60));
      repository.save(u);
    });
    assertThat(demo.deleteExpired()).isGreaterThanOrEqualTo(6);
    assertThat(repository.findAll()).noneMatch(u -> u.getEmail().startsWith("demo-"));
    assertThat(repository.existsById("real@example.com")).isTrue();
    mvc.perform(post("/demo").header("Origin", WEB).header("X-Real-IP", "10.0.6.1")).andExpect(status().isOk());
  }
}
