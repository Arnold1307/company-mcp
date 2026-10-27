package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateProjectRequest(
        @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,62}$", message = "must match ^[a-z0-9][a-z0-9-]{1,62}$")
        String slug,

        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "must be at most 255 characters")
        String name
) {
}
