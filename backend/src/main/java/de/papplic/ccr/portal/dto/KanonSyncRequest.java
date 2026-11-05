package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.UUID;

public record KanonSyncRequest(
        @NotBlank String skillName,
        String displayName,
        @NotBlank String version,
        String description,
        String content,
        String itemType,
        String scopeType,
        UUID tenantId,
        UUID scopeId,
        @NotBlank String sha256
) {}