package de.papplic.ccr.gateway;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window rate limit for {@code /llm/v1/**} per service client (WS-03 T6 / A-7).
 * Client key = {@code X-SDLC-Source} + tenant when present, otherwise client IP.
 * Exceeded → HTTP 429, {@code Retry-After}, body code {@code RATE_LIMIT_EXCEEDED}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 6)
public class RateLimitFilter extends OncePerRequestFilter {

    public static final String CODE = "RATE_LIMIT_EXCEEDED";
    public static final String RETRY_AFTER_SECONDS = "60";

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_KEYS = 5_000;

    private static final class WindowCounter {
        volatile long windowStart;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long windowStart) {
            this.windowStart = windowStart;
        }
    }

    private final int requestsPerMinute;
    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${gateway.rate-limit.requests-per-minute:120}") int requestsPerMinute) {
        this.requestsPerMinute = Math.max(1, requestsPerMinute);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/llm/")) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientKey = "llm:" + resolveClientIdentifier(request);
        if (!tryAcquire(clientKey, requestsPerMinute)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setHeader("Retry-After", RETRY_AFTER_SECONDS);
            response.getWriter().write("{\"error\":\"" + CODE
                    + "\",\"message\":\"LLM rate limit exceeded. Please try again later.\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    boolean tryAcquire(String key, int limit) {
        long now = System.currentTimeMillis();
        if (counters.size() > MAX_TRACKED_KEYS) {
            counters.entrySet().removeIf(e -> now - e.getValue().windowStart > WINDOW_MS);
        }
        WindowCounter counter = counters.computeIfAbsent(key, k -> new WindowCounter(now));
        synchronized (counter) {
            if (now - counter.windowStart >= WINDOW_MS) {
                counter.windowStart = now;
                counter.count.set(1);
                return true;
            }
            return counter.count.incrementAndGet() <= limit;
        }
    }

    int requestsPerMinute() {
        return requestsPerMinute;
    }

    public void reset() {
        counters.clear();
    }

    private String resolveClientIdentifier(HttpServletRequest request) {
        String source = request.getHeader(ChatCompletionsController.HEADER_SOURCE);
        String tenant = request.getHeader(ChatCompletionsController.HEADER_TENANT);
        if (source != null && !source.isBlank()) {
            String normalizedSource = source.trim().toLowerCase(Locale.ROOT);
            String tenantPart = (tenant != null && !tenant.isBlank()) ? tenant.trim() : "no-tenant";
            return normalizedSource + ":" + tenantPart;
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            int commaIdx = forwardedFor.indexOf(',');
            return (commaIdx > 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor).trim();
        }
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr != null && !remoteAddr.isBlank() ? remoteAddr : "unknown";
    }
}
