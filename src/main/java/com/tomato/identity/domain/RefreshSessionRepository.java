package com.tomato.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;

interface RefreshSessionRepository extends JpaRepository<RefreshSession, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshSession> findLockedByTokenHashAndRevokedFalseAndExpiresAtAfter(String tokenHash, Instant now);

    @Modifying
    @Query("update RefreshSession s set s.revoked = true where s.tokenHash = :tokenHash")
    void revoke(String tokenHash);
}
