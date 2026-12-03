package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Characterization tests for the skill catalog REST boundary ({@link SkillCatalogController} and
 * {@link SkillCatalogService}). They pin the current observable behaviour so that the service can be
 * split without changing it. They run against the seeded skill {@code spring-boot-architecture-pro}
 * (V25) and assert shape and status, not business rules that are not yet decided.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SkillCatalogCharacterizationTest extends BaseIntegrationTest {

    private static final String SKILL = "spring-boot-architecture-pro";

    @Autowired
    private WebTestClient client;

    @Test
    void detailReturnsSeededSkillWithVersionAndContent() {
        client.get().uri("/api/v1/skills/" + SKILL)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo(SKILL)
                .jsonPath("$.selectedVersion").isNotEmpty()
                .jsonPath("$.versions.length()").value(v -> assertGreaterOrEqual(v, 1))
                .jsonPath("$.contentMarkdown").value(c -> assertContains(c, "Spring Boot"));
    }

    @Test
    void unknownSkillAnswers404() {
        client.get().uri("/api/v1/skills/does-not-exist-" + UUID.randomUUID())
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void anonymousCallIsRejected() {
        client.get().uri("/api/v1/skills/" + SKILL)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void likeToggleFlipsLikedByMeAndReturnsToStart() {
        boolean initial = likedByMe();

        client.post().uri("/api/v1/skills/" + SKILL + "/like")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
        assertThat(likedByMe()).isEqualTo(!initial);

        client.post().uri("/api/v1/skills/" + SKILL + "/like")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
        assertThat(likedByMe()).isEqualTo(initial);
    }

    @Test
    void watchPutThenDeleteUpdatesWatchedByMe() {
        client.put().uri("/api/v1/skills/" + SKILL + "/watch")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
        client.get().uri("/api/v1/skills/" + SKILL)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectBody()
                .jsonPath("$.watchedByMe").isEqualTo(true);

        client.delete().uri("/api/v1/skills/" + SKILL + "/watch")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
        client.get().uri("/api/v1/skills/" + SKILL)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectBody()
                .jsonPath("$.watchedByMe").isEqualTo(false);
    }

    @Test
    void commentAddIsListedAfterwards() {
        String marker = "probe-" + UUID.randomUUID();
        client.post().uri("/api/v1/skills/" + SKILL + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue("{\"content\":\"" + marker + "\"}")
                .exchange()
                .expectStatus().is2xxSuccessful();

        client.get().uri("/api/v1/skills/" + SKILL + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertContains(body, marker));
    }

    @Test
    void ratingPutSummaryDeleteRoundTrip() {
        client.put().uri("/api/v1/skills/" + SKILL + "/ratings/mine")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue("{\"stars\":4,\"comment\":\"ok\",\"anonymous\":false}")
                .exchange()
                .expectStatus().is2xxSuccessful();

        client.get().uri("/api/v1/skills/" + SKILL + "/ratings/summary")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.count").value(v -> assertGreaterOrEqual(v, 1));

        client.delete().uri("/api/v1/skills/" + SKILL + "/ratings/mine")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
    }

    @Test
    void exportZipReturnsZipArchive() {
        client.get().uri("/api/v1/skills/" + SKILL + "/export-zip")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(byte[].class)
                .value(bytes -> {
                    // ZIP local-file header magic: "PK"
                    org.assertj.core.api.Assertions.assertThat(bytes).hasSizeGreaterThan(4);
                    org.assertj.core.api.Assertions.assertThat(bytes[0]).isEqualTo((byte) 'P');
                    org.assertj.core.api.Assertions.assertThat(bytes[1]).isEqualTo((byte) 'K');
                });
    }

    /** Reads {@code likedByMe} for alice on the seeded skill. */
    private boolean likedByMe() {
        String body = client.get().uri("/api/v1/skills/" + SKILL)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return JsonMapper.builder().build().readTree(body).get("likedByMe").asBoolean();
    }

    private static void assertGreaterOrEqual(Object actual, int expected) {
        org.assertj.core.api.Assertions.assertThat(((Number) actual).intValue()).isGreaterThanOrEqualTo(expected);
    }

    private static void assertContains(Object actual, String fragment) {
        org.assertj.core.api.Assertions.assertThat(String.valueOf(actual)).contains(fragment);
    }
}
