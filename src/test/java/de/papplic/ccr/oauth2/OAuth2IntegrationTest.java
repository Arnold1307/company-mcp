package de.papplic.ccr.oauth2;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for the OAuth2 / Entra ID configuration wired into the reactive
 * security filter chain. Boots the full context against a Testcontainers Postgres
 * (via {@link BaseIntegrationTest}). All assertions run offline — the Entra ID provider
 * is configured with explicit endpoints, so no OIDC discovery or token exchange occurs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OAuth2IntegrationTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient webTestClient;

    @Autowired
    ReactiveClientRegistrationRepository clientRegistrationRepository;

    @Autowired(required = false)
    ServerOAuth2AuthorizationRequestResolver authorizationRequestResolver;

    @Test
    void authorizationRequestResolver_beanIsConfigured() {
        assertThat(authorizationRequestResolver).isNotNull();
    }

    @Test
    void clientRegistration_entraId_isConfiguredWithExpectedValues() {
        ClientRegistration registration = Mono
                .from(clientRegistrationRepository.findByRegistrationId("entra-id"))
                .block();

        assertThat(registration).isNotNull();
        assertThat(registration.getClientId()).isEqualTo("tpr-platform-client");
        assertThat(registration.getScopes()).contains("openid", "profile", "email");
        assertThat(registration.getProviderDetails().getAuthorizationUri())
                .contains("login.microsoftonline.com");
        assertThat(registration.getProviderDetails().getTokenUri())
                .contains("oauth2/v2.0/token");
    }

    @Test
    void authorizationEndpoint_redirectsToEntraId() {
        webTestClient.get().uri("/oauth2/authorization/entra-id")
                .exchange()
                .expectStatus().is3xxRedirection()
                .expectHeader().value("Location", location -> {
                    assertThat(location).contains("login.microsoftonline.com");
                    assertThat(location).contains("client_id=tpr-platform-client");
                    assertThat(location).contains("response_type=code");
                    assertThat(location).contains("scope=openid");
                });
    }

    @Test
    void apiEndpoint_withoutAuth_returns401_notLoginRedirect() {
        // Regression: enabling oauth2Login must NOT turn API 401s into login redirects.
        webTestClient.get().uri("/api/v1/tenants/papplic")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void patAuthentication_stillWorks_afterOAuth2Enabled() {
        // Regression: the PAT filter must remain functional alongside oauth2Login.
        webTestClient.get().uri("/api/v1/tenants/papplic")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void authMe_withPatToken_returnsPrincipal() {
        webTestClient.get().uri("/api/v1/auth/me")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.authType").isEqualTo("PAT")
                .jsonPath("$.tenantId").isEqualTo(TestSeeds.TENANT_PAPPLIC.toString())
                .jsonPath("$.authorities[0]").isEqualTo("ROLE_ADMIN");
    }

    @Test
    void authMe_withoutAuth_returns401() {
        webTestClient.get().uri("/api/v1/auth/me")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
