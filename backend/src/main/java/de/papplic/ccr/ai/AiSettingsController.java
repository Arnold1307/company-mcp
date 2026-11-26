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

import de.papplic.ccr.gateway.AliasRegistryService;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/settings/ai")
@RequiredArgsConstructor
public class AiSettingsController {

    private final AiRouteService routes;
    private final AiProperties props;
    private final ModelRegistry registry;
    private final AiBudgetService budget;
    private final RBACAuthorizer rbac;
    private final InternalAiGatewayProperties gatewayProperties;
    private final AliasRegistryService aliasRegistry;

    private static final List<String> GATEWAY_PROVIDER_PREFERENCE =
            List.of("openai", "openrouter", "ollama", "lmstudio", "lemonade", "anthropic");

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
        boolean gateway = gatewayProperties.isGateway();
        List<String> aliases = gateway ? aliasNames(principal.tenantId()) : List.of();
        return new AiSettingsDto(
                r,
                providers,
                props.maxDataBoundary().name(),
                props.budget().dailyTotalEur(),
                props.budget().dailyPerUserEur(),
                budget.spentToday(principal.tenantId(), null),
                gateway,
                aliases,
                gateway ? gatewayProvider() : null);
    }

    @PutMapping("/routes/{purpose}")
    public AiRouteDto update(@AuthenticationPrincipal TprPrincipal principal,
                             @PathVariable AiPurpose purpose,
                             @RequestBody AiRouteDto body) {
        rbac.requirePlatformAdmin(principal);
        return toDto(purpose, routes.update(principal.tenantId(), principal.userId(), purpose,
                gatewayRoute(principal, body)));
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
        AiRouteDto route = gatewayRoute(principal, new AiRouteDto(
                body.purpose(), body.provider(), body.model(), null, null, null, null, null));
        registry.provider(route.provider());
        try {
            if (purpose == AiPurpose.EMBEDDING) {
                registry.embedding(route.provider(), route.model(), 20).embed("Verbindungstest");
            } else {
                var params = new ResolvedRoute(route.provider(), route.model(), 0.0, 50, 20, null, null);
                String model = "script".equals(route.provider()) ? "ping" : route.model();
                ChatClient.create(registry.chat(route.provider(), model, params)).prompt()
                        .user("Antworte nur mit {\"ok\":true}").call().content();
            }
            return new AiTestResultDto(true, (System.nanoTime() - start) / 1_000_000, "Verbindung erfolgreich.");
        } catch (RuntimeException e) {
            return new AiTestResultDto(false, (System.nanoTime() - start) / 1_000_000,
                    "Keine Verbindung: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    /**
     * Im Gateway-Modus ist ein bekannter Alias der Modellname. Der gespeicherte Anbieter
     * ist nur noch der Transport und bleibt aus der Oberfläche.
     */
    private AiRouteDto gatewayRoute(TprPrincipal principal, AiRouteDto body) {
        if (!gatewayProperties.isGateway() || body.model() == null || body.model().isBlank()) {
            return body;
        }
        String model = body.model().trim().toLowerCase(Locale.ROOT);
        if (!aliasNames(principal.tenantId()).contains(model)) {
            return body;
        }
        String provider = gatewayProvider();
        if (provider == null) {
            return body;
        }
        return new AiRouteDto(body.purpose(), provider, model, body.temperature(), body.maxTokens(),
                body.timeoutSeconds(), body.fallbackProvider(), body.fallbackModel());
    }

    private List<String> aliasNames(UUID tenantId) {
        Set<String> names = new TreeSet<>();
        List<String> stored = aliasRegistry.listAliasNames(tenantId);
        if (stored != null) for (String name : stored) {
            if (name != null && !name.isBlank()) {
                names.add(name.trim().toLowerCase(Locale.ROOT));
            }
        }
        String configured = gatewayProperties.getAlias();
        names.add(configured == null || configured.isBlank() ? "standard" : configured.trim().toLowerCase(Locale.ROOT));
        names.add("embedding");
        return List.copyOf(names);
    }

    private String gatewayProvider() {
        for (String name : GATEWAY_PROVIDER_PREFERENCE) {
            if (usable(props.providers().get(name))) {
                return name;
            }
        }
        return props.providers().entrySet().stream()
                .filter(e -> usable(e.getValue()))
                .map(Map.Entry::getKey)
                .sorted()
                .findFirst()
                .orElse(null);
    }

    private boolean usable(AiProperties.Provider provider) {
        return provider != null
                && provider.type() != ProviderType.SCRIPT
                && provider.type() != ProviderType.GOOGLE_GENAI
                && provider.dataBoundary().within(props.maxDataBoundary());
    }

    private static AiRouteDto toDto(AiPurpose p, ResolvedRoute r) {
        return new AiRouteDto(p.name(), r.provider(), r.model(), r.temperature(), r.maxTokens(), r.timeoutSeconds(),
                r.fallbackProvider(), r.fallbackModel());
    }
}
