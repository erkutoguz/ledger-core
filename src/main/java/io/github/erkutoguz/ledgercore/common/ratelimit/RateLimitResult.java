package io.github.erkutoguz.ledgercore.common.ratelimit;

public record RateLimitResult(
        boolean allowed,
        long retryAfterSeconds
) {}