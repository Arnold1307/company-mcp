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

    public boolean hasRole(TprPrincipal principal, Role... roles) {
        String[] roleNames = new String[roles.length];
        for (int i = 0; i < roles.length; i++) {
            roleNames[i] = "ROLE_" + roles[i].name();
        }
        return hasAnyRole(principal, roleNames);
    }

    public void requireAnyRole(TprPrincipal principal, Role... roles) {
        if (!hasRole(principal, roles)) {
            throw new ForbiddenException("Required role missing for this operation");
        }
    }

    public void requireCuratorOrAdmin(TprPrincipal principal) {
        if (!hasRole(principal, Role.CURATOR, Role.ADMIN, Role.PLATFORM_ADMIN)) {
            throw new ForbiddenException("CURATOR or ADMIN role required for this operation");
        }
    }

    public void requireReviewer(TprPrincipal principal) {
        if (!hasRole(principal, Role.REVIEWER, Role.CURATOR, Role.SECURITY_CHAMPION,
                Role.SECURITY_TEAM, Role.RELEASE_MANAGER, Role.ADMIN, Role.PLATFORM_ADMIN)) {
            throw new ForbiddenException("Reviewer/governance role required for this operation");
        }
    }

    public void requireSecurityChampionOrTeam(TprPrincipal principal) {
        if (!hasRole(principal, Role.SECURITY_CHAMPION, Role.SECURITY_TEAM, Role.ADMIN, Role.PLATFORM_ADMIN)) {
            throw new ForbiddenException("SECURITY_CHAMPION or SECURITY_TEAM role required for this operation");
        }
    }

    public void requirePlatformAdmin(TprPrincipal principal) {
        if (!hasRole(principal, Role.PLATFORM_ADMIN, Role.ADMIN)) {
            throw new ForbiddenException("PLATFORM_ADMIN or ADMIN role required for this operation");
        }
    }

    public void requireAuditorOrAdmin(TprPrincipal principal) {
        if (!hasRole(principal, Role.AUDITOR, Role.ADMIN, Role.PLATFORM_ADMIN, Role.SECURITY_TEAM)) {
            throw new ForbiddenException("AUDITOR or ADMIN role required for this operation");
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
