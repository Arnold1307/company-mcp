package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Characterization of the catalog search boundary: {@code GET /api/v1/skills} (filters, sorting,
 * paging), {@code GET /api/v1/skills/facets} and {@code GET /api/v1/skills/trends}. They pin the
 * current shape and the invariants between the endpoints, so that the search logic can be moved
 * out of {@code SkillCatalogService} without changing what callers see.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SkillSearchCharacterizationTest extends BaseIntegrationTest {

    private static final String AUTH = "Bearer " + TestSeeds.ALICE_TOKEN;

    @Autowired
    private WebTestClient client;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void defaultSearchReturnsPagedItemsOrderedByPopularity() {
        JsonNode body = get("/api/v1/skills");

        assertThat(body.get("sort").asText()).isEqualTo("popular");
        assertThat(body.get("page").asInt()).isZero();
        assertThat(body.get("size").asInt()).isEqualTo(24);
        assertThat(body.get("total").asLong()).isGreaterThanOrEqualTo(body.get("items").size());
    }

    @Test
    void sizeIsCappedAtOneHundredAndPageAndSizeAreNormalized() {
        assertThat(get("/api/v1/skills?size=500").get("size").asInt()).isEqualTo(100);

        JsonNode normalized = get("/api/v1/skills?page=-3&size=0");
        assertThat(normalized.get("page").asInt()).isZero();
        assertThat(normalized.get("size").asInt()).isEqualTo(1);
        assertThat(normalized.get("items").size()).isLessThanOrEqualTo(1);
    }

    @Test
    void consecutivePagesDoNotOverlapAndShareTheTotal() {
        JsonNode first = get("/api/v1/skills?size=1&page=0");
        JsonNode second = get("/api/v1/skills?size=1&page=1");

        assertThat(first.get("total").asLong()).isEqualTo(second.get("total").asLong());
        if (first.get("total").asLong() >= 2) {
            assertThat(second.get("items").get(0).get("id").asText())
                    .isNotEqualTo(first.get("items").get(0).get("id").asText());
        }
    }

    @Test
    void recentSortOrdersByUpdatedAtDescending() {
        JsonNode body = get("/api/v1/skills?sort=recent&size=100");

        assertThat(body.get("sort").asText()).isEqualTo("recent");
        List<Instant> updated = new ArrayList<>();
        body.get("items").forEach(item -> updated.add(Instant.parse(item.get("updatedAt").asText())));
        for (int i = 1; i < updated.size(); i++) {
            assertThat(updated.get(i)).isBeforeOrEqualTo(updated.get(i - 1));
        }
    }

    @Test
    void ratingSortOrdersByAverageDescending() {
        JsonNode body = get("/api/v1/skills?sort=rating&size=100");

        assertThat(body.get("sort").asText()).isEqualTo("rating");
        List<Double> ratings = new ArrayList<>();
        body.get("items").forEach(item -> ratings.add(item.get("ratingAvg").asDouble()));
        for (int i = 1; i < ratings.size(); i++) {
            assertThat(ratings.get(i)).isLessThanOrEqualTo(ratings.get(i - 1));
        }
    }

    @Test
    void categoryFilterReturnsOnlyThatCategoryAndMatchesTheFacetCount() {
        JsonNode all = get("/api/v1/skills?size=100");
        assertThat(all.get("items").size()).isPositive();
        String category = all.get("items").get(0).get("category").asText();

        JsonNode filtered = get("/api/v1/skills?category=" + category + "&size=100");

        filtered.get("items").forEach(item ->
                assertThat(item.get("category").asText()).isEqualTo(category));
        JsonNode facets = get("/api/v1/skills/facets?q=");
        long facetCount = 0;
        for (JsonNode c : facets.get("categories")) {
            if (c.get("key").asText().equals(category)) {
                facetCount = c.get("count").asLong();
            }
        }
        // Facets ignore the category filter, so their count for one category is the filtered total.
        assertThat(filtered.get("total").asLong()).isEqualTo(facetCount);
    }

    @Test
    void verifiedFilterReturnsOnlyVerifiedSkills() {
        JsonNode body = get("/api/v1/skills?verified=true&size=100");

        body.get("items").forEach(item -> assertThat(item.get("verified").asBoolean()).isTrue());
    }

    @Test
    void minRatingFilterReturnsOnlySkillsAtOrAboveTheThreshold() {
        JsonNode body = get("/api/v1/skills?minRating=4.5&size=100");

        body.get("items").forEach(item -> assertThat(item.get("ratingAvg").asDouble()).isGreaterThanOrEqualTo(4.5));
    }

    @Test
    void queryOrdersByRelevanceAndFacetsAgreeWithTheSearchTotal() {
        JsonNode search = get("/api/v1/skills?q=formatting&size=100");
        JsonNode facets = get("/api/v1/skills/facets?q=formatting");

        assertThat(search.get("sort").asText()).isEqualTo("relevance");
        assertThat(facets.get("total").asLong()).isEqualTo(search.get("total").asLong());
    }

    @Test
    void facetTotalMatchesTheUnfilteredSearchTotal() {
        long searchTotal = get("/api/v1/skills?size=1").get("total").asLong();
        JsonNode facets = get("/api/v1/skills/facets");

        assertThat(facets.get("total").asLong()).isEqualTo(searchTotal);
        long categorySum = 0;
        for (JsonNode c : facets.get("categories")) {
            categorySum += c.get("count").asLong();
        }
        assertThat(categorySum).isLessThanOrEqualTo(searchTotal);
    }

    @Test
    void trendsListsAtMostThreeSkillsInDescendingGrowth() {
        JsonNode trends = get("/api/v1/skills/trends");

        assertThat(trends.size()).isLessThanOrEqualTo(3);
        List<Double> growth = new ArrayList<>();
        trends.forEach(t -> growth.add(t.get("growthPercent").asDouble()));
        for (int i = 1; i < growth.size(); i++) {
            assertThat(growth.get(i)).isLessThanOrEqualTo(growth.get(i - 1));
        }
    }

    @Test
    void anonymousSearchIsRejected() {
        client.get().uri("/api/v1/skills")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    private JsonNode get(String uri) {
        String body = client.get().uri(uri)
                .header("Authorization", AUTH)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return json.readTree(body);
    }
}
