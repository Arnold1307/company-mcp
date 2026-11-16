package de.papplic.ccr.eval;

import de.papplic.ccr.eval.EvalProperties.EvalModelRef;
import de.papplic.ccr.eval.EvalProperties.EvalRunListItem;
import de.papplic.ccr.eval.EvalProperties.EvalRunRequest;
import de.papplic.ccr.eval.EvalProperties.EvalRunResponse;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/evals")
@RequiredArgsConstructor
public class EvalController {

    private final EvalService evalService;
    private final EvalHistoryService historyService;

    @GetMapping("/models")
    public List<EvalModelRef> models() {
        return evalService.availableModels();
    }

    @PostMapping("/run")
    public EvalRunResponse run(@AuthenticationPrincipal TprPrincipal principal,
                               @Valid @RequestBody EvalRunRequest request) {
        EvalRunResponse response = evalService.run(request);
        historyService.save(principal.tenantId(), principal.userId(), response);
        return response;
    }

    @GetMapping("/runs")
    public List<EvalRunListItem> runs(@AuthenticationPrincipal TprPrincipal principal) {
        return historyService.list(principal.tenantId(), principal.userId());
    }

    @GetMapping("/runs/{id}")
    public EvalRunResponse run(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return historyService.get(principal.tenantId(), principal.userId(), id);
    }

    @DeleteMapping("/runs/{id}")
    public ResponseEntity<Void> deleteRun(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        historyService.delete(principal.tenantId(), principal.userId(), id);
        return ResponseEntity.noContent().build();
    }
}
