package de.papplic.ccr.audit;

import de.papplic.ccr.iam.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.Predicate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuditEventService {
    private static final int MAX_RESULTS = 500;

    private final AuditEventRepository repository;
    private final TenantContext tenantContext;

    @PersistenceContext
    private EntityManager entityManager;

    /** Joins the caller's write transaction so a mutation and its event commit atomically. */
    @Transactional
    public void record(UUID tenantId, UUID actorId, String action, String targetType,
                       UUID targetId, Map<String, Object> details) {
        AuditEvent event = new AuditEvent();
        event.setTenantId(tenantId);
        event.setActorId(actorId);
        event.setAction(action);
        event.setTargetType(targetType);
        event.setTargetId(targetId);
        event.setDetails(details == null ? Map.of() : Map.copyOf(details));
        repository.save(event);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> search(UUID tenantId, Instant fromAt, Instant toAt,
                                   UUID actorId, UUID targetId) {
        tenantContext.activate(tenantId);
        var builder = entityManager.getCriteriaBuilder();
        var query = builder.createQuery(AuditEvent.class);
        var event = query.from(AuditEvent.class);
        var predicates = new java.util.ArrayList<Predicate>();
        predicates.add(builder.equal(event.get("tenantId"), tenantId));
        if (fromAt != null) predicates.add(builder.greaterThanOrEqualTo(event.get("occurredAt"), fromAt));
        if (toAt != null) predicates.add(builder.lessThanOrEqualTo(event.get("occurredAt"), toAt));
        if (actorId != null) predicates.add(builder.equal(event.get("actorId"), actorId));
        if (targetId != null) predicates.add(builder.equal(event.get("targetId"), targetId));
        query.select(event).where(predicates.toArray(Predicate[]::new)).orderBy(builder.desc(event.get("occurredAt")));
        return entityManager.createQuery(query).setMaxResults(MAX_RESULTS).getResultList();
    }
}
