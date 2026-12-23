import { TestBed } from '@angular/core/testing';
import { Router, UrlTree } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../services/auth.service';
import { authGuard } from './auth.guard';

/** Runs the functional guard inside an injection context. */
function runGuard(url: string) {
  return TestBed.runInInjectionContext(() =>
    authGuard(
      {} as never,
      { url } as never,
    ),
  );
}

describe('authGuard', () => {
  let auth: {
    isAuthenticated: jest.Mock;
    checkSession: jest.Mock;
    currentUser: jest.Mock;
  };
  let router: Router;

  beforeEach(() => {
    auth = {
      isAuthenticated: jest.fn(),
      checkSession: jest.fn(),
      currentUser: jest.fn().mockReturnValue(null),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: auth },
        {
          provide: Router,
          useValue: {
            createUrlTree: jest.fn((commands, extras) => ({ commands, extras }) as unknown as UrlTree),
          },
        },
      ],
    });
    router = TestBed.inject(Router);
  });

  it('loads the profile when a stored token survives a page reload', (done) => {
    auth.isAuthenticated.mockReturnValue(true);
    auth.checkSession.mockReturnValue(of(true));
    (runGuard('/admin') as ReturnType<typeof of>).subscribe((result) => {
      expect(result).toBe(true);
      expect(auth.checkSession).toHaveBeenCalledTimes(1);
      done();
    });
  });

  it('allows navigation when already authenticated (no backend call)', (done) => {
    auth.isAuthenticated.mockReturnValue(true);
    auth.currentUser.mockReturnValue({ username: 'alice' });
    (runGuard('/admin') as ReturnType<typeof of>).subscribe((result) => {
      expect(result).toBe(true);
      expect(auth.checkSession).not.toHaveBeenCalled();
      done();
    });
  });

  it('allows navigation when a live backend session is detected', (done) => {
    auth.isAuthenticated.mockReturnValue(false);
    auth.checkSession.mockReturnValue(of(true));
    (runGuard('/admin') as ReturnType<typeof of>).subscribe((result) => {
      expect(result).toBe(true);
      done();
    });
  });

  it('redirects to /login with returnUrl when unauthenticated', (done) => {
    auth.isAuthenticated.mockReturnValue(false);
    auth.checkSession.mockReturnValue(of(false));
    (runGuard('/admin/items') as ReturnType<typeof of>).subscribe(() => {
      expect(router.createUrlTree).toHaveBeenCalledWith(['/login'], {
        queryParams: { returnUrl: '/admin/items' },
      });
      done();
    });
  });
});
