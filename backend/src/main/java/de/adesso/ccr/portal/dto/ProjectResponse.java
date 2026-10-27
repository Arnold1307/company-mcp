package de.adesso.ccr.portal.dto;

import de.adesso.ccr.iam.Project;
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
