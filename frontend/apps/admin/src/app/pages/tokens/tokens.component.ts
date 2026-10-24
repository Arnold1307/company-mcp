import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { TokenService, toApiError } from '@tpr/shared/api';
import { CreatedTokenResponse, PersonalAccessToken } from '@tpr/shared/types';

@Component({
  selector: 'app-tokens',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './tokens.component.html',
  styleUrls: ['./tokens.component.scss'],
})
export class TokensComponent implements OnInit {
  private readonly tokenService = inject(TokenService);

  readonly tokens = signal<PersonalAccessToken[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);

  // Form / Creation state
  readonly showCreateForm = signal(false);
  readonly tokenName = signal('');
  readonly expirationDays = signal<number | null>(90);
  readonly creating = signal(false);
  readonly createError = signal<string | null>(null);

  // Banner for freshly created token (visible only once)
  readonly newlyCreatedToken = signal<CreatedTokenResponse | null>(null);
  readonly copied = signal(false);

  // Revoke state
  readonly revokingId = signal<string | null>(null);

  ngOnInit(): void {
    this.loadTokens();
  }

  loadTokens(): void {
    this.loading.set(true);
    this.error.set(null);
    this.tokenService.list().subscribe({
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

  openCreateForm(): void {
    this.tokenName.set('');
    this.expirationDays.set(90);
    this.createError.set(null);
    this.showCreateForm.set(true);
  }

  cancelCreate(): void {
    this.showCreateForm.set(false);
    this.createError.set(null);
  }

  submitCreate(): void {
    const name = this.tokenName().trim();
    if (!name) {
      this.createError.set('Token name is required.');
      return;
    }

    this.creating.set(true);
    this.createError.set(null);

    let expiresAt: string | undefined = undefined;
    const days = this.expirationDays();
    if (days !== null && days > 0) {
      const expDate = new Date();
      expDate.setDate(expDate.getDate() + days);
      expiresAt = expDate.toISOString();
    }

    this.tokenService.create({ name, expiresAt }).subscribe({
      next: (res) => {
        this.creating.set(false);
        this.showCreateForm.set(false);
        this.newlyCreatedToken.set(res);
        this.copied.set(false);
        this.loadTokens();
      },
      error: (err) => {
        this.creating.set(false);
        this.createError.set(toApiError(err).message);
      },
    });
  }

  copyToken(tokenText: string): void {
    if (navigator?.clipboard?.writeText) {
      navigator.clipboard.writeText(tokenText).then(() => {
        this.copied.set(true);
        setTimeout(() => this.copied.set(false), 3000);
      });
    } else {
      this.copied.set(true);
    }
  }

  dismissNewToken(): void {
    this.newlyCreatedToken.set(null);
    this.copied.set(false);
  }

  revoke(token: PersonalAccessToken): void {
    if (
      !confirm(
        `Are you sure you want to revoke "${token.name}"? Clients using this token will immediately lose access.`,
      )
    ) {
      return;
    }

    this.revokingId.set(token.id);
    this.tokenService.revoke(token.id).subscribe({
      next: () => {
        this.revokingId.set(null);
        this.loadTokens();
      },
      error: (err) => {
        this.revokingId.set(null);
        this.error.set(toApiError(err).message);
      },
    });
  }
}
