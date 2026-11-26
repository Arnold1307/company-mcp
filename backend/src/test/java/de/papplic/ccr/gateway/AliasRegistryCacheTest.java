package de.papplic.ccr.gateway;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelRegistryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verhalten des Alias-Caches in {@link AliasRegistryService}: Treffer, Invalidierung über
 * {@code saveAlias}, keine Negativ-Caches und Normalisierung des Alias-Schlüssels.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AliasRegistryCacheTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;

    @Autowired
    private AliasRegistryService aliases;

    @Autowired
    private ModelRegistryService models;

    /** Eindeutiger Alias pro Testlauf, damit geteilte Datenbanken keine Kollisionen erzeugen. */
    private static String uniqueAlias(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void resolve_secondCall_returnsCachedInstance() {
        AliasResolution first = aliases.resolve(TENANT, "standard", DataClassification.INTERNAL);
        AliasResolution second = aliases.resolve(TENANT, "standard", DataClassification.INTERNAL);

        assertThat(second).isSameAs(first);
    }

    @Test
    void resolve_aliasNameIsNormalized_sharesOneCacheEntry() {
        AliasResolution plain = aliases.resolve(TENANT, "standard", DataClassification.INTERNAL);
        AliasResolution padded = aliases.resolve(TENANT, "  STANDARD ", DataClassification.INTERNAL);

        assertThat(padded).isSameAs(plain);
        assertThat(padded.alias()).isEqualTo("standard");
    }

    @Test
    void saveAlias_invalidatesCachedResolution() {
        String alias = uniqueAlias("cache-invalidate");
        aliases.saveAlias(TENANT, new ModelAlias(alias, DataClassification.INTERNAL, "gpt-4o", null, 1_000));
        assertThat(aliases.resolve(TENANT, alias, DataClassification.INTERNAL).timeoutMs()).isEqualTo(1_000);

        aliases.saveAlias(TENANT, new ModelAlias(alias, DataClassification.INTERNAL, "gpt-4o", null, 2_000));

        assertThat(aliases.resolve(TENANT, alias, DataClassification.INTERNAL).timeoutMs()).isEqualTo(2_000);
    }

    @Test
    void resolve_unknownAlias_isNotCached_andSeesLaterSave() {
        String alias = uniqueAlias("cache-late");
        assertThatThrownBy(() -> aliases.resolve(TENANT, alias, DataClassification.INTERNAL))
                .isInstanceOf(UnknownAliasException.class);

        aliases.saveAlias(TENANT, new ModelAlias(alias, DataClassification.INTERNAL, "gpt-4o", null, 30_000));

        AliasResolution resolved = aliases.resolve(TENANT, alias, DataClassification.INTERNAL);
        assertThat(resolved.model().modelId()).isEqualTo("gpt-4o");
    }

    @Test
    void resolve_sameAliasDifferentClassification_hasSeparateEntries() {
        String alias = uniqueAlias("cache-class");
        aliases.saveAlias(TENANT, new ModelAlias(alias, DataClassification.INTERNAL, "gpt-4o", null, 1_000));
        aliases.saveAlias(TENANT, new ModelAlias(alias, DataClassification.CONFIDENTIAL, "azure/gpt-4o", null, 5_000));

        assertThat(aliases.resolve(TENANT, alias, DataClassification.INTERNAL).timeoutMs()).isEqualTo(1_000);
        assertThat(aliases.resolve(TENANT, alias, DataClassification.CONFIDENTIAL).timeoutMs()).isEqualTo(5_000);
    }

    @Test
    void modellfreigabeDeaktiviert_wirktSofortTrotzCache() {
        assertThat(aliases.resolve(TENANT, "standard", DataClassification.INTERNAL).model().modelId())
                .isEqualTo("gpt-4o"); // Cache befüllen
        ApprovedModel original = models.findModel(TENANT, "gpt-4o").orElseThrow();
        try {
            models.save(TENANT, new ApprovedModel(original.modelId(), original.displayName(), original.provider(),
                    original.maxClassification(), original.hostingType(), original.description(), false));

            assertThatThrownBy(() -> aliases.resolve(TENANT, "standard", DataClassification.INTERNAL))
                    .isInstanceOf(UnknownAliasException.class);
        } finally {
            models.save(TENANT, original);
        }
    }
}
