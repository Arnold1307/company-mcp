package de.papplic.ccr.gateway;

import de.papplic.ccr.portal.ServiceTokenGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * OpenAI-compatible model listing of gateway aliases (WS-03 T8 / A-1).
 */
@RestController
@RequestMapping("/llm/v1")
public class ModelsController {

    private final GatewayService gatewayService;
    private final ServiceTokenGuard serviceTokenGuard;

    public ModelsController(GatewayService gatewayService, ServiceTokenGuard serviceTokenGuard) {
        this.gatewayService = gatewayService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/models")
    public Object models(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId) {
        if (!serviceTokenGuard.matches(serviceToken)) {
            return serviceTokenGuard.unauthorized();
        }
        if (tenantId == null) {
            throw new IllegalArgumentException(ChatCompletionsController.HEADER_TENANT + " is required");
        }
        return ResponseEntity.ok(gatewayService.listModels(tenantId));
    }
}
