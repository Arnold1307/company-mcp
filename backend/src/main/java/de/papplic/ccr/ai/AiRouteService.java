package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.AiRouteDto;
import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.AiRouteChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class AiRouteService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final AiProperties props;
    private final ModelRegistry registry;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AiRouteService(JdbcClient jdbc, TenantTx tenantTx, AiProperties props, ModelRegistry registry,
                          ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.tenantTx = tenantTx;
        this.props = props;
        this.registry = registry;
        this.events = events;
        this.clock = clock;
    }

    public ResolvedRoute route(UUID tenantId, AiPurpose purpose) {
        Optional<ResolvedRoute> db = tenantTx.run(tenantId, () -> jdbc.sql("""
                        select provider, model, temperature, max_tokens, timeout_seconds, fallback_provider, fallback_model
                        from ai_route where purpose = ?""")
                .param(purpose.name())
                .query((rs, i) -> new ResolvedRoute(
                        rs.getString(1), rs.getString(2),
                        (Double) rs.getObject(3), (Integer) rs.getObject(4), (Integer) rs.getObject(5),
                        rs.getString(6), rs.getString(7)))
                .optional());
        return db.orElseGet(() -> {
            AiProperties.Route r = props.routes().get(purpose.name().toLowerCase(Locale.ROOT));
            if (r == null) {
                throw new IllegalStateException("Keine KI-Route für " + purpose + " konfiguriert");
            }
            return new ResolvedRoute(r.provider(), r.model(), r.temperature(), r.maxTokens(), r.timeoutSeconds(),
                    r.fallbackProvider(), r.fallbackModel());
        });
    }

    public ResolvedRoute update(UUID tenantId, UUID actorId, AiPurpose purpose, AiRouteDto dto) {
        if (dto.provider() == null || dto.provider().isBlank() || dto.model() == null || dto.model().isBlank()) {
            throw new BadInputException("VALIDATION_FAILED", "Anbieter und Modell sind Pflicht.");
        }
        registry.provider(dto.provider());
        boolean fallback = dto.fallbackProvider() != null && !dto.fallbackProvider().isBlank();
        if (fallback) {
            registry.provider(dto.fallbackProvider());
        }
        tenantTx.runVoid(tenantId, () -> {
            jdbc.sql("""
                            insert into ai_route (tenant_id, purpose, provider, model, temperature, max_tokens, timeout_seconds,
                                                  fallback_provider, fallback_model, updated_by, updated_at)
                            values (:tid, :p, :prov, :model, :t, :mt, :to, :fp, :fm, :by, :at)
                            on conflict (tenant_id, purpose) do update set provider = excluded.provider, model = excluded.model,
                                temperature = excluded.temperature, max_tokens = excluded.max_tokens,
                                timeout_seconds = excluded.timeout_seconds, fallback_provider = excluded.fallback_provider,
                                fallback_model = excluded.fallback_model, updated_by = excluded.updated_by,
                                updated_at = excluded.updated_at
                            """)
                    .param("tid", tenantId).param("p", purpose.name()).param("prov", dto.provider())
                    .param("model", dto.model()).param("t", dto.temperature()).param("mt", dto.maxTokens())
                    .param("to", dto.timeoutSeconds())
                    .param("fp", fallback ? dto.fallbackProvider() : null)
                    .param("fm", fallback ? dto.fallbackModel() : null)
                    .param("by", actorId).param("at", Timestamp.from(Instant.now(clock))).update();
            String display = jdbc.sql("select coalesce(display_name, username) from app_user where id = ?")
                    .param(actorId).query(String.class).optional().orElse(null);
            events.publishEvent(new AiRouteChanged(tenantId, actorId, display, purpose.name(), dto.provider(), dto.model()));
        });
        return route(tenantId, purpose);
    }
}
