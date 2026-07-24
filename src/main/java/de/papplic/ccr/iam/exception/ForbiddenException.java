package de.papplic.ccr.iam.exception;

/**
 * Thrown when an authenticated principal attempts to access a resource that
 * belongs to a different tenant. This is an application-layer (defense-in-depth)
 * check that complements PostgreSQL Row-Level Security: even if the RLS filter
 * is bypassed (e.g. via a superuser connection), a cross-tenant access still
 * fails here.
 *
 * <p>Maps to HTTP 403 Forbidden via {@code GlobalExceptionHandler}.
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
