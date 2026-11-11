package de.papplic.ccr.gateway;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Bounded in-memory buffer for {@code llm.run} envelopes until WS-06 outbox exists.
 */
@Component
public class LlmRunEventBuffer {

    static final int CAPACITY = 1_000;

    private final ConcurrentLinkedQueue<LlmRunEvent> events = new ConcurrentLinkedQueue<>();

    public void offer(LlmRunEvent event) {
        if (event == null) {
            return;
        }
        events.offer(event);
        while (events.size() > CAPACITY) {
            events.poll();
        }
    }

    public List<LlmRunEvent> snapshot() {
        return List.copyOf(new ArrayList<>(events));
    }

    public void clear() {
        events.clear();
    }
}
