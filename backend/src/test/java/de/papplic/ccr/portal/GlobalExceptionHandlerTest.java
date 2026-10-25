package de.papplic.ccr.portal;

import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleOptimisticLock_withSpringException_returnsConflict() {
        ResponseEntity<Map<String, String>> response = handler.handleOptimisticLock(
                new OptimisticLockingFailureException("Version mismatch"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("error")).isEqualTo("CONFLICT");
        assertThat(response.getBody().get("message")).contains("modified concurrently");
    }

    @Test
    void handleOptimisticLock_withJpaException_returnsConflict() {
        ResponseEntity<Map<String, String>> response = handler.handleOptimisticLock(
                new OptimisticLockException("Row updated or deleted by another transaction"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("error")).isEqualTo("CONFLICT");
    }

    @Test
    void handleNotFound_returnsNotFoundStatus() {
        ResponseEntity<Map<String, String>> response = handler.handleNotFound(
                new NoSuchElementException("Item not found"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("message")).isEqualTo("Item not found");
    }
}
