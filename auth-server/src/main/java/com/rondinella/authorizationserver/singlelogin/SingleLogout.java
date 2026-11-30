package com.rondinella.authorizationserver.singlelogin;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.oidc.web.authentication.OidcLogoutAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The logout of the web app (OpenID Connect RP-initiated logout on this server). After a sign-in with Zitadel the
 * session of Zitadel is closed too, so "Log out" really logs out (also for the other sites of the single login):
 * this session ends here, then the browser goes to the end_session endpoint of Zitadel with its id token and comes
 * back to the web app. Every other logout is the standard one of the authorization server.
 */
public class SingleLogout implements AuthenticationSuccessHandler {

  private final SingleLogin singleLogin;
  private final String webUrl;
  private final AuthenticationSuccessHandler standard = new OidcLogoutAuthenticationSuccessHandler();
  private final SecurityContextLogoutHandler endSession = new SecurityContextLogoutHandler();

  public SingleLogout(SingleLogin singleLogin, String webUrl) {
    this.singleLogin = singleLogin;
    this.webUrl = webUrl;
  }

  @Override
  public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                      Authentication authentication) throws IOException, ServletException {
    String zitadel = authentication instanceof OidcLogoutAuthenticationToken logout ? zitadelLogout(logout) : null;
    if (zitadel == null) {
      standard.onAuthenticationSuccess(request, response, authentication);
      return;
    }
    endSession.logout(request, response, (Authentication) authentication.getPrincipal());
    response.sendRedirect(zitadel);
  }

  /** the end_session URL of Zitadel, or null when the session did not come from Zitadel */
  public String zitadelLogout(OidcLogoutAuthenticationToken logout) {
    if (!singleLogin.zitadel() || !logout.isPrincipalAuthenticated()
        || !StringUtils.hasText(logout.getPostLogoutRedirectUri())
        || !(logout.getPrincipal() instanceof OAuth2AuthenticationToken session)
        || !SingleLogin.REGISTRATION_ID.equals(session.getAuthorizedClientRegistrationId())
        || !(session.getPrincipal() instanceof OidcUser user)) {
      return null;
    }
    // back to the web app: the post-logout URI registered on Zitadel for this app
    return UriComponentsBuilder.fromUriString(singleLogin.endSessionUri())
        .queryParam("id_token_hint", user.getIdToken().getTokenValue())
        .queryParam("client_id", singleLogin.clientId())
        .queryParam("post_logout_redirect_uri", webUrl + "/")
        .encode()
        .build()
        .toUriString();
  }
}
