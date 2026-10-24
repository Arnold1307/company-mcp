package de.papplic.ccr.config;

import de.papplic.ccr.iam.ProjectRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TenantRepository;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webflux.transport.WebFluxStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Wires the {@code contextExtractor} on the Streamable-HTTP transport provider so that the
 * tenant/project slugs injected as headers by {@link de.papplic.ccr.mcp.McpContextFilter}
 * (and the raw Authorization header) are resolved to ids and made available to
 * {@code @McpTool} methods via {@link McpTransportContext}.
 * <p>
 * This bean replaces the auto-configured
 * {@code McpServerStreamableHttpWebFluxAutoConfiguration#webFluxStreamableServerTransportProvider}
 * bean (which is itself {@code @ConditionalOnMissingBean}), reproducing its defaults
 * (json mapper, endpoint, keep-alive, disallow-delete) and adding the tenant/project
 * resolution on top.
 */
@Configuration
public class McpConfig {

    @Bean
    public WebFluxStreamableServerTransportProvider mcpTransportProvider(
            @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper,
            McpServerStreamableHttpProperties properties,
            TenantRepository tenantRepo, ProjectRepository projectRepo, TenantContext tenantContext) {
        return WebFluxStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(properties.getMcpEndpoint())
                .keepAliveInterval(properties.getKeepAliveInterval())
                .disallowDelete(properties.isDisallowDelete())
                .contextExtractor(serverRequest -> {
                    Map<String, Object> ctx = new HashMap<>();
                    // Leave the key out when there is no header. McpTransportContext rejects null
                    // values (NPE on the request path), and readers use ctx.get(), which yields null.
                    String authHeader = serverRequest.headers().firstHeader("Authorization");
                    if (authHeader != null && !authHeader.isEmpty()) {
                        ctx.put("authorization", authHeader);
                    }

                    String tenantSlug = serverRequest.headers().firstHeader("X-TPR-Tenant-Slug");
                    String projectSlug = serverRequest.headers().firstHeader("X-TPR-Project-Slug");

                    // Resolve slugs to IDs (these are blocking calls, executed synchronously as
                    // required by the McpTransportContextExtractor contract).
                    if (tenantSlug != null && !tenantSlug.isEmpty()) {
                        var tenantOpt = tenantRepo.findBySlug(tenantSlug);
                        if (tenantOpt.isPresent()) {
                            var tenant = tenantOpt.get();
                            ctx.put("tenantId", tenant.getId().toString());

                            if (projectSlug != null && !projectSlug.isEmpty()) {
                                tenantContext.activate(tenant.getId());
                                var projectOpt = projectRepo.findByTenantIdAndSlug(tenant.getId(), projectSlug);
                                if (projectOpt.isPresent()) {
                                    ctx.put("projectId", projectOpt.get().getId().toString());
                                } else {
                                    // Project not found; skip projectId
                                    // @McpTool methods will operate in tenant-only scope
                                }
                            }
                        } else {
                            // Tenant not found; skip tenantId
                            // @McpTool methods will fail with authentication error
                        }
                    }

                    return McpTransportContext.create(ctx);
                })
                .build();
    }
}
