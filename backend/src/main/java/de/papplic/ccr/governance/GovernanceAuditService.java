package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.AuditEntry;
import de.papplic.ccr.governance.GovernanceModels.AuditChainStatusDto;
import de.papplic.ccr.governance.GovernanceModels.GovernanceAuditEventDto;
import de.papplic.ccr.iam.TenantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class GovernanceAuditService {

    public static final String GENESIS_HASH = "0".repeat(64);

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final TenantRepository tenantRepository;
    private final Clock clock;
    private final JsonMapper canonicalMapper = JsonMapper.builder()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .build();

    public void record(AuditEntry entry) {
        tenantTx.runVoid(entry.tenantId(), () -> {
            String prevHash = jdbc.sql("""
                    select hash from governance_audit_log
                    order by seq desc limit 1""")
                    .query(String.class).optional().orElse(GENESIS_HASH);

            long tsMillis = Instant.now(clock).toEpochMilli();
            Instant ts = Instant.ofEpochMilli(tsMillis);
            String detailsJson = toCanonicalJson(entry.details());
            String payload = buildHashPayload(
                    prevHash, entry.tenantId(), tsMillis,
                    entry.actorId(), entry.actorType().name(), entry.actorDisplay(),
                    entry.action(), entry.objectType(), entry.objectId(),
                    entry.outcome().name(), detailsJson);
            String hash = sha256Hex(payload);

            jdbc.sql("""
                    insert into governance_audit_log (
                        id, tenant_id, ts, actor_id, actor_type, actor_display,
                        action, object_type, object_id, outcome, details, prev_hash, hash)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?)""")
                    .params(UUID.randomUUID(), entry.tenantId(), Timestamp.from(ts),
                            entry.actorId(), entry.actorType().name(), entry.actorDisplay(),
                            entry.action(), entry.objectType(), entry.objectId(),
                            entry.outcome().name(), detailsJson, prevHash, hash)
                    .update();
        });
    }

    public List<GovernanceAuditEventDto> list(UUID tenantId, String action, String objectType, int page, int size) {
        return tenantTx.run(tenantId, () -> {
            StringBuilder sql = new StringBuilder("""
                    select id, seq, ts, actor_id, actor_type, actor_display,
                           action, object_type, object_id, outcome, details::text, prev_hash, hash
                    from governance_audit_log where 1=1""");
            if (action != null && !action.isBlank()) sql.append(" and action = :action");
            if (objectType != null && !objectType.isBlank()) sql.append(" and object_type = :objectType");
            sql.append(" order by seq desc limit :limit offset :offset");

            var spec = jdbc.sql(sql.toString());
            if (action != null && !action.isBlank()) spec = spec.param("action", action.trim());
            if (objectType != null && !objectType.isBlank()) spec = spec.param("objectType", objectType.trim());
            spec = spec.param("limit", size).param("offset", page * size);

            return spec.query((rs, i) -> new GovernanceAuditEventDto(
                    rs.getObject(1, UUID.class),
                    rs.getLong(2),
                    rs.getTimestamp(3).toInstant(),
                    rs.getObject(4, UUID.class),
                    rs.getString(5),
                    rs.getString(6),
                    rs.getString(7),
                    rs.getString(8),
                    rs.getString(9),
                    rs.getString(10),
                    rs.getString(11),
                    rs.getString(12),
                    rs.getString(13)
            )).list();
        });
    }

    public AuditChainStatusDto verifyChain(UUID tenantId) {
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> rows = jdbc.sql("""
                    select seq, ts, actor_id, actor_type, actor_display,
                           action, object_type, object_id, outcome, details::text as details_json,
                           prev_hash, hash
                    from governance_audit_log
                    order by seq asc""")
                    .query().listOfRows();

            String expectedPrev = GENESIS_HASH;
            long checked = 0;
            for (var row : rows) {
                checked++;
                long seq = ((Number) row.get("seq")).longValue();
                String prevHash = (String) row.get("prev_hash");
                String storedHash = (String) row.get("hash");

                if (!expectedPrev.equals(prevHash)) {
                    return new AuditChainStatusDto(false, checked, seq);
                }

                long tsMillis = ((Timestamp) row.get("ts")).toInstant().toEpochMilli();
                String canonicalDetails = normalizeJson((String) row.get("details_json"));
                String expectedPayload = buildHashPayload(
                        prevHash,
                        tenantId,
                        tsMillis,
                        (UUID) row.get("actor_id"),
                        (String) row.get("actor_type"),
                        (String) row.get("actor_display"),
                        (String) row.get("action"),
                        (String) row.get("object_type"),
                        (String) row.get("object_id"),
                        (String) row.get("outcome"),
                        canonicalDetails);
                String recomputed = sha256Hex(expectedPayload);
                if (!recomputed.equals(storedHash)) {
                    return new AuditChainStatusDto(false, checked, seq);
                }
                expectedPrev = storedHash;
            }
            return new AuditChainStatusDto(true, checked, null);
        });
    }

    @Scheduled(cron = "0 15 * * * *")
    public void verifyAllTenantsScheduled() {
        try {
            tenantRepository.findAll().forEach(tenant -> {
                try {
                    AuditChainStatusDto status = verifyChain(tenant.getId());
                    if (!status.valid()) {
                        log.error("ALERT: Governance audit chain broken for tenant {} at seq {}",
                                tenant.getId(), status.firstBrokenSeq());
                    }
                } catch (Exception ex) {
                    // A check that could not run is an operational problem, not a debug detail.
                    log.error("Audit chain check failed for tenant {}: {}", tenant.getId(), ex.getMessage(), ex);
                }
            });
        } catch (Exception ex) {
            log.error("Audit chain check could not list tenants: {}", ex.getMessage(), ex);
        }
    }

    private String toCanonicalJson(Map<String, Object> details) {
        try {
            if (details == null || details.isEmpty()) return "{}";
            return canonicalMapper.writeValueAsString(new TreeMap<>(details));
        } catch (Exception e) {
            // The entry is still recorded (with empty details) so the chain is not interrupted.
            log.warn("Audit details could not be serialized and were stored as an empty object: {}", e.getMessage());
            return "{}";
        }
    }

    private String normalizeJson(String rawJson) {
        try {
            if (rawJson == null || rawJson.isBlank()) return "{}";
            Object tree = canonicalMapper.readValue(rawJson, Object.class);
            return canonicalMapper.writeValueAsString(tree);
        } catch (Exception e) {
            return rawJson != null ? rawJson : "{}";
        }
    }

    private static String buildHashPayload(
            String prevHash, UUID tenantId, long tsMillis, UUID actorId, String actorType,
            String actorDisplay, String action, String objectType, String objectId,
            String outcome, String detailsJson
    ) {
        return String.join("|",
                prevHash,
                String.valueOf(tenantId),
                String.valueOf(tsMillis),
                actorId != null ? actorId.toString() : "",
                actorType != null ? actorType : "",
                actorDisplay != null ? actorDisplay : "",
                action != null ? action : "",
                objectType != null ? objectType : "",
                objectId != null ? objectId : "",
                outcome != null ? outcome : "",
                detailsJson != null ? detailsJson : "{}"
        );
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
