package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class QualityController {

    private final QualityPipelineService qualityPipeline;
    private final SubmissionService submissions;
    private final SseBroadcaster sseBroadcaster;

    @PostMapping(value = {"/api/v1/submissions/validate", "/api/v1/quality/validate"}, consumes = MediaType.APPLICATION_JSON_VALUE)
    public LiveValidationDto validate(@Valid @RequestBody LiveValidationRequest req) {
        return qualityPipeline.validateLive(req.skillName(), req.files());
    }

    @GetMapping("/api/v1/submissions/{id}/checks")
    public List<CheckRunDto> checks(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return qualityPipeline.checks(principal.tenantId(), id).stream().map(QualityController::toDto).toList();
    }

    @GetMapping(value = "/api/v1/submissions/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        submissions.get(principal.tenantId(), id);
        return sseBroadcaster.subscribe(id);
    }

    @GetMapping("/api/v1/submissions/{id}/score")
    public QualityScore score(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return qualityPipeline.score(principal.tenantId(), id);
    }

    private static CheckRunDto toDto(CheckRun run) {
        List<CheckFindingDto> findings = run.findings() != null
                ? run.findings().stream().map(QualityPipelineService::toDto).toList()
                : List.of();
        return new CheckRunDto(run.id(), run.submissionId(), run.stage(), run.status(),
                run.startedAt(), run.finishedAt(), findings);
    }
}
