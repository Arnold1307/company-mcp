package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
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
    private static final UUID SCOPE_COMPANY_PAPPLIC = UUID.fromString("22222222-0000-4000-8000-000000000301");
    private static final UUID CATEGORY_BACKEND = UUID.fromString("33333333-0000-4000-8000-000000000401");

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

    @Test
    void versionFilesAndSingleFileAreReadable() {
        String version = selectedVersion();
        String body = client.get().uri("/api/v1/skills/" + SKILL + "/versions/" + version + "/files")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        var files = JsonMapper.builder().build().readTree(body);
        assertThat(files.isArray()).isTrue();
        assertThat(files.size()).isGreaterThanOrEqualTo(1);
        String path = files.get(0).get("path").asText();

        client.get().uri(uri -> uri.path("/api/v1/skills/" + SKILL + "/versions/" + version + "/file")
                        .queryParam("path", path).build())
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo(path);
    }

    @Test
    void diffOfVersionWithItselfListsEveryFileAsUnchanged() {
        // Design: the diff lists every path with a status (ADDED, REMOVED, MODIFIED, UNCHANGED).
        // Comparing a version with itself yields UNCHANGED entries only.
        String version = selectedVersion();
        client.get().uri(uri -> uri.path("/api/v1/skills/" + SKILL + "/diff")
                        .queryParam("from", version).queryParam("to", version).build())
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.from").isEqualTo(version)
                .jsonPath("$.files.length()").value(v -> assertGreaterOrEqual(v, 1))
                .jsonPath("$.files[?(@.status != 'UNCHANGED')]").isEmpty();
    }

    @Test
    void usageSeriesAnswersForRequestedWeeks() {
        client.get().uri("/api/v1/skills/" + SKILL + "/usage?weeks=4")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void issueReportIsAccepted() {
        client.post().uri("/api/v1/skills/" + SKILL + "/issues")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("text", "probe " + UUID.randomUUID()))
                .exchange()
                .expectStatus().isEqualTo(202);

        client.get().uri("/api/v1/governance/audit?action=SKILL_ISSUE_REPORTED")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).value(body -> org.assertj.core.api.Assertions.assertThat(body).contains("SKILL_ISSUE_REPORTED"));
    }

    @Test
    void sharedSkillCreationReturns201WithASubmissionAndIsNotInTheCatalogYet() {
        String name = "probe-skill-" + UUID.randomUUID().toString().substring(0, 8);
        client.post().uri("/api/v1/skills")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "categoryId", CATEGORY_BACKEND.toString(),
                        "scopeId", SCOPE_COMPANY_PAPPLIC.toString(),
                        "name", name,
                        "contentMarkdown", "# Probe\n\nCharacterization skill.",
                        "files", List.of()))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo(name)
                .jsonPath("$.published").isEqualTo(false)
                .jsonPath("$.submissionId").isNotEmpty();

        client.get().uri("/api/v1/skills/" + name)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void ratingListReturnsItemsAndTotalAfterRating() {
        client.put().uri("/api/v1/skills/" + SKILL + "/ratings/mine")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"stars\":5,\"comment\":\"gut\",\"anonymous\":true}")
                .exchange()
                .expectStatus().is2xxSuccessful();

        client.get().uri("/api/v1/skills/" + SKILL + "/ratings?page=0&size=10")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.total").value(v -> assertGreaterOrEqual(v, 1))
                .jsonPath("$.items.length()").value(v -> assertGreaterOrEqual(v, 1));

        client.delete().uri("/api/v1/skills/" + SKILL + "/ratings/mine")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().is2xxSuccessful();
    }

    /** Version the detail endpoint currently selects for the seeded skill. */
    private String selectedVersion() {
        String body = client.get().uri("/api/v1/skills/" + SKILL)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return JsonMapper.builder().build().readTree(body).get("selectedVersion").asText();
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
