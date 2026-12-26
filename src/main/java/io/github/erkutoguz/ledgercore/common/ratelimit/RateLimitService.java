package io.github.erkutoguz.ledgercore.common.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> rateLimitScript;

    public RateLimitService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.rateLimitScript = new DefaultRedisScript<>();
        this.rateLimitScript.setLocation(new ClassPathResource("scripts/rate_limit.lua"));
        this.rateLimitScript.setResultType(List.class);
    }

    @SuppressWarnings({"unchecked", "ConstantValue"})
    public RateLimitResult tryAcquire(String key, int maxRequests, int windowSeconds) {
        try {
            List<Long> result = redisTemplate.execute(
                    rateLimitScript,
                    List.of(key),
                    String.valueOf(windowSeconds)
            );

            if (result == null || result.size() < 2) {
                log.warn("Rate limit script returned unexpected result for key={}; failing open", key);
                return new RateLimitResult(true, 0);
            }

            long currentCount = result.get(0);
            long ttl = Math.max(result.get(1), 1);

            boolean allowed = currentCount <= maxRequests;
            long retryAfter = allowed ? 0 : ttl;
            return new RateLimitResult(allowed, retryAfter);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during rate limit check for key={}; failing open", key, ex);
            return new RateLimitResult(true, 0);
        }
    }
}