package com.rondinella.authorizationserver.singlelogin;

import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * A Zitadel user signed in to the local account {@code localName} (its email, the key of the account): the name of
 * the principal is the local one, like after a password login, so tokens and profile do not depend on how the user
 * signed in. The Zitadel id token stays here for the logout on Zitadel.
 */
public class LocalOidcUser extends DefaultOidcUser {

  private static final long serialVersionUID = 1L;

  private final String localName;

  public LocalOidcUser(Collection<? extends GrantedAuthority> authorities, OidcIdToken idToken, String localName) {
    super(authorities, idToken);
    this.localName = localName;
  }

  @Override
  public String getName() {
    return localName;
  }
}
