import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { NotificationApiService, toApiError } from '@tpr/shared/api';
import { NotificationDto } from '@tpr/shared/types';

@Component({
  selector: 'app-notifications',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './notifications.component.html',
})
export class NotificationsComponent implements OnInit {
  private readonly api = inject(NotificationApiService);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly unreadOnly = signal(false);
  readonly items = signal<NotificationDto[]>([]);
  readonly unreadCount = signal(0);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.api.list(this.unreadOnly()).subscribe({
      next: (page) => {
        this.items.set(page.items);
        this.unreadCount.set(page.unreadCount);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  toggleFilter(): void {
    this.unreadOnly.update((v) => !v);
    this.load();
  }

  markRead(n: NotificationDto): void {
    if (n.readAt) return;
    this.api.markRead(n.id).subscribe({ next: () => this.load() });
  }

  markAllRead(): void {
    this.api.markAllRead().subscribe({ next: () => this.load() });
  }
}
