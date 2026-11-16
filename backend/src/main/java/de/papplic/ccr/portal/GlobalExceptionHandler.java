package de.papplic.ccr.portal;

import de.papplic.ccr.common.AiBudgetExceededException;
import de.papplic.ccr.common.AiUnavailableException;
import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.GitProviderException;
import de.papplic.ccr.common.MergeRequestFailedException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.gateway.BudgetExceededException;
import de.papplic.ccr.gateway.DataClassNotAllowedException;
import de.papplic.ccr.gateway.ProviderErrorException;
import de.papplic.ccr.gateway.UnknownAliasException;
import de.papplic.ccr.iam.exception.ForbiddenException;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * {@link MethodArgumentNotValidException} is the Spring MVC / servlet-stack
     * analogue of {@link WebExchangeBindException}. Handled explicitly so the
     * mapping stays correct even if a controller path produces it. Maps to 400
     * with per-field messages.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "BAD_REQUEST", "message", "Validation failed",
                        "fields", fieldErrors(e.getBindingResult().getFieldErrors())));
    }

    /**
     * Method-level (parameter/path/query) Bean Validation from {@code @Validated}
     * beans throws {@link ConstraintViolationException}. Map to 400 with the
     * per-property violation messages.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConstraintViolation(ConstraintViolationException e) {
        Map<String, String> violations = e.getConstraintViolations().stream()
                .collect(Collectors.toMap(
                        cv -> cv.getPropertyPath().toString(),
                        cv -> cv.getMessage() != null ? cv.getMessage() : "invalid",
                        (first, second) -> first));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "BAD_REQUEST", "message", "Validation failed",
                        "fields", violations));
    }

    @ExceptionHandler({
            TypeMismatchException.class,
            HttpMessageNotReadableException.class,
            ServletRequestBindingException.class
    })
    public ResponseEntity<Map<String, String>> handleServletInputError(Exception e) {
        String message = e.getMessage() != null ? e.getMessage() : "Malformed request input";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "BAD_REQUEST", "message", message));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "NOT_FOUND", "message", e.getMessage()));
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Map<String, String>> handleDomainNotFound(NotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", e.code(), "message", e.getMessage()));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Map<String, String>> handleConflict(ConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", e.code(), "message", e.getMessage()));
    }

    @ExceptionHandler(RuleViolationException.class)
    public ResponseEntity<Map<String, String>> handleRuleViolation(RuleViolationException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(Map.of("error", e.code(), "message", e.getMessage()));
    }

    @ExceptionHandler(BadInputException.class)
    public ResponseEntity<Map<String, String>> handleBadInput(BadInputException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", e.code(), "message", e.getMessage()));
    }

    @ExceptionHandler(AiUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleAiUnavailable(AiUnavailableException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "AI_UNAVAILABLE", "message", e.getMessage()));
    }

    @ExceptionHandler(AiBudgetExceededException.class)
    public ResponseEntity<Map<String, String>> handleAiBudgetExceeded(AiBudgetExceededException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", "AI_BUDGET_EXCEEDED", "message", e.getMessage()));
    }

    @ExceptionHandler(MergeRequestFailedException.class)
    public ResponseEntity<Map<String, String>> handleMrFailed(MergeRequestFailedException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "MR_GATEWAY_ERROR", "message", e.getMessage()));
    }

    @ExceptionHandler(GitProviderException.class)
    public ResponseEntity<Map<String, String>> handleGitProviderError(GitProviderException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "GIT_PROVIDER_ERROR", "message", e.getMessage()));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<Map<String, String>> handleForbidden(ForbiddenException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "FORBIDDEN", "message", e.getMessage()));
    }

    @ExceptionHandler(UnknownAliasException.class)
    public ResponseEntity<Map<String, String>> handleUnknownAlias(UnknownAliasException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", e.getCode(), "message", e.getMessage()));
    }

    @ExceptionHandler(DataClassNotAllowedException.class)
    public ResponseEntity<Map<String, String>> handleDataClassNotAllowed(DataClassNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", e.getCode(), "message", e.getMessage()));
    }

    @ExceptionHandler(ProviderErrorException.class)
    public ResponseEntity<Map<String, String>> handleProviderError(ProviderErrorException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", e.getCode(), "message", e.getMessage()));
    }

    @ExceptionHandler(BudgetExceededException.class)
    public ResponseEntity<Map<String, String>> handleBudgetExceeded(BudgetExceededException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", e.getCode(), "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleIllegalState(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "CONFLICT", "message", e.getMessage()));
    }

@ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handleDataIntegrityViolation(DataIntegrityViolationException e) {
        log.warn("Data integrity violation: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "CONFLICT", "message", "A resource with these attributes already exists or violates a data integrity constraint"));
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<Map<String, String>> handleOptimisticLock(Exception e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "CONFLICT", "message", "The resource was modified concurrently by another transaction. Please reload and retry."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "BAD_REQUEST", "message", e.getMessage()));
    }

    /**
     * Framework-raised web errors (malformed JSON body, non-parseable path
     * variables, unsupported media types, …) arrive as {@link ResponseStatusException}
     * with a meaningful status already attached. Preserve that status rather than
     * letting the generic catch-all downgrade it to a 500.
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException e) {
        HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String message = e.getReason() != null ? e.getReason() : status.getReasonPhrase();
        return ResponseEntity.status(status)
                .body(Map.of("error", status.name(), "message", message));
    }

    /**
     * Catch-all for anything not mapped above. Framework {@link ErrorResponse} exceptions
     * (e.g. method not allowed, unsupported media type, missing static resource) keep
     * their HTTP status; unexpected server-side faults log a full stack trace and return 500.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpected(Exception e) {
        if (e instanceof ErrorResponse er) {
            HttpStatus status = HttpStatus.resolve(er.getStatusCode().value());
            if (status == null) {
                status = HttpStatus.INTERNAL_SERVER_ERROR;
            }
            String message = e.getMessage() != null ? e.getMessage() : status.getReasonPhrase();
            return ResponseEntity.status(status)
                    .body(Map.of("error", status.name(), "message", message));
        }
        log.error("Unhandled exception processing request", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "INTERNAL_SERVER_ERROR",
                        "message", "An unexpected error occurred"));
    }

    private static Map<String, String> fieldErrors(List<FieldError> errors) {
        return errors.stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        fe -> fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "invalid",
                        (first, second) -> first));
    }
}
