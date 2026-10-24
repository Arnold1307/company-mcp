import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '@tpr/shared/auth';
import { LoginComponent } from './login.component';
import { environment } from '../../../environments/environment';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let component: LoginComponent;
  let auth: {
    loginWithOAuth2: jest.Mock;
    setToken: jest.Mock;
    checkSession: jest.Mock;
    logout: jest.Mock;
  };
  let router: { navigateByUrl: jest.Mock };
  let queryParams: Record<string, string>;

  async function createComponent(): Promise<void> {
    TestBed.resetTestingModule();
    auth = {
      loginWithOAuth2: jest.fn(),
      setToken: jest.fn(),
      checkSession: jest.fn().mockReturnValue(of(true)),
      logout: jest.fn().mockReturnValue(of(void 0)),
    };
    router = { navigateByUrl: jest.fn() };

    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [
        { provide: AuthService, useValue: auth },
        { provide: Router, useValue: router },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (key: string) => queryParams[key] ?? null,
                has: (key: string) => key in queryParams,
              },
            },
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(async () => {
    queryParams = {};
    await createComponent();
  });

  it('creates and defaults to the OAuth2 method', () => {
    expect(component).toBeTruthy();
    expect(component.method()).toBe('oauth2');
  });

  it('selectMethod switches method and clears errors', () => {
    component.error.set('boom');
    component.selectMethod('pat');
    expect(component.method()).toBe('pat');
    expect(component.error()).toBeNull();
  });

  it('loginWithMicrosoft triggers the OAuth2 redirect', () => {
    component.loginWithMicrosoft();
    expect(auth.loginWithOAuth2).toHaveBeenCalled();
    expect(component.loading()).toBe(true);
  });

  it('submitPat shows an error for an empty token and does not call the backend', () => {
    component.patToken = '   ';
    component.submitPat();
    expect(component.error()).toContain('Personal Access Token');
    expect(auth.setToken).not.toHaveBeenCalled();
  });

  it('submitPat stores the token and navigates to returnUrl on success', () => {
    queryParams['returnUrl'] = '/admin/items';
    component.patToken = 'ccr_valid';
    component.submitPat();
    expect(auth.setToken).toHaveBeenCalledWith('ccr_valid');
    expect(router.navigateByUrl).toHaveBeenCalledWith('/admin/items');
    expect(component.loading()).toBe(false);
  });

  it('submitPat defaults navigation to /admin when no returnUrl is present', () => {
    component.patToken = 'ccr_valid';
    component.submitPat();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/admin');
  });

  it('submitPat surfaces an error and rolls back on an invalid token', () => {
    auth.checkSession.mockReturnValue(of(false));
    component.patToken = 'ccr_bad';
    component.submitPat();
    expect(auth.logout).toHaveBeenCalled();
    expect(router.navigateByUrl).not.toHaveBeenCalled();
    expect(component.error()).toContain('Invalid or expired token');
  });

  describe('demo mode', () => {
    it('exposes the seed accounts from the environment', () => {
      expect(component.demoModeEnabled).toBe(environment.demoModeEnabled);
      expect(component.demoAccounts).toEqual(environment.demoAccounts);
      // Dev environment ships demo mode on with the three seed accounts.
      expect(component.demoModeEnabled).toBe(true);
      expect(component.demoAccounts.length).toBe(3);
    });

    it('renders a login button for each demo account when demo mode is enabled', () => {
      const buttons: HTMLButtonElement[] = Array.from(
        fixture.nativeElement.querySelectorAll('.login__btn--demo'),
      );
      expect(buttons.length).toBe(component.demoAccounts.length);
      expect(buttons[0].textContent).toContain('Login as Alice (Admin)');
    });

    it('hides the demo section when demo mode is disabled', () => {
      // The component is OnPush, so flipping a field on a live instance would not re-render.
      // Set the flag before a new instance reads it.
      const original = environment.demoModeEnabled;
      environment.demoModeEnabled = false;
      try {
        const disabledFixture = TestBed.createComponent(LoginComponent);
        disabledFixture.detectChanges();
        expect(disabledFixture.nativeElement.querySelector('.login__demo')).toBeNull();
        expect(disabledFixture.nativeElement.querySelectorAll('.login__btn--demo').length).toBe(0);
      } finally {
        environment.demoModeEnabled = original;
      }
    });

    it('loginAsDemo sets the account token and navigates into the portal', () => {
      const account = component.demoAccounts[0];
      component.loginAsDemo(account);
      expect(auth.setToken).toHaveBeenCalledWith(account.token);
      expect(router.navigateByUrl).toHaveBeenCalledWith('/admin');
    });

    it('clicking a demo button logs in as that account', () => {
      const carolButton: HTMLButtonElement = Array.from(
        fixture.nativeElement.querySelectorAll('.login__btn--demo'),
      ).find((b) =>
        (b as HTMLButtonElement).textContent?.includes('Carol'),
      ) as HTMLButtonElement;
      carolButton.click();
      const carol = component.demoAccounts.find((a) => a.name.includes('Carol'));
      expect(auth.setToken).toHaveBeenCalledWith(carol?.token);
      expect(router.navigateByUrl).toHaveBeenCalledWith('/admin');
    });
  });

  describe('OAuth2 error fallback', () => {
    beforeEach(async () => {
      queryParams = { error: 'access_denied' };
      await createComponent();
    });

    it('falls back to the PAT panel and shows a friendly message', () => {
      expect(component.method()).toBe('pat');
      expect(component.error()).toContain('Microsoft login unavailable');
      expect(component.error()).toContain('test account');
    });

    it('still allows entering a PAT after an OAuth error', () => {
      component.patToken = 'ccr_valid';
      component.submitPat();
      expect(auth.setToken).toHaveBeenCalledWith('ccr_valid');
      expect(router.navigateByUrl).toHaveBeenCalledWith('/admin');
    });
  });
});
