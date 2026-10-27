package de.papplic.ccr.portal.dto;

import de.papplic.ccr.iam.Project;

import java.time.Instant;
import java.util.UUID;

public record ProjectResponse(UUID id, String slug, String name, Instant createdAt) {

    public static ProjectResponse from(Project p) {
        return new ProjectResponse(p.getId(), p.getSlug(), p.getName(), p.getCreatedAt());
    }
}
