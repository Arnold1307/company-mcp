package de.papplic.ccr.portal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * Request body for {@code POST /api/v1/items/{itemId}/versions}.
 */
@Data
public class CreateVersionRequest {

    @NotBlank(message = "versionNumber is required")
    private String versionNumber;

    @NotNull(message = "contentType is required")
    @Pattern(regexp = "^(TOOL_DEFINITION|PROMPT_TEMPLATE|RESOURCE_TEXT|SKILL_MARKDOWN)$",
            message = "contentType must be one of TOOL_DEFINITION, PROMPT_TEMPLATE, RESOURCE_TEXT, SKILL_MARKDOWN")
    private String contentType;

    @NotBlank(message = "content is required")
    private String content;
}
