package de.papplic.ccr.org;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrgModels {

    private OrgModels() {}

    public enum ScopeLevel { COMPANY, PROJECT, PERSONAL }

    public enum MembershipRole { MEMBER, MAINTAINER }

    public record TeamDto(UUID id, String name, String description, int memberCount, Instant createdAt) {}

    public record TeamMemberDto(UUID userId, String username, String displayName, String email, String jobTitle, String avatarColor) {}

    public record CreateTeamRequest(@NotBlank String name, String description) {}

    public record UpdateTeamRequest(@NotBlank String name, String description) {}

    public record AddTeamMemberRequest(@NotNull UUID userId) {}

    public record CategoryDto(UUID id, String key, String label, UUID ownerTeamId, String ownerTeamName, int sortOrder, boolean chip) {}

    public record CreateCategoryRequest(@NotBlank String key, @NotBlank String label, UUID ownerTeamId, Integer sortOrder, Boolean chip) {}

    public record ScopeDto(UUID id, ScopeLevel level, String key, String name, String mcpPath, UUID projectId, UUID ownerUserId) {}

    public record MeDto(
            UUID userId,
            UUID tenantId,
            String username,
            String displayName,
            String email,
            String jobTitle,
            String avatarColor,
            List<String> roles,
            List<TeamDto> teams,
            List<ScopeDto> scopes
    ) {}
}
