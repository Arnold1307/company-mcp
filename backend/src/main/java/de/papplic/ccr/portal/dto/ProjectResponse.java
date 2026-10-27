package de.papplic.ccr.portal.dto;

import de.papplic.ccr.iam.Project;
import java.time.Instant;
import java.util.UUID;

public record ProjectResponse(UUID id, String slug, String name, Instant createdAt) {
    public static ProjectResponse from(Project project) {
        return new ProjectResponse(
                project.getId(),
                project.getSlug(),
                project.getName(),
                project.getCreatedAt()
        );
    }
}
