package de.papplic.ccr.iam;

import java.util.UUID;

public record TprPrincipal(UUID userId, UUID tenantId, String username) {
}
