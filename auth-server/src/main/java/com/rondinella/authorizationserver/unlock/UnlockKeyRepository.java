package com.rondinella.authorizationserver.unlock;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UnlockKeyRepository extends JpaRepository<UnlockKey, String> {

  List<UnlockKey> findByUserEmailOrderByCreatedAt(String userEmail);

  long countByUserEmail(String userEmail);

  /** A new passphrase: the passkeys hold the old one, they go away (the browser asks to add them again). */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from UnlockKey k where k.userEmail = :email")
  int deleteAllOf(@Param("email") String email);
}
