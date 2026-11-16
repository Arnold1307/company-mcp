import { Observable } from 'rxjs';

export interface SseEventMessage {
  event: string;
  data: string;
}

export interface SseConnectOptions {
  /** Automatically reconnect with exponential backoff when the stream closes or errors (except HTTP 401/403). */
  reconnect?: boolean;
  /** Initial backoff delay in milliseconds (default: 1000). */
  initialRetryDelayMs?: number;
  /** Maximum backoff delay in milliseconds (default: 30000). */
  maxRetryDelayMs?: number;
  /** Maximum consecutive reconnect attempts before failing (default: Infinity). */
  maxRetries?: number;
}

export class SseHttpError extends Error {
  constructor(public readonly status: number) {
    super(`SSE connection failed with HTTP ${status}`);
  }
}

/**
 * Opens an SSE stream using `fetch()` so both `Authorization: Bearer <pat>`
 * and cookie-based sessions (`credentials: 'include'`) work seamlessly.
 */
export function openAuthorizedSse(
  url: string,
  patToken: string | null,
  options?: SseConnectOptions,
): Observable<SseEventMessage> {
  return new Observable<SseEventMessage>((subscriber) => {
    if (typeof fetch !== 'function') {
      subscriber.complete();
      return undefined;
    }

    const reconnect = options?.reconnect ?? false;
    const initialDelay = Math.max(10, options?.initialRetryDelayMs ?? 1000);
    const maxDelay = Math.max(initialDelay, options?.maxRetryDelayMs ?? 30000);
    const maxRetries = options?.maxRetries ?? Number.POSITIVE_INFINITY;

    let disposed = false;
    let activeController: AbortController | null = null;
    let retryTimer: ReturnType<typeof setTimeout> | null = null;
    let retryAttempt = 0;

    const clearTimer = () => {
      if (retryTimer !== null) {
        clearTimeout(retryTimer);
        retryTimer = null;
      }
    };

    const scheduleReconnect = (lastError?: unknown) => {
      if (disposed) return;
      if (retryAttempt >= maxRetries) {
        if (lastError !== undefined) {
          subscriber.error(lastError);
        } else {
          subscriber.complete();
        }
        return;
      }
      const delay = Math.min(maxDelay, initialDelay * Math.pow(2, retryAttempt));
      retryAttempt += 1;
      clearTimer();
      retryTimer = setTimeout(() => {
        retryTimer = null;
        if (!disposed) {
          connect();
        }
      }, delay);
    };

    const connect = () => {
      if (disposed) return;
      const controller = new AbortController();
      activeController = controller;

      const headers: Record<string, string> = { Accept: 'text/event-stream' };
      if (patToken) {
        headers['Authorization'] = `Bearer ${patToken}`;
      }

      fetch(url, {
        method: 'GET',
        headers,
        credentials: 'include',
        signal: controller.signal,
      })
        .then(async (response) => {
          if (!response.ok || !response.body) {
            throw new SseHttpError(response.status);
          }
          retryAttempt = 0;
          const reader = response.body.getReader();
          const decoder = new TextDecoder();
          let buffer = '';

          while (!disposed) {
            const { done, value } = await reader.read();
            if (done) break;
            buffer += decoder.decode(value, { stream: true });
            const frames = buffer.split(/\r?\n\r?\n/);
            buffer = frames.pop() ?? '';
            for (const frame of frames) {
              if (!frame.trim() || frame.startsWith(':')) continue;
              let event = 'message';
              const dataLines: string[] = [];
              for (const line of frame.split(/\r?\n/)) {
                if (line.startsWith('event:')) {
                  event = line.slice(6).trim();
                } else if (line.startsWith('data:')) {
                  dataLines.push(line.slice(5).trimStart());
                }
              }
              if (dataLines.length > 0) {
                subscriber.next({ event, data: dataLines.join('\n') });
              }
            }
          }

          if (disposed || controller.signal.aborted) return;
          if (reconnect) {
            scheduleReconnect();
          } else {
            subscriber.complete();
          }
        })
        .catch((err) => {
          if (disposed || controller.signal.aborted) return;
          const isAuthFailure = err instanceof SseHttpError && (err.status === 401 || err.status === 403);
          if (reconnect && !isAuthFailure) {
            scheduleReconnect(err);
          } else {
            subscriber.error(err);
          }
        });
    };

    connect();

    return () => {
      disposed = true;
      clearTimer();
      activeController?.abort();
    };
  });
}
