package de.papplic.ccr.evidence;

import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.papplic.ccr.portal.ServiceTokenService;
import de.sdlc.contracts.events.Receipt;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.UUID;

/**
 * Empfangsstelle für sdlc-event/v1 von Dienst-Absendern (WS-06 T2).
 * Authentisierung über {@code X-Company-Mcp-Token}, Mandant über {@code X-SDLC-Tenant-Id}.
 */
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventStoreService eventStoreService;
    private final EventFeedService eventFeedService;
    private final ServiceTokenGuard serviceTokenGuard;
    private static final Pattern EVENT_TYPE = Pattern.compile("[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*");

    /**
     * Reads the tenant event feed. The tenant and permissions are resolved from a scoped
     * consumer token; the global compatibility token is deliberately not accepted here.
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> feed(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestParam(value = "types", required = false) List<String> requestedTypes,
            @RequestParam(value = "after", defaultValue = "0") long after,
            @RequestParam(value = "limit", defaultValue = "100") int limit,
            @RequestParam(value = "service", required = false) String service,
            @RequestParam(value = "environment", required = false) String environment,
            @RequestParam(value = "spec_ref", required = false) String specRef) {
        ServiceTokenService.Consumer consumer = serviceTokenGuard.resolveConsumer(serviceToken).orElse(null);
        if (consumer == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(rejection("UNAUTHORIZED", "Mandantengebundenes Dienst-Token fehlt oder ist ungültig."));
        }
        if (!consumer.canReadEvents()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(rejection("FORBIDDEN", "Dem Dienst-Token fehlt die Rolle events.read."));
        }
        if (after < 0 || limit < 1 || limit > EventFeedService.MAX_LIMIT) {
            return ResponseEntity.badRequest().body(rejection("INVALID_QUERY", "after oder limit ist ungültig."));
        }

        List<String> types;
        try {
            types = parseTypes(requestedTypes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(rejection("INVALID_QUERY", e.getMessage()));
        }
        if (types == null && !consumer.hasScope(ServiceTokenService.SCOPE_EVENTS_READ_ALL)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(rejection("FORBIDDEN", "Für einen ungefilterten Abruf ist events.read.all erforderlich."));
        }

        EventFeedService.FeedPage page;
        try {
            page = eventFeedService.read(
                    consumer.id(), consumer.tenantId(), after, limit, types, blankToNull(service),
                    blankToNull(environment), blankToNull(specRef));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(rejection("INVALID_QUERY", e.getMessage()));
        }
        List<Map<String, Object>> events = new ArrayList<>();
        for (EventFeedService.FeedEvent event : page.events()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("seq", event.seq());
            item.put("event_id", event.eventId().toString());
            item.put("event_type", event.eventType());
            item.put("occurred_at", event.occurredAt().toString());
            item.put("received_at", event.receivedAt().toString());
            item.put("envelope", event.envelope());
            events.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("events", events);
        body.put("next_cursor", page.nextCursor());
        body.put("has_more", page.hasMore());
        return ResponseEntity.ok(body);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> submit(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId,
            @RequestBody JsonNode body) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, tenantId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(rejection("UNAUTHORIZED", "Dienst-Token fehlt oder ist ungültig."));
        }
        if (tenantId == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(rejection("TENANT_HEADER_MISSING", "X-SDLC-Tenant-Id fehlt."));
        }
        Receipt receipt = eventStoreService.submit(tenantId, body);
        return ResponseEntity.status(httpStatus(receipt)).body(toWire(receipt));
    }

    /**
     * Liest ein gespeichertes Ereignis des Mandanten (WS-25, Golden-Path-Schritt 7). Gleiche Authentisierung
     * wie beim Empfang. Unbekannte und fremde IDs antworten gleich mit 404.
     */
    @GetMapping(value = "/{eventId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> find(
            @PathVariable UUID eventId,
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestHeader(value = ChatCompletionsController.HEADER_TENANT, required = false) UUID tenantId) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, tenantId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(rejection("UNAUTHORIZED", "Dienst-Token fehlt oder ist ungültig."));
        }
        if (tenantId == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(rejection("TENANT_HEADER_MISSING", "X-SDLC-Tenant-Id fehlt."));
        }
        return eventStoreService.find(tenantId, eventId)
                .<ResponseEntity<Map<String, Object>>>map(stored -> ResponseEntity.ok(toWire(stored)))
                .orElseGet(() -> {
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("status", "not_found");
                    body.put("event_id", eventId.toString());
                    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
                });
    }

    static Map<String, Object> toWire(EventStoreService.StoredEvent stored) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("event_id", stored.eventId().toString());
        out.put("event_type", stored.eventType());
        out.put("receiver", EventStoreService.RECEIVER);
        out.put("received_at", stored.receivedAt().toString());
        return out;
    }

    static HttpStatus httpStatus(Receipt receipt) {
        return switch (receipt.status()) {
            case ACCEPTED -> HttpStatus.CREATED;
            case DUPLICATE -> HttpStatus.OK;
            case REJECTED -> EventStoreService.REASON_EVENT_ID_CONFLICT.equals(receipt.reason())
                    ? HttpStatus.CONFLICT
                    : HttpStatus.BAD_REQUEST;
        };
    }

    /** sdlc-receipt/v1 im Wire-Format (snake_case, Status klein). */
    static Map<String, Object> toWire(Receipt receipt) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("event_id", receipt.eventId().toString());
        out.put("receiver", receipt.receiver());
        out.put("status", receipt.status().wireValue());
        if (receipt.reason() != null) {
            out.put("reason", receipt.reason());
        }
        out.put("received_at", receipt.receivedAt().toString());
        return out;
    }

    private static Map<String, Object> rejection(String reason, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "rejected");
        out.put("reason", reason);
        out.put("message", message);
        return out;
    }

    private static List<String> parseTypes(List<String> requestedTypes) {
        if (requestedTypes == null) {
            return null;
        }
        List<String> result = requestedTypes.stream()
                .flatMap(value -> List.of(value.split(",", -1)).stream())
                .map(String::trim)
                .distinct()
                .toList();
        if (result.isEmpty() || result.stream().anyMatch(type -> !EVENT_TYPE.matcher(type).matches())) {
            throw new IllegalArgumentException("types enthält einen ungültigen Ereignistyp.");
        }
        if (result.size() > EventFeedService.MAX_TYPES) {
            throw new IllegalArgumentException("Es dürfen höchstens 50 Ereignistypen gefiltert werden.");
        }
        return result;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
