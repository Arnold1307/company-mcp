package de.papplic.ccr.personalskill;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PersonalSkillModels {

    private PersonalSkillModels() {}

    public record ChatMessageRequest(@NotBlank String message, List<ChatHistoryEntry> history) {
        public record ChatHistoryEntry(String role, String content) {}
    }

    public record ChatMessageResponse(String reply, boolean skillComplete, SkillDraft draft) {
        public record SkillDraft(String name, String description, String triggerContext, String contentMarkdown) {}
    }

    public record SavePersonalSkillRequest(
            @NotBlank String name,
            @NotBlank @Size(min = 10) String description,
            String triggerContext,
            @NotBlank String contentMarkdown
    ) {}

    public record PersonalSkillResponse(
            UUID id,
            String name,
            String description,
            String triggerContext,
            String contentMarkdown,
            String publishedCategoryName,
            UUID publishedCategoryId,
            String publishedSkillSlug,
            UUID submissionId,
            int currentVersionNumber,
            Integer activeVersionNumber,
            int latestVersionNumber,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record PersonalSkillVersionResponse(
            UUID id,
            UUID personalSkillId,
            int versionNumber,
            String name,
            String description,
            String triggerContext,
            String contentMarkdown,
            boolean isActive,
            boolean isLatest,
            Instant createdAt
    ) {}

    public record PublishToTeamRequest(
            @NotNull UUID categoryId,
            UUID scopeId,
            @NotBlank @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$", message = "Slug must be lowercase alphanumeric with hyphens") String slug,
            @NotBlank String title,
            @NotBlank String description
    ) {}

    public record SkillAuditRequest(
            @NotBlank(message = "Name is required") String name,
            @NotBlank(message = "Description is required") String description,
            String triggerContext,
            @NotBlank(message = "Content markdown is required") String contentMarkdown
    ) {}

    public record SkillAuditResponse(
            int score,
            String status,
            List<String> findings,
            String improvedContentMarkdown
    ) {}

    public record SkillTestRequest(
            String name,
            String description,
            String triggerContext,
            @NotBlank(message = "Content markdown is required") String contentMarkdown,
            @NotBlank(message = "Test prompt is required") String testPrompt
    ) {}

    public record SkillTestResponse(
            String simulatedOutput,
            boolean triggerDetected,
            boolean formatCompliant,
            int complianceScore,
            List<String> notes
    ) {}

    public record SkillBenchmarkRequest(
            String name,
            String description,
            String triggerContext,
            String contentMarkdown,
            List<String> customTestPrompts
    ) {}

    public record SkillBenchmarkResponse(
            int overallScore,
            int triggerAccuracyRate,
            int formatComplianceScore,
            String tokenEfficiencyRating,
            int estimatedTokenConsumption,
            List<TestCaseResult> testResults,
            List<String> recommendations
    ) {
        public record TestCaseResult(
                String scenarioTitle,
                String testPrompt,
                boolean triggerDetected,
                boolean formatCompliant,
                int score,
                String simulatedOutput,
                String note
        ) {}
    }
}
