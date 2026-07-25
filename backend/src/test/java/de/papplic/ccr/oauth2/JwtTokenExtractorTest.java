package de.papplic.ccr.oauth2;

import de.papplic.ccr.oauth2.JwtTokenExtractor.EntraIdClaims;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests for {@link JwtTokenExtractor} — no Spring context, no network.
 */
class JwtTokenExtractorTest {

    private final JwtTokenExtractor extractor = new JwtTokenExtractor();

    private Jwt jwt(Map<String, Object> claims, Instant expiresAt) {
        Jwt.Builder builder = Jwt.withTokenValue("token-value")
                .header("alg", "RS256")
                // issuedAt must be strictly before expiresAt (validated by Jwt builder);
                // keep it two hours back so both past- and future-expiry cases are legal.
                .issuedAt(expiresAt.minus(2, ChronoUnit.HOURS))
                .expiresAt(expiresAt);
        claims.forEach(builder::claim);
        return builder.build();
    }

    @Test
    void extract_mapsEntraIdClaims() {
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_TENANT_ID, "a1a1a1a1-0000-4000-8000-000000000001",
                JwtTokenExtractor.CLAIM_OID, "c3c3c3c3-0000-4000-8000-000000000001",
                JwtTokenExtractor.CLAIM_SUB, "pairwise-subject",
                JwtTokenExtractor.CLAIM_EMAIL, "alice@example.com",
                JwtTokenExtractor.CLAIM_PREFERRED_USERNAME, "alice@example.com",
                JwtTokenExtractor.CLAIM_GIVEN_NAME, "Alice",
                JwtTokenExtractor.CLAIM_FAMILY_NAME, "Papplic",
                JwtTokenExtractor.CLAIM_ROLES, List.of("ADMIN", "EDITOR"));

        EntraIdClaims result = extractor.extract(jwt(claims, Instant.now().plusSeconds(3600)));

        assertThat(result.tenantId()).isEqualTo("a1a1a1a1-0000-4000-8000-000000000001");
        assertThat(result.oid()).isEqualTo("c3c3c3c3-0000-4000-8000-000000000001");
        assertThat(result.subject()).isEqualTo("pairwise-subject");
        assertThat(result.email()).isEqualTo("alice@example.com");
        assertThat(result.preferredUsername()).isEqualTo("alice@example.com");
        assertThat(result.givenName()).isEqualTo("Alice");
        assertThat(result.familyName()).isEqualTo("Papplic");
        assertThat(result.roles()).containsExactlyInAnyOrder("ADMIN", "EDITOR");
    }

    @Test
    void extractFromClaims_missingRoles_yieldsEmptyList() {
        EntraIdClaims result = extractor.extractFromClaims(Map.of(
                JwtTokenExtractor.CLAIM_OID, "c3c3c3c3-0000-4000-8000-000000000001"));

        assertThat(result.roles()).isEmpty();
        assertThat(result.email()).isNull();
    }

    @Test
    void isExpired_returnsTrue_forPastExpiry() {
        Jwt expired = jwt(Map.of(JwtTokenExtractor.CLAIM_OID, "x"),
                Instant.now().minusSeconds(60));
        assertThat(extractor.isExpired(expired)).isTrue();
    }

    @Test
    void isExpired_returnsFalse_forFutureExpiry() {
        Jwt valid = jwt(Map.of(JwtTokenExtractor.CLAIM_OID, "x"),
                Instant.now().plusSeconds(3600));
        assertThat(extractor.isExpired(valid)).isFalse();
    }
}
