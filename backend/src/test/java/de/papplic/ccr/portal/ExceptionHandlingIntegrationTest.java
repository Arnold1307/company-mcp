package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

/**
 * End-to-end verification that {@link GlobalExceptionHandler} maps every
 * exception category to the correct HTTP status with an actionable body:
 * <ul>
 *   <li>{@code ForbiddenException} → 403</li>
 *   <li>{@code NoSuchElementException} (item/version not found) → 404</li>
 *   <li>Bean Validation failures → 400 (with field-level details)</li>
 *   <li>{@code IllegalStateException} (business rule violation) → 409</li>
 *   <li>Spring web input errors (malformed path/body) → 400 (status preserved)</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExceptionHandlingIntegrationTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient client;

    // --- 403 FORBIDDEN -------------------------------------------------------

    @Test
    void deleteItem_asNonAdmin_returns403WithMessage() {
        // Carol has no roles — the RBAC guard throws ForbiddenException.
        client.delete().uri("/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_TENANT)
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error").isEqualTo("FORBIDDEN")
                .jsonPath("$.message").exists();
    }

    // --- 404 NOT FOUND -------------------------------------------------------

    @Test
    void getItem_nonExistent_returns404WithMessage() {
        UUID missing = UUID.fromString("f6f6f6f6-0000-4000-8000-0000000000ff");
        client.get().uri("/api/v1/items/" + missing)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error").isEqualTo("NOT_FOUND")
                .jsonPath("$.message").isEqualTo("Item not found");
    }

    // --- 400 BAD REQUEST (invalid enum) --------------------------------------

    @Test
    void createItem_invalidEnum_returns400WithFieldDetails() {
        String body = """
                {
                    "name": "exc-bad-type",
                    "displayName": "Bad Type",
                    "type": "NOT_A_TYPE",
                    "scopeType": "TENANT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error").isEqualTo("BAD_REQUEST")
                .jsonPath("$.fields.type").exists();
    }

    // --- 400 BAD REQUEST (blank required field) ------------------------------

    @Test
    void createItem_blankName_returns400WithFieldViolation() {
        String body = """
                {
                    "name": "",
                    "displayName": "Blank Name",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error").isEqualTo("BAD_REQUEST")
                .jsonPath("$.fields.name").isEqualTo("name is required");
    }

    // --- 409 CONFLICT (business rule violation) ------------------------------

    @Test
    void deleteItem_withActiveSubscriptions_returns409WithMessage() {
        // experimental-linter (TENANT) has carol's active opt-in subscription — deletion
        // is a business-rule violation surfaced as IllegalStateException. Alice is ADMIN
        // so passes RBAC, but the service rejects the delete.
        client.delete().uri("/api/v1/items/" + TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error").isEqualTo("CONFLICT")
                .jsonPath("$.message").isEqualTo("Cannot delete item with active subscriptions");
    }

    // --- 400 BAD REQUEST (malformed path variable) ---------------------------

    @Test
    void getItem_malformedUuid_returns400() {
        // A non-UUID path variable makes WebFlux raise a ServerWebInputException
        // (a ResponseStatusException). The catch-all Exception handler must NOT
        // turn this into a 500 — the framework's 400 status is preserved.
        client.get().uri("/api/v1/items/not-a-uuid")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isBadRequest();
    }
}
