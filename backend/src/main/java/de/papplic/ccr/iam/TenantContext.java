package de.papplic.ccr.iam;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TenantContext {

    private final EntityManager entityManager;

    public void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }
}
