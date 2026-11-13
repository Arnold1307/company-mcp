package de.papplic.ccr.incidents;

import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.sdlc.contracts.events.Receipt;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Empfangsstelle für Alertmanager-Webhooks (WS-23 T4, Spec A-4). Jeder Alert wird als sdlc-event/v1
 * über {@link EventStoreService#submit} gespeichert.
 *
 * <p>Authentisierung über {@code X-Company-Mcp-Token} (ServiceTokenGuard, kein PAT), Mandant über
 * {@code X-SDLC-Tenant-Id}. Antwort: Zähler {@code accepted}, {@code duplicate}, {@code rejected}.
 */
@RestController
@RequestMapping("/api/v1/incidents")
@RequiredArgsConstructor
public class IncidentWebhookController {

    private final EventStoreService eventStoreService;
    private final ServiceTokenGuard serviceTokenGuard;
    private final AlertmanagerEventMapper mapper;
    private final Scheduler virtualScheduler;

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Map<String, Object>>> webhook(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestBody JsonNode body) {
        return Mono.fromCallable(() -> {
            if (!serviceTokenGuard.matches(serviceToken)) {
                return problem(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Dienst-Token fehlt oder ist ungültig.");
            }
            if (tenantId == null) {
                return problem(HttpStatus.BAD_REQUEST, "TENANT_HEADER_MISSING", "X-SDLC-Tenant-Id fehlt.");
            }
            JsonNode alerts = body.get("alerts");
            if (alerts == null || !alerts.isArray()) {
                return problem(HttpStatus.BAD_REQUEST, "SCHEMA_INVALID", "alerts muss ein Array sein.");
            }
            JsonNode statusNode = body.get("status");
            String envelopeStatus = statusNode != null && statusNode.isString() ? statusNode.stringValue() : null;

            int accepted = 0;
            int duplicate = 0;
            int rejected = 0;
            for (JsonNode alert : alerts) {
                Receipt receipt;
                try {
                    receipt = eventStoreService.submit(tenantId, mapper.toEvent(alert, envelopeStatus));
                } catch (IllegalArgumentException e) {
                    rejected++;
                    continue;
                }
                switch (receipt.status()) {
                    case ACCEPTED -> accepted++;
                    case DUPLICATE -> duplicate++;
                    case REJECTED -> rejected++;
                }
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("accepted", accepted);
            out.put("duplicate", duplicate);
            out.put("rejected", rejected);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(out);
        }).subscribeOn(virtualScheduler);
    }

    private static ResponseEntity<Map<String, Object>> problem(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "rejected");
        body.put("reason", code);
        body.put("message", message);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
