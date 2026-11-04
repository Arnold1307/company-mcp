package de.papplic.ccr.portal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Shared gate for catalog sync and the model comparison log.
 * A null, empty, or whitespace-only configured token never grants access.
 */
@Component
public class ServiceTokenGuard {

    public static final String HEADER = "X-Company-Mcp-Token";
    public static final String UNAUTHORIZED_MESSAGE = "Dienst-Token fehlt oder ist ungültig.";

    private final byte[] expectedUtf8;

    public ServiceTokenGuard(@Value("${company-mcp.service-token:}") String configuredToken) {
        if (configuredToken == null || configuredToken.isBlank()) {
            this.expectedUtf8 = null;
        } else {
            this.expectedUtf8 = configuredToken.getBytes(StandardCharsets.UTF_8);
        }
    }

    public boolean matches(String presented) {
        if (expectedUtf8 == null || presented == null) {
            return false;
        }
        byte[] actual = presented.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedUtf8, actual);
    }

    public ResponseEntity<String> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .body(UNAUTHORIZED_MESSAGE);
    }
}
