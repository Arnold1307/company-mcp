package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityValidatorFlywayTest {

    @Test
    void productionProfile_rejectsDefaultFlywayPassword() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "real-entra-secret-xyz");
        env.setProperty("spring.datasource.password", "super-secret-pw-123");
        env.setProperty("spring.flyway.password", "tpr");

        assertThatThrownBy(new ProductionSecurityValidator(env)::validateProductionSecurity)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_FLYWAY_PASSWORD");
    }

    @Test
    void productionProfile_acceptsNonDefaultCredentials() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.security.oauth2.client.registration.entra-id.client-secret", "real-entra-secret-xyz");
        env.setProperty("spring.datasource.password", "super-secret-pw-123");
        env.setProperty("spring.flyway.password", "owner-secret-pw-456");

        assertThatCode(new ProductionSecurityValidator(env)::validateProductionSecurity).doesNotThrowAnyException();
    }
}
