package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Verifies Bean Validation on request DTOs: invalid enum values and missing
 * required fields must produce HTTP 400 (not 500), honoring REST conventions.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestValidationIntegrationTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient client;

    private WebTestClient.RequestBodySpec postItems() {
        return client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON);
    }

    @Test
    void createItem_invalidTypeEnum_returns400() {
        String body = """
                {
                    "name": "validation-bad-type",
                    "displayName": "Bad Type",
                    "type": "NOT_A_TYPE",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        postItems().bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createItem_invalidEnforcementEnum_returns400() {
        String body = """
                {
                    "name": "validation-bad-enforcement",
                    "displayName": "Bad Enforcement",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "MAYBE"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        postItems().bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createItem_missingName_returns400() {
        String body = """
                {
                    "displayName": "No Name",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        postItems().bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createItem_missingType_returns400() {
        String body = """
                {
                    "name": "validation-missing-type",
                    "displayName": "Missing Type",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        postItems().bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createItem_valid_returns201() {
        String body = """
                {
                    "name": "validation-valid-item",
                    "displayName": "Valid Item",
                    "description": "Created by validation test",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        postItems().bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("validation-valid-item")
                .jsonPath("$.id").value(id ->
                        client.delete().uri("/api/v1/items/" + id)
                                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                                .exchange()
                                .expectStatus().isNoContent());
    }

    @Test
    void updateItem_invalidEnforcementEnum_returns400() {
        String body = """
                {
                    "displayName": "Updated",
                    "enforcement": "NOPE"
                }
                """;

        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createVersion_invalidContentTypeEnum_returns400() {
        String body = """
                {
                    "versionNumber": "9.9.9",
                    "contentType": "NOT_A_CONTENT_TYPE",
                    "content": "hello"
                }
                """;

        client.post().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void createVersion_missingContent_returns400() {
        String body = """
                {
                    "versionNumber": "9.9.9",
                    "contentType": "TOOL_DEFINITION"
                }
                """;

        client.post().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void setSubscription_missingOptedIn_returns400() {
        String body = "{}";

        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT + "/subscription")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();
    }
}
