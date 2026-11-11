package de.papplic.ccr.gateway;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AliasRegistryServiceTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;

    @Autowired
    private AliasRegistryService aliases;

    @Test
    void resolve_standardInternal_returnsGpt4o() {
        AliasResolution resolved = aliases.resolve(TENANT, "standard", DataClassification.INTERNAL);

        assertThat(resolved.alias()).isEqualTo("standard");
        assertThat(resolved.dataClassification()).isEqualTo(DataClassification.INTERNAL);
        assertThat(resolved.model().modelId()).isEqualTo("gpt-4o");
        assertThat(resolved.model().provider()).isEqualTo("OpenAI");
        assertThat(resolved.fallback()).isNull();
        assertThat(resolved.timeoutMs()).isEqualTo(30_000);
    }

    @Test
    void resolve_gruendlichConfidential_returnsBedrockWithFallback() {
        AliasResolution resolved = aliases.resolve(TENANT, "gruendlich", DataClassification.CONFIDENTIAL);

        assertThat(resolved.model().modelId()).isEqualTo("aws/claude-3-5-sonnet");
        assertThat(resolved.fallback()).isNotNull();
        assertThat(resolved.fallback().modelId()).isEqualTo("ollama/llama3");
    }

    @Test
    void resolve_unknownAlias_throwsUnknownAlias() {
        assertThatThrownBy(() -> aliases.resolve(TENANT, "does-not-exist", DataClassification.INTERNAL))
                .isInstanceOf(UnknownAliasException.class)
                .extracting(ex -> ((UnknownAliasException) ex).getCode())
                .isEqualTo(UnknownAliasException.CODE);
    }

    @Test
    void resolve_personenbezogenToAnthropicAlias_throwsDataClassNotAllowed() {
        aliases.saveAlias(TENANT, new ModelAlias(
                "leaky",
                DataClassification.RESTRICTED,
                "claude-3-5-sonnet",
                null,
                30_000));

        assertThatThrownBy(() -> aliases.resolve(TENANT, "leaky", DataClassification.RESTRICTED))
                .isInstanceOf(DataClassNotAllowedException.class)
                .satisfies(ex -> {
                    DataClassNotAllowedException denied = (DataClassNotAllowedException) ex;
                    assertThat(denied.getCode()).isEqualTo(DataClassNotAllowedException.CODE);
                    assertThat(denied.getProvider()).isEqualTo("Anthropic");
                });
    }
}
