package de.papplic.ccr.ai;

import de.papplic.ccr.common.AiBudgetExceededException;
import de.papplic.ccr.common.TenantTx;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
public class AiBudgetService {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final AiProperties props;
    private final ModelRegistry registry;
    private final Clock clock;

    public AiBudgetService(JdbcClient jdbc, TenantTx tenantTx, AiProperties props, ModelRegistry registry, Clock clock) {
        this.jdbc = jdbc;
        this.tenantTx = tenantTx;
        this.props = props;
        this.registry = registry;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    }

    public BigDecimal spentToday(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> userId == null
                ? jdbc.sql("select coalesce(sum(cost_eur),0) from ai_budget_usage where day = ?")
                        .param(today()).query(BigDecimal.class).single()
                : jdbc.sql("select coalesce(sum(cost_eur),0) from ai_budget_usage where day = ? and user_id = ?")
                        .param(today()).param(userId).query(BigDecimal.class).single());
    }

    public void check(UUID tenantId, UUID userId) {
        if (spentToday(tenantId, null).compareTo(props.budget().dailyTotalEur()) >= 0) {
            throw new AiBudgetExceededException("Das tägliche KI-Budget der Plattform ist aufgebraucht. Morgen geht es weiter.");
        }
        if (userId != null && spentToday(tenantId, userId).compareTo(props.budget().dailyPerUserEur()) >= 0) {
            throw new AiBudgetExceededException("Dein tägliches KI-Budget ist aufgebraucht. Morgen geht es weiter.");
        }
    }

    public BigDecimal cost(String provider, String model, long in, long out) {
        AiProperties.Price p = registry.price(provider, model);
        if (p == null) return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        return p.inputPerMillion().multiply(BigDecimal.valueOf(in))
                .add(p.outputPerMillion().multiply(BigDecimal.valueOf(out)))
                .divide(MILLION, 6, RoundingMode.HALF_UP);
    }

    public BigDecimal record(UUID tenantId, UUID userId, String provider, String model, String purpose, long in, long out) {
        BigDecimal cost = cost(provider, model, in, out);
        tenantTx.runNew(tenantId, () -> jdbc.sql("""
                        insert into ai_budget_usage (tenant_id, day, user_id, provider, model, purpose, input_tokens, output_tokens,
                                                     cost_eur, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(tenantId, today(), userId, provider, model, purpose, in, out, cost, Timestamp.from(Instant.now(clock)))
                .update());
        return cost;
    }
}
