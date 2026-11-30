package com.rondinella.authorizationserver.singlelogin;

import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService;
import com.rondinella.authorizationserver.usermanaging.CryptoUserDetailsService.IdpLink;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * After "Continue with raoulrondinella.dev": the id token of Zitadel is already verified by Spring Security (signature
 * with the keys of Zitadel, issuer, audience, nonce, expiry). Here it becomes a local account:
 * <ol>
 *   <li>the account already linked to this {@code sub};</li>
 *   <li>otherwise, only with an email verified by Zitadel, the account with that email, which gets linked;</li>
 *   <li>otherwise a new account, without passphrase (the web app asks to choose one).</li>
 * </ol>
 * The wallet and the passphrase of an account are never touched here.
 */
@Service
public class ZitadelUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

  /** error codes, shown by the login page (login?zitadel=CODE) */
  public static final String EMAIL_UNVERIFIED = "email-unverified";
  public static final String ALREADY_LINKED = "already-linked";
  public static final String DISABLED = "disabled";

  private final CryptoUserDetailsService users;
  private final OAuth2UserService<OidcUserRequest, OidcUser> idToken = new OidcUserService();

  ZitadelUserService(CryptoUserDetailsService users) {
    this.users = users;
  }

  @Override
  public OidcUser loadUser(OidcUserRequest request) {
    return toLocalUser(idToken.loadUser(request).getIdToken());
  }

  /** Separate from the HTTP part, so it can be tested without Zitadel. */
  public OidcUser toLocalUser(OidcIdToken token) {
    IdpLink link = users.linkOrCreateFromIdp(token.getSubject(), token.getEmail(),
        Boolean.TRUE.equals(token.getEmailVerified()), token.getGivenName(), token.getFamilyName());
    CryptoUserDatabase user = switch (link.outcome()) {
      case EMAIL_UNVERIFIED -> throw error(EMAIL_UNVERIFIED, "The email of the single login is not verified.");
      case ALREADY_LINKED -> throw error(ALREADY_LINKED, "The account with this email is linked to another login.");
      default -> link.user();
    };
    if (!user.isEnabled() || !user.isAccountNonLocked() || user.isDemo()) {
      throw error(DISABLED, "Account disabled.");
    }
    // Spring Security 7 takes auth_time of our id token from a factor authority: the OpenID Connect login does not add
    // one (the plain OAuth2 login of GitHub does), and without it the token endpoint fails
    List<GrantedAuthority> authorities = new ArrayList<>(user.getAuthorities());
    authorities.add(FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY)
        .issuedAt(Instant.now()).build());
    return new LocalOidcUser(authorities, token, user.getEmail());
  }

  private static OAuth2AuthenticationException error(String code, String description) {
    return new OAuth2AuthenticationException(new OAuth2Error(code, description, null));
  }
}
