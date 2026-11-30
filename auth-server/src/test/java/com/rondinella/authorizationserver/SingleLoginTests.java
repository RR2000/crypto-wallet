package com.rondinella.authorizationserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rondinella.authorizationserver.config.AuthorizationServerConfig;
import com.rondinella.authorizationserver.singlelogin.SingleLogin;
import com.rondinella.authorizationserver.singlelogin.SingleLogout;
import com.rondinella.authorizationserver.singlelogin.ZitadelUserService;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService;
import com.rondinella.authorizationserver.usermanaging.UserRepository;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The single login (Zitadel) with AUTH_MODE=both: Zitadel next to email + password. The id token is built here as
 * Spring Security hands it over after verifying it; the HTTP part (authorize, token, keys) is Spring's.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:single-login;DB_CLOSE_DELAY=-1",
    "wallet.github.client-id=test-client-id",
    "wallet.github.client-secret=test-client-secret",
    "wallet.single-login.mode=both",
    "wallet.single-login.issuer=https://auth.example.test",
    "wallet.single-login.client-id=wallet-test-client"})
@AutoConfigureMockMvc
class SingleLoginTests {

  private static final String ISSUER = "https://auth.example.test";

  @Autowired MockMvc mvc;
  @Autowired CryptoUserDetailsService users;
  @Autowired UserRepository repository;
  @Autowired ZitadelUserService zitadelUsers;

  private static OidcIdToken idToken(String sub, String email, boolean verified) {
    return OidcIdToken.withTokenValue("id-token-" + sub)
        .issuer(ISSUER).subject(sub).audience(List.of("wallet-test-client"))
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
        .claim("email", email).claim("email_verified", verified)
        .claim("given_name", "Grace").claim("family_name", "Hopper")
        .build();
  }

  private void register(String email, String password) {
    CryptoUserDatabase f = new CryptoUserDatabase();
    f.setEmail(email);
    f.setPassword(password);
    assertThat(users.register(f)).isNull();
  }

  @Test
  void theModeIsCheckedAtStartUp() {
    assertThat(SingleLogin.of("", "", "").mode()).isEqualTo(SingleLogin.Mode.LEGACY);
    assertThat(SingleLogin.of(null, null, null).zitadel()).isFalse();
    assertThatThrownBy(() -> SingleLogin.of("both", "", "client")).hasMessageContaining("OIDC_ISSUER");
    assertThatThrownBy(() -> SingleLogin.of("oidc", ISSUER, " ")).hasMessageContaining("OIDC_CLIENT_ID");
    assertThatThrownBy(() -> SingleLogin.of("sometimes", ISSUER, "c")).hasMessageContaining("legacy, both or oidc");
    assertThatThrownBy(() -> SingleLogin.of("both", "http://auth.example.test", "c")).hasMessageContaining("https");
    SingleLogin oidc = SingleLogin.of("OIDC", ISSUER + "/", "c");
    assertThat(oidc.legacyLogins()).isFalse();
    assertThat(oidc.endSessionUri()).isEqualTo(ISSUER + "/oidc/v1/end_session");
  }

  @Test
  void theLoginPageOffersTheSingleLoginNextToThePassword() throws Exception {
    mvc.perform(get("/features"))
        .andExpect(jsonPath("$.zitadel").value(true))
        .andExpect(jsonPath("$.password").value(true))
        .andExpect(jsonPath("$.github").value(true))
        .andExpect(jsonPath("$.demo").value(false));
    String page = mvc.perform(get("/login")).andReturn().getResponse().getContentAsString();
    assertThat(page).contains("/oauth2/authorization/zitadel", "Continue with raoulrondinella.dev",
        "name=\"password\"", "Sign in with GitHub").doesNotContain("Try the demo");
  }

  @Test
  void theButtonGoesToZitadelWithPkce() throws Exception {
    String location = mvc.perform(get("/oauth2/authorization/zitadel"))
        .andExpect(status().is3xxRedirection())
        .andReturn().getResponse().getRedirectedUrl();
    URI uri = URI.create(location);
    var query = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
    assertThat(uri.getScheme() + "://" + uri.getHost() + uri.getPath()).isEqualTo(ISSUER + "/oauth/v2/authorize");
    assertThat(query.getFirst("client_id")).isEqualTo("wallet-test-client");
    assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");
    assertThat(query.getFirst("code_challenge")).isNotBlank();
    assertThat(query.getFirst("redirect_uri")).isEqualTo("http://localhost/login/oauth2/code/zitadel");
    assertThat(query.getFirst("scope")).contains("openid").contains("email");
  }

