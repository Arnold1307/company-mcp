package de.papplic.ccr.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;

/**
 * Startup validation for production environments.
 *
 * <p>Ensures that production deployments do not run with insecure placeholder credentials
 * such as the default {@code change-me} client secret or default database passwords.
 */
@Component
public class ProductionSecurityValidator {

    private static final Logger log = LoggerFactory.getLogger(ProductionSecurityValidator.class);
    private static final Set<String> PROD_PROFILES = Set.of("prod", "production");

    private final Environment environment;

    public ProductionSecurityValidator(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validateProductionSecurity() {
        boolean isProduction = Arrays.stream(environment.getActiveProfiles())
                .map(String::toLowerCase)
                .anyMatch(PROD_PROFILES::contains);

        if (!isProduction) {
            return;
        }

        String clientSecret = environment.getProperty("spring.security.oauth2.client.registration.entra-id.client-secret");
        if (clientSecret == null || clientSecret.isBlank() || "change-me".equalsIgnoreCase(clientSecret.trim())) {
            throw new IllegalStateException(
                    "PRODUCTION SECURITY VIOLATION: ENTRA_CLIENT_SECRET is missing or set to placeholder 'change-me'. "
                            + "A valid Microsoft Entra ID client secret must be provided in production.");
        }

        String dbPassword = environment.getProperty("spring.datasource.password");
        if (dbPassword == null || dbPassword.isBlank() || "tpr_app".equalsIgnoreCase(dbPassword.trim())) {
            throw new IllegalStateException(
                    "PRODUCTION SECURITY VIOLATION: SPRING_DATASOURCE_PASSWORD is set to default 'tpr_app'. "
                            + "A secure database password must be configured in production.");
        }

        String flywayPassword = environment.getProperty("spring.flyway.password");
        if (flywayPassword == null || flywayPassword.isBlank() || "tpr".equalsIgnoreCase(flywayPassword.trim())) {
            throw new IllegalStateException(
                    "PRODUCTION SECURITY VIOLATION: SPRING_FLYWAY_PASSWORD is missing or set to default 'tpr'. "
                            + "A secure migration (owner) password must be configured in production.");
        }

        log.info("Production security validation passed: credentials are non-default.");
    }
}
