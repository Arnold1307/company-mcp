package de.papplic.ccr.eval;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SubmissionSubmitted;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.governance.SkillPublishRequestedPublisher;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegressionRunServiceTest {

    @Test
    void evaluateStatusEnforcesDropThresholdAndCostLimit() {
        assertThat(RegressionRunService.evaluateStatus(0.90d, 0.87d, new BigDecimal("20.0000")))
                .isEqualTo("PASSED");
        assertThat(RegressionRunService.evaluateStatus(0.90d, 0.869d, new BigDecimal("5.00")))
                .isEqualTo("FAILED_DROP");
        assertThat(RegressionRunService.evaluateStatus(0.90d, 0.90d, new BigDecimal("20.01")))
                .isEqualTo("FAILED_COST_LIMIT");
    }

    @Test
    void overrideRequiresCuratorOrAdminAndNonBlankReason() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TenantTx tenantTx = mock(TenantTx.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        RegressionRunService service = new RegressionRunService(
                jdbc, tenantTx, new RBACAuthorizer(), events, Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC));

        TprPrincipal viewer = new TprPrincipal(
                UUID.randomUUID(), UUID.randomUUID(), "viewer",
                List.of(new SimpleGrantedAuthority("ROLE_" + Role.VIEWER.name())), Map.of());
        UUID runId = UUID.randomUUID();
        assertThatThrownBy(() -> service.overrideRun(viewer, runId, "freigegeben"))
                .isInstanceOf(ForbiddenException.class);

        TprPrincipal curator = new TprPrincipal(
                UUID.randomUUID(), UUID.randomUUID(), "curator",
                List.of(new SimpleGrantedAuthority("ROLE_" + Role.CURATOR.name())), Map.of());
        assertThatThrownBy(() -> service.overrideRun(curator, runId, "   "))
                .isInstanceOf(BadInputException.class);
    }

    @Test
    void skillPublishRequestedPublisherBuildsContractEnvelope() {
        EventStoreService store = mock(EventStoreService.class);
        ObjectMapper mapper = new ObjectMapper();
        UUID tenantId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        when(store.submit(eq(tenantId), any(JsonNode.class)))
                .thenReturn(Receipt.accepted(UUID.randomUUID(), "company-mcp", Instant.now()));

        SkillPublishRequestedPublisher publisher = new SkillPublishRequestedPublisher(store, mapper, "test-1");
        publisher.onSubmissionSubmitted(new SubmissionSubmitted(
                tenantId, subId, "SUB-2026-99", authorId, "Ada", "review-skill", "1.4.0"));

        var captor = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
        verify(store).submit(eq(tenantId), captor.capture());
        JsonNode env = captor.getValue();
        assertThat(env.get("event_type").stringValue()).isEqualTo("skill.publish_requested");
        assertThat(env.get("source").get("system").stringValue()).isEqualTo("company-mcp");
        assertThat(env.get("payload").get("submission_key").stringValue()).isEqualTo("SUB-2026-99");
        assertThat(env.get("payload").get("skill_name").stringValue()).isEqualTo("review-skill");
        assertThat(env.get("payload").get("proposed_version").stringValue()).isEqualTo("1.4.0");
        assertThat(env.get("payload").get("author_id").stringValue()).isEqualTo(authorId.toString());
    }
}
