package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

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
    void filterReturns429WhenTokenEndpointRateLimitExceeded() {
        RateLimitingWebFilter filter = new RateLimitingWebFilter();
        WebFilterChain passThrough = exchange -> Mono.empty();

        for (int i = 0; i < 60; i++) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.post("/api/v1/tokens")
                            .header("X-Forwarded-For", "203.0.113.42")
                            .build());
            filter.filter(exchange, passThrough).block();
            assertThat(exchange.getResponse().getStatusCode()).isNull();
        }

        MockServerWebExchange blockedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/tokens")
                        .header("X-Forwarded-For", "203.0.113.42")
                        .build());
        filter.filter(blockedExchange, passThrough).block();

        assertThat(blockedExchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blockedExchange.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("60");
    }
}
