package de.papplic.ccr.metrics;

import de.papplic.ccr.evidence.EvidenceAccess;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * DORA-Kennzahlen (WS-22 T8, WS-07 K-1): {@code GET /api/v1/metrics/dora?from=YYYY-MM-DD&to=YYYY-MM-DD}.
 *
 * <p>Rechte wie beim Nachweis-Lesen: AUDITOR oder ADMIN ({@link EvidenceAccess#requireReader}).
 */
@RestController
@RequestMapping("/api/v1/metrics")
@RequiredArgsConstructor
public class DoraMetricsController {

    private final DoraMetricsService doraMetricsService;
    private final Scheduler virtualScheduler;

    @GetMapping(value = "/dora", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<DoraReport> dora(
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            EvidenceAccess.requireReader(principal);
            return doraMetricsService.report(principal.tenantId(), from, to);
        }).subscribeOn(virtualScheduler);
    }

    /** Zeitraum fehlt oder ist rückwärts. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, Object>> invalid(IllegalArgumentException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "invalid");
        body.put("message", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
