package de.papplic.ccr.eval;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@ConfigurationProperties(prefix = "eval")
public record EvalProperties(List<EvalModelRef> models) {

    public EvalProperties {
        if (models == null) models = List.of();
    }

    public enum EvalProvider {
        SCRIPT, ANTHROPIC, OPENAI
    }

    public record EvalModelRef(@NotNull EvalProvider provider, @NotBlank String model, String label) {}

    public record SkillVariant(@NotBlank String label, @NotBlank String markdown) {}

    public record EvalCaseDef(
            @NotBlank String name,
            @NotBlank String prompt,
            List<String> mustContain,
            List<String> mustNotContain
    ) {}

    public record EvalRunRequest(
            @NotEmpty @Valid List<SkillVariant> skills,
            @NotEmpty @Valid List<EvalModelRef> models,
            @NotEmpty @Valid List<EvalCaseDef> cases
    ) {}

    public record CellResult(
            String skill,
            EvalProvider provider,
            String model,
            String caseName,
            boolean passed,
            List<String> failedChecks,
            String output,
            long latencyMs,
            String error
    ) {}

    public record Summary(
            String skill,
            EvalProvider provider,
            String model,
            int passed,
            int total,
            int passRate,
            long avgLatencyMs
    ) {}

    public record EvalRunResponse(List<CellResult> cells, List<Summary> summary) {}

    public record EvalRunListItem(UUID id, Instant createdAt, List<Summary> summary) {}
}
