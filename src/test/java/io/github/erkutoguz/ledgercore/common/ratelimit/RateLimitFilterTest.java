package io.github.erkutoguz.ledgercore.common.ratelimit;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private FilterChain filterChain;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private RateLimitProperties defaultProperties(boolean enabled) {
        return new RateLimitProperties(
                enabled,
                new RateLimitProperties.Limit(10, 60),
                new RateLimitProperties.Limit(20, 60)
        );
    }

    @Test
    void doFilter_loginAllowed_continuesChain() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(rateLimitService, defaultProperties(true), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(rateLimitService.tryAcquire("rl:login:10.0.0.1", 10, 60))
                .thenReturn(new RateLimitResult(true, 0));

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void doFilter_loginRateLimited_returns429ProblemDetailAndStopsChain() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(rateLimitService, defaultProperties(true), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(rateLimitService.tryAcquire("rl:login:10.0.0.1", 10, 60))
                .thenReturn(new RateLimitResult(false, 37));

        filter.doFilter(request, response, filterChain);

        verifyNoInteractions(filterChain);
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getHeader("Retry-After")).isEqualTo("37");
        assertThat(response.getContentAsString()).contains("Too Many Requests");
    }

    @Test
    void doFilter_refreshEndpoint_usesRefreshLimitAndKey() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(rateLimitService, defaultProperties(true), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/refresh");
        request.setRemoteAddr("10.0.0.2");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(rateLimitService.tryAcquire("rl:refresh:10.0.0.2", 20, 60))
                .thenReturn(new RateLimitResult(true, 0));

        filter.doFilter(request, response, filterChain);

        verify(rateLimitService).tryAcquire("rl:refresh:10.0.0.2", 20, 60);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void doFilter_disabledOrOtherPath_skipsRateLimiter() throws Exception {
        RateLimitFilter disabledFilter = new RateLimitFilter(rateLimitService, defaultProperties(false), objectMapper);
        MockHttpServletRequest loginReq = new MockHttpServletRequest("POST", "/api/auth/login");
        disabledFilter.doFilter(loginReq, new MockHttpServletResponse(), filterChain);

        RateLimitFilter enabledFilter = new RateLimitFilter(rateLimitService, defaultProperties(true), objectMapper);
        MockHttpServletRequest walletReq = new MockHttpServletRequest("POST", "/api/wallets");
        enabledFilter.doFilter(walletReq, new MockHttpServletResponse(), filterChain);

        verifyNoInteractions(rateLimitService);
    }
}

