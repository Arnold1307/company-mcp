package de.papplic.ccr.ruleproposal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RuleProposalModels {

    private RuleProposalModels() {}

    public record RuleProposalResponse(
            UUID id,
            String sourceSystem,
            String sourceId,
            UUID targetTeamId,
            String targetTeamName,
            UUID targetCategoryId,
            String title,
            String description,
            String contentMarkdown,
            String suggestedSlug,
            String state,
            String dismissedReason,
            UUID acceptedSkillId,
            UUID acceptedSubmissionId,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record RuleProposalExampleDto(
            String project,
            String commit_sha,
            String finding_id,
            String title,
            String category,
            String severity
    ) {}

    public record RuleProposalDto(
            Integer proposal_version,
            String status,
            Boolean requires_human_approval,
            String target,
            String rule_id,
            String title,
            String summary,
            Integer occurrence_count,
            Integer distinct_project_count,
            List<RuleProposalExampleDto> examples
    ) {}

    public record RuleProposalsPayload(
            Integer schema_version,
            List<RuleProposalDto> proposals,
            Integer proposal_version,
            String status,
            Boolean requires_human_approval,
            String target,
            String rule_id,
            String title,
            String summary,
            Integer occurrence_count,
            Integer distinct_project_count,
            List<RuleProposalExampleDto> examples,
            String sourceSystem,
            String sourceId,
            UUID targetTeamId,
            UUID targetCategoryId,
            String contentMarkdown,
            String suggestedSlug
    ) {
        public List<RuleProposalDto> resolveProposals() {
            if (proposals != null && !proposals.isEmpty()) {
                return proposals;
            }
            if (rule_id != null && !rule_id.isBlank()) {
                return List.of(new RuleProposalDto(
                        proposal_version != null ? proposal_version : 1,
                        status != null ? status : "draft",
                        requires_human_approval,
                        target != null ? target : "company-mcp",
                        rule_id,
                        title,
                        summary,
                        occurrence_count != null ? occurrence_count : 1,
                        distinct_project_count,
                        examples != null ? examples : List.of()
                ));
            }
            return List.of();
        }
    }

    public record AcceptProposalRequest(
            UUID categoryId,
            UUID scopeId,
            String slug,
            String title,
            String description,
            Long expectedVersion
    ) {}

    public record DismissProposalRequest(
            String reason,
            Long expectedVersion
    ) {}
}
