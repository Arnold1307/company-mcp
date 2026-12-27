package de.papplic.ccr.oauth2;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the whole authorization code flow against a local identity provider that signs real id tokens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EntraLoginIntegrationTest extends BaseIntegrationTest {

    private static final RSAKey KEY = newKey();
    private static final HttpServer PROVIDER = startProvider();
    private static volatile String idToken;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void provider(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + PROVIDER.getAddress().getPort();
        String prefix = "spring.security.oauth2.client.provider.entra-id.";
        registry.add(prefix + "token-uri", () -> base + "/token");
        registry.add(prefix + "jwk-set-uri", () -> base + "/keys");
        registry.add(prefix + "user-info-uri", () -> base + "/userinfo");
    }

    @AfterAll
    static void stopProvider() {
        PROVIDER.stop(0);
    }

    /** The database is shared with other test classes, which count the users of the seed tenant. */
    @AfterEach
    void removeProvisionedUsers() throws Exception {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM role_binding WHERE user_id IN "
                    + "(SELECT id FROM app_user WHERE email LIKE '%@entra-login.test')");
            statement.executeUpdate("DELETE FROM app_user WHERE email LIKE '%@entra-login.test'");
        }
    }

    @Test
    void admin_usesTheApiAfterLogin_andLogoutEndsTheSession() throws Exception {
        Browser browser = new Browser();
        browser.login(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID(), "Nora Admin", List.of("ADMIN"));

        HttpResponse<String> me = browser.get("/api/v1/auth/me");
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains("\"authType\":\"OIDC\"", "\"role\":\"ADMIN\"", "\"username\":\"Nora Admin\"");
        assertThat(browser.get("/api/v1/admin/service-tokens").statusCode()).isEqualTo(200);

        assertThat(browser.post("/api/v1/auth/logout", false).statusCode()).isEqualTo(403);
        assertThat(browser.post("/api/v1/auth/logout", true).statusCode()).isEqualTo(204);
        assertThat(browser.get("/api/v1/auth/me").statusCode()).isEqualTo(401);
    }

    @Test
    void userWithoutAppRole_getsViewerRightsOnly() throws Exception {
        Browser browser = new Browser();
        browser.login(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID(), "Vera Viewer", List.of());

        assertThat(browser.get("/api/v1/auth/me").body()).contains("\"role\":\"VIEWER\"");
        assertThat(browser.get("/api/v1/admin/service-tokens").statusCode()).isEqualTo(403);
    }

    @Test
    void deactivation_endsAccessOfARunningSession_andBlocksTheNextLogin() throws Exception {
        UUID oid = UUID.randomUUID();
        Browser browser = new Browser();
        browser.login(TestSeeds.TENANT_PAPPLIC, oid, "Dora Deactivated", List.of("EDITOR"));
        assertThat(browser.get("/api/v1/auth/me").statusCode()).isEqualTo(200);

        try (Connection connection = ownerConnection();
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE app_user SET active = false WHERE oauth2_id = ?")) {
            update.setString(1, oid.toString());
            assertThat(update.executeUpdate()).isEqualTo(1);
        }

        assertThat(browser.get("/api/v1/auth/me").statusCode()).isEqualTo(401);
        String target = new Browser().login(TestSeeds.TENANT_PAPPLIC, oid, "Dora Deactivated", List.of("EDITOR"));
        assertThat(target).endsWith("/login?error");
    }

    @Test
    void unknownTenant_isSentBackToTheLoginPage() throws Exception {
        Browser browser = new Browser();

        String target = browser.login(UUID.randomUUID(), UUID.randomUUID(), "Stranger", List.of("ADMIN"));

        assertThat(target).endsWith("/login?error");
        assertThat(browser.get("/api/v1/auth/me").statusCode()).isEqualTo(401);
    }

    @Test
    void authorizationRedirectUsesForwardedHttpsHostAndPort() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/oauth2/authorization/entra-id"))
                .header("X-Forwarded-Host", "203.0.113.10:8445")
                .header("X-Forwarded-Port", "8445")
                .header("X-Forwarded-Proto", "https")
                .GET()
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(302);
        var query = UriComponentsBuilder.fromUriString(response.headers().firstValue("Location").orElseThrow())
                .build().getQueryParams();
        assertThat(query.getFirst("redirect_uri"))
                .isEqualTo("https://203.0.113.10:8445/login/oauth2/code/entra-id");
    }

    @Test
    void twoPeopleWithTheSameName_canBothLogIn() throws Exception {
        for (int i = 0; i < 2; i++) {
            Browser browser = new Browser();
            browser.login(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID(), "Max Beispiel", List.of());
            assertThat(browser.get("/api/v1/auth/me").statusCode()).isEqualTo(200);
        }
    }

    /** Keeps cookies itself: java.net's CookieManager withholds Secure cookies on plain http. */
    private final class Browser {
        private final HttpClient http = HttpClient.newHttpClient();
        private final Map<String, String> cookies = new HashMap<>();

        /** @return where the application redirects to after the callback */
        String login(UUID tenant, UUID oid, String name, List<String> roles) throws Exception {
            String location = get("/oauth2/authorization/entra-id").headers().firstValue("Location").orElseThrow();
            var query = UriComponentsBuilder.fromUriString(location).build().getQueryParams();
            String state = URLDecoder.decode(query.getFirst("state"), StandardCharsets.UTF_8);
            Instant now = Instant.now();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
                    new JWTClaimsSet.Builder()
                            .issuer("https://login.microsoftonline.com/" + tenant + "/v2.0")
                            .subject("subject").audience("tpr-platform-client")
                            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300)))
                            .claim("nonce", query.getFirst("nonce"))
                            .claim("tid", tenant.toString()).claim("oid", oid.toString())
                            .claim("name", name).claim("email", oid + "@entra-login.test").claim("roles", roles)
                            .build());
            jwt.sign(new RSASSASigner(KEY));
            idToken = jwt.serialize();
            return get(UriComponentsBuilder.fromPath("/login/oauth2/code/entra-id")
                    .queryParam("code", "code").queryParam("state", "{state}")
                    .encode().buildAndExpand(state).toUriString())
                    .headers().firstValue("Location").orElseThrow();
        }

        HttpResponse<String> get(String path) throws Exception {
            return send(HttpRequest.newBuilder().GET(), path);
        }

        HttpResponse<String> post(String path, boolean withCsrfToken) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody());
            if (withCsrfToken) {
                request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
            }
            return send(request, path);
        }

        private HttpResponse<String> send(HttpRequest.Builder request, String path) throws Exception {
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream()
                        .map(c -> c.getKey() + "=" + c.getValue()).collect(Collectors.joining("; ")));
            }
            HttpResponse<String> response = http.send(
                    request.uri(URI.create("http://localhost:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
            for (String cookie : response.headers().allValues("Set-Cookie")) {
                String[] pair = cookie.split(";", 2)[0].split("=", 2);
                if (pair[1].isEmpty()) {
                    cookies.remove(pair[0]);
                } else {
                    cookies.put(pair[0], pair[1]);
                }
            }
            return response;
        }
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            respond(server, "/keys", () -> new JWKSet(KEY.toPublicJWK()).toString());
            respond(server, "/userinfo", () -> "{\"sub\":\"subject\"}");
            respond(server, "/token", () -> "{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"expires_in\":300,"
                    + "\"scope\":\"openid profile email\",\"id_token\":\"" + idToken + "\"}");
            server.start();
            return server;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(HttpServer server, String path, Supplier<String> body) {
        server.createContext(path, exchange -> {
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (exchange) {
                exchange.getResponseBody().write(bytes);
            }
        });
    }
}
