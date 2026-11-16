package de.papplic.ccr.portal;

import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComparison;
import de.papplic.ccr.models.ModelComparisonService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.servlet.client.MockMvcWebTestClient;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ModelComparisonControllerTest {

    private static final String TOKEN = "comparison-controller-token";
    private static final String SKILL_HASH = "a".repeat(64);
    private static final String UNAUTHORIZED = "Dienst-Token fehlt oder ist ungültig.";

    private ModelComparisonService service;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(ModelComparisonService.class);
        client = client(TOKEN);
    }

    @Test
    void postWithoutTokenIs401AndDoesNotCallService() {
        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        verifyNoInteractions(service);
    }

    @Test
    void getWithoutTokenIs401AndDoesNotCallService() {
        client.get().uri("/api/v1/models/comparisons?tenantId=" + TestSeeds.TENANT_PAPPLIC)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        verifyNoInteractions(service);
    }

    @Test
    void postWithWrongTokenIs401AndDoesNotCallService() {
        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "wrong-comparison-token")
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        verifyNoInteractions(service);
    }

    @Test
    void differentLengthTokenDoesNotCallService() {
        client.get().uri("/api/v1/models/comparisons?tenantId=" + TestSeeds.TENANT_PAPPLIC)
                .header(ServiceTokenGuard.HEADER, TOKEN.substring(0, TOKEN.length() - 1))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, TOKEN + "x")
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized();
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void blankConfiguredTokenRejectsBothRoutes(String configured) {
        WebTestClient closed = client(configured);
        closed.get().uri("/api/v1/models/comparisons?tenantId=" + TestSeeds.TENANT_PAPPLIC)
                .header(ServiceTokenGuard.HEADER, TOKEN)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        closed.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, configured == null ? TOKEN : configured)
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        verifyNoInteractions(service);
    }

    @Test
    void postWithTokenCallsRecord() {
        ModelComparison stored = storedComparison();
        when(service.record(any(), any(), any(), any(), any(), any(), anyDouble(), anyDouble())).thenReturn(stored);

        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, TOKEN)
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelId").isEqualTo("ollama/llama3")
                .jsonPath("$.skillHash").isEqualTo(SKILL_HASH);

        verify(service).record(TestSeeds.TENANT_PAPPLIC, "ollama/llama3", "3.1", "RESTRICTED", "eval.v1", SKILL_HASH, 1.0, 0.0);
        verify(service, never()).list(any());
    }

    @Test
    void getWithTokenCallsList() {
        when(service.list(TestSeeds.TENANT_PAPPLIC)).thenReturn(List.of(storedComparison()));

        client.get().uri("/api/v1/models/comparisons?tenantId=" + TestSeeds.TENANT_PAPPLIC)
                .header(ServiceTokenGuard.HEADER, TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].modelId").isEqualTo("ollama/llama3")
                .jsonPath("$[0].costEur").isEqualTo(0.0);

        verify(service).list(TestSeeds.TENANT_PAPPLIC);
        verify(service, never()).record(any(), any(), any(), any(), any(), any(), anyDouble(), anyDouble());
    }

    private WebTestClient client(String configuredToken) {
        ModelComparisonController controller = new ModelComparisonController(
                service, new ServiceTokenGuard(configuredToken));
        return MockMvcWebTestClient.bindToController(controller).build();
    }

    private static ModelComparison storedComparison() {
        return new ModelComparison(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                "ollama/llama3",
                "3.1",
                DataClassification.RESTRICTED,
                "eval.v1",
                SKILL_HASH,
                1.0,
                0.0,
                Instant.parse("2026-11-04T12:00:00Z"));
    }

    private static String comparisonJson() {
        return """
                {
                    "tenantId": "%s",
                    "modelId": "ollama/llama3",
                    "modelVersion": "3.1",
                    "dataClassification": "RESTRICTED",
                    "datasetVersion": "eval.v1",
                    "skillHash": "%s",
                    "qualityScore": 1.0,
                    "costEur": 0.0
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC, SKILL_HASH);
    }
}
