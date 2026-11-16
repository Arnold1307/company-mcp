package de.papplic.ccr.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites tenant/project-scoped MCP URLs to the single physical {@code /mcp} endpoint,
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
public class McpContextFilter extends OncePerRequestFilter {

    private static final Pattern MCP_PATH = Pattern.compile(
            "^/mcp/t/([^/]+)(?:/p/([^/]+))?(.*)$");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }

        Matcher matcher = MCP_PATH.matcher(path);
        if (!matcher.matches()) {
            filterChain.doFilter(request, response);
            return;
        }

        String tenantSlug = matcher.group(1);
        String projectSlug = matcher.group(2);
        String rest = matcher.group(3);
        if (rest == null) {
            rest = "";
        }
        String rewrittenPath = "/mcp" + rest;
        String rewrittenUri = (contextPath != null ? contextPath : "") + rewrittenPath;

        Map<String, String> extraHeaders = new LinkedHashMap<>();
        extraHeaders.put("X-TPR-Tenant-Slug", tenantSlug);
        if (projectSlug != null) {
            extraHeaders.put("X-TPR-Project-Slug", projectSlug);
        }

        HttpServletRequestWrapper wrapped = new HttpServletRequestWrapper(request) {
            @Override
            public String getRequestURI() {
                return rewrittenUri;
            }

            @Override
            public String getServletPath() {
                return rewrittenPath;
            }

            @Override
            public String getPathInfo() {
                return null;
            }

            @Override
            public String getHeader(String name) {
                for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                    if (entry.getKey().equalsIgnoreCase(name)) {
                        return entry.getValue();
                    }
                }
                return super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                    if (entry.getKey().equalsIgnoreCase(name)) {
                        return Collections.enumeration(List.of(entry.getValue()));
                    }
                }
                return super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                Set<String> names = new LinkedHashSet<>();
                Enumeration<String> existing = super.getHeaderNames();
                while (existing != null && existing.hasMoreElements()) {
                    names.add(existing.nextElement());
                }
                names.addAll(extraHeaders.keySet());
                return Collections.enumeration(names);
            }
        };

        if (ServletRequestPathUtils.hasParsedRequestPath(wrapped)) {
            ServletRequestPathUtils.clearParsedRequestPath(wrapped);
        }
        filterChain.doFilter(wrapped, response);
    }
}
