package de.papplic.ccr;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    /**
     * V10: at most one PUBLISHED version per item and channel, enforced by the database.
     * Without this, two concurrent publish calls could both pass the application-level check.
     */
    @Test
    void v10RejectsSecondPublishedVersionInSameChannel() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // The seed item already has one PUBLISHED STABLE version. RLS needs the tenant context.
                try (var set = conn.prepareStatement("SELECT set_config('app.current_tenant_id', ?, true)")) {
                    set.setString(1, TestSeeds.TENANT_PAPPLIC.toString());
                    set.executeQuery().close();
                }
                try (var insert = conn.prepareStatement("""
                        INSERT INTO tpr_item_version
                            (tenant_id, item_id, version_number, channel, lifecycle, content_type, content)
                        VALUES (?, ?, '9.9.9', 'STABLE', 'PUBLISHED', 'PROMPT_TEMPLATE', 'duplicate')
                        """)) {
                    insert.setObject(1, TestSeeds.TENANT_PAPPLIC);
                    insert.setObject(2, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT);
                    assertThatThrownBy(insert::executeUpdate)
                            .isInstanceOf(SQLException.class)
                            .satisfies(e -> assertThat(((SQLException) e).getSQLState()).isEqualTo("23505"));
                }
            } finally {
                conn.rollback();
            }
        }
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
