package de.papplic.ccr.analytics;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunCostRulesTest {

    @Test
    void akzeptiert_ticket_und_agentenlauf() {
        assertThat(RunCostRules.laufRef(" TICKET-42 ")).isEqualTo("TICKET-42");
        assertThat(RunCostRules.laufRef("agent/run+1")).isEqualTo("agent/run+1");
        assertThat(RunCostRules.cost(new BigDecimal("1.50"))).isEqualByComparingTo("1.5000");
        assertThat(RunCostRules.cost(BigDecimal.ZERO)).isEqualByComparingTo("0.0000");
    }

    @Test
    void leerer_oder_ungueltiger_schluessel_wird_abgelehnt() {
        assertThatThrownBy(() -> RunCostRules.laufRef("  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("laufRef is required");
        assertThatThrownBy(() -> RunCostRules.laufRef("ticket mit leerzeichen"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("laufRef must match ^[A-Za-z0-9._+/-]{1,80}$");
    }

    @Test
    void negative_oder_zu_feine_kosten_werden_abgelehnt() {
        assertThatThrownBy(() -> RunCostRules.cost(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("costEur is required");
        assertThatThrownBy(() -> RunCostRules.cost(new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("costEur must be >= 0");
        assertThatThrownBy(() -> RunCostRules.cost(new BigDecimal("0.00001")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("costEur has more than 4 decimal places");
    }
}
