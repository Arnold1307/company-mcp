package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class InstallationController {

    private final InstallationService installations;

    @GetMapping("/api/v1/scopes/{scopeKey}/installations")
    public List<InstalledSkillDto> list(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.listForScope(principal, scopeKey);
    }

    @PostMapping("/api/v1/scopes/{scopeKey}/installations")
    @ResponseStatus(HttpStatus.CREATED)
    public InstalledSkillDto install(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey,
            @Valid @RequestBody InstallSkillRequest req
    ) {
        return installations.install(principal, scopeKey, req.skillId(), req.versionRange(), "PORTAL");
    }

    @PatchMapping("/api/v1/installations/{id}")
    public InstalledSkillDto updateRange(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRangeRequest req
    ) {
        return installations.updateRange(principal, id, req.versionRange());
    }

    @DeleteMapping("/api/v1/installations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void uninstall(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        installations.uninstall(principal, id);
    }

    @GetMapping("/api/v1/scopes/{scopeKey}/updates")
    public ProjectUpdatesDto updates(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.checkUpdates(principal, scopeKey);
    }

    @PostMapping("/api/v1/installations/{id}/upgrade")
    public InstalledSkillDto upgradeSingle(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return installations.upgradeSingle(principal, id);
    }

    @PostMapping("/api/v1/scopes/{scopeKey}/upgrades")
    public List<InstalledSkillDto> upgradeAll(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.upgradeAll(principal, scopeKey);
    }

    @GetMapping("/api/v1/scopes/{scopeKey}/manifest")
    public ManifestPreviewDto manifest(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.manifest(principal, scopeKey);
    }

    @GetMapping("/api/v1/scopes/{scopeKey}/context-budget")
    public ContextBudgetDto contextBudget(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.contextBudget(principal, scopeKey);
    }

    @GetMapping("/api/v1/scopes/{scopeKey}/mcp-config")
    public McpConfigDto mcpConfig(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String scopeKey
    ) {
        return installations.mcpConfig(principal, scopeKey);
    }
}
