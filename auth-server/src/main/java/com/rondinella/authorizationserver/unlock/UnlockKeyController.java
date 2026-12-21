package com.rondinella.authorizationserver.unlock;

import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.UserRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The passkeys that unlock the wallet of the signed-in user (WebAuthn PRF, see V5__unlock_keys.sql). The server only
 * keeps what the browser gives it, opaque: it never sees the passphrase, nor the secret of the passkey. Not for a demo
 * sandbox (it has no passphrase to type) nor for an account without a passphrase yet.
 */
@RestController
@RequestMapping("/api/unlock-keys")
public class UnlockKeyController {

  public static final int MAX_PER_ACCOUNT = 10;
  private static final Pattern B64URL = Pattern.compile("[A-Za-z0-9_-]+");

  private final UnlockKeyRepository keys;
  private final UserRepository users;

  UnlockKeyController(UnlockKeyRepository keys, UserRepository users) {
    this.keys = keys;
    this.users = users;
  }

  @GetMapping(produces = "application/json")
  @Transactional(readOnly = true)
  public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal Jwt jwt) {
    if (users.findByEmail(jwt.getSubject()) == null) {
      return ResponseEntity.status(401).build();
    }
    return ResponseEntity.ok(keys.findByUserEmailOrderByCreatedAt(jwt.getSubject()).stream().map(k -> {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", k.getId());
      m.put("label", k.getLabel());
      m.put("credentialId", k.getCredentialId());
      m.put("prfSalt", k.getPrfSalt());
      m.put("iv", k.getIv());
      m.put("ciphertext", k.getCiphertext());
      m.put("createdAt", k.getCreatedAt().toString());
      return m;
    }).toList());
  }

  @PostMapping(produces = "application/json")
  @Transactional
  public ResponseEntity<Map<String, String>> add(@AuthenticationPrincipal Jwt jwt,
                                                 @RequestParam(defaultValue = "") String label,
                                                 @RequestParam String credentialId, @RequestParam String prfSalt,
                                                 @RequestParam String iv, @RequestParam String ciphertext) {
    CryptoUserDatabase user = users.findByEmail(jwt.getSubject());
    if (user == null) {
      return ResponseEntity.status(401).build();
    }
    if (user.isDemo()) {
      return ResponseEntity.status(403).body(Map.of("error", "DEMO_NO_PASSKEY"));
    }
    if (user.getPassword() == null) {
      return ResponseEntity.status(409).body(Map.of("error", "NO_PASSPHRASE"));
    }
    if (!valid(credentialId, 1400) || !valid(prfSalt, 64) || !valid(iv, 32) || !valid(ciphertext, 1400)) {
      return ResponseEntity.badRequest().body(Map.of("error", "BAD_KEY"));
    }
    if (keys.countByUserEmail(user.getEmail()) >= MAX_PER_ACCOUNT) {
      return ResponseEntity.status(409).body(Map.of("error", "TOO_MANY"));
    }
    String name = label.strip();
    name = name.isEmpty() ? "Passkey" : name.substring(0, Math.min(name.length(), 100));
    String id = UUID.randomUUID().toString();
    keys.save(new UnlockKey(id, user.getEmail(), name, credentialId, prfSalt, iv, ciphertext, Instant.now()));
    return ResponseEntity.ok(Map.of("id", id));
  }

  @DeleteMapping("/{id}")
  @Transactional
  public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
    return keys.findById(id).filter(k -> k.getUserEmail().equals(jwt.getSubject())).map(k -> {
      keys.delete(k);
      return ResponseEntity.noContent().<Void>build();
    }).orElse(ResponseEntity.notFound().build());
  }

  private static boolean valid(String value, int max) {
    return value != null && value.length() <= max && B64URL.matcher(value).matches();
  }
}
