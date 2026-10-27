package de.papplic.ccr.portal;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.MembershipService;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.MemberResponse;
import de.papplic.ccr.portal.dto.SetRoleRequest;
import de.papplic.ccr.portal.dto.UserSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.UUID;

@Tag(name = "Members", description = "Member and role management within a tenant")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class MemberController {

    private final MembershipService membershipService;
    private final RBACAuthorizer rbacAuthorizer;
    private final Scheduler virtualScheduler;

    @Operation(summary = "List all role bindings in tenant")
    @GetMapping("/members")
    public Mono<ResponseEntity<List<MemberResponse>>> listMembers(
            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            return ResponseEntity.ok(membershipService.listMembers(principal.tenantId()));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Search users in tenant")
    @GetMapping("/users")
    public Mono<ResponseEntity<List<UserSummary>>> searchUsers(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String q) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            return ResponseEntity.ok(membershipService.searchUsers(principal.tenantId(), q));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Set role for a member on a scope (idempotent)")
    @PutMapping("/members/{userId}/roles")
    public Mono<ResponseEntity<MemberResponse>> setRole(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody SetRoleRequest req) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            MemberResponse res = membershipService.setRole(
                    principal.tenantId(), userId, req.scopeType(), req.scopeId(), req.role());
            return ResponseEntity.ok(res);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Remove role for a member on a scope")
    @DeleteMapping("/members/{userId}/roles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> removeRole(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID userId,
            @RequestParam ScopeType scopeType,
            @RequestParam UUID scopeId) {
        return Mono.fromRunnable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            membershipService.removeRole(principal.tenantId(), userId, scopeType, scopeId);
        }).subscribeOn(virtualScheduler).then();
    }
}
