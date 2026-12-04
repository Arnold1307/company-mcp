package de.papplic.ccr.gateway;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BudgetGuardTest extends BaseIntegrationTest {

    @Autowired
    private BudgetGuard budgetGuard;

    @Autowired
    private BudgetEventBuffer budgetEventBuffer;

    @BeforeEach
    void clearEvents() {
        budgetEventBuffer.clear();
    }

    @Test
    void check_withoutBudgetRow_allowsCall() {
        budgetGuard.check(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID());
    }

    @Test
    void check_whenSpentEqualsLimit_throwsBudgetExceeded() {
        budgetGuard.upsert(
                TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP,
                BudgetGuard.currentYearMonth(),
                new BigDecimal("10.0000"),
                new BigDecimal("10.0000"));

        assertThatThrownBy(() -> budgetGuard.check(TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .isInstanceOf(BudgetExceededException.class)
                .extracting(ex -> ((BudgetExceededException) ex).getCode())
                .isEqualTo(BudgetExceededException.CODE);
    }

    @Test
    void recordSpend_crossingEightyPercent_emitsBudgetWarning() {
        budgetGuard.upsert(
                TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP,
                BudgetGuard.currentYearMonth(),
                new BigDecimal("10.0000"),
                new BigDecimal("7.5000"));

        budgetGuard.recordSpend(
                TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP,
                new BigDecimal("0.6000"));

        assertThat(budgetEventBuffer.snapshot()).hasSize(1);
        Map<String, Object> envelope = budgetEventBuffer.snapshot().getFirst();
        assertThat(envelope.get("event_type")).isEqualTo("budget.warning");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload).containsEntry("project_id", TestSeeds.PROJECT_DEMO_SHOP.toString())
                .containsEntry("limit_eur", "10.0000")
                .containsEntry("spent_eur", "8.1000");

        var row = budgetGuard.find(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP, BudgetGuard.currentYearMonth());
        assertThat(row).isPresent();
        assertThat(row.get().spentEur()).isEqualByComparingTo("8.1000");
    }
}
