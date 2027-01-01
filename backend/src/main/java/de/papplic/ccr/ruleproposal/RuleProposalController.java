package de.papplic.ccr.ruleproposal;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.papplic.ccr.ruleproposal.RuleProposalModels.*;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/rule-proposals")
@RequiredArgsConstructor
public class RuleProposalController {

    private final RuleProposalInboxService inboxService;
    private final ServiceTokenGuard serviceTokenGuard;
    private final RBACAuthorizer rbac;
    private final ObjectMapper objectMapper;

    @GetMapping
    public List<RuleProposalResponse> list(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String state
    ) {
        return inboxService.list(principal.tenantId(), state);
    }

    @GetMapping("/{id}")
    public RuleProposalResponse get(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return inboxService.get(principal.tenantId(), id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> ingestJson(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = "X-Tenant-Id", required = false) UUID headerTenantId,
            @RequestBody(required = false) RuleProposalsPayload payload
    ) {
        UUID tenantId = authorizeIntake(principal, serviceToken, headerTenantId);
        if (tenantId == null) {
            return serviceTokenGuard.unauthorized();
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(inboxService.ingest(tenantId, payload));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> ingestMultipart(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = "X-Tenant-Id", required = false) UUID headerTenantId,
            @RequestParam("file") MultipartFile file
    ) throws Exception {
        UUID tenantId = authorizeIntake(principal, serviceToken, headerTenantId);
        if (tenantId == null) {
            return serviceTokenGuard.unauthorized();
        }
        if (file.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(List.of());
        }
        RuleProposalsPayload payload = objectMapper.readValue(file.getInputStream(), RuleProposalsPayload.class);
        return ResponseEntity.status(HttpStatus.CREATED).body(inboxService.ingest(tenantId, payload));
    }

    @PostMapping("/{id}/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public SkillPublicationDto accept(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) AcceptProposalRequest request
    ) {
        return inboxService.accept(principal, id, request);
    }

    @PostMapping("/{id}/dismiss")
    public RuleProposalResponse dismiss(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @RequestBody DismissProposalRequest request
    ) {
        return inboxService.dismiss(principal, id, request);
    }

    private UUID authorizeIntake(TprPrincipal principal, String serviceToken, UUID headerTenantId) {
        UUID requested = headerTenantId != null ? headerTenantId : CatalogSyncService.DEFAULT_TENANT_ID;
        if (serviceToken != null && serviceTokenGuard.allowsTenant(serviceToken, requested)) {
            return requested;
        }
        if (principal != null) {
            rbac.requireAnyRole(principal, Role.EDITOR, Role.CURATOR, Role.REVIEWER, Role.ADMIN, Role.PLATFORM_ADMIN);
            return principal.tenantId();
        }
        return null;
    }
}
