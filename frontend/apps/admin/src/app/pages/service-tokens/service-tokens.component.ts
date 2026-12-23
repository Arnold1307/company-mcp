import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ServiceTokenService, toApiError } from '@tpr/shared/api';
import { IssuedServiceToken, ServiceToken, ServiceTokenScope } from '@tpr/shared/types';

type EventAccess = 'none' | 'filtered' | 'all';

const ACCESS_SCOPES: Record<EventAccess, ServiceTokenScope[]> = {
  none: [],
  filtered: ['events.read'],
  all: ['events.read', 'events.read.all'],
};

/** Tokens for services (SpecLab, ACTOR, CI) that send or read events for this tenant. */
@Component({
  selector: 'app-service-tokens',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './service-tokens.component.html',
  // Same look as the personal tokens page.
  styleUrls: ['../tokens/tokens.component.scss'],
})
export class ServiceTokensComponent implements OnInit {
  private readonly service = inject(ServiceTokenService);

  readonly tokens = signal<ServiceToken[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);

  readonly showForm = signal(false);
  readonly name = signal('');
  readonly access = signal<EventAccess>('none');
  readonly creating = signal(false);
  readonly createError = signal<string | null>(null);

  readonly issued = signal<IssuedServiceToken | null>(null);
  readonly copyState = signal<'idle' | 'copied' | 'failed'>('idle');
  readonly revokingId = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.service.list().subscribe({
      next: (tokens) => {
        this.tokens.set(tokens);
        this.loading.set(false);
      },
      error: (err) => {
        this.loading.set(false);
        this.error.set(toApiError(err).message);
      },
    });
  }

  openForm(): void {
    this.name.set('');
    this.access.set('none');
    this.createError.set(null);
    this.showForm.set(true);
  }

  submit(): void {
    const name = this.name().trim();
    if (!name || this.creating()) return;
    this.creating.set(true);
    this.createError.set(null);
    this.service.create({ name, scopes: ACCESS_SCOPES[this.access()] }).subscribe({
      next: (issued) => {
        this.creating.set(false);
        this.showForm.set(false);
        this.copyState.set('idle');
        this.issued.set(issued);
        this.load();
      },
      error: (err) => {
        this.creating.set(false);
        this.createError.set(toApiError(err).message);
      },
    });
  }

  async copy(token: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(token);
      this.copyState.set('copied');
    } catch {
      // The value is shown only once, so never claim a copy that did not happen.
      this.copyState.set('failed');
    }
  }

  dismiss(): void {
    this.issued.set(null);
  }

  revoke(token: ServiceToken): void {
    if (!confirm(`Revoke "${token.name}"? Services using this token lose access immediately.`)) return;
    this.revokingId.set(token.id);
    this.service.revoke(token.id).subscribe({
      next: () => {
        this.revokingId.set(null);
        this.load();
      },
      error: (err) => {
        this.revokingId.set(null);
        this.error.set(toApiError(err).message);
      },
    });
  }

  accessLabel(token: ServiceToken): string {
    if (token.scopes.includes('events.read.all')) return 'Send and read all events';
    return token.scopes.includes('events.read') ? 'Send and read filtered events' : 'Send only';
  }
}
