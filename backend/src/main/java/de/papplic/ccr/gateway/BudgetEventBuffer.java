package de.papplic.ccr.gateway;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Bounded in-memory buffer for {@code budget.warning} envelopes until WS-06 outbox exists.
 */
@Component
public class BudgetEventBuffer {

    static final int CAPACITY = 1_000;

    private final ConcurrentLinkedQueue<Map<String, Object>> events = new ConcurrentLinkedQueue<>();

    public void offer(Map<String, Object> envelope) {
        if (envelope == null) {
            return;
        }
        events.offer(Map.copyOf(envelope));
        while (events.size() > CAPACITY) {
            events.poll();
        }
    }

    public List<Map<String, Object>> snapshot() {
        return List.copyOf(new ArrayList<>(events));
    }

    public void clear() {
        events.clear();
    }
}
