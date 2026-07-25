package de.papplic.ccr.iam;

import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Authenticated principal for a PAT-authenticated request.
 *
 * <p>Carries the granted authorities (role bindings, prefixed {@code ROLE_}) so that
 * application-layer RBAC checks ({@link de.papplic.ccr.config.RBACAuthorizer}) can be
 * performed directly against the {@code @AuthenticationPrincipal} without reaching back
 * into the {@code SecurityContext}.
 */
public record TprPrincipal(UUID userId, UUID tenantId, String username,
                           Collection<? extends GrantedAuthority> authorities) {

    public TprPrincipal {
        authorities = authorities == null ? List.of() : List.copyOf(authorities);
    }

    /**
     * Bean-style accessor mirroring {@code Authentication#getAuthorities()} so RBAC
     * helpers can treat the principal uniformly.
     */
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }
}
