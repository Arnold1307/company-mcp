package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.SkillExecutionResultDto;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class SkillExecutionController {

    private final SkillExecutionService executionService;

    public record ExecuteRequest(UUID skillId, String scopeKey, Map<String, Object> params) {}

    @PostMapping("/api/v1/skills/executions/execute")
    public SkillExecutionResultDto execute(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestBody ExecuteRequest req
    ) {
        return executionService.executeSkill(principal, req.skillId(), req.scopeKey(), req.params());
    }

    @PostMapping("/api/v1/skills/{name}/execute")
    public SkillExecutionResultDto executeByName(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @RequestBody(required = false) Map<String, Object> params
    ) {
        return executionService.executeByName(principal, name, scope, params);
    }

    @GetMapping("/api/v1/skills/executions/my-history")
    public List<SkillExecutionResultDto> myHistory(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return executionService.getMyHistory(principal, Math.min(Math.max(1, limit), 100));
    }

    @GetMapping("/api/v1/skills/executions/skill-history")
    public List<SkillExecutionResultDto> skillHistory(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam UUID skillId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return executionService.getSkillHistory(principal.tenantId(), skillId, Math.min(Math.max(1, limit), 100));
    }

    @GetMapping("/api/v1/skills/executions/count")
    public Map<String, Long> count(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam UUID skillId
    ) {
        return Map.of("count", executionService.getExecutionCount(principal.tenantId(), skillId));
    }
}
