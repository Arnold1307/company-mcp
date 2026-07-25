package de.papplic.ccr.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Startup guard that refuses to run the application when the JPA/Hikari datasource
 * is connected to PostgreSQL as a superuser.
 *
 * <p>Superusers (and table owners) bypass <em>all</em> Row-Level Security policies,
 * even {@code FORCE ROW LEVEL SECURITY}. Stage 1 shipped with the application
 * connecting as the bootstrap superuser {@code tpr}, which silently defeated the
 * tenant-isolation guarantees the schema is designed to enforce. This component
 * fails fast so that misconfiguration is caught at boot rather than surfacing as a
 * cross-tenant data leak at runtime.
 *
 * <p>Runs after database initialization (Flyway) so that the non-superuser role
 * provisioned by {@code V5__provision_app_role.sql} exists before the check.
 *
 * <p>Can be disabled with {@code tpr.rls.validation.enabled=false} (NOT recommended
 * outside of throwaway local experiments).
 */
@Component
@DependsOnDatabaseInitialization
@ConditionalOnProperty(name = "tpr.rls.validation.enabled", havingValue = "true", matchIfMissing = true)
public class RLSValidator {

    private static final Logger log = LoggerFactory.getLogger(RLSValidator.class);

    private final DataSource dataSource;

    public RLSValidator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @PostConstruct
    public void validateNonSuperuserConnection() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT current_user AS name, usesuper FROM pg_user WHERE usename = current_user")) {

            if (!rs.next()) {
                throw new IllegalStateException(
                        "RLS validation failed: unable to determine the current database role from pg_user.");
            }

            String currentUser = rs.getString("name");
            boolean isSuperuser = rs.getBoolean("usesuper");

            if (isSuperuser) {
                throw new IllegalStateException(String.format(
                        "RLS SECURITY VIOLATION: the application datasource is connected as PostgreSQL "
                                + "superuser '%s'. Superusers bypass ALL Row-Level Security policies, "
                                + "defeating tenant isolation. Connect as a non-superuser role (e.g. 'tpr_app') "
                                + "via SPRING_DATASOURCE_USERNAME/SPRING_DATASOURCE_PASSWORD, or set "
                                + "tpr.rls.validation.enabled=false to disable this check "
                                + "(NOT recommended in production).",
                        currentUser));
            }

            log.info("RLS validation passed: application connected as non-superuser role '{}'.", currentUser);
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "RLS validation failed: could not query the current database role from pg_user.", e);
        }
    }
}
