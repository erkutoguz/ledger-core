package io.github.erkutoguz.ledgercore.common.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        Limit login,
        Limit refresh
) {
    public record Limit(
            int maxRequests,
            int windowSeconds
    ) {}
}