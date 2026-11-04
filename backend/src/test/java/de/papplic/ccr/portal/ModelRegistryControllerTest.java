package de.papplic.ccr.portal;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComparisonService;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.scheduler.Schedulers;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ModelRegistryControllerTest {

    private static final String TOKEN = "model-registry-boundary-token";
    private static final String SKILL_HASH = "a".repeat(64);
    private static final String UNAUTHORIZED = "Dienst-Token fehlt oder ist ungültig.";

    private ModelRegistryService registry;
    private ModelComparisonService comparisons;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        registry = mock(ModelRegistryService.class);
        comparisons = mock(ModelComparisonService.class);
        client = WebTestClient.bindToController(
                new ModelRegistryController(registry, Schedulers.immediate()),
                new ModelComparisonController(comparisons, new ServiceTokenGuard(TOKEN))
        ).build();
    }

    @Test
    void approvedAndCheckRespondWithoutServiceToken() {
        when(registry.getApprovedModelsForClassification(null)).thenReturn(List.of(approvedModel()));
        when(registry.checkCompliance("ollama/llama3", DataClassification.INTERNAL)).thenReturn(compliance());

        client.get().uri("/api/v1/models/approved")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].modelId").isEqualTo("ollama/llama3");

        client.get().uri("/api/v1/models/check?model=ollama/llama3")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.approved").isEqualTo(true)
                .jsonPath("$.modelId").isEqualTo("ollama/llama3");

        verify(registry).getApprovedModelsForClassification(null);
        verify(registry).checkCompliance("ollama/llama3", DataClassification.INTERNAL);
        verifyNoInteractions(comparisons);
    }

    @Test
    void comparisonsStayUnauthorizedWhenTokenMissingOrWrong() {
        client.get().uri("/api/v1/models/comparisons")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);

        client.get().uri("/api/v1/models/comparisons")
                .header(ServiceTokenGuard.HEADER, "wrong-model-registry-token")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        client.post().uri("/api/v1/models/comparisons")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, TOKEN + "x")
                .bodyValue(comparisonJson())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);

        verifyNoInteractions(comparisons);
    }

    private static ApprovedModel approvedModel() {
        return new ApprovedModel(
                "ollama/llama3",
                "Llama 3",
                "Ollama",
                DataClassification.RESTRICTED,
                "local",
                "local model",
                true);
    }

    private static ModelComplianceResult compliance() {
        return new ModelComplianceResult(
                true,
                "ollama/llama3",
                DataClassification.INTERNAL,
                DataClassification.RESTRICTED,
                "Modell ist für INTERNAL freigegeben.");
    }

    private static String comparisonJson() {
        return """
                {
                    "modelId": "ollama/llama3",
                    "modelVersion": "3.1",
                    "dataClassification": "RESTRICTED",
                    "datasetVersion": "eval.v1",
                    "skillHash": "%s",
                    "qualityScore": 1.0,
                    "costEur": 0.0
                }
                """.formatted(SKILL_HASH);
    }
}
