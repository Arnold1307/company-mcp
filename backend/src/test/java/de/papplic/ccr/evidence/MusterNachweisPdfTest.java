package de.papplic.ccr.evidence;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * WS-06 T11: Erzeugt das Muster-Nachweis-PDF aus der Demo-Fixture (Vertrieb, Vorführung).
 *
 * <p>Kein Spring-Kontext und kein Docker. Der Test schreibt die Datei bei jedem Lauf neu.
 * Pfade lassen sich per Umgebungsvariable überschreiben:
 * <ul>
 *   <li>{@code MUSTER_NACHWEIS_FIXTURE}: Eingabe-JSON (sdlc-evidence/v1)</li>
 *   <li>{@code MUSTER_NACHWEIS_PDF}: Ausgabedatei</li>
 * </ul>
 * Fehlt die Fixture, wird der Test übersprungen.
 */
class MusterNachweisPdfTest {

    private static final Path DEFAULT_FIXTURE =
            Path.of("C:/Develop/SDLC/sdlc-contracts/fixtures/evidence/valid/complete.json");
    private static final Path DEFAULT_OUT =
            Path.of("C:/Develop/SDLC/sdlc-plattform/golden-path/out/muster-nachweis/muster-nachweis.pdf");

    @Test
    void writesMusterNachweisPdfFromFixture() throws IOException {
        Path fixture = pathFromEnv("MUSTER_NACHWEIS_FIXTURE", DEFAULT_FIXTURE);
        assumeTrue(Files.isRegularFile(fixture), "Fixture fehlt: " + fixture);
        Path out = pathFromEnv("MUSTER_NACHWEIS_PDF", DEFAULT_OUT);

        JsonNode document = new ObjectMapper().readTree(Files.readString(fixture, StandardCharsets.UTF_8));
        byte[] pdf = renderPdf(EvidenceHtmlRenderer.render(document));

        assertThat(pdf.length).as("PDF-Größe in Bytes").isGreaterThan(1024);
        assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");

        Files.createDirectories(out.getParent());
        Files.write(out, pdf);
        assertThat(Files.size(out)).isEqualTo(pdf.length);
    }

    private static byte[] renderPdf(String html) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new PdfRendererBuilder().withHtmlContent(html, null).toStream(out).run();
            return out.toByteArray();
        }
    }

    private static Path pathFromEnv(String name, Path fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : Path.of(value);
    }
}
