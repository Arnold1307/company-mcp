package de.papplic.ccr.iam;

import de.papplic.ccr.iam.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Tenant-level ADMIN check against the database.
 *
 * <p>The global {@code ROLE_ADMIN} authority on the principal is also granted for
 * PROJECT-scoped ADMIN bindings, so it must not be used for tenant administration.
 * This guard requires an ADMIN binding whose scope is the caller's own tenant.
 * Callers must run inside a transaction with the tenant RLS context active.
 */
@Component
@RequiredArgsConstructor
public class TenantAdminGuard {

    private final RoleBindingRepository roleBindingRepo;

    /** Requires an ADMIN binding on the tenant itself; ADMIN on a single project is not enough. */
    public void requireTenantAdmin(TprPrincipal principal) {
        boolean ok = roleBindingRepo.findByUserIdAndScopeType(principal.userId(), ScopeType.TENANT).stream()
                .anyMatch(rb -> rb.getRole() == Role.ADMIN && principal.tenantId().equals(rb.getScopeId()));
        if (!ok) {
            throw new ForbiddenException("Tenant-level ADMIN role required for this operation");
        }
    }
}
