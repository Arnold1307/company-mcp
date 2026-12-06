package de.papplic.ccr.config;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Default-deny: a path that no security rule explicitly allows must not be public.
 * Explicitly public endpoints (health probe, gateway with its own service-token check) keep working,
 * while {@code /actuator/prometheus} requires either the global service token or an ADMIN/PLATFORM_ADMIN role.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DefaultDenySecurityIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void unlistedPathWithoutCredentialsIsUnauthorized() {
        client.get().uri("/internal/unlisted-endpoint")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void healthProbeStaysReachableWithoutCredentials() {
        client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().value(status -> assertThat(status).isNotIn(401, 403));
    }

    @Test
    void prometheusEndpointRejectsAnonymousAndInvalidServiceToken() {
        client.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isUnauthorized();

        client.get().uri("/actuator/prometheus")
                .header(ServiceTokenGuard.HEADER, "wrong-service-token")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void prometheusEndpointRejectsNonAdminUser() {
        client.get().uri("/actuator/prometheus")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void prometheusEndpointAllowsGlobalServiceTokenAndAdmin() {
        client.get().uri("/actuator/prometheus")
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .exchange()
                .expectStatus().isOk();

        client.get().uri("/actuator/prometheus")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void llmGatewayStillRejectsCallsWithoutServiceToken() {
        client.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"model\":\"x\",\"messages\":[]}")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
