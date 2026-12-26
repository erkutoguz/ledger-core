package io.github.erkutoguz.ledgercore.common.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RateLimitService rateLimiterService;

    @BeforeEach
    void setUp() {
        rateLimiterService = new RateLimitService(redisTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_underLimit_allowsRequest() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:login:127.0.0.1")), eq("60")))
                .thenReturn(List.of(3L, 55L));

        RateLimitResult result = rateLimiterService.tryAcquire("rl:login:127.0.0.1", 10, 60);

        assertThat(result.allowed()).isTrue();
        assertThat(result.retryAfterSeconds()).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_overLimit_blocksWithRetryAfter() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:login:127.0.0.1")), eq("60")))
                .thenReturn(List.of(11L, 42L));

        RateLimitResult result = rateLimiterService.tryAcquire("rl:login:127.0.0.1", 10, 60);

        assertThat(result.allowed()).isFalse();
        assertThat(result.retryAfterSeconds()).isEqualTo(42L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_redisFailure_failsOpen() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:login:127.0.0.1")), eq("60")))
                .thenThrow(new QueryTimeoutException("Redis timeout"));

        RateLimitResult result = rateLimiterService.tryAcquire("rl:login:127.0.0.1", 10, 60);

        assertThat(result.allowed()).isTrue();
        assertThat(result.retryAfterSeconds()).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_unexpectedScriptResult_failsOpen() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:login:127.0.0.1")), eq("60")))
                .thenReturn(null);

        RateLimitResult result = rateLimiterService.tryAcquire("rl:login:127.0.0.1", 10, 60);

        assertThat(result.allowed()).isTrue();
        assertThat(result.retryAfterSeconds()).isZero();
    }
}