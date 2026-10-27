package de.adesso.ccr.portal.dto;

import de.adesso.ccr.iam.Role;
import de.adesso.ccr.iam.ScopeType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SetRoleRequest(
        @NotNull(message = "scopeType is required") ScopeType scopeType,
        @NotNull(message = "scopeId is required") UUID scopeId,
        @NotNull(message = "role is required") Role role
) {
}
