package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.*;
import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/settings/ai")
@RequiredArgsConstructor
public class AiSettingsController {

    private final AiRouteService routes;
    private final AiProperties props;
    private final ModelRegistry registry;
    private final AiBudgetService budget;
    private final RBACAuthorizer rbac;

    @GetMapping
    public AiSettingsDto settings(@AuthenticationPrincipal TprPrincipal principal) {
        rbac.requirePlatformAdmin(principal);
        List<AiRouteDto> r = Arrays.stream(AiPurpose.values())
                .map(p -> toDto(p, routes.route(principal.tenantId(), p)))
                .toList();
        List<AiProviderDto> providers = props.providers().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new AiProviderDto(
                        e.getKey(),
                        e.getValue().type().name(),
                        e.getValue().dataBoundary().name(),
                        e.getValue().dataBoundary().within(props.maxDataBoundary()),
                        e.getValue().apiKey() != null && !e.getValue().apiKey().isBlank()))
                .toList();
        return new AiSettingsDto(
                r,
                providers,
                props.maxDataBoundary().name(),
                props.budget().dailyTotalEur(),
                props.budget().dailyPerUserEur(),
                budget.spentToday(principal.tenantId(), null));
    }

    @PutMapping("/routes/{purpose}")
    public AiRouteDto update(@AuthenticationPrincipal TprPrincipal principal,
                             @PathVariable AiPurpose purpose,
                             @RequestBody AiRouteDto body) {
        rbac.requirePlatformAdmin(principal);
        return toDto(purpose, routes.update(principal.tenantId(), principal.userId(), purpose, body));
    }

    @PostMapping("/test")
    public AiTestResultDto test(@AuthenticationPrincipal TprPrincipal principal,
                                @Valid @RequestBody AiTestRequest body) {
        rbac.requirePlatformAdmin(principal);
        long start = System.nanoTime();
        AiPurpose purpose;
        try {
            purpose = AiPurpose.valueOf(body.purpose());
        } catch (IllegalArgumentException e) {
            throw new BadInputException("VALIDATION_FAILED", "Unbekannter Zweck „" + body.purpose() + "“.");
        }
        registry.provider(body.provider());
        try {
            if (purpose == AiPurpose.EMBEDDING) {
                registry.embedding(body.provider(), body.model(), 20).embed("Verbindungstest");
            } else {
                var params = new ResolvedRoute(body.provider(), body.model(), 0.0, 50, 20, null, null);
                String model = "script".equals(body.provider()) ? "ping" : body.model();
                ChatClient.create(registry.chat(body.provider(), model, params)).prompt()
                        .user("Antworte nur mit {\"ok\":true}").call().content();
            }
            return new AiTestResultDto(true, (System.nanoTime() - start) / 1_000_000, "Verbindung erfolgreich.");
        } catch (RuntimeException e) {
            return new AiTestResultDto(false, (System.nanoTime() - start) / 1_000_000,
                    "Keine Verbindung: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static AiRouteDto toDto(AiPurpose p, ResolvedRoute r) {
        return new AiRouteDto(p.name(), r.provider(), r.model(), r.temperature(), r.maxTokens(), r.timeoutSeconds(),
                r.fallbackProvider(), r.fallbackModel());
    }
}
