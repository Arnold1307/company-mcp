package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tenant-scoped service tokens end to end: issuance (ADMIN only), tenant gate on
 * {@code GET /api/v1/models/comparisons}, another tenant is rejected, revocation takes effect.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServiceTokenIntegrationTest extends BaseIntegrationTest {

    private static final String ADMIN_PATH = "/api/v1/admin/service-tokens";
    private static final String COMPARISONS = "/api/v1/models/comparisons?tenantId=";

    @Autowired
    private WebTestClient client;

    @Test
    void adminIssuesTokenWhichPassesTenantGate() {
        ServiceTokenService.IssuedToken issued = issue("ci-bot-" + UUID.randomUUID());

        client.get().uri(COMPARISONS + TestSeeds.TENANT_PAPPLIC)
                .header(ServiceTokenGuard.HEADER, issued.token())
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void tokenIsRejectedForAnotherTenant() {
        ServiceTokenService.IssuedToken issued = issue("other-tenant-" + UUID.randomUUID());

        client.get().uri(COMPARISONS + UUID.randomUUID())
                .header(ServiceTokenGuard.HEADER, issued.token())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void revokedTokenIsRejected() {
        ServiceTokenService.IssuedToken issued = issue("revoked-" + UUID.randomUUID());

        client.delete().uri(ADMIN_PATH + "/" + issued.id())
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        client.get().uri(COMPARISONS + TestSeeds.TENANT_PAPPLIC)
                .header(ServiceTokenGuard.HEADER, issued.token())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void editorCannotIssueTokens() {
        client.post().uri(ADMIN_PATH)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"nope\"}")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminCanIssueAFeedTokenWithExplicitScopes() {
        ServiceTokenService.IssuedToken issued = client.post().uri(ADMIN_PATH)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of(
                        "name", "feed-consumer-" + UUID.randomUUID(),
                        "scopes", List.of("events.read")))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ServiceTokenService.IssuedToken.class)
                .returnResult()
                .getResponseBody();

        assertThat(issued).isNotNull();
        assertThat(issued.scopes()).containsExactly("events.read");
    }

    @Test
    void adminCannotIssueUnknownServiceTokenScopes() {
        client.post().uri(ADMIN_PATH)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of(
                        "name", "bad-scope-" + UUID.randomUUID(),
                        "scopes", List.of("events.admin")))
                .exchange()
                .expectStatus().isBadRequest();
    }

    private ServiceTokenService.IssuedToken issue(String name) {
        ServiceTokenService.IssuedToken issued = client.post().uri(ADMIN_PATH)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"" + name + "\"}")
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ServiceTokenService.IssuedToken.class)
                .returnResult()
                .getResponseBody();
        assertThat(issued).isNotNull();
        assertThat(issued.token()).startsWith(ServiceTokenService.PREFIX);
        return issued;
    }
}
