package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * OpenAI-compatible chat completions entry (WS-03 T2/T3).
 */
@RestController
@RequestMapping("/llm/v1")
public class ChatCompletionsController {

    public static final String HEADER_DATA_CLASS = "X-SDLC-Data-Class";
    public static final String HEADER_TENANT = "X-SDLC-Tenant-Id";
    public static final String HEADER_SPEC_REF = "X-SDLC-Spec-Ref";
    public static final String HEADER_TASK_REF = "X-SDLC-Task-Ref";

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
            @RequestHeader(value = HEADER_DATA_CLASS, required = false) String dataClassHeader,
            @RequestHeader(value = HEADER_SPEC_REF, required = false) String specRef,
            @RequestHeader(value = HEADER_TASK_REF, required = false) String taskRef,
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

        if (Boolean.TRUE.equals(request.stream())) {
            Flux<ServerSentEvent<String>> events = gatewayService
                    .streamChatCompletions(tenantId, request.model(), dataClass, request)
                    .map(payload -> ServerSentEvent.builder(payload).build());
            return ResponseEntity.ok()
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(events);
        }

        OpenAiChatResponse response = gatewayService.chatCompletions(tenantId, request.model(), dataClass, request);
        return ResponseEntity.ok(response);
    }
}
