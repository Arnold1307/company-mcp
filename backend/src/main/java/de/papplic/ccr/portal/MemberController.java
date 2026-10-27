package de.papplic.ccr.portal;

import de.papplic.ccr.iam.MembershipService;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantAdminGuard;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.MemberResponse;
import de.papplic.ccr.portal.dto.SetRoleRequest;
import de.papplic.ccr.portal.dto.UserSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.UUID;

/**
 * Member and role management for the caller's tenant. Every endpoint requires a
 * TENANT-scoped ADMIN binding ({@link TenantAdminGuard}); PROJECT-scoped ADMIN is not enough.
 */
@Tag(name = "Members")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class MemberController {

    private final MembershipService membershipService;
    private final TenantAdminGuard tenantAdminGuard;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Operation(summary = "List all role bindings in the tenant (ADMIN)", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/members")
    public Mono<List<MemberResponse>> listMembers(@AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            tenantAdminGuard.requireTenantAdmin(principal);
            return membershipService.listMembers(principal.tenantId()).stream()
                    .map(MemberResponse::from)
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Search users of the tenant by name or email (ADMIN)", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/users")
    public Mono<List<UserSummary>> searchUsers(@RequestParam(name = "q", required = false) String q,
                                               @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            tenantAdminGuard.requireTenantAdmin(principal);
            return membershipService.searchUsers(principal.tenantId(), q).stream()
                    .map(UserSummary::from)
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Grant or change a member's role on a scope (ADMIN, idempotent)",
            responses = {@ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "404"),
                    @ApiResponse(responseCode = "409", description = "Would remove the last tenant ADMIN")})
    @PutMapping("/members/{userId}/roles")
    public Mono<MemberResponse> setRole(@PathVariable UUID userId,
                                        @Valid @RequestBody SetRoleRequest request,
                                        @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            tenantAdminGuard.requireTenantAdmin(principal);
            return MemberResponse.from(membershipService.setRole(principal.tenantId(), userId,
                    ScopeType.valueOf(request.scopeType()), request.scopeId(), Role.valueOf(request.role()), principal.userId()));
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Remove a member's role on a scope (ADMIN)",
            responses = {@ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "404"),
                    @ApiResponse(responseCode = "409", description = "Would remove the last tenant ADMIN")})
    @DeleteMapping("/members/{userId}/roles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> removeRole(@PathVariable UUID userId,
                                 @RequestParam ScopeType scopeType,
                                 @RequestParam UUID scopeId,
                                 @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.<Void>fromCallable(() -> {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContext.activate(principal.tenantId());
                tenantAdminGuard.requireTenantAdmin(principal);
                membershipService.removeRole(principal.tenantId(), userId, scopeType, scopeId, principal.userId());
            });
            return null;
        }).subscribeOn(virtualScheduler);
    }
}
