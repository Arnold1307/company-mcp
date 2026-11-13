package de.papplic.ccr.gateway;

import de.papplic.ccr.portal.ServiceTokenGuard;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * OpenAI-compatible embeddings (WS-03 T8 / A-1).
 */
@RestController
@RequestMapping("/llm/v1")
public class EmbeddingsController {

    private final GatewayService gatewayService;
    private final ServiceTokenGuard serviceTokenGuard;

    public EmbeddingsController(GatewayService gatewayService, ServiceTokenGuard serviceTokenGuard) {
        this.gatewayService = gatewayService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping(value = "/embeddings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object embeddings(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestHeader(value = ChatCompletionsController.HEADER_PROJECT, required = false) UUID projectId,
            @RequestHeader(value = ChatCompletionsController.HEADER_DATA_CLASS, required = false) String dataClassHeader,
            @RequestHeader(value = ChatCompletionsController.HEADER_SPEC_REF, required = false) String specRef,
            @RequestHeader(value = ChatCompletionsController.HEADER_TASK_REF, required = false) String taskRef,
            @RequestHeader(value = ChatCompletionsController.HEADER_SOURCE, required = false) String sourceSystem,
            @RequestHeader(value = ChatCompletionsController.HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(value = ChatCompletionsController.HEADER_TRACE_ID, required = false) String traceIdHeader,
            @RequestBody OpenAiEmbeddingRequest request) {
        if (!serviceTokenGuard.matches(serviceToken)) {
            return serviceTokenGuard.unauthorized();
        }
        if (tenantId == null) {
            throw new IllegalArgumentException(ChatCompletionsController.HEADER_TENANT + " is required");
        }
        if (request == null || request.input() == null) {
            throw new IllegalArgumentException("input is required");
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
                sha256Input(request.input()));
        return ResponseEntity.ok(gatewayService.embeddings(context, request));
    }

    private static String sha256Input(Object input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(String.valueOf(input).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
