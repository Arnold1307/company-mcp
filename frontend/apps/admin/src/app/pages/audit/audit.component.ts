import { CommonModule } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { AuditService, toApiError } from '@tpr/shared/api';
import { AuditEvent } from '@tpr/shared/types';

@Component({
  selector: 'app-audit',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './audit.component.html',
  styleUrl: './audit.component.scss',
})
export class AuditComponent implements OnInit {
  private readonly auditService = inject(AuditService);

  readonly events = signal<AuditEvent[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  fromDate = '';
  toDate = '';
  actorId = '';

  ngOnInit(): void { this.search(); }

  search(): void {
    this.loading.set(true);
    this.error.set(null);
    const filters: { from?: string; to?: string; actor?: string } = {};
    if (this.fromDate) filters.from = new Date(`${this.fromDate}T00:00:00`).toISOString();
    if (this.toDate) filters.to = new Date(`${this.toDate}T23:59:59.999`).toISOString();
    if (this.actorId.trim()) filters.actor = this.actorId.trim();
    this.auditService.list(filters).subscribe({
      next: (events) => { this.events.set(events); this.loading.set(false); },
      error: (err) => { this.error.set(toApiError(err).message); this.loading.set(false); },
    });
  }

  details(event: AuditEvent): string {
    return JSON.stringify(event.details, null, 2);
  }
}
