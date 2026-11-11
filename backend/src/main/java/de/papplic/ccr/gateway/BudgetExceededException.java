package de.papplic.ccr.gateway;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Project/month LLM budget is exhausted (WS-03 {@code BUDGET_EXCEEDED}).
 */
public class BudgetExceededException extends RuntimeException {

    public static final String CODE = "BUDGET_EXCEEDED";

    private final UUID projectId;
    private final String yearMonth;
    private final BigDecimal limitEur;
    private final BigDecimal spentEur;

    public BudgetExceededException(UUID projectId, String yearMonth, BigDecimal limitEur, BigDecimal spentEur) {
        super("LLM budget exceeded for project " + projectId + " in " + yearMonth
                + " (spent " + spentEur + " / limit " + limitEur + " EUR).");
        this.projectId = projectId;
        this.yearMonth = yearMonth;
        this.limitEur = limitEur;
        this.spentEur = spentEur;
    }

    public UUID getProjectId() {
        return projectId;
    }

    public String getYearMonth() {
        return yearMonth;
    }

    public BigDecimal getLimitEur() {
        return limitEur;
    }

    public BigDecimal getSpentEur() {
        return spentEur;
    }

    public String getCode() {
        return CODE;
    }
}
