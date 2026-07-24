package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RLSValidator}. The datasource is mocked so the pure
 * "is the connected role a superuser?" decision logic can be exercised without
 * a live PostgreSQL instance. The full integration suite (all tests extending
 * {@code BaseIntegrationTest}) additionally exercises the real bean initializing
 * under the non-superuser {@code tpr_app} role.
 */
class RLSValidatorTest {

    private RLSValidator validatorForRole(String roleName, boolean superuser) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet resultSet = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(ArgumentMatchers.anyString())).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getString("name")).thenReturn(roleName);
        when(resultSet.getBoolean("usesuper")).thenReturn(superuser);

        return new RLSValidator(dataSource);
    }

    @Test
    void rejectsSuperuserConnection() throws Exception {
        RLSValidator validator = validatorForRole("tpr", true);

        assertThatThrownBy(validator::validateNonSuperuserConnection)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("superuser");
    }

    @Test
    void allowsNonSuperuserConnection() throws Exception {
        RLSValidator validator = validatorForRole("tpr_app", false);

        assertThatCode(validator::validateNonSuperuserConnection)
                .doesNotThrowAnyException();
    }
}
