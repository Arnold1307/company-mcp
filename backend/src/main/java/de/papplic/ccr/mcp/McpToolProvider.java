package de.papplic.ccr.mcp;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.resolution.TprResolver;
import de.papplic.ccr.telemetry.TelemetryService;
import de.papplic.ccr.telemetry.UsageAction;
import io.modelcontextprotocol.common.McpTransportContext;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class McpToolProvider {

    private final TprResolver resolver;
    private final McpAuthService authService;
    private final TelemetryService telemetryService;
    private final ModelRegistryService modelRegistryService;

    @McpTool(name = "skill_search", description = "Search for available skills (tools, prompts, resources) by name, description, or type")
    public List<Map<String, String>> skillSearch(
            McpTransportContext ctx,
            @McpToolParam(description = "Search query — matches against name, displayName, and description (case-insensitive substring)", required = true) String query,
            @McpToolParam(description = "Filter by type: TOOL, PROMPT, or RESOURCE", required = false) String type) {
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

            String projectIdStr = (String) ctx.get("projectId");
            UUID projectId = null;
            try {
                projectId = projectIdStr != null && !projectIdStr.isEmpty() ? UUID.fromString(projectIdStr) : null;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid projectId format in MCP context", e);
            }

            return skillSearch(principal, tenantId, projectId, query, type);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw McpErrors.internal("skill_search", e);
        }
    }

    public List<Map<String, String>> skillSearch(TprPrincipal principal, UUID tenantId, UUID projectId,
                                                  String query, String type) {
        List<ResolvedItem> effective = resolver.resolve(tenantId, principal.userId(), projectId);
        String lowerQuery = query != null ? query.toLowerCase() : "";

        return effective.stream()
                .filter(item -> type == null || type.isEmpty() || item.type().name().equals(type))
                .filter(item -> lowerQuery.isEmpty()
                        || item.name().toLowerCase().contains(lowerQuery)
                        || item.displayName().toLowerCase().contains(lowerQuery)
                        || (item.description() != null && item.description().toLowerCase().contains(lowerQuery))
                        || (item.contentType() != null && item.contentType().toLowerCase().contains(lowerQuery)))
                .map(item -> {
                    // Record SEARCH telemetry
                    telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                            item.versionId(), projectId, UsageAction.SEARCH);
                    String desc = item.description() != null && !item.description().isBlank()
                            ? item.description()
                            : (item.contentType() != null ? item.contentType() : "");
                    return Map.of(
                            "name", item.name(),
                            "displayName", item.displayName(),
                            "type", item.type().name(),
                            "description", desc);
                })
                .toList();
    }

    @McpTool(name = "load_skill", description = "Load a skill by name — returns the full content of the selected version")
    public Map<String, String> loadSkill(
            McpTransportContext ctx,
            @McpToolParam(description = "Exact name of the skill to load", required = true) String name) {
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

            String projectIdStr = (String) ctx.get("projectId");
            UUID projectId = null;
            try {
                projectId = projectIdStr != null && !projectIdStr.isEmpty() ? UUID.fromString(projectIdStr) : null;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid projectId format in MCP context", e);
            }

            return loadSkill(principal, tenantId, projectId, name);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw McpErrors.internal("load_skill", e);
        }
    }

    @McpTool(name = "check_model_compliance", description = "Validate whether an LLM model is approved for a given data classification (PUBLIC, INTERNAL, CONFIDENTIAL, RESTRICTED)")
    public Map<String, Object> checkModelCompliance(
            McpTransportContext ctx,
            @McpToolParam(description = "Model identifier, e.g. 'gpt-4o', 'azure/gpt-4o', 'claude-3-5-sonnet', 'ollama/llama3'", required = true) String modelId,
            @McpToolParam(description = "Required data classification level: PUBLIC, INTERNAL, CONFIDENTIAL, RESTRICTED", required = true) String classification) {
        String authHeader = (String) ctx.get("authorization");
        if (authHeader == null || authHeader.isEmpty()) {
            throw new IllegalArgumentException("Missing Authorization header in MCP context");
        }
        TprPrincipal principal = authService.authenticate(authHeader);
        DataClassification dc = DataClassification.parse(classification);
        ModelComplianceResult result = modelRegistryService.checkCompliance(principal.tenantId(), modelId, dc);
        return Map.of(
                "approved", result.approved(),
                "modelId", result.modelId(),
                "requestedClassification", result.requestedClassification().name(),
                "maxApprovedClassification", result.maxApprovedClassification() != null ? result.maxApprovedClassification().name() : "NONE",
                "message", result.message()
        );
    }

    public Map<String, String> loadSkill(TprPrincipal principal, UUID tenantId, UUID projectId, String name) {
        List<ResolvedItem> effective = resolver.resolve(tenantId, principal.userId(), projectId);
        ResolvedItem item = effective.stream()
                .filter(r -> r.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Skill '" + name + "' not found in effective set"));

        // Validate model compliance against corporate registry if skill declares metadata
        modelRegistryService.validateContentCompliance(tenantId, name, item.content());

        // Record LOAD telemetry
        telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                item.versionId(), projectId, UsageAction.LOAD);

        return Map.of(
                "name", item.name(),
                "displayName", item.displayName(),
                "type", item.type().name(),
                "contentType", item.contentType(),
                "versionNumber", item.versionNumber(),
                "content", item.content());
    }

    public Map<String, String> loadSkill(TprPrincipal principal, UUID tenantId, UUID projectId, String name, String targetModel) {
        List<ResolvedItem> effective = resolver.resolve(tenantId, principal.userId(), projectId);
        ResolvedItem item = effective.stream()
                .filter(r -> r.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Skill '" + name + "' not found in effective set"));

        if (targetModel != null && !targetModel.isBlank()) {
            DataClassification dc = modelRegistryService.extractClassification(item.content())
                    .orElse(DataClassification.RESTRICTED);
            ModelComplianceResult compliance = modelRegistryService.checkCompliance(tenantId, targetModel, dc);
            if (!compliance.approved()) {
                throw new IllegalArgumentException("Target model '" + targetModel + "' violates compliance for skill '" + name + "': " + compliance.message());
            }
        }

        modelRegistryService.validateContentCompliance(tenantId, name, item.content());

        telemetryService.recordAsync(tenantId, principal.userId(), item.itemId(),
                item.versionId(), projectId, UsageAction.LOAD);

        return Map.of(
                "name", item.name(),
                "displayName", item.displayName(),
                "type", item.type().name(),
                "contentType", item.contentType(),
                "versionNumber", item.versionNumber(),
                "content", item.content());
    }
}
