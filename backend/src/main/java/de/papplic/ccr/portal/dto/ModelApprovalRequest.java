package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Freigabe eines Modells für den Mandanten. {@code maxClassification} ist die höchste
 * Datenklasse, für die das Modell zugelassen ist. {@code active=false} sperrt das Modell,
 * ohne den Eintrag zu löschen.
 */
public record ModelApprovalRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9._/:-]{1,120}$", message = "modelId has an invalid format")
        String modelId,

        @NotBlank @Size(max = 200) String displayName,
        @NotBlank @Size(max = 120) String provider,

        @NotBlank
        @Pattern(regexp = "^(PUBLIC|INTERNAL|CONFIDENTIAL|RESTRICTED)$",
                message = "maxClassification must be PUBLIC, INTERNAL, CONFIDENTIAL or RESTRICTED")
        String maxClassification,

        @NotBlank @Size(max = 40) String hostingType,
        @Size(max = 1000) String description,
        Boolean active
) {
}
