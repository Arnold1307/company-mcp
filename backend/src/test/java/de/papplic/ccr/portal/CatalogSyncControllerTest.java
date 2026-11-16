package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.portal.dto.KanonSyncResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.servlet.client.MockMvcWebTestClient;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CatalogSyncControllerTest {

    private static final String TOKEN = "catalog-controller-token";
    private static final String UNAUTHORIZED = "Dienst-Token fehlt oder ist ungültig.";

    private CatalogSyncService syncService;

    @BeforeEach
    void setUp() {
        syncService = mock(CatalogSyncService.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void blankConfiguredTokenRejectsBothSyncRoutes(String configured) {
        WebTestClient client = client(configured);
        for (String uri : new String[] {"/api/v1/catalog/sync", "/api/v1/items/sync-from-kanon"}) {
            client.post().uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(ServiceTokenGuard.HEADER, TOKEN)
                    .bodyValue(payload("blank-token-skill"))
                    .exchange()
                    .expectStatus().isUnauthorized()
                    .expectBody(String.class)
                    .isEqualTo(UNAUTHORIZED);
        }
        verifyNoInteractions(syncService);
    }

    @Test
    void missingOrWrongTokenDoesNotCallSync() {
        WebTestClient client = client(TOKEN);
        client.post().uri("/api/v1/catalog/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload("missing-token-skill"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        client.post().uri("/api/v1/items/sync-from-kanon")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, TOKEN + "x")
                .bodyValue(payload("wrong-token-skill"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .isEqualTo(UNAUTHORIZED);
        verifyNoInteractions(syncService);
    }

    @Test
    void matchingTokenCallsSync() {
        when(syncService.syncFromKanon(any())).thenReturn(new KanonSyncResponse(
                true,
                UUID.fromString("22222222-2222-4222-8222-222222222222"),
                UUID.fromString("33333333-3333-4333-8333-333333333333"),
                "published-skill",
                "1.0.0",
                "PUBLISHED",
                "Skill successfully synchronized from KANON"));
        WebTestClient client = client(TOKEN);

        client.post().uri("/api/v1/catalog/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, TOKEN)
                .bodyValue(payload("published-skill"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.status").isEqualTo("PUBLISHED");

        verify(syncService).syncFromKanon(any());
    }

    private WebTestClient client(String configuredToken) {
        CatalogSyncController controller = new CatalogSyncController(
                syncService, new ServiceTokenGuard(configuredToken));
        return MockMvcWebTestClient.bindToController(controller).build();
    }

    private static String payload(String skillName) {
        return """
                {
                    "skillName": "%s",
                    "version": "1.0.0",
                    "content": "# skill",
                    "itemType": "RESOURCE",
                    "scopeType": "TENANT",
                    "sha256": "e77a53af658753c84228974d9286de863f7d4c667f576dc7f33dae1177718679"
                }
                """.formatted(skillName);
    }
}
