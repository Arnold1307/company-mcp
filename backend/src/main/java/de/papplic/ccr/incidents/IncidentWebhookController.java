package de.papplic.ccr.incidents;

import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Empfangsstellen für externe Betriebsereignisse (WS-23 T4 Alertmanager & WS-10 A-2 incident.closed).
 * Jeder Eingang wird als {@code sdlc-event/v1} über {@link EventStoreService#submit} gespeichert.
 */
@RestController
@RequestMapping("/api/v1/incidents")
@RequiredArgsConstructor
public class IncidentWebhookController {

    private final EventStoreService eventStoreService;
    private final ServiceTokenGuard serviceTokenGuard;
    private final AlertmanagerEventMapper mapper;
    private final IncidentClosedMapper closedMapper;

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> webhook(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestBody JsonNode body) {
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
    }

    @PostMapping(value = "/closed", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> closed(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestBody JsonNode body) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, tenantId)) {
            return problem(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Dienst-Token fehlt oder ist ungültig.");
        }
        if (tenantId == null) {
            return problem(HttpStatus.BAD_REQUEST, "TENANT_HEADER_MISSING", "X-SDLC-Tenant-Id fehlt.");
        }

        final JsonNode event;
        try {
            event = closedMapper.toEvent(tenantId, body);
        } catch (IllegalArgumentException e) {
            return problem(HttpStatus.BAD_REQUEST, "SCHEMA_INVALID", e.getMessage());
        }

        Receipt receipt = eventStoreService.submit(tenantId, event);
        HttpStatus status = switch (receipt.status()) {
            case ACCEPTED -> HttpStatus.CREATED;
            case DUPLICATE -> HttpStatus.OK;
            case REJECTED -> EventStoreService.REASON_EVENT_ID_CONFLICT.equals(receipt.reason())
                    ? HttpStatus.CONFLICT
                    : HttpStatus.BAD_REQUEST;
        };

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("event_id", receipt.eventId().toString());
        out.put("receiver", receipt.receiver());
        out.put("status", receipt.status().wireValue());
        if (receipt.reason() != null) {
            out.put("reason", receipt.reason());
        }
        out.put("received_at", receipt.receivedAt().toString());
        if (receipt.status() != ReceiptStatus.REJECTED) {
            out.put("incident_id", event.path("payload").path("incident_id").stringValue());
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(out);
    }

    private static ResponseEntity<Map<String, Object>> problem(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "rejected");
        body.put("reason", code);
        body.put("message", message);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
