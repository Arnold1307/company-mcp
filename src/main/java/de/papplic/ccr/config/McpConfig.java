package de.papplic.ccr.config;

import de.papplic.ccr.iam.ProjectRepository;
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
            TenantRepository tenantRepo, ProjectRepository projectRepo) {
        return WebFluxStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(properties.getMcpEndpoint())
                .keepAliveInterval(properties.getKeepAliveInterval())
                .disallowDelete(properties.isDisallowDelete())
                .contextExtractor(serverRequest -> {
                    Map<String, Object> ctx = new HashMap<>();
                    ctx.put("authorization", serverRequest.headers().firstHeader("Authorization"));

                    String tenantSlug = serverRequest.headers().firstHeader("X-TPR-Tenant-Slug");
                    String projectSlug = serverRequest.headers().firstHeader("X-TPR-Project-Slug");
                    ctx.put("tenantSlug", tenantSlug);
                    ctx.put("projectSlug", projectSlug);

                    // Resolve slugs to IDs (these are blocking calls, executed synchronously as
                    // required by the McpTransportContextExtractor contract).
                    if (tenantSlug != null) {
                        tenantRepo.findBySlug(tenantSlug).ifPresent(t -> {
                            ctx.put("tenantId", t.getId().toString());
                            if (projectSlug != null) {
                                projectRepo.findByTenantIdAndSlug(t.getId(), projectSlug)
                                        .ifPresent(p -> ctx.put("projectId", p.getId().toString()));
                            }
                        });
                    }

                    return McpTransportContext.create(ctx);
                })
                .build();
    }
}
