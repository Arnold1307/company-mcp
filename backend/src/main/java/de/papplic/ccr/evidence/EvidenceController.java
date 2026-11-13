package de.papplic.ccr.evidence;

import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import tools.jackson.databind.ObjectMapper;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Nachweise pro Release (WS-06 T7, Spec A-3 bis A-5, A-7).
 *
 * <ul>
 *   <li>{@code GET /api/v1/evidence/releases/{id}}: neueste gespeicherte Revision als JSON (sdlc-evidence/v1).</li>
 *   <li>{@code GET /api/v1/evidence/releases/{id}.html}: dieselbe Revision als lesbare Seite.</li>
 *   <li>{@code GET /api/v1/evidence/releases/{id}.pdf}: dieselbe Seite als PDF (openhtmltopdf).</li>
 *   <li>{@code POST /api/v1/evidence/releases/{id}:build}: baut eine neue Revision und speichert sie.</li>
 * </ul>
 * Lesen: AUDITOR oder ADMIN. Bauen: ADMIN. Die Anmeldung läuft über PAT (siehe SecurityConfig, {@code /api/**}).
 */
@RestController
@RequestMapping("/api/v1/evidence/releases")
@RequiredArgsConstructor
public class EvidenceController {

    private static final MediaType JSON = MediaType.APPLICATION_JSON;
    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);
    private static final MediaType PDF = MediaType.APPLICATION_PDF;
    private static final String PDF_VALUE = MediaType.APPLICATION_PDF_VALUE;

    private final EvidenceService evidenceService;
    private final ObjectMapper objectMapper;
    private final Scheduler virtualScheduler;

    @GetMapping(value = "/{releaseId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<String>> json(@PathVariable String releaseId,
                                             @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            EvidenceAccess.requireReader(principal);
            return ResponseEntity.ok().contentType(JSON).body(latest(principal, releaseId).document());
        }).subscribeOn(virtualScheduler);
    }

    @GetMapping(value = "/{releaseId}.html", produces = MediaType.TEXT_HTML_VALUE)
    public Mono<ResponseEntity<String>> html(@PathVariable String releaseId,
                                             @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            EvidenceAccess.requireReader(principal);
            String document = latest(principal, releaseId).document();
            return ResponseEntity.ok().contentType(HTML)
                    .body(EvidenceHtmlRenderer.render(objectMapper.readTree(document)));
        }).subscribeOn(virtualScheduler);
    }

    @GetMapping(value = "/{releaseId}.pdf", produces = PDF_VALUE)
    public Mono<ResponseEntity<byte[]>> pdf(@PathVariable String releaseId,
                                            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            EvidenceAccess.requireReader(principal);
            String document = latest(principal, releaseId).document();
            String html = EvidenceHtmlRenderer.render(objectMapper.readTree(document));
            return ResponseEntity.ok().contentType(PDF).body(renderPdf(html));
        }).subscribeOn(virtualScheduler);
    }

    @PostMapping(value = "/{releaseId}:build", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<String>> build(@PathVariable String releaseId,
                                              @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            EvidenceAccess.requireBuilder(principal);
            EvidenceService.StoredRevision built =
                    evidenceService.build(principal.tenantId(), releaseId, principal.username());
            return ResponseEntity.status(HttpStatus.CREATED).contentType(JSON).body(built.document());
        }).subscribeOn(virtualScheduler);
    }

    /** openhtmltopdf parst XML; der Renderer liefert bereits wohlgeformtes XHTML. */
    private static byte[] renderPdf(String html) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new PdfRendererBuilder().withHtmlContent(html, null).toStream(out).run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private EvidenceService.StoredRevision latest(TprPrincipal principal, String releaseId) {
        return evidenceService.latest(principal.tenantId(), releaseId)
                .orElseThrow(() -> new EvidenceService.NotFoundException(
                        "Noch kein Nachweis für Release " + releaseId + " gebaut."));
    }

    @ExceptionHandler(EvidenceService.NotFoundException.class)
    ResponseEntity<Map<String, Object>> notFound(EvidenceService.NotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
    }

    @ExceptionHandler(EvidenceService.ConflictException.class)
    ResponseEntity<Map<String, Object>> conflict(EvidenceService.ConflictException e) {
        return problem(HttpStatus.CONFLICT, "conflict", e.getMessage());
    }

    /** Bauregeln des Builders verletzt (fehlende Pflichtfelder, unbekannte Umgebung, Ereignisform). */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, Object>> invalid(IllegalArgumentException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "invalid", e.getMessage());
    }

    private static ResponseEntity<Map<String, Object>> problem(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", code);
        body.put("message", message);
        return ResponseEntity.status(status).contentType(JSON).body(body);
    }
}
