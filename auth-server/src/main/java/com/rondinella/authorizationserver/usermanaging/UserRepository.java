package com.rondinella.authorizationserver.usermanaging;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<CryptoUserDatabase, String> {
  CryptoUserDatabase findByEmail(String username);

  CryptoUserDatabase findByIdpSubject(String idpSubject);

  /** demo sandboxes still open */
  long countByDemoExpiresAtAfter(Instant now);

  /** demo sandboxes past their end */
  List<CryptoUserDatabase> findByDemoExpiresAtBefore(Instant now);
}
