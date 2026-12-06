package de.papplic.ccr.mcp;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.telemetry.TelemetryService;
import de.papplic.ccr.telemetry.UsageAction;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpArg;
import org.springframework.ai.mcp.annotation.McpPrompt;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Exposes catalog PROMPT-type items via the native MCP <em>Prompts</em> primitive
 * ({@code prompts/list} + {@code prompts/get}), mirroring how {@link McpToolProvider}
 * exposes the {@code skill_search}/{@code load_skill} meta-tools.
 *
 * <h2>prompts/get</h2>
 * The {@link #loadPrompt(McpTransportContext, String)} method is annotated with
 * {@link McpPrompt} and is auto-discovered by Spring AI's MCP server annotation scanner
 * (the same mechanism that registers {@link McpToolProvider}'s {@code @McpTool} methods —
 * {@code getBeansByAnnotation(McpPrompt.class)} → {@code SyncMcpAnnotationProviders.promptSpecifications}).
 * It performs the per-request auth + tenant + effective-set + telemetry work in the
 * {@link McpTransportContext} (available per request), exactly like the meta-tools, and
 * resolves the requested prompt by name against the caller's effective PROMPT set.
 *
 * <h2>prompts/list</h2>
 * {@link #listPrompts(TprPrincipal, UUID, UUID)} returns the per-principal effective PROMPT
 * set already mapped to {@link McpSchema.Prompt} records. This enumeration is intentionally
 * kept as a protocol-agnostic method on top of {@link SkillRegistrationService} rather than
 * baked into a static annotation: the MCP annotation model registers one <em>static</em>
 * prompt per {@code @McpPrompt} method, whereas the effective PROMPT set is dynamic and
 * per-principal (tenant-, project-, and subscription-scoped). Enforcement of tenant
 * isolation and the effective set therefore happens per request in {@code prompts/get}
 * (and in this listing), which is where the authenticated principal is known.
 */
@Component
@RequiredArgsConstructor
public class PromptSkillAdapter {

    private final SkillRegistrationService registrationService;
    private final McpAuthService authService;
    private final TelemetryService telemetryService;
    private final ModelRegistryService modelRegistryService;

    /**
     * Native MCP {@code prompts/get} handler. Resolves {@code name} against the caller's
     * effective PROMPT set and returns its content as a single USER prompt message.
     */
    @McpPrompt(name = "load_prompt",
            description = "Load a PROMPT skill from the caller's effective set by name and return its content as prompt messages")
    public McpSchema.GetPromptResult loadPrompt(
            McpTransportContext ctx,
            @McpArg(name = "name", description = "Exact name of the PROMPT skill to load", required = true) String name) {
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
            return getPrompt(principal, tenantId, projectId, name);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (java.util.NoSuchElementException e) {
            throw e;
        } catch (Exception e) {
            throw McpErrors.internal("load_prompt", e);
        }
    }

    /**
     * Direct, protocol-context-free {@code prompts/get}: resolve a PROMPT skill by name from
     * the effective set, record {@link UsageAction#LOAD} telemetry, and map to a
     * {@link McpSchema.GetPromptResult}. Throws {@link java.util.NoSuchElementException} if the
     * name is not in the caller's effective PROMPT set (mirrors {@code load_skill}).
     */
    public McpSchema.GetPromptResult getPrompt(TprPrincipal principal, UUID tenantId, UUID projectId, String name) {
        ResolvedItem item = registrationService.findPromptSkill(tenantId, principal.userId(), projectId, name);

        // Validate model compliance against corporate registry if prompt declares metadata
        modelRegistryService.validateContentCompliance(tenantId, name, item.content());

        telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                item.versionId(), projectId, UsageAction.LOAD);

        return new McpSchema.GetPromptResult(
                promptDescription(item),
                List.of(new McpSchema.PromptMessage(
                        McpSchema.Role.USER,
                        new McpSchema.TextContent(item.content()))));
    }

    /**
     * Overload supporting explicit target model validation against prompt data classification.
     */
    public McpSchema.GetPromptResult getPrompt(TprPrincipal principal, UUID tenantId, UUID projectId,
                                               String name, String targetModel) {
        ResolvedItem item = registrationService.findPromptSkill(tenantId, principal.userId(), projectId, name);

        if (targetModel != null && !targetModel.isBlank()) {
            DataClassification dc = modelRegistryService.extractClassification(item.content())
                    .orElse(DataClassification.RESTRICTED);
            ModelComplianceResult compliance = modelRegistryService.checkCompliance(tenantId, targetModel, dc);
            if (!compliance.approved()) {
                throw new IllegalArgumentException("Target model '" + targetModel + "' violates compliance for prompt '" + name + "': " + compliance.message());
            }
        }

        modelRegistryService.validateContentCompliance(tenantId, name, item.content());

        telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                item.versionId(), projectId, UsageAction.LOAD);

        return new McpSchema.GetPromptResult(
                promptDescription(item),
                List.of(new McpSchema.PromptMessage(
                        McpSchema.Role.USER,
                        new McpSchema.TextContent(item.content()))));
    }

    /**
     * The effective PROMPT set for the principal, mapped to MCP {@link McpSchema.Prompt}
     * records (the shape backing {@code prompts/list}). {@code name} is the item name;
     * {@code description} is derived from the item's display name and content type.
     */
    public List<McpSchema.Prompt> listPrompts(TprPrincipal principal, UUID tenantId, UUID projectId) {
        return registrationService.resolvePromptSkills(tenantId, principal.userId(), projectId).stream()
                .map(this::toPrompt)
                .toList();
    }

    private McpSchema.Prompt toPrompt(ResolvedItem item) {
        // Prompts have no runtime arguments — content is served verbatim from the resolved version.
        return new McpSchema.Prompt(item.name(), promptDescription(item), List.of());
    }

    private String promptDescription(ResolvedItem item) {
        String displayName = item.displayName() != null ? item.displayName() : item.name();
        return item.contentType() != null ? displayName + " (" + item.contentType() + ")" : displayName;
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
