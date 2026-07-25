package de.adesso.ccr.oauth2;

import de.adesso.ccr.iam.TprPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pure unit tests for {@link OAuthUserPrincipalConverter} — no Spring context.
 */
class OAuthUserPrincipalConverterTest {

    private final OAuthUserPrincipalConverter converter =
            new OAuthUserPrincipalConverter(new JwtTokenExtractor());

    @Test
    void toPrincipal_withExplicitIds_mapsClaims() {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_PREFERRED_USERNAME, "alice@adesso.de",
                JwtTokenExtractor.CLAIM_ROLES, List.of("ADMIN"));

        TprPrincipal principal = converter.toPrincipal(claims, userId, tenantId);

        assertThat(principal.userId()).isEqualTo(userId);
        assertThat(principal.tenantId()).isEqualTo(tenantId);
        assertThat(principal.username()).isEqualTo("alice@adesso.de");
        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void toPrincipal_claimsOnly_derivesTenantAndUserFromGuidClaims() {
        String tid = "a1a1a1a1-0000-4000-8000-000000000001";
        String oid = "c3c3c3c3-0000-4000-8000-000000000001";
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_TENANT_ID, tid,
                JwtTokenExtractor.CLAIM_OID, oid,
                JwtTokenExtractor.CLAIM_EMAIL, "carol@adesso.de",
                JwtTokenExtractor.CLAIM_ROLES, List.of("VIEWER", "EDITOR"));

        TprPrincipal principal = converter.toPrincipal(claims);

        assertThat(principal.tenantId()).isEqualTo(UUID.fromString(tid));
        assertThat(principal.userId()).isEqualTo(UUID.fromString(oid));
        // no preferred_username -> falls back to email
        assertThat(principal.username()).isEqualTo("carol@adesso.de");
        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_VIEWER", "ROLE_EDITOR");
    }

    @Test
    void toPrincipal_claimsOnly_missingOid_throws() {
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_TENANT_ID, "a1a1a1a1-0000-4000-8000-000000000001");

        assertThatThrownBy(() -> converter.toPrincipal(claims))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(JwtTokenExtractor.CLAIM_OID);
    }

    @Test
    void toPrincipal_doesNotDoublePrefixRoles() {
        UUID id = UUID.randomUUID();
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_SUB, "sub-1",
                JwtTokenExtractor.CLAIM_ROLES, List.of("ROLE_ADMIN"));

        TprPrincipal principal = converter.toPrincipal(claims, id, id);

        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");
        // sub is used as username when no preferred_username/email present
        assertThat(principal.username()).isEqualTo("sub-1");
    }
}
