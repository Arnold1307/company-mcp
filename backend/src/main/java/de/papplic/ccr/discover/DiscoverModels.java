package de.papplic.ccr.discover;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public final class DiscoverModels {

    private DiscoverModels() {}

    public record AddRepoRequest(
            @NotBlank @Pattern(regexp = "[\\w.\\-]+(/[\\w.\\-]+)+") String fullName,
            @NotBlank String displayName,
            String description
    ) {}

    public record DiscoverRepoResponse(
            UUID id,
            String fullName,
            String displayName,
            String description,
            boolean curated,
            boolean isFavorite
    ) {}

    public record RemoteSkillResponse(String path, String name, boolean isFavorite) {}

    public record FavoriteSkillRequest(
            @NotNull UUID repoId,
            @NotBlank String skillPath,
            @NotBlank String title
    ) {}

    public record FavoriteSkillResponse(UUID id, UUID repoId, String skillPath, String title) {}

    public record ImportSkillRequest(
            @NotNull UUID repoId,
            @NotBlank String skillPath,
            @NotNull UUID categoryId,
            UUID scopeId
    ) {}
}
