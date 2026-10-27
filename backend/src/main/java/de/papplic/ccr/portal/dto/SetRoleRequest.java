package de.papplic.ccr.portal.dto;

import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.ScopeType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SetRoleRequest(
        @NotNull(message = "scopeType is required") ScopeType scopeType,
        @NotNull(message = "scopeId is required") UUID scopeId,
        @NotNull(message = "role is required") Role role
) {
}
