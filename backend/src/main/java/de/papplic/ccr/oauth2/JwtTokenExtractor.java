package de.papplic.ccr.oauth2;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Extracts and validates the claims of an Azure Entra ID (Azure AD) JWT / OIDC id_token
 * and maps them onto a normalized {@link EntraIdClaims} view.
 *
 * <p>Entra ID emits tenant and user identity via non-standard claims:
 * <ul>
 *   <li>{@code tid} — the Azure AD directory (tenant) id (a GUID)</li>
 *   <li>{@code oid} — the immutable object id of the user within the directory (a GUID);
 *       this is the stable identity to link against, unlike {@code sub} which is
 *       pairwise per application</li>
 *   <li>{@code preferred_username} / {@code email} — the sign-in name</li>
 *   <li>{@code roles} — app-role assignments from the Entra ID enterprise application</li>
 * </ul>
 *
 * <p>Cryptographic signature validation of the token is delegated to Spring Security's
 * {@code ReactiveJwtDecoder} (configured from the {@code jwk-set-uri} in
 * {@code application.yml}). This service performs the claim-level extraction and
 * lightweight temporal validation used downstream by {@link OAuthUserPrincipalConverter}
 * and, in Task 3, by the OIDC user service.
 */
@Service
public class JwtTokenExtractor {

    /** Azure AD directory (tenant) id claim — a GUID. */
    public static final String CLAIM_TENANT_ID = "tid";
    /** Immutable per-directory user object id claim — a GUID. Preferred identity link. */
    public static final String CLAIM_OID = "oid";
    /** Subject claim (pairwise, per-application). */
    public static final String CLAIM_SUB = "sub";
    /** Email claim. */
    public static final String CLAIM_EMAIL = "email";
    /** Sign-in name claim. */
    public static final String CLAIM_PREFERRED_USERNAME = "preferred_username";
    /** Full display name claim. */
    public static final String CLAIM_NAME = "name";
    /** Given (first) name claim. */
    public static final String CLAIM_GIVEN_NAME = "given_name";
    /** Family (last) name claim. */
    public static final String CLAIM_FAMILY_NAME = "family_name";
    /** App-role assignments claim. */
    public static final String CLAIM_ROLES = "roles";

    /**
     * Normalized projection of the Entra ID claims relevant to TPR identity mapping.
     */
    public record EntraIdClaims(
            String tenantId,
            String oid,
            String subject,
            String email,
            String preferredUsername,
            String name,
            String givenName,
            String familyName,
            List<String> roles) {
    }

    /**
     * Extract the normalized claim view from a validated {@link Jwt}.
     *
     * @param jwt the decoded (signature-validated) token; must not be {@code null}
     * @return the normalized Entra ID claims
     * @throws IllegalArgumentException if {@code jwt} is {@code null}
     */
    public EntraIdClaims extract(Jwt jwt) {
        if (jwt == null) {
            throw new IllegalArgumentException("jwt must not be null");
        }
        return extractFromClaims(jwt.getClaims());
    }

    /**
     * Extract the normalized claim view from a raw claim map (e.g. from an
     * {@code OidcUser} or {@code OAuth2User}).
     *
     * @param claims the token claims; must not be {@code null}
     * @return the normalized Entra ID claims
     * @throws IllegalArgumentException if {@code claims} is {@code null}
     */
    public EntraIdClaims extractFromClaims(Map<String, Object> claims) {
        if (claims == null) {
            throw new IllegalArgumentException("claims must not be null");
        }
        return new EntraIdClaims(
                asString(claims.get(CLAIM_TENANT_ID)),
                asString(claims.get(CLAIM_OID)),
                asString(claims.get(CLAIM_SUB)),
                asString(claims.get(CLAIM_EMAIL)),
                asString(claims.get(CLAIM_PREFERRED_USERNAME)),
                asString(claims.get(CLAIM_NAME)),
                asString(claims.get(CLAIM_GIVEN_NAME)),
                asString(claims.get(CLAIM_FAMILY_NAME)),
                asStringList(claims.get(CLAIM_ROLES)));
    }

    /**
     * Temporal validity check: returns {@code true} if the token carries an expiry that
     * is at or before the current instant. Signature and issuer/audience validation are
     * handled by the configured {@code ReactiveJwtDecoder}.
     *
     * @param jwt the decoded token; must not be {@code null}
     * @return {@code true} if the token is expired
     */
    public boolean isExpired(Jwt jwt) {
        if (jwt == null) {
            throw new IllegalArgumentException("jwt must not be null");
        }
        Instant expiresAt = jwt.getExpiresAt();
        return expiresAt != null && !expiresAt.isAfter(Instant.now());
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    private static List<String> asStringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            return list.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
        }
        return List.of(value.toString());
    }
}
