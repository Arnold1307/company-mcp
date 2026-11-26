package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.AiRouteDto;
import de.papplic.ccr.ai.AiModels.AiSettingsDto;
import de.papplic.ccr.ai.AiModels.AiTestRequest;
import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.gateway.AliasRegistryService;
import de.papplic.ccr.iam.TprPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Mit Gateway-Token bietet die Admin-API Aliase an und speichert den Anbieter nur noch als Transport. */
class AiSettingsControllerTest {

    private static final UUID TENANT = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private static final UUID USER = UUID.fromString("b1b1b1b1-0000-4000-8000-000000000002");

    private AiRouteService routes;
    private ModelRegistry registry;
    private AiBudgetService budget;
    private AliasRegistryService aliasRegistry;
    private AiProperties props;
    private TprPrincipal principal;

    @BeforeEach
    void setUp() {
        routes = mock(AiRouteService.class);
        registry = mock(ModelRegistry.class);
        budget = mock(AiBudgetService.class);
        aliasRegistry = mock(AliasRegistryService.class);
        props = new AiProperties(
                DataBoundary.EXTERNAL,
                new AiProperties.Budget(new BigDecimal("20"), new BigDecimal("2")),
                Map.of(
                        "script", new AiProperties.Provider(ProviderType.SCRIPT, null, null, DataBoundary.LOCAL, Map.of()),
                        "openai", new AiProperties.Provider(ProviderType.OPENAI_COMPATIBLE, "https://api.openai.com/v1", "k", DataBoundary.EXTERNAL, Map.of()),
                        "anthropic", new AiProperties.Provider(ProviderType.ANTHROPIC, null, "k", DataBoundary.EXTERNAL, Map.of())),
                Map.of());
        principal = new TprPrincipal(USER, TENANT, "admin", List.of(), Map.of());
        when(routes.route(any(), any())).thenReturn(new ResolvedRoute("script", "draft", 0.2, 1000, 30, null, null));
        when(budget.spentToday(any(), any())).thenReturn(BigDecimal.ZERO);
        when(aliasRegistry.listAliasNames(TENANT)).thenReturn(List.of("gruendlich", "standard"));
        when(registry.provider(any())).thenAnswer(invocation -> props.providers().get(invocation.getArgument(0)));
        when(registry.chat(eq("script"), eq("ping"), any())).thenReturn(new ScriptChatModel("ping"));
    }

    @Test
    void gatewaySettingsOfferAliasesAndATransportProvider() {
        AiSettingsDto settings = controller(true).settings(principal);

        assertThat(settings.gateway()).isTrue();
        assertThat(settings.aliases()).containsExactly("embedding", "gruendlich", "standard");
        assertThat(settings.gatewayProvider()).isEqualTo("openai");
        assertThat(settings.providers()).extracting(AiModels.AiProviderDto::name)
                .contains("script", "openai", "anthropic");
    }

    @Test
    void withoutTokenTheProviderListStaysAndAliasesAreNotLoaded() {
        AiSettingsDto settings = controller(false).settings(principal);

        assertThat(settings.gateway()).isFalse();
        assertThat(settings.aliases()).isEmpty();
        assertThat(settings.gatewayProvider()).isNull();
        verify(aliasRegistry, never()).listAliasNames(any());
    }

    @Test
    void savingAnAliasRewritesTheProviderToTheTransport() {
        when(routes.update(eq(TENANT), eq(USER), eq(AiPurpose.DRAFT), any())).thenAnswer(invocation -> {
            AiRouteDto dto = invocation.getArgument(3);
            return new ResolvedRoute(dto.provider(), dto.model(), dto.temperature(), dto.maxTokens(),
                    dto.timeoutSeconds(), dto.fallbackProvider(), dto.fallbackModel());
        });

        AiRouteDto saved = controller(true).update(principal, AiPurpose.DRAFT,
                new AiRouteDto("DRAFT", "script", "standard", 0.2, 1000, 30, null, null));

        assertThat(saved.provider()).isEqualTo("openai");
        assertThat(saved.model()).isEqualTo("standard");
    }

    @Test
    void savingANonAliasKeepsTheChosenProvider() {
        when(routes.update(eq(TENANT), eq(USER), eq(AiPurpose.DRAFT), any())).thenAnswer(invocation -> {
            AiRouteDto dto = invocation.getArgument(3);
            return new ResolvedRoute(dto.provider(), dto.model(), dto.temperature(), dto.maxTokens(),
                    dto.timeoutSeconds(), dto.fallbackProvider(), dto.fallbackModel());
        });

        AiRouteDto saved = controller(true).update(principal, AiPurpose.DRAFT,
                new AiRouteDto("DRAFT", "script", "draft", 0.2, 1000, 30, null, null));

        assertThat(saved.provider()).isEqualTo("script");
        assertThat(saved.model()).isEqualTo("draft");
    }

    @Test
    void scriptConnectionTestStaysLocal() {
        var result = controller(false).test(principal, new AiTestRequest("DRAFT", "script", "draft"));

        assertThat(result.ok()).isTrue();
        assertThat(result.message()).isEqualTo("Verbindung erfolgreich.");
        verify(registry).chat(eq("script"), eq("ping"), any());
    }

    private AiSettingsController controller(boolean gateway) {
        InternalAiGatewayProperties gatewayProperties = new InternalAiGatewayProperties();
        if (gateway) {
            gatewayProperties.setToken("service-token");
            gatewayProperties.setTenantId(TENANT.toString());
            gatewayProperties.setBaseUrl("http://127.0.0.1:9/llm");
        }
        return new AiSettingsController(
                routes, props, registry, budget, mock(RBACAuthorizer.class), gatewayProperties, aliasRegistry);
    }
}
