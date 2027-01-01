package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.LineDiff;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SkillCatalogModels {

    private SkillCatalogModels() {}

    public record SkillCardDto(
            UUID id,
            String name,
            String title,
            String description,
            String category,
            String categoryLabel,
            String scopeLevel,
            String scopeKey,
            String scopeName,
            UUID ownerTeamId,
            String ownerTeamName,
            String latestVersion,
            String status,
            boolean verified,
            boolean locked,
            int qualityScore,
            double ratingAvg,
            int ratingCount,
            long activations,
            long likeCount,
            boolean likedByMe,
            boolean watchedByMe,
            List<String> platforms,
            List<String> roles,
            Instant updatedAt
    ) {}

    public record SkillPageDto(List<SkillCardDto> items, long total, int page, int size, String sort) {}

    public record CategoryCountDto(String key, String label, long count, boolean chip) {}

    public record FacetsDto(long total, List<CategoryCountDto> categories) {}

    public record TrendDto(UUID skillId, String name, String title, double growthPercent) {}

    public record VersionSummaryDto(
            UUID id,
            String version,
            int versionNumber,
            String channel,
            String state,
            String title,
            String description,
            String changelog,
            String contentSha256,
            int securityScore,
            String securityFindings,
            List<String> platforms,
            Instant publishedAt,
            String publishedBy
    ) {}

    public record FileDto(UUID id, String path, String mediaType, String description, long sizeBytes) {}

    public record FileContentDto(String path, String mediaType, String content) {}

    public record FileDiffDto(String path, String status, List<LineDiff.Line> lines) {}

    public record DiffDto(String from, String to, List<FileDiffDto> files) {}

    public record CommentDto(UUID id, UUID userId, String authorName, String authorAvatarColor, String content, Instant createdAt) {}

    public record CreateCommentRequest(@NotBlank @Size(max = 4000) String content) {}

    public record RatingDto(UUID id, int stars, String comment, String author, String team, String version, Instant createdAt, boolean mine) {}

    public record RatingPageDto(List<RatingDto> items, long total) {}

    public record RatingSummaryDto(double average, long count, int pct5, int pct4, int pct3, int pct2OrLess, RatingDto featured) {}

    public record RateRequest(@Min(1) @Max(5) int stars, @Size(max = 2000) String comment, boolean anonymous, String version) {}

    public record IssueRequest(@NotBlank @Size(max = 2000) String text) {}

    public record SkillDetailDto(
            UUID id,
            String name,
            String title,
            String description,
            String contentMarkdown,
            String category,
            String categoryLabel,
            UUID categoryId,
            UUID scopeId,
            String scopeLevel,
            String scopeKey,
            String scopeName,
            UUID ownerTeamId,
            String ownerTeamName,
            String status,
            boolean verified,
            boolean locked,
            int qualityScore,
            double ratingAvg,
            int ratingCount,
            long likeCount,
            boolean likedByMe,
            boolean watchedByMe,
            String selectedVersion,
            List<VersionSummaryDto> versions,
            List<FileContentDto> files,
            List<String> platforms,
            List<String> roles,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record SkillFileInput(@NotBlank String fileName, String fileDescription, @NotBlank String fileContent) {}

    public record CreateSkillRequest(
            @NotNull UUID categoryId,
            UUID scopeId,
            @NotBlank String name,
            String title,
            String description,
            @NotBlank String contentMarkdown,
            List<SkillFileInput> files
    ) {}

    /**
     * Result of bringing a new skill into the catalog: either published (personal scope, {@code skillId} set) or
     * waiting for the approval of a second person (shared scope, submission fields set).
     */
    public record SkillPublicationDto(
            String name,
            boolean published,
            UUID skillId,
            UUID submissionId,
            String submissionKey,
            String submissionState
    ) {
        public static SkillPublicationDto published(UUID skillId, String name) {
            return new SkillPublicationDto(name, true, skillId, null, null, null);
        }
    }

    public record SearchIndexStatusDto(String modelKey, long totalPublishedVersions, long indexedVersions) {}

    public record SkillDraftRequest(String titleHint, @NotBlank String rawNotes, String formatStyle) {}

    public record SkillDraftFileResponse(String fileName, String fileDescription, String fileContent) {}

    public record SkillDraftResponse(String title, String description, String contentMarkdown, List<SkillDraftFileResponse> files) {}

    public record WeeklyPointDto(java.time.LocalDate weekStart, long activations, long installs) {}

    public record UsageSeriesDto(long totalActivations, List<WeeklyPointDto> weekly) {}

    public record SearchCriteria(
            String q,
            String category,
            List<String> roles,
            List<String> levels,
            Double minRating,
            String platform,
            Boolean verified,
            String sort,
            int page,
            int size
    ) {
        public SearchCriteria {
            q = (q == null || q.isBlank()) ? null : q.trim();
            roles = roles == null ? List.of() : List.copyOf(roles);
            levels = levels == null ? List.of() : List.copyOf(levels);
            sort = (sort == null || sort.isBlank()) ? "popular" : sort.trim();
            page = Math.max(0, page);
            size = Math.min(Math.max(1, size), 100);
        }

        public SearchCriteria withoutCategory() {
            return new SearchCriteria(q, null, roles, levels, minRating, platform, verified, sort, page, size);
        }
    }

    public record SkillRef(
            UUID id,
            UUID tenantId,
            String name,
            UUID scopeId,
            String scopeLevel,
            String scopeKey,
            String scopeName,
            UUID categoryId,
            String categoryKey,
            String categoryLabel,
            UUID ownerTeamId,
            UUID tprItemId,
            String status,
            UUID replacedBySkillId,
            boolean locked,
            boolean verified,
            int qualityScore,
            double ratingAvg,
            int ratingCount,
            List<String> roles,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record VersionRef(
            UUID id,
            UUID skillId,
            String version,
            int versionNumber,
            String channel,
            String state,
            String title,
            String description,
            String contentMarkdown,
            String frontmatterJson,
            String changelog,
            String contentSha256,
            String bundleRef,
            List<String> platforms,
            int securityScore,
            String securityFindings,
            UUID submissionId,
            UUID tprVersionId,
            UUID publishedBy,
            String publishedByName,
            Instant publishedAt
    ) {}

    public record SkillFileRef(String path, String mediaType, String description, long sizeBytes, String content) {}

    public record PublishVersionCmd(
            UUID tenantId,
            UUID skillId,
            String version,
            String title,
            String description,
            String contentMarkdown,
            String frontmatterJson,
            String changelog,
            String contentSha256,
            String bundleRef,
            List<String> platforms,
            UUID submissionId,
            UUID publishedBy,
            List<SkillFileRef> files
    ) {}
}
