package de.papplic.ccr.search;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * Turns version content into a dense vector and persists it on
 * {@code tpr_item_version.embedding}.
 *
 * <h2>Provider configuration</h2>
 * The embedding provider is fully configuration driven:
 *
 * <pre>
 * search.embedding.url         (default empty -- set it to your provider's embeddings endpoint)
 * search.embedding.model       (default voyage-3-lite)
 * search.embedding.dimensions  (default 1536 -- must match the vector(N) column in V7)
 * search.embedding.auth-style  (default x-api-key; alternative: bearer)
 * search.embedding.api-key     (default empty -- embeddings are off without it)
 * </pre>
 *
 * <p>The Anthropic API key ({@code anthropic.api-key}) is deliberately <em>not</em> used here.
 * Embeddings need their own credential for their own provider, so a key for one service is
 * never sent to another.
 *
 * <p><b>Known limitation:</b> the default URL is the one named in the task brief,
 * but Anthropic does not currently expose a {@code /v1/embeddings} endpoint --
 * {@code voyage-3-lite} is a Voyage AI model served from
 * {@code https://api.voyageai.com/v1/embeddings} (and its native dimensionality
 * is 512/1024, not 1536). With the defaults in place the HTTP call therefore
 * always fails and this service returns {@code null}, which the rest of the
 * search stack treats as "no embedding available" and answers from full-text
 * search alone. Point {@code search.embedding.*} at a real provider (and align
 * the dimension with the {@code vector(N)} column) to enable vector search.
 *
 * <h2>Failure policy</h2>
 * Embedding generation is strictly best-effort. A missing API key, a network
 * failure, a non-2xx response or an unparseable payload all yield {@code null}
 * rather than an exception, so indexing never breaks a request or a scheduled
 * run.
 */
@Service
@Slf4j
public class EmbeddingService {

    private final EntityManager entityManager;
    private final VectorSupport vectorSupport;
    private final String apiKey;
    private final String url;
    private final String model;
    private final int dimensions;
    private final String authStyle;
    private final RestClient restClient;

    public EmbeddingService(EntityManager entityManager,
                            VectorSupport vectorSupport,
                            @Value("${search.embedding.api-key:}") String apiKey,
                            @Value("${search.embedding.url:}") String url,
                            @Value("${search.embedding.model:voyage-3-lite}") String model,
                            @Value("${search.embedding.dimensions:1536}") int dimensions,
                            @Value("${search.embedding.auth-style:x-api-key}") String authStyle) {
        this.entityManager = entityManager;
        this.vectorSupport = vectorSupport;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.url = url;
        this.model = model;
        this.dimensions = dimensions;
        this.authStyle = authStyle;
        // RestClient.Builder is not auto-configured in a WebFlux-only application,
        // so the client is created directly here. Calls are made from virtual
        // threads (search request) or the scheduler, so blocking I/O is fine.
        this.restClient = RestClient.create();
    }

    /**
     * @return {@code true} when both an API key and an endpoint URL are configured. Otherwise
     *         embedding calls are skipped and search uses full-text only.
     */
    public boolean isConfigured() {
        return !apiKey.isEmpty() && url != null && !url.isBlank();
    }

    public int dimensions() {
        return dimensions;
    }

    /**
     * Calls the configured embeddings API.
     *
     * @return the embedding vector, or {@code null} when embeddings are not
     *         configured or the call failed for any reason.
     */
    public float[] generateEmbedding(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        if (!isConfigured()) {
            log.debug("No embedding API key configured -- skipping embedding generation");
            return null;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("input", new String[]{text});
            body.put("output_dimension", dimensions);

            JsonNode response = restClient.post()
                    .uri(url)
                    .headers(headers -> {
                        headers.add("content-type", "application/json");
                        if ("bearer".equalsIgnoreCase(authStyle)) {
                            headers.add("authorization", "Bearer " + apiKey);
                        } else {
                            headers.add("x-api-key", apiKey);
                            headers.add("anthropic-version", "2023-06-01");
                        }
                    })
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            return extractVector(response);
        } catch (Exception e) {
            log.warn("Embedding generation failed ({}); continuing without an embedding", e.toString());
            return null;
        }
    }

    /**
     * Generates and stores an embedding for one version.
     *
     * <p>The caller must have activated the owning tenant's RLS context
     * (see {@code TenantContext#activate}) and must run inside a transaction --
     * {@code tpr_item_version} is FORCE-RLS protected, so an UPDATE without a
     * tenant context silently affects zero rows.
     *
     * @return {@code true} when an embedding was generated and stored.
     */
    public boolean indexVersion(UUID versionId, String content) {
        if (versionId == null || !vectorSupport.isAvailable()) {
            return false;
        }
        float[] vector = generateEmbedding(content);
        if (vector == null) {
            return false;
        }
        int updated = entityManager
                .createNativeQuery("UPDATE tpr_item_version SET embedding = CAST(:vec AS vector) WHERE id = :id")
                .setParameter("vec", toVectorLiteral(vector))
                .setParameter("id", versionId)
                .executeUpdate();
        return updated > 0;
    }

    /** Renders a float array as the pgvector text literal {@code [1.0,2.0,...]}. */
    static String toVectorLiteral(float[] vector) {
        StringJoiner joiner = new StringJoiner(",", "[", "]");
        for (float v : vector) {
            joiner.add(Float.toString(v));
        }
        return joiner.toString();
    }

    /**
     * Tolerant extraction: accepts both the {@code {"data":[{"embedding":[...]}]}}
     * shape used by OpenAI/Voyage-style APIs and a flat {@code {"embedding":[...]}}.
     */
    private float[] extractVector(JsonNode response) {
        if (response == null) {
            return null;
        }
        JsonNode values = null;
        if (response.path("data").isArray() && !response.path("data").isEmpty()) {
            values = response.path("data").get(0).path("embedding");
        } else if (response.path("embedding").isArray()) {
            values = response.path("embedding");
        } else if (response.path("embeddings").isArray() && !response.path("embeddings").isEmpty()) {
            values = response.path("embeddings").get(0);
        }
        if (values == null || !values.isArray() || values.isEmpty()) {
            log.warn("Embedding response did not contain a recognisable vector");
            return null;
        }
        if (values.size() != dimensions) {
            log.warn("Embedding provider returned {} dimensions but the column expects {} -- discarding",
                    values.size(), dimensions);
            return null;
        }
        float[] vector = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            vector[i] = (float) values.get(i).asDouble();
        }
        return vector;
    }
}
