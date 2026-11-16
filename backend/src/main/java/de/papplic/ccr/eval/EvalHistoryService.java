package de.papplic.ccr.eval;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.eval.EvalProperties.EvalRunListItem;
import de.papplic.ccr.eval.EvalProperties.EvalRunResponse;
import de.papplic.ccr.iam.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvalHistoryService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final ObjectMapper objectMapper;

    public UUID save(UUID tenantId, UUID userId, EvalRunResponse response) {
        UUID id = UUID.randomUUID();
        String json = objectMapper.writeValueAsString(response);
        tenantTx.runVoid(tenantId, () -> jdbc.sql(
                        "insert into eval_run (id, tenant_id, user_id, created_at, response_json) values (?, ?, ?, ?, ?)")
                .params(id, tenantId, userId, Timestamp.from(Instant.now()), json)
                .update());
        return id;
    }

    public List<EvalRunListItem> list(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select id, created_at, response_json from eval_run where user_id = ? order by created_at desc")
                .param(userId)
                .query((rs, i) -> {
                    EvalRunResponse parsed = objectMapper.readValue(rs.getString(3), EvalRunResponse.class);
                    return new EvalRunListItem(
                            rs.getObject(1, UUID.class),
                            rs.getTimestamp(2).toInstant(),
                            parsed.summary());
                })
                .list());
    }

    public EvalRunResponse get(UUID tenantId, UUID userId, UUID id) {
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select response_json from eval_run where id = ? and user_id = ?")
                .params(id, userId)
                .query(String.class)
                .optional()
                .map(json -> objectMapper.readValue(json, EvalRunResponse.class))
                .orElseThrow(() -> new ForbiddenException("Eval run not found or not owned by you")));
    }

    public void delete(UUID tenantId, UUID userId, UUID id) {
        tenantTx.runVoid(tenantId, () -> {
            int deleted = jdbc.sql("delete from eval_run where id = ? and user_id = ?")
                    .params(id, userId)
                    .update();
            if (deleted == 0) {
                throw new ForbiddenException("Eval run not found or not owned by you");
            }
        });
    }
}
