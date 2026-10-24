package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateTokenRequest {

    @NotBlank(message = "name is required")
    @Size(max = 255, message = "name must not exceed 255 characters")
    private String name;

    /** ISO-8601 instant, e.g. {@code 2099-01-01T00:00:00Z}. Optional; absent means no expiry. */
    private String expiresAt;
}
