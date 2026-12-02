package de.papplic.ccr.eval;

import de.papplic.ccr.eval.RegressionRunService.RegressionRunView;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/regressions")
@RequiredArgsConstructor
public class RegressionController {

    private final RegressionRunService regressions;

    public record EvaluateRegressionRequest(
            UUID triggerEventId,
            @NotBlank String triggerEventType,
            @NotBlank String targetRef,
            @NotNull Double baselinePassRate,
            @NotNull Double candidatePassRate,
            @NotNull BigDecimal estimatedCostEur
    ) {}

    public record OverrideRegressionRequest(@NotBlank String reason) {}

    @GetMapping
    public List<RegressionRunView> list(@AuthenticationPrincipal TprPrincipal principal) {
        return regressions.list(principal.tenantId());
    }

    @GetMapping("/{id}")
    public RegressionRunView get(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return regressions.get(principal.tenantId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegressionRunView evaluate(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody EvaluateRegressionRequest request) {
        return regressions.evaluateAndStore(
                principal.tenantId(),
                request.triggerEventId(),
                request.triggerEventType(),
                request.targetRef(),
                request.baselinePassRate(),
                request.candidatePassRate(),
                request.estimatedCostEur());
    }

    @PostMapping("/{id}/override")
    public RegressionRunView override(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody OverrideRegressionRequest request) {
        return regressions.overrideRun(principal, id, request.reason());
    }
}
