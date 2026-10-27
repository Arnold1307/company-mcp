package de.adesso.ccr.portal.dto;

import java.util.UUID;

public record MemberResponse(
        UUID userId,
        String username,
        String email,
        String scopeType,
        UUID scopeId,
        String role
) {
}
