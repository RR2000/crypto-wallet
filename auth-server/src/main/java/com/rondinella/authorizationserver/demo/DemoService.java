package com.rondinella.authorizationserver.demo;

import com.rondinella.authorizationserver.usermanaging.CryptoUserDatabase;
import com.rondinella.authorizationserver.usermanaging.UserRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Try the demo": a sandbox of its own for every visitor, without registration. The account
 * ({@code demo-<10 characters>@demo.invalid}, an address that cannot receive mail) gets a random wallet passphrase,
 * given once to the visitor's browser, which creates the first key and reads the balances from the public test network
 * (Sepolia) by itself: this server never talks to a blockchain. Limits as in the demo of money: a few sandboxes per
 * client address and hour, a cap on the open ones, deleted with their wallet after some hours. A sandbox cannot sign in
 * with a password, receive mail, be linked to GitHub or to the single login, and its wallet stays small.
 */
@Service
public class DemoService {

  public static final String DOMAIN = "@demo.invalid";
  public static final String PREFIX = "demo-";
  public static final String AUTHORITY = "DEMO";

  private static final Logger log = LoggerFactory.getLogger(DemoService.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String LETTERS = "abcdefghijkmnpqrstuvwxyz23456789";
  /** more distinct addresses than this in one window: the oldest are forgotten (memory stays bounded) */
  private static final int MAX_TRACKED = 10_000;

  public enum Status { CREATED, OFF, LIMIT_IP, FULL }

  public record Sandbox(Status status, CryptoUserDatabase user, String passphrase) {
  }

  private final boolean enabled;
  private final int perIp;
  private final int maxActive;
  private final Duration lifetime;
  private final int maxWalletBytes;
  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final Clock clock;
  private final Map<String, Deque<Instant>> recent = new HashMap<>();

  @Autowired
  public DemoService(@Value("${wallet.demo.enabled:false}") boolean enabled,
                     @Value("${wallet.demo.per-ip:3}") int perIp,
                     @Value("${wallet.demo.max-active:50}") int maxActive,
                     @Value("${wallet.demo.hours:24}") int hours,
                     @Value("${wallet.demo.max-wallet-kb:64}") int maxWalletKb,
                     UserRepository users, PasswordEncoder passwordEncoder) {
    this(enabled, perIp, maxActive, Duration.ofHours(hours), maxWalletKb * 1024, users, passwordEncoder,
        Clock.systemUTC());
  }

  DemoService(boolean enabled, int perIp, int maxActive, Duration lifetime, int maxWalletBytes, UserRepository users,
              PasswordEncoder passwordEncoder, Clock clock) {
    this.enabled = enabled;
    this.perIp = perIp;
    this.maxActive = maxActive;
    this.lifetime = lifetime;
    this.maxWalletBytes = maxWalletBytes;
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.clock = clock;
    log.info("Demo sandboxes: {}", enabled ? "on" : "off");
  }

  public boolean enabled() {
    return enabled;
  }

  public long hours() {
    return lifetime.toHours();
  }

  public int maxWalletBytes() {
    return maxWalletBytes;
  }

  @Transactional
  public Sandbox create(String clientIp) {
    if (!enabled) {
      return new Sandbox(Status.OFF, null, null);
    }
    Instant now = clock.instant();
    if (users.countByDemoExpiresAtAfter(now) >= maxActive) {
      return new Sandbox(Status.FULL, null, null);
    }
    if (!allow(clientIp == null ? "" : clientIp, now)) {
      return new Sandbox(Status.LIMIT_IP, null, null);
    }
    String passphrase = random(4) + "-" + random(4) + "-" + random(4) + "-" + random(4);
    CryptoUserDatabase user = new CryptoUserDatabase();
    user.setEmail(PREFIX + random(10) + DOMAIN);
    user.setFirstName("Demo");
    user.setLastName("visitor");
    user.setPassword(passwordEncoder.encode(passphrase));
    user.setPasswordLogin(false);
    user.setDemoExpiresAt(now.plus(lifetime));
    user.addAuthority("USER");
    user.addAuthority(AUTHORITY);
    log.info("Demo sandbox created");
    return new Sandbox(Status.CREATED, users.save(user), passphrase);
  }

  /** Every hour (minute 7): the sandboxes past their end go away with their wallet. */
  @Scheduled(cron = "0 7 * * * *")
  @Transactional
  public int deleteExpired() {
    List<CryptoUserDatabase> expired = users.findByDemoExpiresAtBefore(clock.instant());
    // only accounts that are sandboxes by name too: never a real account
    List<CryptoUserDatabase> sandboxes = expired.stream()
        .filter(u -> u.getEmail().startsWith(PREFIX) && u.getEmail().endsWith(DOMAIN))
        .toList();
    users.deleteAll(sandboxes);
    if (!sandboxes.isEmpty()) {
      log.info("Demo sandboxes deleted: {}", sandboxes.size());
    }
    return sandboxes.size();
  }

  private synchronized boolean allow(String ip, Instant now) {
    Instant oldest = now.minus(Duration.ofHours(1));
    if (recent.size() >= MAX_TRACKED && !recent.containsKey(ip)) {
      recent.values().removeIf(d -> prune(d, oldest) == 0);
      if (recent.size() >= MAX_TRACKED) {
        recent.clear();
      }
    }
    Deque<Instant> times = recent.computeIfAbsent(ip, k -> new ArrayDeque<>());
    if (prune(times, oldest) >= perIp) {
      return false;
    }
    times.addLast(now);
    return true;
  }

  private static int prune(Deque<Instant> times, Instant oldest) {
    while (!times.isEmpty() && times.peekFirst().isBefore(oldest)) {
      times.removeFirst();
    }
    return times.size();
  }

  private static String random(int length) {
    StringBuilder s = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      s.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
    }
    return s.toString();
  }
}
