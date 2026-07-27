package de.papplic.ccr.iam;

import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Authenticated principal for a PAT-authenticated request.
 *
 * <p>Carries the granted authorities (role bindings, prefixed {@code ROLE_}) so that
 * application-layer RBAC checks ({@link de.papplic.ccr.config.RBACAuthorizer}) can be
 * performed directly against the {@code @AuthenticationPrincipal} without reaching back
 * into the {@code SecurityContext}.
 *
 * <p>{@code projectRoles} contains only PROJECT-scoped bindings: {@code projectId → Role}.
 * Used by {@link de.papplic.ccr.config.RBACAuthorizer#requireEditor} for project-specific
 * EDITOR checks. Loaded at authentication time so no extra DB query is needed per request.
 */
public record TprPrincipal(UUID userId, UUID tenantId, String username,
                           Collection<? extends GrantedAuthority> authorities,
                           Map<UUID, Role> projectRoles) {

    public TprPrincipal {
        authorities = authorities == null ? List.of() : List.copyOf(authorities);
        projectRoles = projectRoles == null ? Map.of() : Map.copyOf(projectRoles);
    }

    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }
}
