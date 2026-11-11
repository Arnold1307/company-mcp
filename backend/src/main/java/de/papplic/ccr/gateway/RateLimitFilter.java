package de.papplic.ccr.gateway;

import org.springframework.beans.factory.annotation.Value;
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
public class RateLimitFilter implements WebFilter {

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
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/llm/")) {
            return chain.filter(exchange);
        }

        String clientKey = "llm:" + resolveClientIdentifier(exchange);
        if (!tryAcquire(clientKey, requestsPerMinute)) {
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            exchange.getResponse().getHeaders().set("Retry-After", RETRY_AFTER_SECONDS);
            byte[] body = ("{\"error\":\"" + CODE
                    + "\",\"message\":\"LLM rate limit exceeded. Please try again later.\"}")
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

    int requestsPerMinute() {
        return requestsPerMinute;
    }

    public void reset() {
        counters.clear();
    }

    private String resolveClientIdentifier(ServerWebExchange exchange) {
        String source = exchange.getRequest().getHeaders().getFirst(ChatCompletionsController.HEADER_SOURCE);
        String tenant = exchange.getRequest().getHeaders().getFirst(ChatCompletionsController.HEADER_TENANT);
        if (source != null && !source.isBlank()) {
            String normalizedSource = source.trim().toLowerCase(Locale.ROOT);
            String tenantPart = (tenant != null && !tenant.isBlank()) ? tenant.trim() : "no-tenant";
            return normalizedSource + ":" + tenantPart;
        }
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
