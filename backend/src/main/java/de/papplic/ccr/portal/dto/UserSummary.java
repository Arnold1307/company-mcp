package de.papplic.ccr.portal.dto;

import java.util.UUID;

public record UserSummary(
        UUID id,
        String username,
        String email
) {
}
