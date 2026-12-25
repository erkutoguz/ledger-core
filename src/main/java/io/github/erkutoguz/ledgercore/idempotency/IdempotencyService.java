package io.github.erkutoguz.ledgercore.idempotency;

import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class IdempotencyService {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);
    private static final int MAX_KEY_LENGTH = 128;

    private final IdempotencyRepository idempotencyRepository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRepository idempotencyRepository, ObjectMapper objectMapper) {
        this.idempotencyRepository = idempotencyRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public <T>ResponseEntity<String> execute(
            UUID userId,
            String idempotencyKey,
            String operation,
            Object requestPayload,
            HttpStatus successStatus,
            Supplier<IdempotentResult<T>> action
    ){
        String key = validateKey(idempotencyKey);
        String requestHash = hashRequest(operation, requestPayload);
        UUID newId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(DEFAULT_TTL);

        int inserted = idempotencyRepository.insertIfAbsent(newId, userId, key, requestHash, expiresAt);

        if (inserted == 0) {
            return handleExisting(userId, key, requestHash);
        }

        IdempotentResult<T> result = action.get();
        String responseBody = toJson(result.body());

        IdempotencyKey record = idempotencyRepository.findById(newId)
                .orElseThrow(() -> new IllegalStateException("Inserted idempotency key not found"));

        record.complete(successStatus.value(), responseBody, result.journalEntryId());

        return ResponseEntity.status(successStatus)
                .contentType(MediaType.APPLICATION_JSON)
                .body(responseBody);
    }

    private ResponseEntity<String> handleExisting(UUID userId, String key, String requestHash) {
        IdempotencyKey existing = idempotencyRepository.findByUserIdAndIdempotencyKey(userId, key)
                .orElseThrow(() -> new IllegalStateException("Conflicting idempotency key not found"));

        if (!existing.getRequestHash().equals(requestHash)) {
            throw new InvalidStateException("Idempotency-Key reused with a different request payload");
        }

        if (existing.getStatus() == IdempotencyKeyStatus.IN_PROGRESS) {
            throw new InvalidStateException("A request with this Idempotency-Key is already in progress");
        }

        return ResponseEntity.status(existing.getResponseStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(existing.getResponseBody());
    }

    private String validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidArgumentException("Idempotency-Key header is required");
        }
        String trimmed = key.trim();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new InvalidArgumentException("Idempotency-Key must not exceed 128 characters");
        }
        return trimmed;
    }


    private String hashRequest(String operation, Object payload) {
        String canonical = operation + ":" + toJson(payload);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize JSON", e);
        }
    }

    public record IdempotentResult<T>(T body, UUID journalEntryId) {}
}
