package de.papplic.ccr;

import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

// Boot 4 no longer creates a WebTestClient bean implicitly; this opts every integration test in.
@AutoConfigureWebTestClient
@ActiveProfiles("test")
public abstract class BaseIntegrationTest {

    // pgvector/pgvector:pg16 is the stock postgres:16 image with the `vector`
    // extension pre-installed, so V7 can CREATE EXTENSION vector and the
    // semantic-search tests exercise the real vector code path instead of
    // silently falling back to full-text search.
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg16")
                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("tpr")
                    .withUsername("tpr")
                    .withPassword("tpr");

    // Testcontainers' postgres image makes the configured POSTGRES_USER ("tpr") the
    // bootstrap superuser. Superusers always bypass Row Level Security, regardless of
    // FORCE ROW LEVEL SECURITY, which would make RLS tests pass vacuously. We provision
    // a separate non-superuser login role that the application (JPA/Hikari) connects as,
    // while Flyway keeps migrating the schema as the superuser owner "tpr".
    static final String APP_ROLE = "tpr_app";
    static final String APP_ROLE_PASSWORD = "tpr_app";

    static {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE " + APP_ROLE + " LOGIN PASSWORD '" + APP_ROLE_PASSWORD + "'");
            statement.execute("GRANT USAGE ON SCHEMA public TO " + APP_ROLE);
            statement.execute("ALTER DEFAULT PRIVILEGES FOR ROLE " + POSTGRES.getUsername()
                    + " IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO " + APP_ROLE);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to provision non-superuser application role", e);
        }
    }

    /**
     * Opens a connection as the migration owner (superuser), bypassing the application role.
     * Only for tests that must simulate access outside the app's privileges, e.g. tampering.
     */
    protected static Connection ownerConnection() throws SQLException {
        return POSTGRES.createConnection("");
    }

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        // Flyway migrates the schema using the superuser owner role.
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);

        // The application datasource (JPA/Hikari) connects as the non-superuser role
        // so that Row Level Security policies are actually enforced in tests.
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_ROLE);
        registry.add("spring.datasource.password", () -> APP_ROLE_PASSWORD);
    }
}
