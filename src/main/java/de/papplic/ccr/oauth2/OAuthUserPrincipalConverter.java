package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.oauth2.JwtTokenExtractor.EntraIdClaims;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Maps validated Entra ID OIDC/JWT claims onto the application's {@link TprPrincipal}.
 *
 * <p>Two mapping paths are supported:
 * <ul>
 *   <li>{@link #toPrincipal(Map, UUID, UUID)} / {@link #toPrincipal(OidcUser, UUID, UUID)}
 *       — used once the OIDC user service (Task 3) has resolved the Entra identity to an
 *       internal {@code AppUser}: caller supplies the internal user id and tenant id.</li>
 *   <li>{@link #toPrincipal(Map)} / {@link #toPrincipal(OidcUser)} — a claim-only mapping
 *       that derives the tenant id from the {@code tid} claim and the user id from the
 *       {@code oid} claim (both Entra GUIDs). Useful before an internal user record exists
 *       and for standalone verification.</li>
 * </ul>
 *
 * <p>Entra ID {@code roles} app-role assignments are mapped to Spring Security authorities
 * with the {@code ROLE_} prefix, matching the convention used by the PAT authentication
 * path ({@code de.papplic.ccr.iam.PatAuthenticationManager}).
 */
@Component
@RequiredArgsConstructor
public class OAuthUserPrincipalConverter {

    private final JwtTokenExtractor jwtTokenExtractor;

    /**
     * Map an {@link OidcUser} to a principal using explicit internal identifiers.
     */
    public TprPrincipal toPrincipal(OidcUser oidcUser, UUID userId, UUID tenantId) {
        return toPrincipal(oidcUser.getClaims(), userId, tenantId);
    }

    /**
     * Map raw claims to a principal using explicit internal identifiers.
     *
     * @param claims   the token claims
     * @param userId   the internal {@code AppUser} id
     * @param tenantId the internal tenant id
     */
    public TprPrincipal toPrincipal(Map<String, Object> claims, UUID userId, UUID tenantId) {
        EntraIdClaims extracted = jwtTokenExtractor.extractFromClaims(claims);
        return new TprPrincipal(userId, tenantId, resolveUsername(extracted), toAuthorities(extracted));
    }

    /**
     * Map an {@link OidcUser} to a principal, deriving identifiers from the token claims
     * ({@code tid} → tenant id, {@code oid} → user id).
     */
    public TprPrincipal toPrincipal(OidcUser oidcUser) {
        return toPrincipal(oidcUser.getClaims());
    }

    /**
     * Map raw claims to a principal, deriving identifiers from the token claims
     * ({@code tid} → tenant id, {@code oid} → user id).
     *
     * @throws IllegalArgumentException if the {@code oid}/{@code tid} claims are missing or
     *                                  not valid GUIDs
     */
    public TprPrincipal toPrincipal(Map<String, Object> claims) {
        EntraIdClaims extracted = jwtTokenExtractor.extractFromClaims(claims);
        UUID userId = requireUuid(extracted.oid(), JwtTokenExtractor.CLAIM_OID);
        UUID tenantId = requireUuid(extracted.tenantId(), JwtTokenExtractor.CLAIM_TENANT_ID);
        return new TprPrincipal(userId, tenantId, resolveUsername(extracted), toAuthorities(extracted));
    }

    private static String resolveUsername(EntraIdClaims claims) {
        if (claims.preferredUsername() != null) {
            return claims.preferredUsername();
        }
        if (claims.email() != null) {
            return claims.email();
        }
        return claims.subject();
    }

    private static List<GrantedAuthority> toAuthorities(EntraIdClaims claims) {
        return claims.roles().stream()
                .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
    }

    private static UUID requireUuid(String value, String claimName) {
        if (value == null) {
            throw new IllegalArgumentException("Missing required claim: " + claimName);
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Claim '" + claimName + "' is not a valid UUID: " + value, ex);
        }
    }
}
