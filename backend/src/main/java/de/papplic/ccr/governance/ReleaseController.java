package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class ReleaseController {

    private final ReleaseService releases;

    @PostMapping("/api/v1/submissions/{id}/eval-attestation")
    @ResponseStatus(HttpStatus.CREATED)
    public EvalAttestationResponse recordEvalAttestation(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody EvalAttestationRequest req
    ) {
        return releases.recordEvalAttestation(principal, id, req);
    }

    @PostMapping("/api/v1/submissions/{id}/publish")
    @ResponseStatus(HttpStatus.CREATED)
    public PublishResultDto publish(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return releases.publishSubmission(principal, id);
    }

    @GetMapping("/api/v1/versions/{versionId}/impact")
    public ImpactAnalysisDto impact(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID versionId
    ) {
        return releases.impact(principal.tenantId(), versionId);
    }

    @PostMapping("/api/v1/versions/{versionId}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID versionId,
            @Valid @RequestBody RevokeRequest req
    ) {
        releases.revokeVersion(principal, versionId, req);
    }

    @GetMapping("/api/v1/versions/{versionId}/bundle")
    public ResponseEntity<byte[]> bundle(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID versionId
    ) {
        byte[] tarGz = releases.downloadBundle(principal.tenantId(), versionId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"skill-" + versionId + ".tar.gz\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(tarGz);
    }
}
