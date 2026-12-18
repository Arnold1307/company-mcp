package de.papplic.ccr.portal;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.UUID;

/**
 * Shared gate for service-to-service calls ({@code X-Company-Mcp-Token}).
 * <ul>
 *   <li>{@link #matches(String)}: global token only. For endpoints without an explicit tenant.</li>
 *   <li>{@link #allowsTenant(String, UUID)}: global token, or a tenant-scoped token of exactly
 *       that tenant ({@link ServiceTokenService}). For endpoints that name the tenant.</li>
 * </ul>
 * A null, empty, or whitespace-only configured token never grants access.
 */
@Component
public class ServiceTokenGuard {

    public static final String HEADER = "X-Company-Mcp-Token";
    public static final String UNAUTHORIZED_MESSAGE = "Dienst-Token fehlt oder ist ungültig.";

    private final byte[] expectedUtf8;
    private final ServiceTokenService serviceTokens;

    /** Global token only (no database lookup). Used by unit tests. */
    public ServiceTokenGuard(String configuredToken) {
        this(configuredToken, null);
    }

    @Autowired
    public ServiceTokenGuard(@Value("${company-mcp.service-token:}") String configuredToken,
                             ServiceTokenService serviceTokens) {
        if (configuredToken == null || configuredToken.isBlank()) {
            this.expectedUtf8 = null;
        } else {
            this.expectedUtf8 = configuredToken.getBytes(StandardCharsets.UTF_8);
        }
        this.serviceTokens = serviceTokens;
    }

    /** Global token only. Tenant-scoped tokens are rejected here on purpose. */
    public boolean matches(String presented) {
        return matchesGlobal(presented);
    }

    /**
     * Global token (any tenant), or a tenant-scoped token whose tenant equals {@code tenantId}.
     * A tenant-scoped token never passes when {@code tenantId} is null.
     */
    public boolean allowsTenant(String presented, UUID tenantId) {
        if (matchesGlobal(presented)) {
            return true;
        }
        if (presented == null || tenantId == null || serviceTokens == null) {
            return false;
        }
        return serviceTokens.resolveTenant(presented).filter(tenantId::equals).isPresent();
    }

    /** Tenant-scoped token identity and scopes; the global compatibility token is never a consumer. */
    public Optional<ServiceTokenService.Consumer> resolveConsumer(String presented) {
        return serviceTokens == null ? Optional.empty() : serviceTokens.resolveConsumer(presented);
    }

    public ResponseEntity<String> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .body(UNAUTHORIZED_MESSAGE);
    }

    private boolean matchesGlobal(String presented) {
        if (expectedUtf8 == null || presented == null) {
            return false;
        }
        byte[] actual = presented.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedUtf8, actual);
    }
}
