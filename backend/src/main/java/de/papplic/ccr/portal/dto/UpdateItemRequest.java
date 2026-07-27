package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class UpdateItemRequest {

    @NotBlank(message = "displayName is required")
    private String displayName;

    private String description;
}
