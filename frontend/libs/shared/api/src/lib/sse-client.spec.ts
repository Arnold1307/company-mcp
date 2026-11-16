import { openAuthorizedSse, SseEventMessage } from './sse-client';

describe('openAuthorizedSse', () => {
  const originalFetch = global.fetch;

  afterEach(() => {
    global.fetch = originalFetch;
    jest.restoreAllMocks();
  });

  it('sends Authorization Bearer header and parses SSE frames while ignoring heartbeats', (done) => {
    const encoder = new TextEncoder();
    const chunks = [
      encoder.encode(': heartbeat\n\n'),
      encoder.encode('event: check_update\ndata: {"stage":"SECURITY"}\n\n'),
      encoder.encode('data: line1\ndata: line2\n\n'),
    ];
    let index = 0;

    const mockFetch = jest.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: {
        getReader: () => ({
          read: async () => {
            if (index < chunks.length) {
              return { done: false, value: chunks[index++] };
            }
            return { done: true, value: undefined };
          },
        }),
      },
    });
    global.fetch = mockFetch as unknown as typeof fetch;

    const received: SseEventMessage[] = [];
    openAuthorizedSse('/api/v1/submissions/123/events', 'ccr_test_token').subscribe({
      next: (ev) => received.push(ev),
      error: done.fail,
      complete: () => {
        expect(mockFetch).toHaveBeenCalledWith(
          '/api/v1/submissions/123/events',
          expect.objectContaining({
            method: 'GET',
            credentials: 'include',
            headers: {
              Accept: 'text/event-stream',
              Authorization: 'Bearer ccr_test_token',
            },
          }),
        );
        expect(received).toEqual([
          { event: 'check_update', data: '{"stage":"SECURITY"}' },
          { event: 'message', data: 'line1\nline2' },
        ]);
        done();
      },
    });
  });

  it('emits an error on non-OK HTTP status', (done) => {
    global.fetch = jest.fn().mockResolvedValue({
      ok: false,
      status: 401,
      body: null,
    }) as unknown as typeof fetch;

    openAuthorizedSse('/api/v1/notifications/stream', null).subscribe({
      next: () => done.fail('Should not emit next'),
      error: (err) => {
        expect(String(err)).toContain('HTTP 401');
        done();
      },
    });
  });

  it('automatically reconnects with exponential backoff when reconnect is enabled', (done) => {
    const encoder = new TextEncoder();
    let callCount = 0;

    global.fetch = jest.fn().mockImplementation(async () => {
      callCount += 1;
      if (callCount === 1) {
        return { ok: false, status: 503, body: null };
      }
      let readDone = false;
      return {
        ok: true,
        status: 200,
        body: {
          getReader: () => ({
            read: async () => {
              if (!readDone) {
                readDone = true;
                return {
                  done: false,
                  value: encoder.encode('event: unread\ndata: {"unreadCount":3}\n\n'),
                };
              }
              return { done: true, value: undefined };
            },
          }),
        },
      };
    }) as unknown as typeof fetch;

    const sub = openAuthorizedSse('/api/v1/notifications/stream', null, {
      reconnect: true,
      initialRetryDelayMs: 15,
      maxRetryDelayMs: 30,
      maxRetries: 2,
    }).subscribe({
      next: (ev) => {
        expect(callCount).toBe(2);
        expect(ev).toEqual({ event: 'unread', data: '{"unreadCount":3}' });
        sub.unsubscribe();
        done();
      },
      error: done.fail,
    });
  });
});
