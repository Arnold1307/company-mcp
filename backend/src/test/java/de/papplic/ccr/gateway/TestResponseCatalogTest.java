package de.papplic.ccr.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestResponseCatalogTest {
    @Test
    void cannedResponsesRequireExplicitTestModeOutsideTestProfile() {
        TestResponseCatalog catalog = catalog(new MockEnvironment());
        assertThatThrownBy(catalog::chatCompletions).isInstanceOf(UnknownAliasException.class);
        assertThatThrownBy(catalog::embeddings).isInstanceOf(UnknownAliasException.class);
        assertThatThrownBy(catalog::messages).isInstanceOf(UnknownAliasException.class);
    }

    @Test
    void springProfileNamedTestDoesNotEnablePreparedReplies() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        TestResponseCatalog catalog = catalog(environment);
        assertThat(catalog.isEnabled()).isFalse();
        assertThatThrownBy(catalog::chatCompletions).isInstanceOf(UnknownAliasException.class);
        assertThatThrownBy(catalog::embeddings).isInstanceOf(UnknownAliasException.class);
        assertThatThrownBy(catalog::messages).isInstanceOf(UnknownAliasException.class);
    }

    @Test
    void explicitSwitchReadsPreparedRepliesFromTheTestClasspath() {
        MockEnvironment environment = new MockEnvironment().withProperty("gateway.test-mode.enabled", "true");
        TestResponseCatalog catalog = catalog(environment);
        assertThat(catalog.isEnabled()).isTrue();
        assertThat(catalog.chatCompletions().choices().getFirst().message().content()).isEqualTo("TEST_RESPONSE");
        assertThat(catalog.embeddings().model()).isEqualTo("test");
        assertThat(catalog.messages()).containsEntry("model", "test");
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "kubernetes", "PROD"})
    void productionRejectsDemoResponsesEvenIfExplicitlyEnabled(String profile) {
        MockEnvironment environment = new MockEnvironment().withProperty("gateway.test-mode.enabled", "true");
        environment.setActiveProfiles("test", profile);
        TestResponseCatalog catalog = catalog(environment);
        assertThatThrownBy(catalog::chatCompletions).isInstanceOf(UnknownAliasException.class);
        assertThatThrownBy(catalog::embeddings).isInstanceOf(UnknownAliasException.class);
    }

    private static TestResponseCatalog catalog(MockEnvironment environment) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.register(TestResponseCatalog.class);
            context.refresh();
            return context.getBean(TestResponseCatalog.class);
        }
    }
}
