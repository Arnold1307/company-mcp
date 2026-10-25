package de.papplic.ccr.config;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window rate limiter protecting high-sensitivity endpoints (`/api/v1/tokens` and `/mcp/**`)
 * against brute-force token guessing and flooding.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RateLimitingWebFilter implements WebFilter {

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
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        int limit;
        String bucketPrefix;

        if (path.startsWith("/api/v1/tokens")) {
            limit = MAX_TOKEN_REQUESTS_PER_WINDOW;
            bucketPrefix = "tokens:";
        } else if (path.startsWith("/mcp")) {
            limit = MAX_MCP_REQUESTS_PER_WINDOW;
            bucketPrefix = "mcp:";
        } else {
            return chain.filter(exchange);
        }

        String clientKey = bucketPrefix + resolveClientIdentifier(exchange);
        if (!tryAcquire(clientKey, limit)) {
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            exchange.getResponse().getHeaders().set("Retry-After", "60");
            byte[] body = "{\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded. Please try again later.\"}"
                    .getBytes(StandardCharsets.UTF_8);
            return exchange.getResponse().writeWith(
                    Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
        }

        return chain.filter(exchange);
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

    private String resolveClientIdentifier(ServerWebExchange exchange) {
        String forwardedFor = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            int commaIdx = forwardedFor.indexOf(',');
            return (commaIdx > 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor).trim();
        }
        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        if (remoteAddress != null && remoteAddress.getAddress() != null) {
            return remoteAddress.getAddress().getHostAddress();
        }
        return "unknown";
    }
}
