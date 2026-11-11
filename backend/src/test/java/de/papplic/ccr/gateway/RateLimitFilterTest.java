package de.papplic.ccr.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    @Test
    void allowsRequestsUnderLimit() {
        RateLimitFilter filter = new RateLimitFilter(3);
        assertThat(filter.tryAcquire("llm:speclab:t1", 3)).isTrue();
        assertThat(filter.tryAcquire("llm:speclab:t1", 3)).isTrue();
        assertThat(filter.tryAcquire("llm:speclab:t1", 3)).isTrue();
    }

    @Test
    void blocksRequestsExceedingLimit() {
        RateLimitFilter filter = new RateLimitFilter(2);
        assertThat(filter.tryAcquire("llm:speclab:t1", 2)).isTrue();
        assertThat(filter.tryAcquire("llm:speclab:t1", 2)).isTrue();
        assertThat(filter.tryAcquire("llm:speclab:t1", 2)).isFalse();
    }

    @Test
    void nthPlusOneCallInWindow_is429WithRetryAfter() {
        RateLimitFilter filter = new RateLimitFilter(2);
        WebFilterChain passThrough = exchange -> Mono.empty();

        for (int i = 0; i < 2; i++) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.post("/llm/v1/chat/completions")
                            .header(ChatCompletionsController.HEADER_SOURCE, "speclab")
                            .header(ChatCompletionsController.HEADER_TENANT, "a1a1a1a1-0000-4000-8000-000000000001")
                            .build());
            filter.filter(exchange, passThrough).block();
            assertThat(exchange.getResponse().getStatusCode()).isNull();
        }

        MockServerWebExchange blocked = MockServerWebExchange.from(
                MockServerHttpRequest.post("/llm/v1/chat/completions")
                        .header(ChatCompletionsController.HEADER_SOURCE, "speclab")
                        .header(ChatCompletionsController.HEADER_TENANT, "a1a1a1a1-0000-4000-8000-000000000001")
                        .build());
        filter.filter(blocked, passThrough).block();

        assertThat(blocked.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getResponse().getHeaders().getFirst("Retry-After"))
                .isEqualTo(RateLimitFilter.RETRY_AFTER_SECONDS);
        // Body is written asynchronously via DataBuffer; status + header are the contract.
    }

    @Test
    void differentSources_haveIndependentBuckets() {
        RateLimitFilter filter = new RateLimitFilter(1);
        WebFilterChain passThrough = exchange -> Mono.empty();

        MockServerWebExchange speclab = MockServerWebExchange.from(
                MockServerHttpRequest.post("/llm/v1/chat/completions")
                        .header(ChatCompletionsController.HEADER_SOURCE, "speclab")
                        .build());
        filter.filter(speclab, passThrough).block();
        assertThat(speclab.getResponse().getStatusCode()).isNull();

        MockServerWebExchange actor = MockServerWebExchange.from(
                MockServerHttpRequest.post("/llm/v1/chat/completions")
                        .header(ChatCompletionsController.HEADER_SOURCE, "actor")
                        .build());
        filter.filter(actor, passThrough).block();
        assertThat(actor.getResponse().getStatusCode()).isNull();

        MockServerWebExchange speclabAgain = MockServerWebExchange.from(
                MockServerHttpRequest.post("/llm/v1/chat/completions")
                        .header(ChatCompletionsController.HEADER_SOURCE, "speclab")
                        .build());
        filter.filter(speclabAgain, passThrough).block();
        assertThat(speclabAgain.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void nonLlmPaths_areNotLimited() {
        RateLimitFilter filter = new RateLimitFilter(1);
        WebFilterChain passThrough = exchange -> Mono.empty();

        MockServerWebExchange first = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/models/approved").build());
        filter.filter(first, passThrough).block();
        MockServerWebExchange second = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/models/approved").build());
        filter.filter(second, passThrough).block();

        assertThat(first.getResponse().getStatusCode()).isNull();
        assertThat(second.getResponse().getStatusCode()).isNull();
    }
}
