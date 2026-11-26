package de.papplic.ccr.gateway;

import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GatewayEventPersistenceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void ledgerWriter_persistsLlmRunToEventStoreAndBuffer_withNullableFields() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query insertQuery = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(insertQuery);
        // Ledger-Zeilen laufen als JDBC-Batch über die Hibernate-Session
        org.hibernate.Session session = mock(org.hibernate.Session.class);
        java.sql.Connection connection = mock(java.sql.Connection.class);
        java.sql.PreparedStatement batch = mock(java.sql.PreparedStatement.class);
        when(em.unwrap(org.hibernate.Session.class)).thenReturn(session);
        when(connection.prepareStatement(anyString())).thenReturn(batch);
        org.mockito.Mockito.doAnswer(inv -> {
            ((org.hibernate.jdbc.Work) inv.getArgument(0)).execute(connection);
            return null;
        }).when(session).doWork(any());
        when(insertQuery.setParameter(anyString(), any())).thenReturn(insertQuery);
        when(insertQuery.executeUpdate()).thenReturn(1);

        TenantContext tenantContext = mock(TenantContext.class);
        TransactionTemplate tx = immediateTx();
        LlmRunEventBuffer buffer = new LlmRunEventBuffer();
        EventStoreService eventStore = mock(EventStoreService.class);
        when(eventStore.submit(any(UUID.class), any(JsonNode.class)))
                .thenAnswer(inv -> Receipt.accepted(UUID.randomUUID(), EventStoreService.RECEIVER, Instant.now()));

        LedgerWriter writer = new LedgerWriter(em, tenantContext, tx, buffer, eventStore, objectMapper);
        UUID tenantId = UUID.randomUUID();
        GatewayLedgerRecord record = new GatewayLedgerRecord(
                UUID.randomUUID(),
                tenantId,
                null,
                "speclab",
                "gruendlich",
                "demo-model",
                "INTERNAL",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                null,
                null,
                null,
                false,
                120,
                40,
                new BigDecimal("0.0025"),
                210,
                "OK",
                Instant.parse("2026-11-25T20:00:00Z"));

        LlmRunEvent emitted = writer.recordAndPublish(record);

        ArgumentCaptor<JsonNode> nodeCaptor = ArgumentCaptor.forClass(JsonNode.class);
        verify(eventStore).submit(eq(tenantId), nodeCaptor.capture());
        JsonNode submitted = nodeCaptor.getValue();
        assertThat(submitted.get("event_type").asString()).isEqualTo("llm.run");
        assertThat(submitted.get("event_id").asString()).isEqualTo(emitted.eventId().toString());
        assertThat(submitted.get("trace_id").asString()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(submitted.get("payload").get("alias").asString()).isEqualTo("gruendlich");
        assertThat(buffer.snapshot()).hasSize(1);
    }

    @Test
    void budgetGuard_persistsBudgetWarningToEventStoreAndBuffer() {
        EntityManager em = mock(EntityManager.class);
        Query selectQuery = mock(Query.class);
        Query updateQuery = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(selectQuery, updateQuery);
        when(selectQuery.setParameter(anyString(), any())).thenReturn(selectQuery);
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
                new Object[]{new BigDecimal("10.0000"), new BigDecimal("7.5000")}));
        when(updateQuery.setParameter(anyString(), any())).thenReturn(updateQuery);
        when(updateQuery.executeUpdate()).thenReturn(1);

        TenantContext tenantContext = mock(TenantContext.class);
        TransactionTemplate tx = immediateTx();
        BudgetEventBuffer buffer = new BudgetEventBuffer();
        EventStoreService eventStore = mock(EventStoreService.class);
        when(eventStore.submit(any(UUID.class), any(JsonNode.class)))
                .thenAnswer(inv -> Receipt.accepted(UUID.randomUUID(), EventStoreService.RECEIVER, Instant.now()));

        BudgetGuard guard = new BudgetGuard(em, tenantContext, tx, buffer, eventStore, objectMapper);
        UUID tenantId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        guard.recordSpend(tenantId, projectId, new BigDecimal("0.6000"));

        ArgumentCaptor<JsonNode> nodeCaptor = ArgumentCaptor.forClass(JsonNode.class);
        verify(eventStore).submit(eq(tenantId), nodeCaptor.capture());
        JsonNode submitted = nodeCaptor.getValue();
        assertThat(submitted.get("event_type").asString()).isEqualTo("budget.warning");
        assertThat(submitted.get("payload").get("project_id").asString()).isEqualTo(projectId.toString());
        assertThat(submitted.get("payload").get("spent_eur").asString()).isEqualTo("8.1000");
        assertThat(buffer.snapshot()).hasSize(1);
    }

    @SuppressWarnings("unchecked")
    private static TransactionTemplate immediateTx() {
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any(TransactionCallback.class))).thenAnswer(inv -> {
            TransactionCallback<Object> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        return tx;
    }
}
