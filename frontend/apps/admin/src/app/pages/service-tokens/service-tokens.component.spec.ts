import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { ServiceTokenService } from '@tpr/shared/api';
import { ServiceToken } from '@tpr/shared/types';
import { ServiceTokensComponent } from './service-tokens.component';

describe('ServiceTokensComponent', () => {
  let fixture: ComponentFixture<ServiceTokensComponent>;
  let component: ServiceTokensComponent;
  let service: { list: jest.Mock; create: jest.Mock; revoke: jest.Mock };

  const active: ServiceToken = { id: 's1', name: 'speclab-prod', createdAt: '2026-12-20T10:00:00Z', revokedAt: null, scopes: ['events.read'] };
  const revoked: ServiceToken = { id: 's2', name: 'old-ci', createdAt: '2026-11-01T10:00:00Z', revokedAt: '2026-12-01T10:00:00Z', scopes: [] };
  const text = () => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(async () => {
    service = { list: jest.fn().mockReturnValue(of([active, revoked])), create: jest.fn(), revoke: jest.fn().mockReturnValue(of(undefined)) };
    await TestBed.configureTestingModule({
      imports: [ServiceTokensComponent],
      providers: [{ provide: ServiceTokenService, useValue: service }],
    }).compileComponents();
    fixture = TestBed.createComponent(ServiceTokensComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => jest.restoreAllMocks());

  it('offers revoke only for active tokens', () => {
    const buttons = fixture.nativeElement.querySelectorAll('tbody button');
    expect(buttons.length).toBe(1);
    expect(buttons[0].getAttribute('aria-label')).toBe('Revoke service token speclab-prod');
    expect(text()).toContain('Send and read filtered events');
    expect(text()).toContain('Revoked');
  });

  it('creates a token with the least access by default and shows it once', () => {
    service.create.mockReturnValue(of({ id: 's3', name: 'actor', token: 'cst_secret', scopes: [] }));
    component.openForm();
    component.name.set('  actor ');
    component.submit();
    fixture.detectChanges();
    expect(service.create).toHaveBeenCalledWith({ name: 'actor', scopes: [] });
    expect(text()).toContain('cst_secret');
    component.dismiss();
    fixture.detectChanges();
    expect(text()).not.toContain('cst_secret');
  });

  it('keeps the form and shows the reason when creation fails', () => {
    service.create.mockReturnValue(throwError(() => new Error('nope')));
    component.openForm();
    component.name.set('actor');
    component.submit();
    fixture.detectChanges();
    expect(component.showForm()).toBe(true);
    expect(fixture.nativeElement.querySelector('.form-error')).not.toBeNull();
  });

  it('does not claim a copy that failed', async () => {
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: () => Promise.reject(new Error('denied')) } });
    await component.copy('cst_secret');
    expect(component.copyState()).toBe('failed');
  });

  it('revokes only after confirmation', () => {
    const confirm = jest.spyOn(window, 'confirm').mockReturnValue(false);
    component.revoke(active);
    expect(service.revoke).not.toHaveBeenCalled();
    confirm.mockReturnValue(true);
    component.revoke(active);
    expect(service.revoke).toHaveBeenCalledWith('s1');
  });
});
