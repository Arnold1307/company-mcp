package de.papplic.ccr.gateway;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicInteger;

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
    void nthPlusOneCallInWindow_is429WithRetryAfter() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(2);
        AtomicInteger passed = new AtomicInteger();
        FilterChain passThrough = (req, res) -> passed.incrementAndGet();

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/llm/v1/chat/completions");
            req.addHeader(ChatCompletionsController.HEADER_SOURCE, "speclab");
            req.addHeader(ChatCompletionsController.HEADER_TENANT, "a1a1a1a1-0000-4000-8000-000000000001");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, passThrough);
            assertThat(res.getStatus()).isEqualTo(HttpStatus.OK.value());
        }
        assertThat(passed.get()).isEqualTo(2);

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/llm/v1/chat/completions");
        blockedReq.addHeader(ChatCompletionsController.HEADER_SOURCE, "speclab");
        blockedReq.addHeader(ChatCompletionsController.HEADER_TENANT, "a1a1a1a1-0000-4000-8000-000000000001");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, passThrough);

        assertThat(passed.get()).isEqualTo(2);
        assertThat(blockedRes.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(blockedRes.getHeader("Retry-After")).isEqualTo(RateLimitFilter.RETRY_AFTER_SECONDS);
        assertThat(blockedRes.getContentAsString()).contains(RateLimitFilter.CODE);
    }

    @Test
    void differentSources_haveIndependentBuckets() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);
        AtomicInteger passed = new AtomicInteger();
        FilterChain passThrough = (req, res) -> passed.incrementAndGet();

        MockHttpServletRequest speclab = new MockHttpServletRequest("POST", "/llm/v1/chat/completions");
        speclab.addHeader(ChatCompletionsController.HEADER_SOURCE, "speclab");
        MockHttpServletResponse speclabRes = new MockHttpServletResponse();
        filter.doFilter(speclab, speclabRes, passThrough);
        assertThat(speclabRes.getStatus()).isEqualTo(HttpStatus.OK.value());

        MockHttpServletRequest actor = new MockHttpServletRequest("POST", "/llm/v1/chat/completions");
        actor.addHeader(ChatCompletionsController.HEADER_SOURCE, "actor");
        MockHttpServletResponse actorRes = new MockHttpServletResponse();
        filter.doFilter(actor, actorRes, passThrough);
        assertThat(actorRes.getStatus()).isEqualTo(HttpStatus.OK.value());

        MockHttpServletRequest speclabAgain = new MockHttpServletRequest("POST", "/llm/v1/chat/completions");
        speclabAgain.addHeader(ChatCompletionsController.HEADER_SOURCE, "speclab");
        MockHttpServletResponse speclabAgainRes = new MockHttpServletResponse();
        filter.doFilter(speclabAgain, speclabAgainRes, passThrough);
        assertThat(speclabAgainRes.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(passed.get()).isEqualTo(2);
    }

    @Test
    void nonLlmPaths_areNotLimited() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);
        AtomicInteger passed = new AtomicInteger();
        FilterChain passThrough = (req, res) -> passed.incrementAndGet();

        MockHttpServletRequest first = new MockHttpServletRequest("GET", "/api/v1/models/approved");
        MockHttpServletResponse firstRes = new MockHttpServletResponse();
        filter.doFilter(first, firstRes, passThrough);

        MockHttpServletRequest second = new MockHttpServletRequest("GET", "/api/v1/models/approved");
        MockHttpServletResponse secondRes = new MockHttpServletResponse();
        filter.doFilter(second, secondRes, passThrough);

        assertThat(firstRes.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(secondRes.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(passed.get()).isEqualTo(2);
    }
}
