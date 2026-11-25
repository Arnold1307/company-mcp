package de.papplic.ccr.config;

import io.micrometer.tracing.Baggage;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TracingConfigTest {

    private final TracingConfig config = new TracingConfig();

    @Test
    void tagsCurrentSpanAndRequestWhenBaggageIsSafeSpecRef() throws Exception {
        Tracer tracer = mock(Tracer.class);
        Baggage baggage = mock(Baggage.class);
        Span span = mock(Span.class);
        when(tracer.getBaggage(TracingConfig.BAGGAGE_SPEC_REF)).thenReturn(baggage);
        when(baggage.get()).thenReturn("SPEC-42@1.0.0");
        when(tracer.currentSpan()).thenReturn(span);

        Filter filter = config.specRefSpanAttributeFilter(tracer);
        MockHttpServletRequest req = new MockHttpServletRequest();
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(req.getAttribute(TracingConfig.REQUEST_ATTR_SPEC_REF)).isEqualTo("SPEC-42@1.0.0");
        verify(span).tag(TracingConfig.ATTR_SPEC_REF, "SPEC-42@1.0.0");
        verify(chain).doFilter(req, res);
    }

    @Test
    void ignoresUnsafeOrOverlongSpecRef() throws Exception {
        Tracer tracer = mock(Tracer.class);
        Baggage baggage = mock(Baggage.class);
        Span span = mock(Span.class);
        when(tracer.getBaggage(TracingConfig.BAGGAGE_SPEC_REF)).thenReturn(baggage);
        when(baggage.get()).thenReturn("user@example.com@extra");
        when(tracer.currentSpan()).thenReturn(span);

        Filter filter = config.specRefSpanAttributeFilter(tracer);
        MockHttpServletRequest req = new MockHttpServletRequest();
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(req.getAttribute(TracingConfig.REQUEST_ATTR_SPEC_REF)).isNull();
        verify(span, never()).tag(TracingConfig.ATTR_SPEC_REF, "user@example.com@extra");
        verify(chain).doFilter(req, res);
    }

    @Test
    void rejectsOverlongAndMissingAtValues() {
        assertThat(TracingConfig.isSafeSpecRef("SPEC-1@2")).isTrue();
        assertThat(TracingConfig.isSafeSpecRef("no-version")).isFalse();
        assertThat(TracingConfig.isSafeSpecRef("@1.0.0")).isFalse();
        assertThat(TracingConfig.isSafeSpecRef("a".repeat(255) + "@1")).isFalse();
    }
}
