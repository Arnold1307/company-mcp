package de.papplic.ccr.mcp;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class McpErrorsTest {

    @Test
    void clientMessageHidesInternalDetailsButKeepsCorrelationId() {
        var cause = new SQLException("relation \"tpr_item\" does not exist");

        RuntimeException error = McpErrors.internal("skill_search", cause);

        assertThat(error.getMessage())
                .startsWith("Internal error in skill_search (ref ")
                .doesNotContain("tpr_item")
                .doesNotContain("relation");
        assertThat(error.getMessage()).matches("Internal error in skill_search \\(ref [0-9a-f-]{36}\\)");
        assertThat(error.getCause()).isSameAs(cause);
    }

    @Test
    void eachFailureGetsItsOwnReference() {
        String first = McpErrors.internal("load_skill", new IllegalStateException("a")).getMessage();
        String second = McpErrors.internal("load_skill", new IllegalStateException("b")).getMessage();

        assertThat(first).isNotEqualTo(second);
    }
}
