package de.papplic.ccr.config;

import de.papplic.ccr.iam.ProjectRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TenantRepository;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Wires the {@code contextExtractor} on the WebMVC Streamable-HTTP transport provider so that the
 * tenant/project slugs injected as headers by {@link de.papplic.ccr.mcp.McpContextFilter}
 * (and the raw Authorization header) are resolved to ids and made available to
 * {@code @McpTool} methods via {@link McpTransportContext}.
 */
@Configuration
public class McpConfig {

    @Bean
    public WebMvcStreamableServerTransportProvider mcpTransportProvider(
            @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper,
            McpServerStreamableHttpProperties properties,
            TenantRepository tenantRepo,
            ProjectRepository projectRepo,
            TenantContext tenantContext,
            TransactionTemplate transactionTemplate) {
        return WebMvcStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .mcpEndpoint(properties.getMcpEndpoint())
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

                    if (tenantSlug != null && !tenantSlug.isEmpty()) {
                        var tenantOpt = tenantRepo.findBySlug(tenantSlug);
                        if (tenantOpt.isPresent()) {
                            var tenant = tenantOpt.get();
                            ctx.put("tenantId", tenant.getId().toString());

                            if (projectSlug != null && !projectSlug.isEmpty()) {
                                var projectOpt = transactionTemplate.execute(status -> {
                                    tenantContext.activate(tenant.getId());
                                    return projectRepo.findByTenantIdAndSlug(tenant.getId(), projectSlug);
                                });
                                if (projectOpt != null && projectOpt.isPresent()) {
                                    ctx.put("projectId", projectOpt.get().getId().toString());
                                }
                            }
                        }
                    }

                    return McpTransportContext.create(ctx);
                })
                .build();
    }
}
