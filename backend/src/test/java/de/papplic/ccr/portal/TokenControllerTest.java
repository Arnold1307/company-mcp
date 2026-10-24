package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

/**
 * Covers ownership and input validation of the personal access token API.
 *
 * <p>Regression guard for an IDOR: {@code DELETE /api/v1/tokens/{id}} used to delete any
 * token by id. The application role owns {@code personal_access_token}, so RLS does not
 * apply to it, and the controller has to enforce ownership itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenControllerTest extends BaseIntegrationTest {

    /** Seeded PAT of alice (see V2__seed_testdata.sql). */
    private static final String ALICE_TOKEN_ID = "e5e5e5e5-0000-4000-8000-000000000001";

    @Autowired
    WebTestClient client;

    @Test
    void revoke_tokenOfAnotherUser_returns404_andKeepsToken() {
        // Bob must not be able to revoke Alice's token, and must learn nothing about whether it exists.
        client.delete().uri("/api/v1/tokens/" + ALICE_TOKEN_ID)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNotFound();

        // Alice's token is still valid afterwards.
        client.get().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void revoke_ownToken_returns204_andTokenStopsWorking() {
        Map<?, ?> created = client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .bodyValue(Map.of("name", "revoke-me"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();

        String tokenId = (String) created.get("id");
        String rawToken = (String) created.get("token");

        client.delete().uri("/api/v1/tokens/" + tokenId)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        client.get().uri("/api/v1/items")
                .header("Authorization", "Bearer " + rawToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void create_withoutName_returns400() {
        client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .bodyValue(Map.of("expiresAt", "2099-01-01T00:00:00Z"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void create_withBlankName_returns400() {
        client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .bodyValue(Map.of("name", "   "))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void create_withMalformedExpiresAt_returns400() {
        client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .bodyValue(Map.of("name", "bad-date", "expiresAt", "next tuesday"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void create_withValidExpiresAt_returns201() {
        client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .bodyValue(Map.of("name", "ci-token", "expiresAt", "2099-01-01T00:00:00Z"))
                .exchange()
                .expectStatus().isCreated();
    }
}
