package com.rondinella.authorizationserver.usermanaging;

import jakarta.persistence.*;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.util.Assert;

import java.util.*;

@Entity
@Table(name = "users")
public class CryptoUserDatabase {

  @Id
  @Column(nullable = false)
  private String email;

  /**
   * bcrypt hash of the wallet passphrase, the secret that encrypts the keys in the browser; for the accounts that sign
   * in with email and password it is also their password (the same one, as it always was). Null for an account created
   * from GitHub or Zitadel that has not chosen a passphrase yet.
   */
  @Column
  private String password;

  /** the Zitadel "sub" of the single login linked to this account, or null */
  @Column(name = "idp_subject")
  private String idpSubject;

  /** false: no email + password sign-in (Zitadel account, account linked to Zitadel by email, demo sandbox) */
  @Column(name = "password_login", nullable = false)
  private boolean passwordLogin = true;

  /** set only on a demo sandbox: deleted with its wallet after this moment */
  @Column(name = "demo_expires_at")
  private java.time.Instant demoExpiresAt;

  @Column
  private String firstName;

  @Column
  private String lastName;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "authorities", joinColumns = @JoinColumn(name = "user_email"))
  @Column(name = "authority")
  private List<String> grantedAuthorities = new ArrayList<>();

  @Column(columnDefinition = "text")
  private String wallet = "[[],[],[]]";

  @Column(nullable = false)
  private boolean isAccountExpired = false;

  @Column(nullable = false)
  private boolean isAccountLocked = false;

  @Column(nullable = false)
  private boolean isCredentialsExpired = false;

  @Column(nullable = false)
  private boolean isEnabled = true;

  public Collection<? extends GrantedAuthority> getAuthorities() {
    List<GrantedAuthority> authorities = new ArrayList<>();

    for (String role : grantedAuthorities) {
      Assert.isTrue(!role.startsWith("ROLE_"), () -> {
        return role + " cannot start with ROLE_ (it is automatically added)";
      });
      authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
    }

    return authorities;
  }

  public void addAuthority(String stringAuthority){
    ArrayList<String> auth = new ArrayList<>();
    auth.add(stringAuthority);
    addAuthorities(auth);
  }

  public void addAuthorities(List<String> stringAuthorities) {
    if(this.grantedAuthorities == null)
      this.grantedAuthorities = new ArrayList<>();

    this.grantedAuthorities.addAll(stringAuthorities);
  }

  public String getWallet() {
    return wallet;
  }

  public void setWallet(String wallet) {
    this.wallet = wallet;
  }

  public String getPassword() {
    return this.password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public boolean isAccountNonExpired() {
    return !this.isAccountExpired;
  }

  private void setIsAccountLocked(boolean isAccountLocked) {
    this.isAccountLocked = isAccountLocked;
  }

  public boolean isAccountNonLocked() {
    return !this.isAccountLocked;
  }

  private void setIsCredentialsExpired(boolean isCredentialsExpired) {
    this.isCredentialsExpired = isCredentialsExpired;
  }

  public boolean isCredentialsNonExpired() {
    return !isCredentialsExpired;
  }

  private void setIsAccountExpired(boolean isAccountExpired) {
    this.isAccountExpired = isAccountExpired;
  }

  public boolean isEnabled() {
    return this.isEnabled;
  }

  private void setIsEnabled(boolean isEnabled) {
    this.isEnabled = isEnabled;
  }

  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(String firstName) {
    this.firstName = firstName;
  }

  public String getLastName() {
    return lastName;
  }

  public void setLastName(String lastName) {
    this.lastName = lastName;
  }

  public String getIdpSubject() {
    return idpSubject;
  }

  public void setIdpSubject(String idpSubject) {
    this.idpSubject = idpSubject;
  }

  public boolean isPasswordLogin() {
    return passwordLogin;
  }

  public void setPasswordLogin(boolean passwordLogin) {
    this.passwordLogin = passwordLogin;
  }

  public java.time.Instant getDemoExpiresAt() {
    return demoExpiresAt;
  }

  public void setDemoExpiresAt(java.time.Instant demoExpiresAt) {
    this.demoExpiresAt = demoExpiresAt;
  }

  public boolean isDemo() {
    return demoExpiresAt != null;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }
}
