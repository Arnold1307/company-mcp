package de.papplic.ccr.gateway;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * In-memory view of persisted {@code model.changed} envelopes (WS-03 T10 / AK-4).
 * The durable copy lives in {@code sdlc_event}; this buffer is filled only after that insert commits.
 */
@Component
public class ModelChangedEventBuffer {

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
