package com.rondinella.authorizationserver.usermanaging;

import java.util.List;
import java.util.Set;
import com.rondinella.authorizationserver.unlock.UnlockKeyRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CryptoUserDetailsService implements UserDetailsService {

  public static final int MIN_PASSWORD_LENGTH = 8;

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final UnlockKeyRepository unlockKeys;

  public CryptoUserDetailsService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                                  UnlockKeyRepository unlockKeys) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.unlockKeys = unlockKeys;
  }

  /**
   * For the email + password sign-in only: refused for the accounts that sign in elsewhere (Zitadel, demo), with the
   * same answer as a wrong password.
   */
  @Override
  public UserDetails loadUserByUsername(String username) {
    CryptoUserDatabase user = find(username);
    if (!user.isPasswordLogin() || user.isDemo()) {
      throw new UsernameNotFoundException(username);
    }
    return new CryptoUserPrincipal(user);
  }

  public OidcUserInfo loadOidcUserByUsername(String username, Set<String> scopes) {
    return new CryptoUserOidc(find(username), scopes);
  }

  /** Registers a new user; returns an error message, or null if the user was created. */
  @Transactional
  public String register(CryptoUserDatabase form) {
    String email = form.getEmail() == null ? "" : form.getEmail().trim().toLowerCase();
    String password = form.getPassword() == null ? "" : form.getPassword();
    if (email.isEmpty() || !validPassword(password)) {
      return "Email and a password of at least 8 characters are required.";
    }
    // never overwrite an existing account
    if (userRepository.existsById(email)) {
      return "An account with this email already exists.";
    }
    CryptoUserDatabase user = new CryptoUserDatabase();
    user.setEmail(email);
    user.setPassword(passwordEncoder.encode(password));
    user.setFirstName(form.getFirstName());
    user.setLastName(form.getLastName());
    user.addAuthority("USER");
    userRepository.save(user);
    return null;
  }

  @Transactional
  public void updateCryptoUserWallet(String username, String wallet) {
    find(username).setWallet(wallet);
  }

  @Transactional(readOnly = true)
  public boolean passwordMatches(String username, String password) {
    String hash = find(username).getPassword();
    return hash != null && passwordEncoder.matches(password, hash);
  }

  public static boolean validPassword(String password) {
    return password != null && password.length() >= MIN_PASSWORD_LENGTH;
  }

  @Transactional
  public boolean changePassword(String username, String currentPassword, String newPassword) {
    if (!passwordMatches(username, currentPassword)) {
      return false;
    }
    find(username).setPassword(passwordEncoder.encode(newPassword));
    unlockKeys.deleteAllOf(username);
    return true;
  }

  /** First password of an account created from GitHub; refused if the account already has one. */
  @Transactional
  public boolean setFirstPassword(String username, String newPassword) {
    CryptoUserDatabase user = find(username);
    if (user.getPassword() != null) {
      return false;
    }
    user.setPassword(passwordEncoder.encode(newPassword));
    unlockKeys.deleteAllOf(username);
    return true;
  }

  /**
   * New password without the old one, for whoever proved to own the email through GitHub. The wallet is not
   * touched: the keys encrypted with the old password stay there, locked, until the old password turns up again.
   */
  @Transactional
  public void resetPassword(String username, String newPassword) {
    find(username).setPassword(passwordEncoder.encode(newPassword));
    // the passkeys keep the old passphrase: they go away, the browser asks to add them again
    unlockKeys.deleteAllOf(username);
  }

  /**
   * The local account of a GitHub user: the existing account with one of their verified emails, otherwise a new
   * account (without password) on the first of them. {@code verifiedEmails} has the primary email first.
   */
  @Transactional
  public CryptoUserDatabase linkOrCreate(List<String> verifiedEmails, String firstName, String lastName) {
    List<String> emails = verifiedEmails.stream().map(e -> e.trim().toLowerCase()).filter(e -> !e.isEmpty()).toList();
    if (emails.isEmpty()) {
      throw new IllegalArgumentException("no verified email");
    }
    for (String email : emails) {
      CryptoUserDatabase existing = userRepository.findByEmail(email);
      if (existing != null) {
        return existing;
      }
    }
    CryptoUserDatabase user = new CryptoUserDatabase();
    user.setEmail(emails.getFirst());
    user.setFirstName(firstName);
    user.setLastName(lastName);
    user.addAuthority("USER");
    return userRepository.save(user);
  }

  /** What happened at a sign-in from the single login. */
  public enum IdpOutcome { LINKED_BEFORE, LINKED_BY_EMAIL, CREATED, EMAIL_UNVERIFIED, ALREADY_LINKED }

  public record IdpLink(IdpOutcome outcome, CryptoUserDatabase user) {
  }

  /**
   * The local account of a user of the single login (Zitadel): the one already linked to {@code subject}; otherwise,
   * only if the IdP verified the email, the account with that email, which gets linked; otherwise a new account
   * without passphrase. An account linked by email stops taking the email + password sign-in: the emails of this
   * server were never verified, so whoever registered somebody else's email does not get in any more. The password
   * hash stays as it is, it is the passphrase of the keys; the wallet is never touched.
   */
  @Transactional
  public IdpLink linkOrCreateFromIdp(String subject, String rawEmail, boolean emailVerified,
                                     String firstName, String lastName) {
    if (subject == null || subject.isBlank()) {
      throw new IllegalArgumentException("no subject");
    }
    CryptoUserDatabase linked = userRepository.findByIdpSubject(subject);
    if (linked != null) {
      return new IdpLink(IdpOutcome.LINKED_BEFORE, linked);
    }
    String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
    if (email.isEmpty() || !emailVerified) {
      return new IdpLink(IdpOutcome.EMAIL_UNVERIFIED, null);
    }
    CryptoUserDatabase existing = userRepository.findByEmail(email);
    if (existing != null) {
      if (existing.getIdpSubject() != null || existing.isDemo()) {
        return new IdpLink(IdpOutcome.ALREADY_LINKED, null);
      }
      existing.setIdpSubject(subject);
      existing.setPasswordLogin(false);
      return new IdpLink(IdpOutcome.LINKED_BY_EMAIL, existing);
    }
    CryptoUserDatabase user = new CryptoUserDatabase();
    user.setEmail(email);
    user.setFirstName(cut(firstName));
    user.setLastName(cut(lastName));
    user.setIdpSubject(subject);
    user.setPasswordLogin(false);
    user.addAuthority("USER");
    return new IdpLink(IdpOutcome.CREATED, userRepository.save(user));
  }

  /** true for a demo sandbox (also when the account is gone: nothing to protect then) */
  @Transactional(readOnly = true)
  public boolean isDemo(String username) {
    CryptoUserDatabase user = userRepository.findByEmail(username);
    return user != null && user.isDemo();
  }

  /** names from a provider fit the columns (100 characters) */
  private static String cut(String s) {
    return s == null || s.length() <= 100 ? s : s.substring(0, 100);
  }

  private CryptoUserDatabase find(String username) {
    CryptoUserDatabase user = userRepository.findByEmail(username);
    if (user == null) {
      throw new UsernameNotFoundException(username);
    }
    return user;
  }
}
