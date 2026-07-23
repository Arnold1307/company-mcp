package de.papplic.ccr.mcp;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites tenant/project-scoped MCP URLs to the single physical `/mcp` endpoint,
 * carrying the tenant/project slugs forward as headers for the transport provider's
 * {@code contextExtractor} to pick up.
 *
 * <pre>
 *   /mcp/t/{tenantSlug}               -> /mcp   (X-TPR-Tenant-Slug)
 *   /mcp/t/{tenantSlug}/p/{projectSlug} -> /mcp  (X-TPR-Tenant-Slug, X-TPR-Project-Slug)
 * </pre>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class McpContextFilter implements WebFilter {

    private static final Pattern MCP_PATH = Pattern.compile(
            "^/mcp/t/([^/]+)(?:/p/([^/]+))?(.*)$");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        Matcher matcher = MCP_PATH.matcher(path);
        if (!matcher.matches()) {
            return chain.filter(exchange);
        }

        String tenantSlug = matcher.group(1);
        String projectSlug = matcher.group(2);
        String rest = matcher.group(3);
        if (rest == null || rest.isEmpty()) rest = "";

        ServerHttpRequest.Builder requestBuilder = exchange.getRequest().mutate()
                .path("/mcp" + rest)
                .header("X-TPR-Tenant-Slug", tenantSlug);

        if (projectSlug != null) {
            requestBuilder.header("X-TPR-Project-Slug", projectSlug);
        }

        return chain.filter(exchange.mutate().request(requestBuilder.build()).build());
    }
}
