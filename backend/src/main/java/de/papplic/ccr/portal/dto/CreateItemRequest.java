package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * Request body for {@code POST /api/v1/items}. Bean Validation ensures invalid
 * enum values and missing required fields yield a 400 response instead of a 500.
 */
@Data
public class CreateItemRequest {

    @NotBlank(message = "name is required")
    private String name;

    @NotBlank(message = "displayName is required")
    private String displayName;

    private String description;

    @NotNull(message = "type is required")
    @Pattern(regexp = "^(TOOL|PROMPT|RESOURCE)$", message = "type must be one of TOOL, PROMPT, RESOURCE")
    private String type;

    @NotNull(message = "scopeType is required")
    @Pattern(regexp = "^(TENANT|PROJECT|USER)$", message = "scopeType must be one of TENANT, PROJECT, USER")
    private String scopeType;

    @NotBlank(message = "scopeId is required")
    private String scopeId;

    @NotNull(message = "enforcement is required")
    @Pattern(regexp = "^(PFLICHT|STANDARD|OPTIONAL)$", message = "enforcement must be one of PFLICHT, STANDARD, OPTIONAL")
    private String enforcement;
}
