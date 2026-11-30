package com.rondinella.authorizationserver.singlelogin;

import java.util.Locale;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;

/**
 * The single login of raoulrondinella.dev (Zitadel) next to, or instead of, the logins of this server.
 * <ul>
 *   <li>{@code legacy} (default): as before, email and password, GitHub; nothing of Zitadel;</li>
 *   <li>{@code both}: "Continue with raoulrondinella.dev" too, the old logins stay;</li>
 *   <li>{@code oidc}: only Zitadel (and the demo): no email + password, registration, password by email or GitHub.</li>
 * </ul>
 * This server stays the OpenID provider of the wallet web app (the thesis): Zitadel sits upstream, like GitHub does.
 * Public client with PKCE: the code is exchanged here, with the verifier, on the registered redirect. The endpoints of
 * Zitadel are fixed paths under the issuer, so nothing is fetched at start-up: with Zitadel down the wallet starts
 * and only its button fails.
 */
public record SingleLogin(Mode mode, String issuer, String clientId) {

  public static final String REGISTRATION_ID = "zitadel";

  public enum Mode { LEGACY, BOTH, OIDC }

  public static SingleLogin of(String mode, String issuer, String clientId) {
    Mode m;
    try {
      m = Mode.valueOf((mode == null || mode.isBlank() ? "legacy" : mode.trim()).toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("AUTH_MODE must be legacy, both or oidc, not \"" + mode + "\"");
    }
    String i = issuer == null ? "" : issuer.trim().replaceAll("/+$", "");
    String c = clientId == null ? "" : clientId.trim();
    if (m != Mode.LEGACY && (i.isEmpty() || c.isEmpty())) {
      throw new IllegalStateException("AUTH_MODE=" + m.name().toLowerCase(Locale.ROOT)
          + " needs OIDC_ISSUER and OIDC_CLIENT_ID");
    }
    if (m != Mode.LEGACY && !i.startsWith("https://") && !i.startsWith("http://127.0.0.1")) {
      throw new IllegalStateException("OIDC_ISSUER must be an https:// address");
    }
    return new SingleLogin(m, i, c);
  }

  /** "Continue with raoulrondinella.dev" is offered */
  public boolean zitadel() {
    return mode != Mode.LEGACY;
  }

  /** email + password, registration, password by email and GitHub are offered */
  public boolean legacyLogins() {
    return mode != Mode.OIDC;
  }

  public String endSessionUri() {
    return issuer + "/oidc/v1/end_session";
  }

  /** redirect URI: {baseUrl}/login/oauth2/code/zitadel, i.e. https://(wallet)/auth/login/oauth2/code/zitadel */
  public ClientRegistration registration() {
    return ClientRegistration.withRegistrationId(REGISTRATION_ID)
        .clientId(clientId)
        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
        .scope("openid", "profile", "email")
        .issuerUri(issuer)
        .authorizationUri(issuer + "/oauth/v2/authorize")
        .tokenUri(issuer + "/oauth/v2/token")
        .jwkSetUri(issuer + "/oauth/v2/keys")
        // no userinfo call: email, email_verified and the names are in the id token (idTokenUserinfoAssertion)
        .userNameAttributeName(IdTokenClaimNames.SUB)
        .clientName("raoulrondinella.dev")
        .build();
  }
}
