package de.papplic.ccr.config;

import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Application-layer RBAC authorization checks for write operations.
 *
 * <p>Enforces the design-spec role requirements that were previously loaded into the
 * {@link TprPrincipal} but never checked:
 * <ul>
 *   <li>{@code ADMIN} — required to create/update/delete tenant items.</li>
 *   <li>{@code EDITOR} (or {@code ADMIN}) — required for version lifecycle transitions.</li>
 *   <li>{@code VIEWER} — read-only; cannot pass either check.</li>
 * </ul>
 * Failures raise {@link ForbiddenException}, mapped to HTTP 403 by the global handler.
 */
@Component
public class RBACAuthorizer {

    /**
     * Requires the ADMIN role. The {@code tenantId} is used only for the diagnostic
     * message; the principal's authorities are the authoritative source.
     */
    public void requireAdmin(UUID tenantId, TprPrincipal principal) {
        if (!hasAnyRole(principal, "ROLE_ADMIN")) {
            throw new ForbiddenException(
                    "ADMIN role required on tenant " + tenantId + " for this operation");
        }
    }

    /**
     * Requires the EDITOR role (ADMIN also satisfies it) on the specific project
     * identified by {@code projectId}. The check is performed against the project-role
     * map in the principal — loaded at authentication time from PROJECT-scoped bindings.
     * This prevents the cross-project bypass where a user with EDITOR on project A could
     * create items scoped to project B.
     */
    public void requireEditor(UUID projectId, TprPrincipal principal) {
        // Tenant-level ADMIN has authority over all project items
        if (hasAnyRole(principal, "ROLE_ADMIN")) return;
        Role role = principal.projectRoles().get(projectId);
        if (role == null || (role != Role.EDITOR && role != Role.ADMIN)) {
            throw new ForbiddenException(
                    "EDITOR or ADMIN role required on project " + projectId + " for this operation");
        }
    }

    private boolean hasAnyRole(TprPrincipal principal, String... roles) {
        if (principal == null || principal.getAuthorities() == null) {
            return false;
        }
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(authority -> {
                    for (String role : roles) {
                        if (role.equals(authority)) {
                            return true;
                        }
                    }
                    return false;
                });
    }
}
