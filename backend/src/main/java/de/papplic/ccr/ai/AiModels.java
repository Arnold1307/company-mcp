package de.papplic.ccr.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class AiModels {

    private AiModels() {}

    public record AiFinding(
            @NotBlank @Pattern(regexp = "INFO|LOW|MEDIUM|HIGH|CRITICAL") String severity,
            @NotBlank String rule,
            String path,
            Integer line,
            @NotBlank String message,
            String suggestion
    ) {}

    public record DraftRequest(UUID tenantId, UUID actorId, String name, String role, String category, String description, String example) {}

    public record SkillDraft(@NotBlank String skillMd, @NotBlank String changelog) {}

    public record ReviewRequest(UUID tenantId, UUID actorId, String skillName, Map<String, String> files, Map<String, String> baseFiles) {}

    public record ReviewResult(
            @NotNull List<@Valid AiFinding> findings,
            @NotNull String summary,
            @Min(0) @Max(100) int descriptionQuality
    ) {}

    public record SemverRequest(UUID tenantId, UUID actorId, String baseVersion, String declaredVersion, String diff) {}

    public record SemverAssessment(
            @NotNull @Pattern(regexp = "MAJOR|MINOR|PATCH") String expected,
            @NotNull List<String> reasons
    ) {}

    public record Embedding(String modelKey, float[] vector) {}

    public record ResolvedRoute(
            String provider,
            String model,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            String fallbackProvider,
            String fallbackModel
    ) {
        public boolean hasFallback() {
            return fallbackProvider != null && !fallbackProvider.isBlank();
        }
    }

    public record AiProviderDto(String name, String type, String dataBoundary, boolean allowed, boolean keyConfigured) {}

    public record AiRouteDto(
            String purpose,
            String provider,
            String model,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            String fallbackProvider,
            String fallbackModel
    ) {}

    public record AiSettingsDto(
            List<AiRouteDto> routes,
            List<AiProviderDto> providers,
            String maxDataBoundary,
            java.math.BigDecimal dailyTotalEur,
            java.math.BigDecimal dailyPerUserEur,
            java.math.BigDecimal spentTodayEur,
            boolean gateway,
            List<String> aliases,
            String gatewayProvider
    ) {}

    public record AiTestRequest(@NotBlank String purpose, @NotBlank String provider, @NotBlank String model) {}

    public record AiTestResultDto(boolean ok, long latencyMs, String message) {}
}
