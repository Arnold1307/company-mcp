package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityValidatorTest {

    @Test
    void nonProductionProfile_allowsDefaultCredentials() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "change-me");
        env.setProperty("spring.datasource.password", "tpr_app");

        ProductionSecurityValidator validator = new ProductionSecurityValidator(env);
        assertThatCode(validator::validateProductionSecurity).doesNotThrowAnyException();
    }

    @Test
    void productionProfile_rejectsDefaultEntraSecret() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "change-me");
        env.setProperty("spring.datasource.password", "super-secret-pw-123");

        ProductionSecurityValidator validator = new ProductionSecurityValidator(env);
        assertThatThrownBy(validator::validateProductionSecurity)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENTRA_CLIENT_SECRET");
    }

    @Test
    void productionProfile_rejectsDefaultDatabasePassword() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("production");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "real-entra-secret-xyz");
        env.setProperty("spring.datasource.password", "tpr_app");

        ProductionSecurityValidator validator = new ProductionSecurityValidator(env);
        assertThatThrownBy(validator::validateProductionSecurity)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD");
    }

    @Test
    void productionProfile_rejectsDefaultFlywayOwnerPassword() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "real-entra-secret-xyz");
        env.setProperty("spring.datasource.password", "secure-db-password-456");
        env.setProperty("spring.flyway.password", "tpr");

        ProductionSecurityValidator validator = new ProductionSecurityValidator(env);
        assertThatThrownBy(validator::validateProductionSecurity)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_FLYWAY_PASSWORD");
    }

    @Test
    void productionProfile_acceptsSecureCredentials() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "super-secure-secret-abc");
        env.setProperty("spring.datasource.password", "secure-db-password-xyz");
        env.setProperty("spring.flyway.password", "secure-owner-password-789");

        ProductionSecurityValidator validator = new ProductionSecurityValidator(env);
        assertThatCode(validator::validateProductionSecurity).doesNotThrowAnyException();
    }
}
