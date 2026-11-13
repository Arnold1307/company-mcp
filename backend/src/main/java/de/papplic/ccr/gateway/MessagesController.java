package de.papplic.ccr.gateway;

import de.papplic.ccr.portal.ServiceTokenGuard;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Anthropic-compatible {@code /messages} endpoint (WS-03 T8 / A-1).
 */
@RestController
@RequestMapping("/llm/v1")
public class MessagesController {

    private final GatewayService gatewayService;
    private final ServiceTokenGuard serviceTokenGuard;

    public MessagesController(GatewayService gatewayService, ServiceTokenGuard serviceTokenGuard) {
        this.gatewayService = gatewayService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping(value = "/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object messages(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestHeader(value = ChatCompletionsController.HEADER_PROJECT, required = false) UUID projectId,
            @RequestHeader(value = ChatCompletionsController.HEADER_DATA_CLASS, required = false) String dataClassHeader,
            @RequestHeader(value = ChatCompletionsController.HEADER_SPEC_REF, required = false) String specRef,
            @RequestHeader(value = ChatCompletionsController.HEADER_TASK_REF, required = false) String taskRef,
            @RequestHeader(value = ChatCompletionsController.HEADER_SOURCE, required = false) String sourceSystem,
            @RequestHeader(value = ChatCompletionsController.HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(value = ChatCompletionsController.HEADER_TRACE_ID, required = false) String traceIdHeader,
            @RequestBody AnthropicMessagesRequest request) {
        if (!serviceTokenGuard.matches(serviceToken)) {
            return serviceTokenGuard.unauthorized();
        }
        if (tenantId == null) {
            throw new IllegalArgumentException(ChatCompletionsController.HEADER_TENANT + " is required");
        }
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }

        List<OpenAiChatMessage> forHash = new ArrayList<>();
        if (request.system() != null && !request.system().isBlank()) {
            forHash.add(new OpenAiChatMessage("system", request.system(), null, null, null));
        }
        for (AnthropicMessagesRequest.Message message : request.messages()) {
            forHash.add(new OpenAiChatMessage(
                    message.role(),
                    AnthropicMessagesRequest.contentAsText(message.content()),
                    null,
                    null,
                    null));
        }

        GatewayCallContext context = GatewayRequestSupport.context(
                tenantId,
                projectId,
                sourceSystem,
                request.model(),
                dataClassHeader,
                traceparent,
                traceIdHeader,
                specRef,
                taskRef,
                GatewayRequestSupport.promptShaFromMessages(forHash));
        return ResponseEntity.ok(gatewayService.messages(context, request));
    }
}
