import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { NotificationPageDto } from '@tpr/shared/types';
import { AuthService } from '@tpr/shared/auth';
import { API_CONFIG } from '../api.config';
import { SseEventMessage, openAuthorizedSse } from '../sse-client';

@Injectable({ providedIn: 'root' })
export class NotificationApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);
  private readonly auth = inject(AuthService, { optional: true });

  private get base(): string {
    return this.config.backendUrl;
  }

  list(unreadOnly = false, page = 0, size = 30): Observable<NotificationPageDto> {
    const params = new HttpParams()
      .set('unreadOnly', String(unreadOnly))
      .set('page', String(page))
      .set('size', String(size));
    return this.http.get<NotificationPageDto>(`${this.base}/api/v1/notifications`, { params });
  }

  unreadCount(): Observable<{ unreadCount: number }> {
    return this.http.get<{ unreadCount: number }>(`${this.base}/api/v1/notifications/unread-count`);
  }

  stream(): Observable<SseEventMessage> {
    const token = typeof this.auth?.getToken === 'function' ? this.auth.getToken() : null;
    return openAuthorizedSse(`${this.base}/api/v1/notifications/stream`, token, { reconnect: true });
  }

  markRead(id: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/notifications/${id}/read`, {});
  }

  markAllRead(): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/notifications/read-all`, {});
  }
}
