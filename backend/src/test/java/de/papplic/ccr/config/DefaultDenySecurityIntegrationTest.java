package de.papplic.ccr.config;

import de.papplic.ccr.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Default-deny: a path that no security rule explicitly allows must not be public.
 * Explicitly public endpoints (health probe, gateway with its own service-token check) keep working.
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
    void llmGatewayStillRejectsCallsWithoutServiceToken() {
        client.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"model\":\"x\",\"messages\":[]}")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
