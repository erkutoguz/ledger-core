package io.github.erkutoguz.ledgercore.idempotency;

import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(name = "status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private IdempotencyKeyStatus status;

    @Column(name = "response_status")
    private Integer responseStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_body", columnDefinition = "jsonb")
    private String responseBody;

    @Column(name = "journal_entry_id")
    private UUID journalEntryId;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected IdempotencyKey() {
    }

    public static IdempotencyKey start(UUID userId, String key, String requestHash, Instant expiresAt) {
        IdempotencyKey entity = new IdempotencyKey();
        entity.userId = userId;
        entity.idempotencyKey = key;
        entity.requestHash = requestHash;
        entity.status = IdempotencyKeyStatus.IN_PROGRESS;
        entity.expiresAt = expiresAt;
        entity.createdAt = Instant.now();
        return entity;
    }

    public void complete(int responseStatus, String responseBody, UUID journalEntryId) {
        if (responseBody == null) {
            throw new InvalidArgumentException("Response body cannot be null");
        }
        this.status = IdempotencyKeyStatus.COMPLETED;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.journalEntryId = journalEntryId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public IdempotencyKeyStatus getStatus() {
        return status;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public UUID getJournalEntryId() {
        return journalEntryId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
