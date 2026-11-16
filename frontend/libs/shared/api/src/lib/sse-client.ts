import { Observable } from 'rxjs';

export interface SseEventMessage {
  event: string;
  data: string;
}

/**
 * Opens an SSE stream using `fetch()` so both `Authorization: Bearer <pat>`
 * and cookie-based sessions (`credentials: 'include'`) work seamlessly.
 */
export function openAuthorizedSse(url: string, patToken: string | null): Observable<SseEventMessage> {
  return new Observable<SseEventMessage>((subscriber) => {
    if (typeof fetch !== 'function') {
      subscriber.complete();
      return undefined;
    }
    const controller = new AbortController();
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
          throw new Error(`SSE connection failed with HTTP ${response.status}`);
        }
        const reader = response.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';

        while (true) {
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
        subscriber.complete();
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          subscriber.error(err);
        }
      });

    return () => controller.abort();
  });
}
