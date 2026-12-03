package de.papplic.ccr.portal;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit test for the catch-all branch of {@link GlobalExceptionHandler}: an unexpected fault
 * must answer 500 with a generic message (no internal detail leaked), while a
 * {@code ResponseStatusException} keeps its own status.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void unexpectedExceptionAnswers500WithGenericMessage() {
        ResponseEntity<Map<String, String>> response =
                handler.handleUnexpected(new IllegalStateException("db password=geheim leaked in message"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody())
                .containsEntry("error", "INTERNAL_SERVER_ERROR")
                .containsEntry("message", "An unexpected error occurred");
        assertThat(response.getBody().toString()).doesNotContain("geheim");
    }

    @Test
    void responseStatusExceptionKeepsItsOwnStatus() {
        ResponseEntity<Map<String, String>> response =
                handler.handleUnexpected(new ResponseStatusException(HttpStatus.CONFLICT, "Version existiert bereits"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("error", "CONFLICT");
    }
}
