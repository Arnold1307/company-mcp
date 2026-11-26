package de.papplic.ccr.gateway;

import tools.jackson.databind.ObjectMapper;
import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ein Lauf, dessen Ereignis sich nicht erzeugen lässt (ungültige trace_id), darf die Ereignisse
 * der übrigen Läufe im selben Batch nicht verschlucken. Die Kostenzeilen bleiben davon unberührt.
 */
class LedgerEreignisIsolationTest {

    @Test
    void ungueltigerLauf_blockiertDieEreignisseDerAnderen() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query q = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(q);
        when(q.executeUpdate()).thenReturn(1);
        org.hibernate.Session session = mock(org.hibernate.Session.class);
        java.sql.Connection connection = mock(java.sql.Connection.class);
        java.sql.PreparedStatement batch = mock(java.sql.PreparedStatement.class);
        when(em.unwrap(org.hibernate.Session.class)).thenReturn(session);
        when(connection.prepareStatement(anyString())).thenReturn(batch);
        org.mockito.Mockito.doAnswer(inv -> {
            ((org.hibernate.jdbc.Work) inv.getArgument(0)).execute(connection);
            return null;
        }).when(session).doWork(any());

        TenantContext tenantContext = mock(TenantContext.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any(TransactionCallback.class))).thenAnswer(inv -> {
            TransactionCallback<Object> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        EventStoreService eventStore = mock(EventStoreService.class);
        when(eventStore.submit(any(UUID.class), any(JsonNode.class)))
                .thenAnswer(inv -> Receipt.accepted(UUID.randomUUID(), EventStoreService.RECEIVER, Instant.now()));

        LedgerWriter writer = new LedgerWriter(em, tenantContext, tx, new LlmRunEventBuffer(), eventStore,
                new ObjectMapper());
        UUID tenant = UUID.randomUUID();
        GatewayLedgerRecord gut = lauf(tenant, "4bf92f3577b34da6a3ce929d0e0e4736");
        GatewayLedgerRecord kaputt = lauf(tenant, null); // trace_id fehlt -> LlmRunEvent wirft

        // Beide Läufe im selben Batch: genau dieser Fall war das Problem.
        writer.schreibeLedger(List.of(
                new LedgerWriter.Eintrag(kaputt, new CompletableFuture<>()),
                new LedgerWriter.Eintrag(gut, new CompletableFuture<>())));
        // stop() leert die Ereigniswarteschlange, ohne dass Schreiber-Threads laufen müssen
        writer.stop();

        verify(eventStore, times(1)).submit(any(UUID.class), any(JsonNode.class));
    }

    private static GatewayLedgerRecord lauf(UUID tenant, String traceId) {
        return new GatewayLedgerRecord(UUID.randomUUID(), tenant, null, "speclab", "gruendlich", "demo-model",
                "INTERNAL", traceId, null, null, null, false, 1, 1, new BigDecimal("0.0001"), 5, "OK",
                Instant.parse("2026-11-26T10:00:00Z"));
    }
}
