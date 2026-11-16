package de.papplic.ccr.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitingWebFilterTest {

    @Test
    void allowsRequestsUnderLimit() {
        RateLimitingWebFilter filter = new RateLimitingWebFilter();
        assertThat(filter.tryAcquire("test-client", 3)).isTrue();
        assertThat(filter.tryAcquire("test-client", 3)).isTrue();
        assertThat(filter.tryAcquire("test-client", 3)).isTrue();
    }

    @Test
    void blocksRequestsExceedingLimit() {
        RateLimitingWebFilter filter = new RateLimitingWebFilter();
        assertThat(filter.tryAcquire("test-client", 2)).isTrue();
        assertThat(filter.tryAcquire("test-client", 2)).isTrue();
        assertThat(filter.tryAcquire("test-client", 2)).isFalse();
    }

    @Test
    void filterReturns429WhenTokenEndpointRateLimitExceeded() throws Exception {
        RateLimitingWebFilter filter = new RateLimitingWebFilter();
        AtomicInteger passed = new AtomicInteger();
        FilterChain passThrough = (req, res) -> passed.incrementAndGet();

        for (int i = 0; i < 60; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/tokens");
            req.setRemoteAddr("203.0.113.42");
            req.addHeader("X-Forwarded-For", "198.51.100." + i);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, passThrough);
            assertThat(res.getStatus()).isEqualTo(HttpStatus.OK.value());
        }
        assertThat(passed.get()).isEqualTo(60);

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/tokens");
        blockedReq.setRemoteAddr("203.0.113.42");
        blockedReq.addHeader("X-Forwarded-For", "198.51.100.250");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, passThrough);

        assertThat(passed.get()).isEqualTo(60);
        assertThat(blockedRes.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(blockedRes.getHeader("Retry-After")).isEqualTo("60");
    }
}
