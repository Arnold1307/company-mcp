package de.papplic.ccr.search;

import de.papplic.ccr.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression guard: the Anthropic API key must never be reused as the embedding credential.
 * Before this change it was sent to {@code search.embedding.url}, which defaults to an
 * Anthropic host that does not serve embeddings. Embeddings now need their own key.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "anthropic.api-key=sk-ant-must-not-be-used-for-embeddings")
class EmbeddingConfigTest extends BaseIntegrationTest {

    @Autowired
    EmbeddingService embeddingService;

    @Test
    void anthropicKeyAloneDoesNotEnableEmbeddings() {
        assertThat(embeddingService.isConfigured()).isFalse();
    }
}
