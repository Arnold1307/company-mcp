package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.iam.PrincipalLoader;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** Connects an Entra identity ({@code tid} + {@code oid}) with the internal user and its roles. */
@Component
@RequiredArgsConstructor
public class OidcSessionPrincipals {

    private final OAuthUserPrincipalConverter converter;
    private final AppUserRepository userRepository;
    private final PrincipalLoader principalLoader;
    private final TenantContext tenantContext;

    /** Creates the internal user or updates name, email and tenant role from the token. */
    public void provision(OidcUser user) {
        converter.toProvisionedPrincipal(user);
    }

    /** The principal with the roles as they are now; empty if the user is missing or deactivated. */
    @Transactional(readOnly = true)
    public Optional<TprPrincipal> current(OidcUser user) {
        UUID tenantId = UUID.fromString(user.getClaimAsString(JwtTokenExtractor.CLAIM_TENANT_ID));
        tenantContext.activate(tenantId);
        return userRepository.findByTenantIdAndOauth2Id(tenantId, user.getClaimAsString(JwtTokenExtractor.CLAIM_OID))
                .filter(AppUser::isActive)
                .map(principalLoader::load);
    }
}
