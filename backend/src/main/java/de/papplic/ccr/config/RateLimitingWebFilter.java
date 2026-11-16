package de.papplic.ccr.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window rate limiter protecting high-sensitivity endpoints (`/api/v1/tokens` and `/mcp/**`)
 * against brute-force token guessing and flooding.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RateLimitingWebFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L; // 1 minute window
    private static final int MAX_TOKEN_REQUESTS_PER_WINDOW = 60;
    private static final int MAX_MCP_REQUESTS_PER_WINDOW = 600;
    private static final int MAX_TRACKED_KEYS = 5_000;

    private static final class WindowCounter {
        volatile long windowStart;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long windowStart) {
            this.windowStart = windowStart;
        }
    }

    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        int limit;
        String bucketPrefix;

        if (path.startsWith("/api/v1/tokens")) {
            limit = MAX_TOKEN_REQUESTS_PER_WINDOW;
            bucketPrefix = "tokens:";
        } else if (path.startsWith("/mcp")) {
            limit = MAX_MCP_REQUESTS_PER_WINDOW;
            bucketPrefix = "mcp:";
        } else {
            filterChain.doFilter(request, response);
            return;
        }

        String clientKey = bucketPrefix + resolveClientIdentifier(request);
        if (!tryAcquire(clientKey, limit)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setHeader("Retry-After", "60");
            response.getWriter().write(
                    "{\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded. Please try again later.\"}");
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

    public void reset() {
        counters.clear();
    }

    private String resolveClientIdentifier(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            int commaIdx = forwardedFor.indexOf(',');
            return (commaIdx > 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor).trim();
        }
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr != null && !remoteAddr.isBlank() ? remoteAddr : "unknown";
    }
}
