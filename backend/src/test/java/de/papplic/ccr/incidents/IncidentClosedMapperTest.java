package de.papplic.ccr.incidents;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentClosedMapperTest {

    private static final UUID TENANT = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final IncidentClosedMapper mapper = new IncidentClosedMapper(objectMapper);

    @Test
    void mapsGenericIncidentPayloadDeterministicallyIntoSdlcEventEnvelope() {
        JsonNode body = objectMapper.readTree("""
                {
                  "incident_id": "INC-100",
                  "severity": "P1",
                  "summary": "Timeout bei Token-Refresh",
                  "ursache": "Fehlender Verbindungs-Timeout am Auth-Client",
                  "lehren": ["Explizite Timeouts je HttpClient setzen"],
                  "betroffener_dienst": "actor",
                  "release_id": "v1.2.0"
                }
                """);

        JsonNode first = mapper.toEvent(TENANT, body);
        JsonNode second = mapper.toEvent(TENANT, body);

        assertThat(first.path("event_type").stringValue()).isEqualTo("incident.closed");
        assertThat(first.path("event_id").stringValue()).isEqualTo(second.path("event_id").stringValue());
        assertThat(first.path("trace_id").stringValue()).matches("^[0-9a-f]{32}$");
        assertThat(first.path("payload").path("incident_id").stringValue()).isEqualTo("INC-100");
        assertThat(first.path("payload").path("release_id").stringValue()).isEqualTo("v1.2.0");
        assertThat(first.has("spec_ref")).isFalse();
    }

    @Test
    void rejectsMissingRequiredFieldsOrInvalidSeverity() {
        assertThatThrownBy(() -> mapper.toEvent(TENANT, objectMapper.readTree("""
                {"incident_id": "INC-1", "severity": "P5", "summary": "s", "ursache": "u",
                 "lehren": ["l"], "betroffener_dienst": "svc"}
                """))).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> mapper.toEvent(TENANT, objectMapper.readTree("""
                {"incident_id": "INC-2", "severity": "P2", "summary": "s", "ursache": "u",
                 "lehren": [], "betroffener_dienst": "svc"}
                """))).isInstanceOf(IllegalArgumentException.class);
    }
}
