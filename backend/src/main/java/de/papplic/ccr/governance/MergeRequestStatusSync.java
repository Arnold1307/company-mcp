package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.MergeRequestStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Copies merge-request and pipeline status from the {@link MergeRequestGateway} onto open
 * submissions ({@code CHECKING}, {@code IN_REVIEW}, {@code APPROVED}) of one tenant.
 * A gateway failure for one project is logged and skips only that project.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MergeRequestStatusSync {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final MergeRequestGateway mrGateway;
    private final GitLabProperties gitLabProps;
    private final Clock clock;

    public void pollOpenMergeRequestsForTenant(UUID tenantId) {
        tenantTx.runVoid(tenantId, () -> {
            List<Map<String, Object>> rows = jdbc.sql("""
                    select id, mr_project_path, mr_iid, mr_state, pipeline_status
                    from submission
                    where mr_iid is not null and state in ('CHECKING', 'IN_REVIEW', 'APPROVED')""")
                    .query().listOfRows();
            for (var entry : groupByProject(rows).entrySet()) {
                syncProject(entry.getKey(), entry.getValue());
            }
        });
    }

    private Map<String, List<Map<String, Object>>> groupByProject(List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> byProject = new LinkedHashMap<>();
        for (var row : rows) {
            String proj = (String) row.get("mr_project_path");
            if (proj == null || proj.isBlank()) {
                proj = gitLabProps.group() + "/skills";
            }
            byProject.computeIfAbsent(proj, k -> new ArrayList<>()).add(row);
        }
        return byProject;
    }

    private void syncProject(String projectPath, List<Map<String, Object>> rows) {
        List<Integer> iids = rows.stream().map(MergeRequestStatusSync::iid).filter(Objects::nonNull).toList();
        if (iids.isEmpty()) {
            return;
        }
        try {
            Map<Integer, MergeRequestStatus> statusMap = mrGateway.statuses(projectPath, iids);
            Timestamp now = Timestamp.from(Instant.now(clock));
            for (var row : rows) {
                Integer iid = iid(row);
                MergeRequestStatus st = iid != null ? statusMap.get(iid) : null;
                if (st != null) {
                    jdbc.sql("""
                            update submission
                            set mr_state = ?, pipeline_status = ?, mr_checked_at = ?
                            where id = ?""")
                            .params(st.mrState(), st.pipelineStatus(), now, (UUID) row.get("id"))
                            .update();
                }
            }
        } catch (Exception ex) {
            log.debug("MR status poll failed for project {}: {}", projectPath, ex.getMessage());
        }
    }

    private static Integer iid(Map<String, Object> row) {
        Object raw = row.get("mr_iid");
        return raw != null ? ((Number) raw).intValue() : null;
    }
}
