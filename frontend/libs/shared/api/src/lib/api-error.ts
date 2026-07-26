import { HttpErrorResponse } from '@angular/common/http';

/** Per-field validation messages keyed by the DTO field name. */
export type FieldErrors = Record<string, string>;

/**
 * A normalised view of an error response from the TPR backend.
 *
 * The backend {@code GlobalExceptionHandler} always answers with a JSON body of
 * the shape `{ error, message, fields? }`. This helper turns the raw
 * {@link HttpErrorResponse} into a predictable object the UI can bind to:
 *
 *  - {@link status}  — the HTTP status code (0 for a network / CORS failure).
 *  - {@link error}   — the backend error code (`BAD_REQUEST`, `FORBIDDEN`, …) or
 *                      a synthetic one for transport failures.
 *  - {@link message} — a human-readable summary safe to show to the user.
 *  - {@link fields}  — per-field validation messages for 400 responses (empty
 *                      for every other status).
 */
export interface ApiError {
  status: number;
  error: string;
  message: string;
  fields: FieldErrors;
}

interface BackendErrorBody {
  error?: string;
  message?: string;
  fields?: Record<string, unknown>;
}

/**
 * Maps an {@link HttpErrorResponse} onto an {@link ApiError}, extracting the
 * per-field validation details from a 400 and choosing a sensible default
 * message per status when the body is missing or opaque.
 */
export function toApiError(err: HttpErrorResponse): ApiError {
  const status = err.status ?? 0;
  const body = (err.error ?? {}) as BackendErrorBody;

  const fields: FieldErrors = {};
  if (body.fields && typeof body.fields === 'object') {
    for (const [key, value] of Object.entries(body.fields)) {
      fields[key] = typeof value === 'string' ? value : String(value);
    }
  }

  const message =
    (typeof body.message === 'string' && body.message.trim()) ||
    defaultMessageFor(status);

  return {
    status,
    error: (typeof body.error === 'string' && body.error) || errorCodeFor(status),
    message,
    fields,
  };
}

function defaultMessageFor(status: number): string {
  switch (status) {
    case 0:
      return 'Could not reach the server. Please check your connection and try again.';
    case 400:
      return 'Some fields are invalid. Please review the form and try again.';
    case 403:
      return 'You do not have permission to perform this action. Writing items requires an admin or editor role.';
    case 404:
      return 'The requested item could not be found.';
    case 409:
      return 'This action conflicts with the current state of the item.';
    default:
      return 'An unexpected error occurred. Please try again.';
  }
}

function errorCodeFor(status: number): string {
  switch (status) {
    case 0:
      return 'NETWORK_ERROR';
    case 400:
      return 'BAD_REQUEST';
    case 403:
      return 'FORBIDDEN';
    case 404:
      return 'NOT_FOUND';
    case 409:
      return 'CONFLICT';
    default:
      return 'ERROR';
  }
}
