package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.ActorType;
import de.papplic.ccr.common.events.GovernanceEvents.AuditEntry;
import de.papplic.ccr.common.events.GovernanceEvents.Outcome;
import de.papplic.ccr.governance.GovernanceModels.AuditChainStatusDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Characterization of the governance audit hash chain: entries written through
 * {@link GovernanceAuditService#record} must verify, and a changed row must be pinpointed
 * by {@link GovernanceAuditService#verifyChain}. Each test uses its own action marker so
 * the assertions only look at the rows it wrote.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GovernanceAuditChainIntegrationTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;

    @Autowired
    private GovernanceAuditService audit;

    @Autowired
    private TenantTx tenantTx;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void recordedEntriesFormAValidChain() {
        String marker = marker("OK");
        audit.record(entry(marker, Map.of("n", 1)));
        audit.record(entry(marker, Map.of("n", 2)));

        AuditChainStatusDto status = audit.verifyChain(TENANT);

        assertThat(status.valid()).isTrue();
        assertThat(status.checked()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void alteredDetailsBreakTheChainAtTheAlteredRow() {
        String marker = marker("TAMPER");
        audit.record(entry(marker, Map.of("n", 1)));
        audit.record(entry(marker, Map.of("n", 2)));
        audit.record(entry(marker, Map.of("n", 3)));
        List<Long> seqs = seqsOf(marker);
        long alteredSeq = seqs.get(1);
        String original = detailsOf(alteredSeq);

        try {
            setDetails(alteredSeq, "{\"n\": 999}");

            AuditChainStatusDto status = audit.verifyChain(TENANT);

            assertThat(status.valid()).isFalse();
            assertThat(status.firstBrokenSeq()).isEqualTo(alteredSeq);
        } finally {
            // Restore the row so the shared tenant chain verifies again for the other tests.
            setDetails(alteredSeq, original);
        }
        assertThat(audit.verifyChain(TENANT).valid()).isTrue();
    }

    @Test
    void detailsThatCannotBeSerializedAreStoredAsEmptyObjectAndChainStaysValid() {
        String marker = marker("BADDETAIL");

        audit.record(entry(marker, Map.of("bad", new ThrowingOnSerialize())));

        List<Long> seqs = seqsOf(marker);
        assertThat(seqs).hasSize(1);
        assertThat(detailsOf(seqs.getFirst())).isEqualTo("{}");
        assertThat(audit.verifyChain(TENANT).valid()).isTrue();
    }

    @Test
    void appRoleCannotUpdateAuditRows() {
        String marker = marker("NOUPDATE");
        audit.record(entry(marker, Map.of("n", 1)));
        long seq = seqsOf(marker).getFirst();

        assertThatThrownBy(() -> tenantTx.runVoid(TENANT, () -> jdbc
                .sql("update governance_audit_log set details = cast(? as jsonb) where seq = ?")
                .param("{\"n\": 2}")
                .param(seq)
                .update()))
                .rootCause()
                .hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");
        assertThat(detailsOf(seq)).isEqualTo("{\"n\": 1}");
    }

    @Test
    void appRoleCannotDeleteAuditRows() {
        String marker = marker("NODELETE");
        audit.record(entry(marker, Map.of("n", 1)));
        long seq = seqsOf(marker).getFirst();

        assertThatThrownBy(() -> tenantTx.runVoid(TENANT, () -> jdbc
                .sql("delete from governance_audit_log where seq = ?")
                .param(seq)
                .update()))
                .rootCause()
                .hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");
        assertThat(seqsOf(marker)).containsExactly(seq);
    }

    /** A value Jackson cannot serialize: its getter fails. (An empty bean serializes as {} in Jackson 3.) */
    public static final class ThrowingOnSerialize {
        public String getBoom() {
            throw new IllegalStateException("cannot serialize");
        }
    }

    private static String marker(String label) {
        return "CHAIN_" + label + "_" + UUID.randomUUID();
    }

    private static AuditEntry entry(String action, Map<String, Object> details) {
        return new AuditEntry(TENANT, TestSeeds.USER_ALICE, ActorType.USER, "Alice",
                action, "test", "obj", Outcome.SUCCESS, details);
    }

    private List<Long> seqsOf(String action) {
        return inTenant(() -> jdbc.sql("select seq from governance_audit_log where action = ? order by seq")
                .param(action)
                .query(Long.class)
                .list());
    }

    private String detailsOf(long seq) {
        return inTenant(() -> jdbc.sql("select details::text from governance_audit_log where seq = ?")
                .param(seq)
                .query(String.class)
                .single());
    }

    /**
     * Simulates tampering by someone who bypasses the application role: the migration owner
     * (superuser) with triggers suspended via {@code session_replication_role = replica}.
     * The app role itself can no longer change rows (see the append-only tests above).
     */
    private void setDetails(long seq, String detailsJson) {
        try (Connection owner = ownerConnection()) {
            try (Statement st = owner.createStatement()) {
                st.execute("set session_replication_role = replica");
            }
            try (PreparedStatement ps = owner.prepareStatement(
                    "update governance_audit_log set details = cast(? as jsonb) where seq = ?")) {
                ps.setString(1, detailsJson);
                ps.setLong(2, seq);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("owner update failed", e);
        }
    }

    private <T> T inTenant(Supplier<T> work) {
        return tenantTx.run(TENANT, work);
    }
}
