import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { TokenService } from '@tpr/shared/api';
import {
  CreatedTokenResponse,
  PersonalAccessToken,
} from '@tpr/shared/types';
import { TokensComponent } from './tokens.component';

describe('TokensComponent', () => {
  let fixture: ComponentFixture<TokensComponent>;
  let component: TokensComponent;
  let tokenService: {
    list: jest.Mock;
    create: jest.Mock;
    revoke: jest.Mock;
  };

  const sampleToken: PersonalAccessToken = {
    id: 'tok-1',
    name: 'Work Laptop',
    tokenPrefix: 'ccr_live_abcd',
    createdAt: '2026-10-24T10:00:00Z',
    expiresAt: '2027-01-22T10:00:00Z',
    lastUsedAt: null,
  };

  beforeEach(async () => {
    tokenService = {
      list: jest.fn().mockReturnValue(of([sampleToken])),
      create: jest.fn(),
      revoke: jest.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [TokensComponent],
      providers: [{ provide: TokenService, useValue: tokenService }],
    }).compileComponents();

    fixture = TestBed.createComponent(TokensComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('loads tokens on init and renders them in table', () => {
    expect(tokenService.list).toHaveBeenCalled();
    expect(component.tokens().length).toBe(1);

    const row = fixture.nativeElement.querySelector('tbody tr');
    expect(row).not.toBeNull();
    expect(row.textContent).toContain('Work Laptop');
    expect(row.textContent).toContain('ccr_live_abcd');
  });

  it('renders empty state when no tokens exist', () => {
    component.tokens.set([]);
    component.loading.set(false);
    fixture.detectChanges();

    const empty = fixture.nativeElement.querySelector('[data-testid="tokens-empty"]');
    expect(empty).not.toBeNull();
  });

  it('opens and cancels create form', () => {
    component.openCreateForm();
    fixture.detectChanges();
    expect(component.showCreateForm()).toBe(true);

    component.cancelCreate();
    fixture.detectChanges();
    expect(component.showCreateForm()).toBe(false);
  });

  it('creates token and reveals secret in banner', () => {
    const createdResponse: CreatedTokenResponse = {
      ...sampleToken,
      id: 'tok-2',
      name: 'New CLI Token',
      token: 'ccr_live_secret9876543210',
    };
    tokenService.create.mockReturnValue(of(createdResponse));

    component.openCreateForm();
    component.tokenName.set('New CLI Token');
    component.submitCreate();

    expect(tokenService.create).toHaveBeenCalledWith(
      expect.objectContaining({ name: 'New CLI Token' }),
    );
    expect(component.showCreateForm()).toBe(false);
    expect(component.newlyCreatedToken()).toEqual(createdResponse);

    fixture.detectChanges();
    const banner = fixture.nativeElement.querySelector('.token-alert');
    expect(banner).not.toBeNull();
    expect(banner.textContent).toContain('ccr_live_secret9876543210');
  });

  it('revokes token after confirmation', () => {
    jest.spyOn(window, 'confirm').mockReturnValue(true);
    tokenService.revoke.mockReturnValue(of(null));

    component.revoke(sampleToken);
    expect(tokenService.revoke).toHaveBeenCalledWith(sampleToken.id);
  });
});
