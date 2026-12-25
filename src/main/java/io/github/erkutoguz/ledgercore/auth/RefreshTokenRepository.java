package io.github.erkutoguz.ledgercore.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query(value = """
        UPDATE refresh_tokens
           SET revoked_at = :now
         WHERE token_hash = :tokenHash
           AND revoked_at IS NULL
           AND expires_at > :now
        """, nativeQuery = true)
    int revokeActiveByTokenHash(
            @Param("tokenHash") String tokenHash,
            @Param("now") Instant now
    );

    @Modifying
    @Query(value = """
        UPDATE refresh_tokens
           SET revoked_at = :now
         WHERE user_id = :userId
           AND revoked_at IS NULL
        """, nativeQuery = true)
    int revokeAllActiveByUserId(
            @Param("userId") UUID userId,
            @Param("now") Instant now
    );
}
