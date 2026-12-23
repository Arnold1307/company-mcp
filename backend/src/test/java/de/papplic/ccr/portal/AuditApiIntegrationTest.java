package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuditApiIntegrationTest extends BaseIntegrationTest {
    @Autowired WebTestClient client;

    private List<Map> eventsFor(UUID targetId) {
        return client.get().uri("/api/v1/audit?targetId=" + targetId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(Map.class)
                .returnResult().getResponseBody();
    }

    private Map<?, ?> createUserItem(String name) {
        return client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "name", name,
                        "displayName", "Audit Test Item",
                        "description", "Created for audit tests",
                        "type", "PROMPT",
                        "scopeType", "USER",
                        "scopeId", TestSeeds.USER_ALICE.toString()))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult().getResponseBody();
    }

    @Test
    void itemAndVersionMutationsEachWriteOneEvent() {
        Map<?, ?> createdItem = createUserItem("audit-item-" + UUID.randomUUID().toString().substring(0, 8));
        UUID itemId = UUID.fromString((String) createdItem.get("id"));
        assertThat(eventsFor(itemId)).singleElement().extracting(event -> event.get("action")).isEqualTo("ITEM_CREATED");

        String versionNumber = "1.0.0-audit-" + UUID.randomUUID().toString().substring(0, 8);
        Map<?, ?> createdVersion = client.post().uri("/api/v1/items/" + itemId + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("versionNumber", versionNumber,
                        "contentType", "PROMPT_TEMPLATE", "content", "draft one"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult().getResponseBody();
        UUID versionId = UUID.fromString((String) createdVersion.get("id"));
        assertThat(eventsFor(versionId)).singleElement().extracting(event -> event.get("action")).isEqualTo("VERSION_CREATED");

        client.put().uri("/api/v1/items/" + itemId + "/versions/" + versionId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("contentType", "PROMPT_TEMPLATE", "content", "draft two"))
                .exchange().expectStatus().isOk();
        client.put().uri("/api/v1/items/" + itemId + "/versions/" + versionId + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();
        client.put().uri("/api/v1/items/" + itemId + "/versions/" + versionId + "/deprecate")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();
        client.put().uri("/api/v1/items/" + itemId + "/versions/" + versionId + "/archive")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();

        assertThat(eventsFor(versionId)).extracting(event -> event.get("action"))
                .containsExactly("VERSION_ARCHIVED", "VERSION_DEPRECATED", "VERSION_PUBLISHED", "VERSION_EDITED", "VERSION_CREATED");

        client.delete().uri("/api/v1/items/" + itemId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNoContent();
    }

    @Test
    void membershipMutationsAreAudited() {
        UUID userId = TestSeeds.USER_CAROL;
        UUID projectId = TestSeeds.PROJECT_DEMO_SHOP;
        String uri = "/api/v1/members/" + userId + "/roles";

        long roleSetBefore = eventsFor(userId).stream()
                .filter(event -> "ROLE_SET".equals(event.get("action")))
                .count();
        long roleRemovedBefore = eventsFor(userId).stream()
                .filter(event -> "ROLE_REMOVED".equals(event.get("action")))
                .count();

        client.put().uri(uri)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("scopeType", "PROJECT", "scopeId", projectId, "role", "EDITOR"))
                .exchange().expectStatus().isOk();

        assertThat(eventsFor(userId)).filteredOn(event -> "ROLE_SET".equals(event.get("action")))
                .hasSize((int) roleSetBefore + 1);

        client.delete().uri(uri + "?scopeType=PROJECT&scopeId=" + projectId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNoContent();
        assertThat(eventsFor(userId)).filteredOn(event -> "ROLE_REMOVED".equals(event.get("action")))
                .hasSize((int) roleRemovedBefore + 1);
    }

    @Test
    void tokenCreateAndRevokeAreAuditedWithoutLeakingTheSecret() {
        Map<?, ?> created = client.post().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("name", "audit-token-" + UUID.randomUUID().toString().substring(0, 8)))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult().getResponseBody();
        UUID tokenId = UUID.fromString((String) created.get("id"));
        String rawToken = (String) created.get("token");

        List<Map> creationEvents = eventsFor(tokenId);
        assertThat(creationEvents).singleElement().extracting(event -> event.get("action")).isEqualTo("TOKEN_CREATED");
        assertThat(creationEvents.toString()).doesNotContain(rawToken);

        client.delete().uri("/api/v1/tokens/" + tokenId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNoContent();
        assertThat(eventsFor(tokenId)).extracting(event -> event.get("action"))
                .containsExactly("TOKEN_REVOKED", "TOKEN_CREATED");
    }

    @Test
    void nonAdminCannotReadTenantAuditLog() {
        client.get().uri("/api/v1/audit")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }
}
