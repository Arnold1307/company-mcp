package de.papplic.ccr.governance;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.governance.GovernanceModels.AuditChainStatusDto;
import de.papplic.ccr.governance.GovernanceModels.GovernanceAuditEventDto;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/governance/audit")
@RequiredArgsConstructor
public class GovernanceAuditController {

    private final GovernanceAuditService auditService;
    private final RBACAuthorizer rbac;

    @GetMapping
    public List<GovernanceAuditEventDto> list(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String objectType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        rbac.requireAuditorOrAdmin(principal);
        return auditService.list(principal.tenantId(), action, objectType,
                Math.max(0, page), Math.min(Math.max(1, size), 200));
    }

    @GetMapping("/verify")
    public AuditChainStatusDto verify(@AuthenticationPrincipal TprPrincipal principal) {
        rbac.requireAuditorOrAdmin(principal);
        return auditService.verifyChain(principal.tenantId());
    }
}
