package de.papplic.ccr.gateway;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Placeholder EUR cost from token counts until a pricing table exists.
 * Ensures cost &gt; 0 whenever any tokens were reported (AK-1).
 */
final class TokenCostEstimator {

    private static final BigDecimal PROMPT_PER_1K = new BigDecimal("0.0050");
    private static final BigDecimal COMPLETION_PER_1K = new BigDecimal("0.0150");
    private static final BigDecimal MIN_WHEN_TOKENS = new BigDecimal("0.0001");

    private TokenCostEstimator() {
    }

    static BigDecimal estimate(Integer promptTokens, Integer completionTokens) {
        int prompt = promptTokens == null ? 0 : Math.max(promptTokens, 0);
        int completion = completionTokens == null ? 0 : Math.max(completionTokens, 0);
        if (prompt == 0 && completion == 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        BigDecimal cost = PROMPT_PER_1K
                .multiply(BigDecimal.valueOf(prompt))
                .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP)
                .add(COMPLETION_PER_1K
                        .multiply(BigDecimal.valueOf(completion))
                        .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP));
        if (cost.compareTo(MIN_WHEN_TOKENS) < 0) {
            cost = MIN_WHEN_TOKENS;
        }
        return cost.setScale(4, RoundingMode.HALF_UP);
    }
}
