package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppRole;
import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.RoleBinding;
import de.papplic.ccr.iam.RoleBindingRepository;
import de.papplic.ccr.iam.ScopeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Translates Entra ID app-role assignments into the platform's {@link AppRole} and keeps
 * a user's TENANT-scoped {@link RoleBinding} in sync with it.
 *
 * <p>Two responsibilities:
 * <ul>
 *   <li>{@link #resolveAppRole(Collection)} — maps the (possibly multi-valued) {@code roles}
 *       claim to a single {@link AppRole}, picking the most-privileged one and defaulting to
 *       {@link AppRole#DEFAULT} when nothing recognizable is present.</li>
 *   <li>{@link #apply(AppUser, AppRole)} — stamps the role onto the {@link AppUser} and
 *       creates/updates/removes the corresponding TENANT-scoped role binding so that the
 *       existing {@code RBACAuthorizer} / resolver machinery sees the provisioned role.</li>
 * </ul>
 *
 * <p>{@link #apply(AppUser, AppRole)} must run inside a transaction with the tenant context
 * already activated (its caller, {@code OidcUserService}, guarantees this).
 */
@Component
@RequiredArgsConstructor
public class RoleProvisioner {

    private final RoleBindingRepository roleBindingRepository;

    /**
     * Resolve the effective {@link AppRole} from a set of raw Entra app-role claim values.
     * Values may optionally carry a {@code ROLE_} prefix and are matched case-insensitively.
     * The most-privileged recognized role wins; unknown values are ignored.
     *
     * @param claimRoles the raw {@code roles} claim values (may be {@code null}/empty)
     * @return the resolved role, never {@code null} (defaults to {@link AppRole#DEFAULT})
     */
    public AppRole resolveAppRole(Collection<String> claimRoles) {
        if (claimRoles == null || claimRoles.isEmpty()) {
            return AppRole.DEFAULT;
        }
        AppRole best = null;
        for (String raw : claimRoles) {
            AppRole parsed = parse(raw);
            if (parsed != null && (best == null || parsed.ordinal() < best.ordinal())) {
                best = parsed;
            }
        }
        return best == null ? AppRole.DEFAULT : best;
    }

    /**
     * Stamp {@code role} onto {@code user} and reconcile its TENANT-scoped role binding.
     *
     * <p>For {@link AppRole#NONE} any existing tenant binding is removed. Otherwise an
     * existing tenant binding is updated in place or a new one is created.
     */
    public void apply(AppUser user, AppRole role) {
        AppRole effective = role == null ? AppRole.DEFAULT : role;
        user.setAppRole(effective);
        syncTenantBinding(user, effective);
    }

    private void syncTenantBinding(AppUser user, AppRole role) {
        Optional<RoleBinding> existing = findTenantBinding(user);
        Role mapped = role.toRole();

        if (mapped == null) {
            // NONE: drop any existing tenant binding.
            existing.ifPresent(roleBindingRepository::delete);
            return;
        }

        RoleBinding binding = existing.orElseGet(() -> {
            RoleBinding fresh = new RoleBinding();
            fresh.setTenantId(user.getTenantId());
            fresh.setUserId(user.getId());
            fresh.setScopeType(ScopeType.TENANT);
            fresh.setScopeId(user.getTenantId());
            return fresh;
        });
        binding.setRole(mapped);
        roleBindingRepository.save(binding);
    }

    private Optional<RoleBinding> findTenantBinding(AppUser user) {
        List<RoleBinding> bindings = roleBindingRepository.findByUserId(user.getId());
        return bindings.stream()
                .filter(b -> b.getScopeType() == ScopeType.TENANT
                        && user.getTenantId().equals(b.getScopeId()))
                .findFirst();
    }

    private static AppRole parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim();
        if (normalized.regionMatches(true, 0, "ROLE_", 0, "ROLE_".length())) {
            normalized = normalized.substring("ROLE_".length());
        }
        try {
            return AppRole.valueOf(normalized.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
