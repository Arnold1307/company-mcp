package de.papplic.ccr.config;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.reactive.server.FluxExchangeResult;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies CSRF protection for browser sessions end to end, against the real filter chain.
 * PAT clients and session-less service calls must keep working without a CSRF token.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CsrfProtectionIntegrationTest extends BaseIntegrationTest {

    private static final String TOKEN_BODY = "{\"name\":\"csrf-probe\"}";

    @org.springframework.beans.factory.annotation.Autowired
    private WebTestClient client;

    @Test
    void sessionCookieWithoutCsrfTokenIsRejected() {
        String session = startSession();

        client.post().uri("/api/v1/tokens")
                .header(HttpHeaders.COOKIE, session)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(TOKEN_BODY)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void sessionCookieWithMatchingCsrfTokenPassesTheCsrfGate() {
        FluxExchangeResult<byte[]> start = client.get().uri("/oauth2/authorization/entra-id")
                .exchange()
                .returnResult(byte[].class);
        List<String> cookies = start.getResponseHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(cookies).isNotNull();

        String xsrf = cookieValue(cookies, "XSRF-TOKEN");
        assertThat(xsrf).as("XSRF-TOKEN cookie issued for the Angular client").isNotBlank();

        String cookieHeader = cookies.stream()
                .map(c -> c.split(";", 2)[0])
                .reduce((a, b) -> a + "; " + b)
                .orElseThrow();

        // Anonymous session: CSRF passes, the API then answers 401 (not 403).
        client.post().uri("/api/v1/tokens")
                .header(HttpHeaders.COOKIE, cookieHeader)
                .header("X-XSRF-TOKEN", xsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(TOKEN_BODY)
                .exchange()
                .expectStatus().isEqualTo(401);
    }

    @Test
    void patRequestWithoutCsrfTokenIsNotBlockedByCsrf() {
        // An empty body fails validation (400) without creating anything, so shared seed state stays intact.
        client.post().uri("/api/v1/tokens")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    private String startSession() {
        FluxExchangeResult<byte[]> start = client.get().uri("/oauth2/authorization/entra-id")
                .exchange()
                .returnResult(byte[].class);
        List<String> cookies = start.getResponseHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(cookies).isNotNull();
        return cookies.stream().map(c -> c.split(";", 2)[0]).reduce((a, b) -> a + "; " + b).orElseThrow();
    }

    private static String cookieValue(List<String> setCookies, String name) {
        return setCookies.stream()
                .filter(c -> c.startsWith(name + "="))
                .map(c -> c.substring(name.length() + 1).split(";", 2)[0])
                .findFirst()
                .orElse(null);
    }
}
