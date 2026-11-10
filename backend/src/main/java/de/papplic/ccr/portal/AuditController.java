package de.papplic.ccr.portal;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.TenantAdminGuard;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.AuditEventResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Tag(name = "Audit")
@RestController
@RequestMapping("/api/v1/audit")
@RequiredArgsConstructor
public class AuditController {
    private final AuditEventService auditEventService;
    private final TenantAdminGuard tenantAdminGuard;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Search tenant audit events (ADMIN)", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "403")})
    @GetMapping
    public Mono<List<AuditEventResponse>> search(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) UUID actor,
            @RequestParam(required = false) UUID targetId,
            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            tenantAdminGuard.requireTenantAdmin(principal);
            if (from != null && to != null && from.isAfter(to)) {
                throw new IllegalArgumentException("from must be earlier than or equal to to");
            }
            return auditEventService.search(principal.tenantId(), from, to, actor, targetId).stream()
                    .map(AuditEventResponse::from)
                    .toList();
        })).subscribeOn(virtualScheduler);
    }
}
