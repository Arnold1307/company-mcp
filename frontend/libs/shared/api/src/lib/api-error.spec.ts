import { HttpErrorResponse } from '@angular/common/http';
import { toApiError } from './api-error';

describe('toApiError', () => {
  it('extracts per-field messages from a 400 validation response', () => {
    const err = new HttpErrorResponse({
      status: 400,
      error: {
        error: 'BAD_REQUEST',
        message: 'Validation failed',
        fields: { name: 'name is required', type: 'type must be one of TOOL, PROMPT, RESOURCE' },
      },
    });

    const result = toApiError(err);

    expect(result.status).toBe(400);
    expect(result.error).toBe('BAD_REQUEST');
    expect(result.message).toBe('Validation failed');
    expect(result.fields).toEqual({
      name: 'name is required',
      type: 'type must be one of TOOL, PROMPT, RESOURCE',
    });
  });

  it('maps a 403 to a permission message with no field errors', () => {
    const err = new HttpErrorResponse({
      status: 403,
      error: { error: 'FORBIDDEN', message: 'Admin role required' },
    });

    const result = toApiError(err);

    expect(result.status).toBe(403);
    expect(result.error).toBe('FORBIDDEN');
    expect(result.message).toBe('Admin role required');
    expect(result.fields).toEqual({});
  });

  it('maps a 409 conflict, keeping the backend message', () => {
    const err = new HttpErrorResponse({
      status: 409,
      error: { error: 'CONFLICT', message: 'Cannot delete a PFLICHT item' },
    });

    const result = toApiError(err);

    expect(result.status).toBe(409);
    expect(result.message).toBe('Cannot delete a PFLICHT item');
  });

  it('falls back to a status-specific default when the body has no message', () => {
    const err = new HttpErrorResponse({ status: 403, error: {} });

    const result = toApiError(err);

    expect(result.error).toBe('FORBIDDEN');
    expect(result.message).toContain('permission');
  });

  it('handles a transport failure (status 0) gracefully', () => {
    const err = new HttpErrorResponse({ status: 0, error: null });

    const result = toApiError(err);

    expect(result.status).toBe(0);
    expect(result.error).toBe('NETWORK_ERROR');
    expect(result.fields).toEqual({});
  });
});
