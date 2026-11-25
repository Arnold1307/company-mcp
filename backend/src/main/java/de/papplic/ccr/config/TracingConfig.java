package de.papplic.ccr.config;

import io.micrometer.tracing.Baggage;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * WS-02: Mirrors W3C baggage {@code sdlc.spec_ref} onto the active span and request attribute (A-5, A-9).
 */
@Configuration
public class TracingConfig {

    public static final String BAGGAGE_SPEC_REF = "sdlc.spec_ref";
    public static final String ATTR_SPEC_REF = "sdlc.spec_ref";
    public static final String REQUEST_ATTR_SPEC_REF = "sdlc.spec_ref";

    @Bean
    @ConditionalOnBean(Tracer.class)
    @Order(Ordered.HIGHEST_PRECEDENCE + 20)
    Filter specRefSpanAttributeFilter(Tracer tracer) {
        return (request, response, chain) -> {
            if (request instanceof HttpServletRequest http) {
                Baggage baggage = tracer.getBaggage(BAGGAGE_SPEC_REF);
                String value = baggage != null ? baggage.get() : null;
                if (value != null && !value.isBlank() && isSafeSpecRef(value)) {
                    http.setAttribute(REQUEST_ATTR_SPEC_REF, value);
                    Span span = tracer.currentSpan();
                    if (span != null) {
                        span.tag(ATTR_SPEC_REF, value);
                    }
                }
            }
            chain.doFilter(request, response);
        };
    }

    /** Allows short {@code ref@version} identifiers; rejects full spec bodies and PII (A-9). */
    static boolean isSafeSpecRef(String value) {
        if (value.length() > 256) {
            return false;
        }
        int firstAt = value.indexOf('@');
        return firstAt > 0 && firstAt == value.lastIndexOf('@');
    }
}
