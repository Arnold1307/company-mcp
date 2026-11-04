package de.papplic.ccr.portal.dto;

import java.util.UUID;

public record KanonSyncResponse(
        boolean success,
        UUID itemId,
        UUID versionId,
        String name,
        String version,
        String status,
        String message
) {}