package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * Request body for {@code PUT /api/v1/items/{itemId}}.
 */
@Data
public class UpdateItemRequest {

    @NotBlank(message = "displayName is required")
    private String displayName;

    private String description;

    @NotNull(message = "enforcement is required")
    @Pattern(regexp = "^(PFLICHT|STANDARD|OPTIONAL)$", message = "enforcement must be one of PFLICHT, STANDARD, OPTIONAL")
    private String enforcement;
}
