package de.papplic.ccr.incidents;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.incidents.IncidentFeedbackService.ConfirmSpecRequest;
import de.papplic.ccr.incidents.IncidentFeedbackService.IncidentRecordDto;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Endpunkte für Incident-Rückkanal-Einsicht und menschliche Spec-Bestätigung (WS-10 A-3, AK-2).
 */
@RestController
@RequestMapping("/api/v1/incidents")
@RequiredArgsConstructor
public class IncidentFeedbackController {

    private final IncidentFeedbackService feedbackService;
    private final RBACAuthorizer rbac;

    @GetMapping
    public List<IncidentRecordDto> list(@AuthenticationPrincipal TprPrincipal principal) {
        if (!rbac.hasRole(principal, Role.ADMIN, Role.PLATFORM_ADMIN, Role.CURATOR, Role.REVIEWER, Role.AUDITOR)) {
            throw new ForbiddenException("Keine Berechtigung zum Lesen von Incidents.");
        }
        return feedbackService.listIncidents(principal.tenantId());
    }

    @PostMapping("/{incidentId}/confirm-spec")
    public IncidentRecordDto confirmSpec(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String incidentId,
            @RequestBody ConfirmSpecRequest request) {
        if (!rbac.hasRole(principal, Role.ADMIN, Role.PLATFORM_ADMIN, Role.CURATOR, Role.REVIEWER)) {
            throw new ForbiddenException("Keine Berechtigung zur Spec-Zuordnung eines Incidents.");
        }
        return feedbackService.confirmSpec(
                principal.tenantId(),
                incidentId,
                request == null ? null : request.specRef(),
                principal.username());
    }
}
