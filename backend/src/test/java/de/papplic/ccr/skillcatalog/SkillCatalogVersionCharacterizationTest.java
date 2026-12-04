package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.PublishVersionCmd;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillFileRef;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Characterization of version handling: the diff between two real versions and the rules of
 * {@link SkillVersionService}. Versions are created through the public API
 * ({@code POST /api/v1/skills} publishes {@code 1.0.0}) and through the service, because the
 * seeded skills only have one version each.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SkillCatalogVersionCharacterizationTest extends BaseIntegrationTest {

    private static final String AUTH = "Bearer " + TestSeeds.ALICE_TOKEN;
    private static final UUID CATEGORY_BACKEND = UUID.fromString("33333333-0000-4000-8000-000000000401");
    private static final UUID SCOPE_COMPANY_PAPPLIC = UUID.fromString("22222222-0000-4000-8000-000000000301");

    @Autowired
    private WebTestClient client;

    @Autowired
    private SkillVersionService versions;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void diffBetweenTwoVersionsReportsAddedRemovedAndModifiedFiles() {
        String name = uniqueName();
        UUID skillId = createSkill(name, List.of(
                fileInput("notes.md", "alt"),
                fileInput("keep.md", "gleich")));

        publish(skillId, "1.1.0", List.of(
                fileRef("notes.md", "neu"),
                fileRef("extra.md", "x")));

        Map<String, String> forward = diffStatuses(name, "1.0.0", "1.1.0");
        assertThat(forward).containsEntry("notes.md", "MODIFIED")
                .containsEntry("extra.md", "ADDED")
                .containsEntry("keep.md", "REMOVED");

        Map<String, String> backward = diffStatuses(name, "1.1.0", "1.0.0");
        assertThat(backward).containsEntry("notes.md", "MODIFIED")
                .containsEntry("extra.md", "REMOVED")
                .containsEntry("keep.md", "ADDED");
    }

    @Test
    void publishRejectsAlreadyPublishedAndLowerVersions() {
        UUID skillId = createSkill(uniqueName(), List.of(fileInput("notes.md", "alt")));

        // Published versions are immutable: the same version again is refused.
        assertThatThrownBy(() -> publish(skillId, "1.0.0", List.of()))
                .isInstanceOf(RuleViolationException.class);
        // A version below the newest published one is refused.
        assertThatThrownBy(() -> publish(skillId, "0.9.0", List.of()))
                .isInstanceOf(RuleViolationException.class);
    }

    @Test
    void publishedNewerVersionIsListedInDetail() {
        String name = uniqueName();
        UUID skillId = createSkill(name, List.of(fileInput("notes.md", "alt")));

        publish(skillId, "1.1.0", List.of(fileRef("notes.md", "neu")));

        String body = client.get().uri("/api/v1/skills/" + name)
                .header("Authorization", AUTH)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        List<String> versions = json.readTree(body).get("versions").valueStream()
                .map(v -> v.get("version").asText())
                .toList();
        assertThat(versions).contains("1.0.0", "1.1.0");
    }

    /** Creates a skill through the public API and returns its id. */
    private UUID createSkill(String name, List<Map<String, String>> files) {
        String body = client.post().uri("/api/v1/skills")
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "categoryId", CATEGORY_BACKEND.toString(),
                        "scopeId", SCOPE_COMPANY_PAPPLIC.toString(),
                        "name", name,
                        "contentMarkdown", "# " + name + "\n\nVersion probe.",
                        "files", files))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    /** Publishes a version directly through {@link SkillVersionService} (same path the governance release uses). */
    private VersionRef publish(UUID skillId, String version, List<SkillFileRef> files) {
        return versions.publishVersion(new PublishVersionCmd(
                TestSeeds.TENANT_PAPPLIC, skillId, version,
                "Probe " + version, "Version probe", "# Probe " + version,
                "{}", null, "", null, List.of(), null, TestSeeds.USER_ALICE, files));
    }

    @Test
    void latestPublishedRespectsBetaFlagAndSkipsRevokedVersions() {
        UUID skillId = createSkill(uniqueName(), List.of(fileInput("notes.md", "alt")));
        VersionRef beta = publish(skillId, "1.1.0-beta.1", List.of(fileRef("notes.md", "beta")));

        assertThat(versions.latestPublished(TestSeeds.TENANT_PAPPLIC, skillId, false))
                .get().extracting(VersionRef::version).isEqualTo("1.0.0");
        assertThat(versions.latestPublished(TestSeeds.TENANT_PAPPLIC, skillId, true))
                .get().extracting(VersionRef::version).isEqualTo("1.1.0-beta.1");

        versions.markVersionRevoked(TestSeeds.TENANT_PAPPLIC, beta.id());
        assertThat(versions.latestPublished(TestSeeds.TENANT_PAPPLIC, skillId, true))
                .get().extracting(VersionRef::version).isEqualTo("1.0.0");
    }

    @Test
    void resolveRangeSelectsHighestMatchingVersionAndVersionByIdRejectsUnknownId() {
        UUID skillId = createSkill(uniqueName(), List.of(fileInput("notes.md", "alt")));
        publish(skillId, "1.1.0", List.of(fileRef("notes.md", "v11")));
        publish(skillId, "2.0.0", List.of(fileRef("notes.md", "v20")));

        assertThat(versions.resolveRange(TestSeeds.TENANT_PAPPLIC, skillId, VersionRange.parse("^1.0.0"), false))
                .get().extracting(VersionRef::version).isEqualTo("1.1.0");
        assertThatThrownBy(() -> versions.versionById(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
    }

    /** Returns {@code path -> status} for the diff of two versions. */
    private Map<String, String> diffStatuses(String name, String from, String to) {
        String body = client.get().uri(uri -> uri.path("/api/v1/skills/" + name + "/diff")
                        .queryParam("from", from).queryParam("to", to).build())
                .header("Authorization", AUTH)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        Map<String, String> statuses = new HashMap<>();
        json.readTree(body).get("files").forEach(f ->
                statuses.put(f.get("path").asText(), f.get("status").asText()));
        return statuses;
    }

    private static Map<String, String> fileInput(String fileName, String content) {
        return Map.of("fileName", fileName, "fileContent", content);
    }

    private static SkillFileRef fileRef(String path, String content) {
        return new SkillFileRef(path, "text/markdown", "", content.length(), content);
    }

    private static String uniqueName() {
        return "probe-version-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
