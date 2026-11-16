package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OpenAI-compatible chat completions entry (WS-03 T2–T5).
 */
@RestController
@RequestMapping("/llm/v1")
public class ChatCompletionsController {

    public static final String HEADER_DATA_CLASS = "X-SDLC-Data-Class";
    public static final String HEADER_TENANT = "X-SDLC-Tenant-Id";
    public static final String HEADER_PROJECT = "X-SDLC-Project-Id";
    public static final String HEADER_SPEC_REF = "X-SDLC-Spec-Ref";
    public static final String HEADER_TASK_REF = "X-SDLC-Task-Ref";
    public static final String HEADER_SOURCE = "X-SDLC-Source";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String HEADER_TRACE_ID = "X-SDLC-Trace-Id";

    private final GatewayService gatewayService;
    private final ServiceTokenGuard serviceTokenGuard;

    public ChatCompletionsController(GatewayService gatewayService, ServiceTokenGuard serviceTokenGuard) {
        this.gatewayService = gatewayService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping(
            value = "/chat/completions",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_EVENT_STREAM_VALUE})
    public Object chatCompletions(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = HEADER_TENANT, required = false) UUID tenantId,
            @RequestHeader(value = HEADER_PROJECT, required = false) UUID projectId,
            @RequestHeader(value = HEADER_DATA_CLASS, required = false) String dataClassHeader,
            @RequestHeader(value = HEADER_SPEC_REF, required = false) String specRef,
            @RequestHeader(value = HEADER_TASK_REF, required = false) String taskRef,
            @RequestHeader(value = HEADER_SOURCE, required = false) String sourceSystem,
            @RequestHeader(value = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(value = HEADER_TRACE_ID, required = false) String traceIdHeader,
            @RequestBody OpenAiChatRequest request) {
        if (!serviceTokenGuard.matches(serviceToken)) {
            return serviceTokenGuard.unauthorized();
        }
        if (tenantId == null) {
            throw new IllegalArgumentException(HEADER_TENANT + " is required");
        }
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }
        DataClassification dataClass = GatewayDataClass.parseHeader(dataClassHeader);
        GatewayCallContext context = new GatewayCallContext(
                tenantId,
                projectId,
                normalizeSource(sourceSystem),
                request.model(),
                dataClass,
                TraceIds.resolve(traceparent, traceIdHeader),
                blankToNull(specRef),
                blankToNull(taskRef),
                PromptHasher.sha256Messages(request.messages()));

        if (Boolean.TRUE.equals(request.stream())) {
            GatewayService.PreparedStream prepared = gatewayService.prepareStream(context, request);
            SseEmitter emitter = new SseEmitter(0L);
            AtomicBoolean cancelled = new AtomicBoolean(false);
            emitter.onCompletion(() -> cancelled.set(true));
            emitter.onTimeout(() -> cancelled.set(true));
            emitter.onError(ex -> cancelled.set(true));

            Thread.startVirtualThread(() -> prepared.stream(new GatewayService.StreamListener() {
                @Override
                public void onEvent(String payload) {
                    if (cancelled.get()) {
                        throw new GatewayService.StreamCancelledException();
                    }
                    try {
                        emitter.send(SseEmitter.event().data(payload, MediaType.TEXT_PLAIN));
                    } catch (Exception e) {
                        cancelled.set(true);
                        throw new GatewayService.StreamCancelledException();
                    }
                }

                @Override
                public boolean isCancelled() {
                    return cancelled.get();
                }

                @Override
                public void onComplete() {
                    emitter.complete();
                }

                @Override
                public void onError(Throwable error) {
                    emitter.completeWithError(error);
                }
            }));

            return ResponseEntity.ok()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(emitter);
        }

        OpenAiChatResponse response = gatewayService.chatCompletions(context, request);
        return ResponseEntity.ok(response);
    }

    private static String normalizeSource(String sourceSystem) {
        if (sourceSystem == null || sourceSystem.isBlank()) {
            return "gateway";
        }
        return sourceSystem.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
