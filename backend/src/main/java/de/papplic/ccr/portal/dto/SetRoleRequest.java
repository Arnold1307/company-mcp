package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

/** Body of {@code PUT /api/v1/members/{userId}/roles}. USER scope is not a membership scope. */
public record SetRoleRequest(
        @NotNull @Pattern(regexp = "^(TENANT|PROJECT)$", message = "scopeType must be one of TENANT, PROJECT") String scopeType,
        @NotNull UUID scopeId,
        @NotNull @Pattern(regexp = "^(ADMIN|EDITOR|VIEWER)$", message = "role must be one of ADMIN, EDITOR, VIEWER") String role) {
}
