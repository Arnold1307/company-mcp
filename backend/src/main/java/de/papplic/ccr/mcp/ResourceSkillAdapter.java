package de.papplic.ccr.mcp;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.telemetry.TelemetryService;
import de.papplic.ccr.telemetry.UsageAction;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Exposes catalog RESOURCE-type items via the native MCP <em>Resources</em> primitive
 * ({@code resources/list} + {@code resources/read}), mirroring {@link PromptSkillAdapter}
 * for PROMPT items.
 *
 * <h2>resources/read</h2>
 * {@link #loadResource(McpTransportContext, String)} is annotated with {@link McpResource}
 * using the URI template {@value #URI_TEMPLATE}. Because the URI contains a variable, Spring
 * AI's annotation scanner registers it as a <em>resource template</em> specification, and the
 * {@code {name}} segment is bound to the {@code name} method parameter on every
 * {@code resources/read} call. The method performs the per-request auth + tenant +
 * effective-set + telemetry work from the {@link McpTransportContext}, exactly like the
 * {@code @McpTool} meta-tools and {@code @McpPrompt} handler.
 *
 * <h2>resources/list</h2>
 * {@link #listResources(TprPrincipal, UUID, UUID)} returns the per-principal effective
 * RESOURCE set mapped to {@link McpSchema.Resource} records. As with prompts, the MCP
 * annotation model registers one <em>static</em> resource (template) per annotated method,
 * whereas the effective RESOURCE set is dynamic and per-principal (tenant-, project- and
 * subscription-scoped) — so the enumeration lives here, on top of
 * {@link SkillRegistrationService}, where the authenticated principal is known.
 *
 * <h2>Miss semantics</h2>
 * Unlike {@code prompts/get} (which throws for an unknown name), an unknown or foreign
 * resource URI yields an <em>empty</em> {@link McpSchema.ReadResourceResult}: a read of a
 * resource that is not in the caller's effective set is a graceful miss, not an error, and
 * leaks nothing about whether the name exists in another scope or tenant.
 */
@Component
@RequiredArgsConstructor
public class ResourceSkillAdapter {

    /** URI scheme + path prefix under which catalog RESOURCE items are published. */
    public static final String URI_PREFIX = "tpr://resources/";

    /** URI template registered with the MCP server; {@code {name}} is the catalog item name. */
    public static final String URI_TEMPLATE = URI_PREFIX + "{name}";

    private static final String DEFAULT_MIME_TYPE = "text/plain";

    private final SkillRegistrationService registrationService;
    private final McpAuthService authService;
    private final TelemetryService telemetryService;

    /**
     * Native MCP {@code resources/read} handler. Resolves the {@code {name}} URI variable
     * against the caller's effective RESOURCE set and returns its content as text contents.
     */
    @McpResource(
            uri = URI_TEMPLATE,
            name = "tpr_resource",
            description = "Read a RESOURCE item from the caller's effective TPR set by name",
            mimeType = DEFAULT_MIME_TYPE)
    public McpSchema.ReadResourceResult loadResource(McpTransportContext ctx, String name) {
        try {
            String authHeader = (String) ctx.get("authorization");
            if (authHeader == null || authHeader.isEmpty()) {
                throw new IllegalArgumentException("Missing Authorization header in MCP context");
            }

            TprPrincipal principal = authService.authenticate(authHeader);
            UUID tenantId = principal.tenantId();
            if (tenantId == null) {
                throw new IllegalArgumentException("Authentication failed: tenant not found for principal");
            }

            UUID projectId = extractProjectId(ctx);
            return readResourceByName(principal, tenantId, projectId, name);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Error in resources/read for '" + name + "': " + e.getMessage(), e);
        }
    }

    /**
     * Direct, protocol-context-free {@code resources/read} by full URI (as advertised in
     * {@code resources/list}). A URI outside {@value #URI_PREFIX}, or one naming an item that
     * is not in the caller's effective RESOURCE set, yields an empty result.
     */
    public McpSchema.ReadResourceResult readResource(TprPrincipal principal, UUID tenantId,
                                                     UUID projectId, String uri) {
        return readResourceByName(principal, tenantId, projectId, nameFromUri(uri));
    }

    /**
     * Resolve a RESOURCE skill by exact catalog name, record {@link UsageAction#LOAD}
     * telemetry, and map to a {@link McpSchema.ReadResourceResult}.
     */
    public McpSchema.ReadResourceResult readResourceByName(TprPrincipal principal, UUID tenantId,
                                                           UUID projectId, String name) {
        if (name == null || name.isBlank()) {
            return emptyResult();
        }

        Optional<ResolvedItem> found =
                registrationService.findResourceSkill(tenantId, principal.userId(), projectId, name);
        if (found.isEmpty()) {
            return emptyResult();
        }

        ResolvedItem item = found.get();
        telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                item.versionId(), projectId, UsageAction.LOAD);

        return new McpSchema.ReadResourceResult(List.of(
                new McpSchema.TextResourceContents(uriFor(item.name()), mimeTypeOf(item), item.content())));
    }

    /**
     * The effective RESOURCE set for the principal, mapped to MCP {@link McpSchema.Resource}
     * records (the shape backing {@code resources/list}).
     */
    public List<McpSchema.Resource> listResources(TprPrincipal principal, UUID tenantId, UUID projectId) {
        return registrationService.resolveResourceSkills(tenantId, principal.userId(), projectId).stream()
                .map(this::toResource)
                .toList();
    }

    /** The MCP URI under which a catalog RESOURCE item with this name is published. */
    public static String uriFor(String name) {
        return URI_PREFIX + name;
    }

    private McpSchema.Resource toResource(ResolvedItem item) {
        return McpSchema.Resource.builder(uriFor(item.name()), item.name())
                .description(resourceDescription(item))
                .mimeType(mimeTypeOf(item))
                .build();
    }

    private String resourceDescription(ResolvedItem item) {
        String displayName = item.displayName() != null ? item.displayName() : item.name();
        return item.contentType() != null ? displayName + " (" + item.contentType() + ")" : displayName;
    }

    private String mimeTypeOf(ResolvedItem item) {
        if (item.contentType() == null) {
            return DEFAULT_MIME_TYPE;
        }
        return switch (item.contentType()) {
            case "SKILL_MARKDOWN" -> "text/markdown";
            case "TOOL_DEFINITION" -> "application/json";
            default -> DEFAULT_MIME_TYPE;
        };
    }

    private String nameFromUri(String uri) {
        if (uri == null || !uri.startsWith(URI_PREFIX)) {
            return null;
        }
        return uri.substring(URI_PREFIX.length());
    }

    private McpSchema.ReadResourceResult emptyResult() {
        return new McpSchema.ReadResourceResult(List.of());
    }

    private UUID extractProjectId(McpTransportContext ctx) {
        String projectIdStr = (String) ctx.get("projectId");
        try {
            return projectIdStr != null && !projectIdStr.isEmpty() ? UUID.fromString(projectIdStr) : null;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid projectId format in MCP context", e);
        }
    }
}
