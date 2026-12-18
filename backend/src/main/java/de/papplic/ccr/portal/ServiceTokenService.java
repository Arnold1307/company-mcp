package de.papplic.ccr.portal;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tenant-scoped service tokens (table {@code tpr_service_token}, RLS). A token is shown once at
 * creation; only its SHA-256 hash is stored. Resolving a presented token to its tenant goes
 * through the SECURITY DEFINER function {@code tpr_resolve_service_token} (V27).
 */
@Service
@RequiredArgsConstructor
public class ServiceTokenService {

    static final String PREFIX = "cst_";
    static final int MAX_NAME_LENGTH = 120;
    public static final String SCOPE_EVENTS_READ = "events.read";
    public static final String SCOPE_EVENTS_READ_ALL = "events.read.all";

    private static final Set<String> ALLOWED_SCOPES = Set.of(SCOPE_EVENTS_READ, SCOPE_EVENTS_READ_ALL);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    /** Returned once at creation; {@code token} is never retrievable again. */
    public record IssuedToken(UUID id, String name, String token, Set<String> scopes) {
        public IssuedToken {
            scopes = Set.copyOf(scopes);
        }
    }

    public record TokenSummary(UUID id, String name, Instant createdAt, Instant revokedAt, Set<String> scopes) {
        public TokenSummary {
            scopes = Set.copyOf(scopes);
        }
    }

    public record Consumer(UUID id, UUID tenantId, String name, Set<String> scopes) {
        public Consumer {
            scopes = Set.copyOf(scopes);
        }

        public boolean hasScope(String scope) {
            return scopes.contains(scope);
        }

        public boolean canReadEvents() {
            return hasScope(SCOPE_EVENTS_READ) || hasScope(SCOPE_EVENTS_READ_ALL);
        }
    }

    public IssuedToken create(UUID tenantId, String name) {
        return create(tenantId, name, Set.of());
    }

    public IssuedToken create(UUID tenantId, String name, Set<String> requestedScopes) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("name must be 1 to " + MAX_NAME_LENGTH + " characters");
        }
        Set<String> scopes;
        try {
            scopes = requestedScopes == null ? Set.of() : Set.copyOf(requestedScopes);
        } catch (NullPointerException e) {
            throw new IllegalArgumentException("service-token scopes cannot contain null", e);
        }
        if (!ALLOWED_SCOPES.containsAll(scopes)) {
            throw new IllegalArgumentException("unsupported service-token scope");
        }
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        UUID id = UUID.randomUUID();
        String hash = sha256Hex(token);

        transactionTemplate.executeWithoutResult(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_service_token (id, tenant_id, name, token_hash, scopes)
                            VALUES (:id, :tenantId, :name, :hash, CAST(:scopes AS text[]))
                            """)
                    .setParameter("id", id)
                    .setParameter("tenantId", tenantId)
                    .setParameter("name", trimmed)
                    .setParameter("hash", hash)
                    .setParameter("scopes", postgresArray(scopes))
                    .executeUpdate();
            if (scopes.contains(SCOPE_EVENTS_READ) || scopes.contains(SCOPE_EVENTS_READ_ALL)) {
                entityManager.createNativeQuery("""
                                INSERT INTO sdlc_event_feed_consumer_state (consumer_id, tenant_id)
                                VALUES (:id, :tenantId)
                                """)
                        .setParameter("id", id)
                        .setParameter("tenantId", tenantId)
                        .executeUpdate();
            }
        });
        return new IssuedToken(id, trimmed, token, scopes);
    }

    public List<TokenSummary> list(UUID tenantId) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT id, name, created_at, revoked_at
                                 , array_to_string(scopes, ',')
                            FROM tpr_service_token
                            ORDER BY created_at, id
                            """)
                    .getResultList();
            return rows.stream()
                    .map(r -> new TokenSummary(
                            r[0] instanceof UUID u ? u : UUID.fromString(r[0].toString()),
                            (String) r[1],
                            instant(r[2]),
                            r[3] == null ? null : instant(r[3]),
                            scopes(r[4])))
                    .toList();
        });
    }

    /** Revokes an active token of the tenant. Returns false if no active token matched. */
    public boolean revoke(UUID tenantId, UUID id) {
        Boolean revoked = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            int updated = entityManager.createNativeQuery("""
                            UPDATE tpr_service_token SET revoked_at = now()
                            WHERE id = :id AND revoked_at IS NULL
                            """)
                    .setParameter("id", id)
                    .executeUpdate();
            return updated > 0;
        });
        return Boolean.TRUE.equals(revoked);
    }

    /** Tenant of an active token, or empty for unknown, revoked, blank, or null input. */
    public Optional<UUID> resolveTenant(String presented) {
        if (presented == null || presented.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256Hex(presented);
        Object result = transactionTemplate.execute(status -> entityManager.createNativeQuery(
                        "SELECT tpr_resolve_service_token(:hash)")
                .setParameter("hash", hash)
                .getSingleResult());
        if (result == null) {
            return Optional.empty();
        }
        return Optional.of(result instanceof UUID u ? u : UUID.fromString(result.toString()));
    }

    /** Resolves the active tenant token identity and its explicitly granted scopes. */
    public Optional<Consumer> resolveConsumer(String presented) {
        if (presented == null || presented.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256Hex(presented);
        List<?> rows = transactionTemplate.execute(status -> entityManager.createNativeQuery("""
                        SELECT token_id, tenant_id, token_name, array_to_string(scopes, ',')
                        FROM tpr_resolve_service_token_details(:hash)
                        """)
                .setParameter("hash", hash)
                .getResultList());
        if (rows == null || rows.isEmpty()) {
            return Optional.empty();
        }
        Object[] row = (Object[]) rows.getFirst();
        return Optional.of(new Consumer(
                uuid(row[0]), uuid(row[1]), (String) row[2], scopes(row[3])));
    }

    private static UUID uuid(Object value) {
        return value instanceof UUID id ? id : UUID.fromString(value.toString());
    }

    private static Set<String> scopes(Object value) {
        if (value == null || value.toString().isBlank()) {
            return Set.of();
        }
        return Set.of(value.toString().split(","));
    }

    private static String postgresArray(Set<String> scopes) {
        return scopes.stream().sorted().collect(Collectors.joining(",", "{", "}"));
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static Instant instant(Object value) {
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof Instant i) {
            return i;
        }
        if (value instanceof java.time.OffsetDateTime odt) {
            return odt.toInstant();
        }
        throw new IllegalStateException("Unexpected timestamp type: " + value);
    }
}