  @Test
  void aNewUserGetsANewAccountWithoutPassphraseAndComesBackByTheSubject() {
    OidcUser first = zitadelUsers.toLocalUser(idToken("sub-new", "New.Person@Example.com", true));
    assertThat(first.getName()).isEqualTo("new.person@example.com");
    CryptoUserDatabase account = repository.findByEmail("new.person@example.com");
    assertThat(account.getIdpSubject()).isEqualTo("sub-new");
    assertThat(account.getPassword()).isNull();
    assertThat(account.isPasswordLogin()).isFalse();
    assertThat(account.getFirstName()).isEqualTo("Grace");

    // later the email changes on Zitadel: same account, by the subject
    OidcUser again = zitadelUsers.toLocalUser(idToken("sub-new", "other@example.com", false));
    assertThat(again.getName()).isEqualTo("new.person@example.com");
    assertThat(repository.findByEmail("other@example.com")).isNull();
  }

  @Test
  void anExistingAccountIsLinkedByTheVerifiedEmailAndKeepsPassphraseAndWallet() throws Exception {
    register("ada.link@example.com", "the-old-password");
    users.updateCryptoUserWallet("ada.link@example.com", "[[{\"address\":\"abc\"}],[\"Main\"],0]");
    String hash = repository.findByEmail("ada.link@example.com").getPassword();

    OidcUser user = zitadelUsers.toLocalUser(idToken("sub-ada", "ADA.link@example.com", true));
    assertThat(user.getName()).isEqualTo("ada.link@example.com");
    CryptoUserDatabase account = repository.findByEmail("ada.link@example.com");
    assertThat(account.getIdpSubject()).isEqualTo("sub-ada");
    // the keys and the passphrase are not touched
    assertThat(account.getWallet()).isEqualTo("[[{\"address\":\"abc\"}],[\"Main\"],0]");
    assertThat(account.getPassword()).isEqualTo(hash);
    assertThat(users.passwordMatches("ada.link@example.com", "the-old-password")).isTrue();
    // the email of this server was never verified: the old email + password sign-in is off for this account
    mvc.perform(post("/login").with(csrf()).param("username", "ada.link@example.com")
            .param("password", "the-old-password"))
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  void anUnverifiedEmailIsRefusedAndNothingIsLinked() {
    register("victim@example.com", "victim-password");
    assertThatThrownBy(() -> zitadelUsers.toLocalUser(idToken("sub-x", "victim@example.com", false)))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .satisfies(e -> assertThat(((OAuth2AuthenticationException) e).getError().getErrorCode())
            .isEqualTo(ZitadelUserService.EMAIL_UNVERIFIED));
    assertThat(repository.findByEmail("victim@example.com").getIdpSubject()).isNull();
    assertThat(repository.findByIdpSubject("sub-x")).isNull();
  }

  @Test
  void anAccountLinkedToAnotherSubjectIsNotTakenOver() {
    zitadelUsers.toLocalUser(idToken("sub-one", "shared@example.com", true));
    assertThatThrownBy(() -> zitadelUsers.toLocalUser(idToken("sub-two", "shared@example.com", true)))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .satisfies(e -> assertThat(((OAuth2AuthenticationException) e).getError().getErrorCode())
            .isEqualTo(ZitadelUserService.ALREADY_LINKED));
    assertThat(repository.findByEmail("shared@example.com").getIdpSubject()).isEqualTo("sub-one");
  }

  @Test
  void aFailedReturnGoesBackToTheLoginPageWithTheReason() throws Exception {
    // no authorization request in the session: Spring refuses the return, the page says it failed
    mvc.perform(get("/login/oauth2/code/zitadel").param("code", "x").param("state", "y"))
        .andExpect(redirectedUrl("/login?zitadel=failed"));
    String page = mvc.perform(get("/login").param("zitadel", "email-unverified")).andReturn().getResponse()
        .getContentAsString();
    assertThat(page).contains("is not verified");
  }

  @Test
  void tokensSayZitadelAndZitadelMayChooseANewPassphrase() throws Exception {
    OidcUser user = zitadelUsers.toLocalUser(idToken("sub-reset", "reset.me@example.com", true));
    var session = new OAuth2AuthenticationToken(user, user.getAuthorities(), "zitadel");
    assertThat(AuthorizationServerConfig.loginMethod(session)).isEqualTo("zitadel");
    assertThat(AuthorizationServerConfig.loginMethod(new TestingAuthenticationToken("a", "b", "ROLE_USER")))
        .isEqualTo("password");

    users.updateCryptoUserWallet("reset.me@example.com", "[[{\"address\":\"locked\"}],[\"A\"],0]");
    var token = jwt().jwt(j -> j.subject("reset.me@example.com").claim("login", "zitadel"))
        .authorities(new SimpleGrantedAuthority("SCOPE_wallet"));
    mvc.perform(post("/api/password/reset").param("newPassword", "a-new-passphrase").with(token))
        .andExpect(status().isNoContent());
    assertThat(users.passwordMatches("reset.me@example.com", "a-new-passphrase")).isTrue();
    assertThat(repository.findByEmail("reset.me@example.com").getWallet()).isEqualTo("[[{\"address\":\"locked\"}],[\"A\"],0]");
  }

  @Test
  void theLogoutOfAZitadelSessionEndsOnZitadelToo() {
    OidcUser user = zitadelUsers.toLocalUser(idToken("sub-out", "out@example.com", true));
    var session = new OAuth2AuthenticationToken(user, user.getAuthorities(), "zitadel");
    SingleLogout logout = new SingleLogout(SingleLogin.of("both", ISSUER, "wallet-test-client"), "https://wallet.example.test");
    var request = new OidcLogoutAuthenticationToken("hint", session, "sid", "wallet-web", "https://wallet.example.test/", null);
    String url = logout.zitadelLogout(request);
    assertThat(url).startsWith(ISSUER + "/oidc/v1/end_session?")
        .contains("id_token_hint=id-token-sub-out")
        .contains("client_id=wallet-test-client")
        .contains("post_logout_redirect_uri=https://wallet.example.test/");
    // a password session: the standard logout
    var password = new OidcLogoutAuthenticationToken("hint",
        new TestingAuthenticationToken("ada@example.com", null, "ROLE_USER"), "sid", "wallet-web",
        "https://wallet.example.test/", null);
    assertThat(logout.zitadelLogout(password)).isNull();
  }

  @Test
  void theUserInfoOfAZitadelAccountSaysItHasNoPassphraseYet() {
    zitadelUsers.toLocalUser(idToken("sub-info", "info@example.com", true));
    Map<String, Object> claims = users.loadOidcUserByUsername("info@example.com",
        java.util.Set.of("profile", "email", "wallet")).getClaims();
    assertThat(claims).containsEntry("has_password", false).containsEntry("wallet", "[[],[],[]]");
  }

  @Test
  void theDemoIsOffUnlessTurnedOn() throws Exception {
    mvc.perform(post("/demo").header("Origin", "http://127.0.0.1:5173")).andExpect(status().isNotFound());
  }

  @Autowired org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService consents;

  @Test
  void aZitadelSessionGetsTokensFromTheWalletServer() throws Exception {
    OidcUser user = zitadelUsers.toLocalUser(idToken("sub-tokens", "tokens@example.com", true));
    var session = new org.springframework.mock.web.MockHttpSession();
    var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new OAuth2AuthenticationToken(user, user.getAuthorities(), "zitadel"));
    session.setAttribute("SPRING_SECURITY_CONTEXT", context);
    consents.save(org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent
        .withId("wallet-web", "tokens@example.com").scope("openid").scope("profile").scope("email").scope("wallet").build());
    String verifier = "another-verifier-of-the-test-long-enough-for-pkce-0123456789";
    String challenge = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
        java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    String web = "http://127.0.0.1:5173";
    String authorize = UriComponentsBuilder.fromPath("/oauth2/authorize")
        .queryParam("response_type", "code").queryParam("client_id", "wallet-web")
        .queryParam("redirect_uri", web + "/callback").queryParam("scope", "openid profile email wallet")
        .queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256").queryParam("state", "z")
        .encode().build().toUriString();
    String location = mvc.perform(get(URI.create(authorize)).session(session))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    assertThat(location).startsWith(web + "/callback?code=");
    String code = UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("code");
    String body = mvc.perform(post("/oauth2/token")
            .param("grant_type", "authorization_code").param("client_id", "wallet-web")
            .param("code", code).param("redirect_uri", web + "/callback").param("code_verifier", verifier))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    String idToken = com.jayway.jsonpath.JsonPath.read(body, "$.id_token");
    String payload = new String(java.util.Base64.getUrlDecoder().decode(idToken.split("[.]")[1]),
        java.nio.charset.StandardCharsets.UTF_8);
    assertThat(payload).contains("\"login\":\"zitadel\"").contains("\"sub\":\"tokens@example.com\"").contains("auth_time");
  }
}
