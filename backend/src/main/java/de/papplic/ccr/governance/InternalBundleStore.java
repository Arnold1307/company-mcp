package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class InternalBundleStore {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    public void put(UUID tenantId, String ref, byte[] data, String sha256) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql("""
                        insert into bundle_blob (ref, tenant_id, sha256, size_bytes, data)
                        values (?, ?, ?, ?, ?)
                        on conflict (ref) do update set
                            sha256 = excluded.sha256,
                            size_bytes = excluded.size_bytes,
                            data = excluded.data""")
                .params(ref, tenantId, sha256, (long) data.length, data)
                .update());
    }

    public Optional<byte[]> get(UUID tenantId, String ref) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select data from bundle_blob where ref = ?")
                .param(ref)
                .query((rs, rowNum) -> rs.getBytes("data"))
                .optional());
    }

    public boolean exists(UUID tenantId, String ref) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select count(*) from bundle_blob where ref = ?")
                .param(ref)
                .query(Long.class)
                .single() > 0);
    }
}
