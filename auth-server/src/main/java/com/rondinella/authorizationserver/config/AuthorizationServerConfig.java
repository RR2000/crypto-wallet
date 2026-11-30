package com.rondinella.authorizationserver.config;

import com.rondinella.authorizationserver.demo.DemoService;
import com.rondinella.authorizationserver.github.GitHubUserService;
import com.rondinella.authorizationserver.singlelogin.SingleLogin;
import com.rondinella.authorizationserver.singlelogin.SingleLogout;
import com.rondinella.authorizationserver.singlelogin.ZitadelUserService;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

/**
 * Three filter chains:
 * <ol>
 *   <li>the OAuth2 / OpenID Connect endpoints (authorize, token, userinfo, jwks, logout...);</li>
 *   <li>the JSON API used by the wallet web app, authenticated with the access token;</li>
 *   <li>the pages of the server itself: login and registration.</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableScheduling
public class AuthorizationServerConfig {

  public static final String WALLET_SCOPE = "wallet";
  public static final String LOGIN_CLAIM = "login";
  public static final String LOGIN_GITHUB = "github";
  public static final String LOGIN_ZITADEL = SingleLogin.REGISTRATION_ID;
  public static final String LOGIN_DEMO = "demo";
  /** the logins that proved who the user is elsewhere: they may choose a new passphrase without the old one */
  public static final Set<String> LOGINS_WITH_PROOF = Set.of(LOGIN_GITHUB, LOGIN_ZITADEL);

  private static final Logger log = LoggerFactory.getLogger(AuthorizationServerConfig.class);

  @Bean
  @Order(1)
  SecurityFilterChain authorizationServerChain(HttpSecurity http, CryptoUserDetailsService users,
                                              SingleLogin singleLogin, @Value("${wallet.web-url}") String webUrl)
      throws Exception {
    OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
    http
        .securityMatcher(authorizationServer.getEndpointsMatcher())
        .with(authorizationServer, server -> server
            .oidc(oidc -> oidc
                // after a sign-in with Zitadel the logout closes the session of Zitadel too
                .logoutEndpoint(logout -> logout.logoutResponseHandler(new SingleLogout(singleLogin, webUrl)))
                .userInfoEndpoint(userInfo -> userInfo
                    .userInfoMapper(context -> {
                      JwtAuthenticationToken principal = (JwtAuthenticationToken) context.getAuthentication().getPrincipal();
                      return users.loadOidcUserByUsername(principal.getName(), context.getAccessToken().getScopes());
                    }))))
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
        // the browser goes to the login page, an API client gets a 401
        .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
            new LoginUrlAuthenticationEntryPoint("/login"), new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
    return http.build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain apiChain(HttpSecurity http) throws Exception {
    http
        .securityMatcher("/api/**")
        .authorizeHttpRequests(authorize -> authorize.anyRequest().hasAuthority("SCOPE_" + WALLET_SCOPE))
        .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // bearer token only, no cookies: CSRF does not apply
        .csrf(csrf -> csrf.disable());
    return http.build();
  }

  @Bean
  @Order(3)
  SecurityFilterChain pagesChain(HttpSecurity http, GitHubLogin gitHub, GitHubUserService gitHubUsers,
                                 SingleLogin singleLogin, ZitadelUserService zitadelUsers) throws Exception {
    http
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers("/login", "/newUser", "/addUser", "/auth.css", "/error", "/actuator/health/**").permitAll()
            .requestMatchers("/features", "/forgotPassword", "/resetPassword", "/reset.js", "/demo").permitAll()
            .anyRequest().authenticated())
        // the demo is started by the web app with fetch; DemoController accepts only the Origin of the web app
        .csrf(csrf -> csrf.ignoringRequestMatchers("/demo"))
        .logout(Customizer.withDefaults());
    if (singleLogin.legacyLogins()) {
      http.formLogin(form -> form.loginPage("/login").permitAll());
    } else {
      // only the single login: the login page offers Zitadel and the demo, there is no POST /login
      http.exceptionHandling(exceptions -> exceptions
          .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")));
    }
    List<ClientRegistration> providers = new ArrayList<>();
    if (singleLogin.zitadel()) {
      providers.add(singleLogin.registration());
    }
    boolean withGitHub = gitHub.enabled() && singleLogin.legacyLogins();
    if (withGitHub) {
      providers.add(gitHub.registration());
    }
    log.info("Sign-in: mode {}, single login {}, GitHub {}", singleLogin.mode().name().toLowerCase(Locale.ROOT),
        singleLogin.zitadel() ? "on" : "off", withGitHub ? "on" : "off");
    if (!providers.isEmpty()) {
      http.oauth2Login(oauth2 -> oauth2
          .loginPage("/login")
          .clientRegistrationRepository(new InMemoryClientRegistrationRepository(providers))
          .userInfoEndpoint(userInfo -> userInfo.userService(gitHubUsers).oidcUserService(zitadelUsers))
          .failureHandler(loginFailure()));
    }
    return http.build();
  }

  /** back to the login page with the reason: login?zitadel=CODE or login?github */
  private static AuthenticationFailureHandler loginFailure() {
    Set<String> known = Set.of(ZitadelUserService.EMAIL_UNVERIFIED, ZitadelUserService.ALREADY_LINKED,
        ZitadelUserService.DISABLED);
    return (request, response, exception) -> {
      boolean zitadel = request.getRequestURI().endsWith("/code/" + SingleLogin.REGISTRATION_ID);
      String code = exception instanceof OAuth2AuthenticationException e ? e.getError().getErrorCode() : "";
      String query = !zitadel ? "github" : "zitadel=" + (known.contains(code) ? code : "failed");
      response.sendRedirect(request.getContextPath() + "/login?" + query);
    };
  }

  /** AUTH_MODE legacy (default) | both | oidc, OIDC_ISSUER, OIDC_CLIENT_ID: see {@link SingleLogin} */
  @Bean
  SingleLogin singleLogin(@Value("${wallet.single-login.mode:legacy}") String mode,
                          @Value("${wallet.single-login.issuer:}") String issuer,
                          @Value("${wallet.single-login.client-id:}") String clientId) {
    return SingleLogin.of(mode, issuer, clientId);
  }

  /** a bean, so that the demo can give the consent of the web app to its sandbox in advance */
  @Bean
  OAuth2AuthorizationConsentService authorizationConsentService() {
    return new InMemoryOAuth2AuthorizationConsentService();
  }

  /** Sign in with GitHub, on only when GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET are set (a GitHub OAuth App). */
  public record GitHubLogin(String clientId, String clientSecret) {
    public boolean enabled() {
      return !clientId.isBlank() && !clientSecret.isBlank();
    }

    ClientRegistration registration() {
      // redirect URI: {baseUrl}/login/oauth2/code/github, i.e. https://<host>/auth/login/oauth2/code/github
      return CommonOAuth2Provider.GITHUB.getBuilder("github")
          .clientId(clientId)
          .clientSecret(clientSecret)
          .scope("read:user", "user:email")
          .build();
    }
  }

  @Bean
  GitHubLogin gitHubLogin(@Value("${wallet.github.client-id:}") String clientId,
                          @Value("${wallet.github.client-secret:}") String clientSecret) {
    return new GitHubLogin(clientId, clientSecret);
  }

  /**
   * Tokens say how the user signed in ("password", "github", "zitadel" or "demo"): a new passphrase without the old one
   * is allowed only to whoever came through GitHub or the single login, which proved who they are.
   */
  @Bean
  OAuth2TokenCustomizer<JwtEncodingContext> loginMethodClaim() {
    return context -> context.getClaims().claim(LOGIN_CLAIM, loginMethod(context.getPrincipal()));
  }

  public static String loginMethod(Authentication principal) {
    if (principal instanceof OAuth2AuthenticationToken oauth) {
      return oauth.getAuthorizedClientRegistrationId();
    }
    boolean demo = principal.getAuthorities().stream()
        .anyMatch(a -> ("ROLE_" + DemoService.AUTHORITY).equals(a.getAuthority()));
    return demo ? LOGIN_DEMO : "password";
  }

  /** The wallet web app: a public client (it runs in the browser, it cannot keep a secret), so PKCE is required. */
  @Bean
  RegisteredClientRepository registeredClientRepository(@Value("${wallet.web-url}") String webUrl) {
    RegisteredClient web = RegisteredClient.withId("wallet-web")
        .clientId("wallet-web")
        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri(webUrl + "/callback")
        .postLogoutRedirectUri(webUrl + "/")
        .scope(OidcScopes.OPENID)
        .scope(OidcScopes.PROFILE)
        .scope(OidcScopes.EMAIL)
        .scope(WALLET_SCOPE)
        .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true).build())
        .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofHours(1)).build())
        .build();
    return new InMemoryRegisteredClientRepository(web);
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
