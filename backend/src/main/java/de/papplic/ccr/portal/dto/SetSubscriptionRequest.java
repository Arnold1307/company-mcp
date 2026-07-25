package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request body for {@code PUT /api/v1/items/{itemId}/subscription}.
 */
@Data
public class SetSubscriptionRequest {

    @NotNull(message = "optedIn is required")
    private Boolean optedIn;
}
