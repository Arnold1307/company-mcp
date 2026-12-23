package de.papplic.ccr.iam;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the principal of a user from the current role bindings, for every way to sign in.
 * Callers must run inside a transaction with the tenant RLS context active.
 */
@Component
@RequiredArgsConstructor
public class PrincipalLoader {

    private final RoleBindingRepository roleRepo;

    public TprPrincipal load(AppUser user) {
        List<RoleBinding> roles = roleRepo.findByUserId(user.getId());

        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(PrincipalLoader::globalRole)
                .distinct()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
                .toList();

        Map<UUID, Role> projectRoles = roles.stream()
                .filter(rb -> rb.getScopeType() == ScopeType.PROJECT)
                .collect(Collectors.toMap(RoleBinding::getScopeId, RoleBinding::getRole,
                        (first, second) -> first.ordinal() <= second.ordinal() ? first : second));

        return new TprPrincipal(user.getId(), user.getTenantId(), user.getUsername(), authorities, projectRoles);
    }

    /**
     * The role a binding grants outside its own scope. Authorities apply to the whole tenant, so an
     * admin of a single project must not receive ROLE_ADMIN; the project itself stays covered by
     * {@link TprPrincipal#projectRoles()}.
     */
    private static Role globalRole(RoleBinding binding) {
        boolean adminRole = binding.getRole() == Role.ADMIN || binding.getRole() == Role.PLATFORM_ADMIN;
        return adminRole && binding.getScopeType() != ScopeType.TENANT ? Role.EDITOR : binding.getRole();
    }
}
