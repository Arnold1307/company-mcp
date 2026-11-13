package de.papplic.ccr.evidence;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WS-06 T7: Der HTML-Renderer liefert wohlgeformtes XHTML (ohne Spring-Kontext).
 *
 * <p>openhtmltopdf parst XML. Deshalb muss die Ausgabe von einem XML-Parser akzeptiert werden,
 * und Umlaute stehen als UTF-8-Zeichen im Dokument, nicht als benannte Entities.
 */
class EvidenceHtmlRendererTest {

    private static final String DOCUMENT = """
            {
              "schema_version": "sdlc-evidence/v1",
              "status": "with_gaps",
              "release": {
                "id": "R1.0 <Test&Co>",
                "revision": 1,
                "environment": "staging",
                "commit_range": { "from": "a1b2c3d", "to": "e4f5a6b" },
                "built_at": "2026-11-13T10:00:00Z",
                "built_by": "tester"
              },
              "gaps": [
                { "code": "NO_REVIEW", "subject": "TASK-1", "reason": "Prüfbericht fehlt" }
              ],
              "specs": [
                {
                  "ref": "SPEC-UEBUNG",
                  "version": 1,
                  "checksum": "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085",
                  "approvals": [],
                  "criteria": [
                    { "id": "AK-1", "text": "Prüfbericht liegt vor, Größe geprüft", "evidence": ["ticket:TP-1"] }
                  ]
                }
              ],
              "changes": [],
              "ai_usage": [],
              "knowledge": [],
              "integrity": { "hash_algorithm": "sha256", "hash": "sha256:00", "previous_hash": null }
            }
            """;

    @Test
    void output_is_well_formed_xml_that_an_xml_parser_accepts() throws Exception {
        String html = render();

        Document doc = parse(html);

        assertThat(doc.getDocumentElement().getTagName()).isEqualTo("html");
        assertThat(doc.getElementsByTagName("title").item(0).getTextContent())
                .isEqualTo("Nachweis R1.0 <Test&Co>");
    }

    @Test
    void doctype_is_uppercase_and_meta_charset_is_self_closed_utf8() throws Exception {
        String html = render();

        assertThat(html).startsWith("<!DOCTYPE html>");
        assertThat(html).contains("<meta charset=\"UTF-8\"/>");
        Document doc = parse(html);
        assertThat(doc.getElementsByTagName("meta").item(0).getAttributes().getNamedItem("charset").getNodeValue())
                .isEqualTo("UTF-8");
    }

    @Test
    void umlauts_are_written_as_utf8_characters_not_named_entities() throws Exception {
        String html = render();

        assertThat(html).contains("Prüfbericht liegt vor, Größe geprüft");
        assertThat(html).doesNotContain("&uuml;", "&auml;", "&ouml;", "&Uuml;", "&szlig;");
        assertThat(parse(html).getDocumentElement().getTextContent()).contains("Prüfbericht liegt vor, Größe geprüft");
    }

    @Test
    void values_are_escaped_for_markup_characters() {
        String html = render();

        assertThat(html).contains("R1.0 &lt;Test&amp;Co&gt;");
        assertThat(html).doesNotContain("<Test&Co>");
    }

    private static String render() {
        JsonNode doc = new ObjectMapper().readTree(DOCUMENT);
        return EvidenceHtmlRenderer.render(doc);
    }

    private static Document parse(String html) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(html)));
    }
}
