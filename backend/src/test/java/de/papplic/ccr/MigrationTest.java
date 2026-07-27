package de.papplic.ccr;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MigrationTest extends BaseIntegrationTest {

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void v9RemovesEnforcementColumn() {
        // The column must not exist after migration
        var result = jdbcTemplate.queryForList(
            "SELECT column_name FROM information_schema.columns " +
            "WHERE table_name = 'tpr_item' AND column_name = 'enforcement'");
        assertThat(result).isEmpty();
    }

    @Test
    void migrationsShouldRunAndSeedDataShouldExist() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // Verify tables exist
            ResultSet tables = conn.getMetaData().getTables(null, "public", "tpr_item", null);
            assertThat(tables.next()).isTrue();

            // Verify seed tenant exists (tenant table has no RLS FORCE — owner bypasses)
            try (var stmt = conn.prepareStatement("SELECT slug FROM tenant WHERE id = ?")) {
                stmt.setObject(1, TestSeeds.TENANT_PAPPLIC);
                ResultSet rs = stmt.executeQuery();
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("slug")).isEqualTo("papplic");
            }
        }
    }
}
