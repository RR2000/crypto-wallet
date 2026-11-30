package com.rondinella.authorizationserver.demo;

import com.rondinella.authorizationserver.mail.ClientIp;
import com.rondinella.authorizationserver.usermanaging.CryptoUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /auth/demo, called by the web app (its page /demo): a new sandbox, signed in on this server in a fresh session,
 * with the consent of the web app already given. The web app then starts the usual Authorization Code + PKCE and gets
 * its tokens like after any login. The answer carries the wallet passphrase of the sandbox, once.
 * <p>
 * Only from the web app itself: the Origin of the request must be the web app (no cross-site sign-in into a sandbox).
 */
@RestController
public class DemoController {

  /** the registered client of the web app (AuthorizationServerConfig) */
  public static final String WEB_CLIENT = "wallet-web";

  private final DemoService demo;
  private final OAuth2AuthorizationConsentService consents;
  private final String webOrigin;
  private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

  DemoController(DemoService demo, OAuth2AuthorizationConsentService consents,
                 @Value("${wallet.web-url}") String webUrl) {
    this.demo = demo;
    this.consents = consents;
    URI web = URI.create(webUrl);
    this.webOrigin = web.getScheme() + "://" + web.getRawAuthority();
  }

  @PostMapping(path = "/demo", produces = "application/json")
  public ResponseEntity<Map<String, Object>> start(HttpServletRequest request, HttpServletResponse response) {
    if (!demo.enabled()) {
      return ResponseEntity.notFound().build();
    }
    if (!webOrigin.equals(request.getHeader("Origin"))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "DEMO_ORIGIN"));
    }
    DemoService.Sandbox sandbox = demo.create(ClientIp.of(request));
    switch (sandbox.status()) {
      case LIMIT_IP -> {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "DEMO_LIMIT_IP"));
      }
      case FULL -> {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "DEMO_FULL"));
      }
      case OFF -> {
        return ResponseEntity.notFound().build();
      }
      default -> {
        // fall through: created
      }
    }
    String name = sandbox.user().getEmail();
    consents.save(OAuth2AuthorizationConsent.withId(WEB_CLIENT, name)
        .scope("openid").scope("profile").scope("email").scope("wallet")
        .build());
    // a fresh session: whatever was signed in before in this browser is gone
    HttpSession old = request.getSession(false);
    if (old != null) {
      old.invalidate();
    }
    request.getSession(true);
    CryptoUserPrincipal principal = new CryptoUserPrincipal(sandbox.user());
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    // the moment of the sign-in, as a factor authority: Spring Security 7 reads auth_time of the id token from it
    List<GrantedAuthority> authorities = new ArrayList<>(principal.getAuthorities());
    authorities.add(FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY)
        .issuedAt(Instant.now()).build());
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    SecurityContextHolder.setContext(context);
    contexts.saveContext(context, request, response);
    return ResponseEntity.ok()
        .header("Cache-Control", "no-store")
        .body(Map.of("passphrase", sandbox.passphrase(), "hours", demo.hours()));
  }
}
