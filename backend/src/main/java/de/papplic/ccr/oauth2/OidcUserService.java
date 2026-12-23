package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppRole;
import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.iam.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Provisions an internal {@link AppUser} for an authenticated Entra ID identity.
 *
 * <p>Implements a create-if-not-exists ("upsert") pattern keyed on the tenant and the
 * Entra {@code oid} claim (stored as {@code app_user.oauth2_id}). On first login the user
 * row is created; on every subsequent login the existing row is reused and its email /
 * provisioning role are reconciled — so repeated logins are effectively idempotent and
 * never create duplicate users.
 *
 * <p>Role assignment is delegated to {@link RoleProvisioner}, which also keeps the user's
 * TENANT-scoped role binding in step with the resolved {@link AppRole}.
 *
 * <p>All writes run inside a single transaction with the RLS tenant context activated up
 * front, so inserts into the FORCE-RLS {@code app_user} and {@code role_binding} tables
 * satisfy their {@code WITH CHECK (tenant_id = ...)} policies.
 */
@Service
@RequiredArgsConstructor
public class OidcUserService {

    /** Placeholder stored in the NOT NULL password_hash column for OIDC-only users. */
    static final String OIDC_PASSWORD_PLACEHOLDER = "{oauth2}";

    private static final int USERNAME_MAX_LENGTH = 63;

    private final AppUserRepository userRepository;
    private final RoleProvisioner roleProvisioner;
    private final TenantContext tenantContext;

    /**
     * Ensure an {@link AppUser} exists for the given Entra identity, creating it on first
     * sighting and reconciling role/email on subsequent logins.
     *
     * @param tenantId    the internal tenant id (from the {@code tid} claim mapping); required
     * @param oid         the Entra immutable object id ({@code oid} claim); required
     * @param email       the user's email ({@code email} claim); may be {@code null}
     * @param displayName the user's display name ({@code name} claim); may be {@code null}
     * @param appRole     the resolved provisioning role; {@code null} defaults to
     *                    {@link AppRole#DEFAULT}
     * @return the persisted (created or reconciled) user
     * @throws IllegalArgumentException if {@code tenantId} or {@code oid} is missing
     */
    @Transactional
    public AppUser ensureUserExists(UUID tenantId, String oid, String email,
                                    String displayName, AppRole appRole) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId must not be null");
        }
        if (oid == null || oid.isBlank()) {
            throw new IllegalArgumentException("oid must not be null or blank");
        }
        tenantContext.activate(tenantId);

        AppRole effectiveRole = appRole == null ? AppRole.DEFAULT : appRole;

        return userRepository.findByTenantIdAndOauth2Id(tenantId, oid)
                .map(existing -> reconcile(existing, email, displayName, effectiveRole))
                .orElseGet(() -> create(tenantId, oid, email, displayName, effectiveRole));
    }

    private AppUser reconcile(AppUser user, String email, String displayName, AppRole role) {
        if (email != null && !email.equals(user.getEmail())) {
            user.setEmail(email);
        }
        if (displayName != null && !displayName.isBlank() && !displayName.equals(user.getDisplayName())) {
            user.setDisplayName(displayName.trim());
        }
        roleProvisioner.apply(user, role);
        return userRepository.save(user);
    }

    private AppUser create(UUID tenantId, String oid, String email,
                           String displayName, AppRole role) {
        AppUser user = new AppUser();
        user.setTenantId(tenantId);
        user.setOauth2Id(oid);
        user.setEmail(email != null ? email : oid + "@oidc.local");
        String username = uniqueUsername(tenantId, deriveUsername(displayName, email, oid), oid);
        user.setUsername(username);
        user.setDisplayName(displayName != null && !displayName.isBlank() ? displayName.trim() : username);
        user.setPasswordHash(OIDC_PASSWORD_PLACEHOLDER);
        // Persist first so the generated id is available for the role binding.
        AppUser saved = userRepository.save(user);
        roleProvisioner.apply(saved, role);
        return userRepository.save(saved);
    }

    /** Two people can share a display name, but usernames are unique within a tenant. */
    private String uniqueUsername(UUID tenantId, String base, String oid) {
        if (!userRepository.existsByTenantIdAndUsername(tenantId, base)) {
            return base;
        }
        String suffix = " (" + oid.substring(0, Math.min(8, oid.length())) + ")";
        return base.substring(0, Math.min(base.length(), USERNAME_MAX_LENGTH - suffix.length())) + suffix;
    }

    private static String deriveUsername(String displayName, String email, String oid) {
        String base;
        if (displayName != null && !displayName.isBlank()) {
            base = displayName.trim();
        } else if (email != null && !email.isBlank()) {
            base = email.trim();
        } else {
            base = oid;
        }
        return base.length() > USERNAME_MAX_LENGTH ? base.substring(0, USERNAME_MAX_LENGTH) : base;
    }
}
