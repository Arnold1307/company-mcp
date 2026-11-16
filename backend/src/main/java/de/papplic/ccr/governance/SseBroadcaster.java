package de.papplic.ccr.governance;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class SseBroadcaster {

    private final Map<UUID, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID submissionId) {
        SseEmitter emitter = new SseEmitter(60_000L);
        emitters.computeIfAbsent(submissionId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> remove(submissionId, emitter));
        emitter.onTimeout(() -> remove(submissionId, emitter));
        emitter.onError(e -> remove(submissionId, emitter));

        try {
            emitter.send(SseEmitter.event().name("init").data(Map.of("status", "connected")));
        } catch (IOException e) {
            remove(submissionId, emitter);
        }

        return emitter;
    }

    public void emit(UUID submissionId, String eventName, Object data) {
        List<SseEmitter> list = emitters.get(submissionId);
        if (list == null || list.isEmpty()) return;

        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (Exception e) {
                remove(submissionId, emitter);
            }
        }
    }

    private void remove(UUID submissionId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(submissionId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emitters.remove(submissionId);
            }
        }
    }
}
