package de.papplic.ccr.search;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration coverage for the hybrid search backend (Stage 2, Task 10).
 *
 * <p>No Anthropic API key is configured in tests, so {@link EmbeddingService}
 * always returns {@code null} and the vector leg is skipped -- these tests
 * verify that the full-text fallback keeps search fully functional, that RLS
 * still gates every row, and that the reindex scheduler discovers unindexed
 * versions.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SearchIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;
    @Autowired SemanticSearchService searchService;
    @Autowired SearchIndexScheduler scheduler;
    @Autowired EmbeddingService embeddingService;
    @Autowired VectorSupport vectorSupport;

    @Test
    void searchEndpoint_requiresAuth() {
        client.get().uri("/api/v1/search?q=formatting")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void searchEndpoint_returnsFtsResults() {
        // Seed content: "Tenant-wide code formatting: 4-space indent, ..." and
        // "Project-specific formatting: 2-space indent, ...".
        client.get().uri("/api/v1/search?q=formatting&limit=10")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").value(len -> assertThat((Integer) len).isGreaterThan(0))
                .jsonPath("$[0].itemName").exists()
                .jsonPath("$[0].versionId").exists()
                .jsonPath("$[0].snippet").exists();
    }

    @Test
    void searchEndpoint_respectsRLS() {
        // Same query, two tenant contexts. The seeded tenant sees hits; an
        // unrelated tenant id sees none, because the RLS policy on
        // tpr_item_version/tpr_item filters every row before the query runs.
        List<SearchResult> ownTenant =
                searchService.search("formatting", TestSeeds.TENANT_PAPPLIC, null, 10);
        List<SearchResult> foreignTenant =
                searchService.search("formatting", UUID.randomUUID(), null, 10);

        assertThat(ownTenant).isNotEmpty();
        assertThat(foreignTenant).isEmpty();
    }

    @Test
    void searchEndpoint_emptyQuery_returnsEmpty() {
        client.get().uri("/api/v1/search?q=")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(0);

        assertThat(searchService.search("   ", TestSeeds.TENANT_PAPPLIC, null, 10)).isEmpty();
    }

    @Test
    void semanticSearch_withNullEmbedding_fallsBackToFts() {
        // No API key configured -> no query embedding -> vector leg skipped.
        assertThat(embeddingService.isConfigured()).isFalse();
        assertThat(embeddingService.generateEmbedding("anything")).isNull();

        List<SearchResult> results =
                searchService.search("deploy", TestSeeds.TENANT_PAPPLIC, null, 10);

        // The FTS leg still answers, and every hit carries a usable score/snippet.
        assertThat(results).isNotEmpty();
        assertThat(results).allSatisfy(r -> {
            assertThat(r.versionId()).isNotNull();
            assertThat(r.itemId()).isNotNull();
            assertThat(r.snippet()).isNotBlank();
            assertThat(r.score()).isGreaterThanOrEqualTo(0d);
        });
    }

    @Test
    void searchIndexScheduler_indexesPublishedVersions() {
        // pgvector must be present for the reindex pass to do any work at all.
        assertThat(vectorSupport.isAvailable()).isTrue();

        // Nothing has an embedding yet (no API key), so every PUBLISHED seed
        // version is reported as pending.
        int pending = scheduler.reindexPending();
        assertThat(pending).isGreaterThan(0);

        // Idempotent: without a working embedding provider the same versions
        // stay pending rather than being marked done.
        assertThat(scheduler.reindexPending()).isEqualTo(pending);
    }
}
