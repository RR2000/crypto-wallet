package com.rondinella.authorizationserver.unlock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A passkey that unlocks the wallet: the passphrase encrypted in the browser with a key derived from the PRF secret of
 * the passkey. Everything here is opaque to the server (base64url).
 */
@Entity
@Table(name = "wallet_unlock_keys")
public class UnlockKey {

  @Id
  @Column(length = 36)
  private String id;

  @Column(name = "user_email", nullable = false, length = 320)
  private String userEmail;

  @Column(nullable = false, length = 100)
  private String label;

  @Column(name = "credential_id", nullable = false, length = 1400)
  private String credentialId;

  @Column(name = "prf_salt", nullable = false, length = 64)
  private String prfSalt;

  @Column(nullable = false, length = 32)
  private String iv;

  @Column(nullable = false, length = 1400)
  private String ciphertext;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected UnlockKey() {
  }

  public UnlockKey(String id, String userEmail, String label, String credentialId, String prfSalt, String iv,
                   String ciphertext, Instant createdAt) {
    this.id = id;
    this.userEmail = userEmail;
    this.label = label;
    this.credentialId = credentialId;
    this.prfSalt = prfSalt;
    this.iv = iv;
    this.ciphertext = ciphertext;
    this.createdAt = createdAt;
  }

  public String getId() {
    return id;
  }

  public String getUserEmail() {
    return userEmail;
  }

  public String getLabel() {
    return label;
  }

  public String getCredentialId() {
    return credentialId;
  }

  public String getPrfSalt() {
    return prfSalt;
  }

  public String getIv() {
    return iv;
  }

  public String getCiphertext() {
    return ciphertext;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
