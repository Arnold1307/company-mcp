package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.InputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guards the main configuration against duplicate keys. Spring rejects them at startup,
 * which took down every integration test once (a second top-level {@code company-mcp:} block).
 * This test fails earlier and without a database.
 */
class ApplicationYamlTest {

    private static Yaml strictYaml() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new Yaml(new SafeConstructor(options));
    }

    @Test
    void applicationYmlHasNoDuplicateKeys() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/application.yml")) {
            assertThat(in).as("application.yml on the classpath").isNotNull();
            Map<String, Object> root = strictYaml().load(in);
            assertThat(root).containsKey("company-mcp");
        }
    }

    @Test
    void standaloneAndIntegratedProfilesControlIncidentForwarding() throws Exception {
        assertIncidentForwarding("/application-standalone.yml", false);
        assertIncidentForwarding("/application-integrated.yml", true);
    }

    private void assertIncidentForwarding(String resource, boolean enabled) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            assertThat(in).as(resource + " on the classpath").isNotNull();
            Map<String, Object> root = strictYaml().load(in);
            Map<?, ?> companyMcp = (Map<?, ?>) root.get("company-mcp");
            Map<?, ?> incidents = (Map<?, ?>) companyMcp.get("incidents");
            assertThat(incidents.get("feedback-enabled")).isEqualTo(enabled);
        }
    }

    @Test
    void strictLoaderRejectsDuplicateTopLevelKeys() {
        // Proves the check above is real: the same shape as the original bug must be refused.
        String duplicated = "company-mcp:\n  a: 1\ngateway:\n  b: 2\ncompany-mcp:\n  c: 3\n";
        assertThatThrownBy(() -> strictYaml().load(duplicated))
                .hasMessageContaining("company-mcp");
    }
}
