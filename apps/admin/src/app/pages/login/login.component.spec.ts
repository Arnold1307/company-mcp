import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '@tpr/shared/auth';
import { LoginComponent } from './login.component';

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
  let returnUrl: string | null;

  beforeEach(async () => {
    returnUrl = null;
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
            snapshot: { queryParamMap: { get: () => returnUrl } },
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('creates and defaults to the OAuth2 method', () => {
    expect(component).toBeTruthy();
    expect(component.method).toBe('oauth2');
  });

  it('selectMethod switches method and clears errors', () => {
    component.error = 'boom';
    component.selectMethod('pat');
    expect(component.method).toBe('pat');
    expect(component.error).toBeNull();
  });

  it('loginWithMicrosoft triggers the OAuth2 redirect', () => {
    component.loginWithMicrosoft();
    expect(auth.loginWithOAuth2).toHaveBeenCalled();
    expect(component.loading).toBe(true);
  });

  it('submitPat shows an error for an empty token and does not call the backend', () => {
    component.patToken = '   ';
    component.submitPat();
    expect(component.error).toContain('Personal Access Token');
    expect(auth.setToken).not.toHaveBeenCalled();
  });

  it('submitPat stores the token and navigates to returnUrl on success', () => {
    returnUrl = '/admin/items';
    component.patToken = 'ccr_valid';
    component.submitPat();
    expect(auth.setToken).toHaveBeenCalledWith('ccr_valid');
    expect(router.navigateByUrl).toHaveBeenCalledWith('/admin/items');
    expect(component.loading).toBe(false);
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
    expect(component.error).toContain('Invalid or expired token');
  });
});
