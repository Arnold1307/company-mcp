import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ProjectService, TokenService } from '@tpr/shared/api';
import { createProjectSnippet } from '@tpr/shared/types';
import { GettingStartedComponent } from './getting-started.component';

describe('GettingStartedComponent', () => {
  let fixture: ComponentFixture<GettingStartedComponent>;
  let tokenService: { list: jest.Mock };
  let projectService: { list: jest.Mock };

  beforeEach(async () => {
    localStorage.removeItem('tpr.onboarding.dismissed');
    tokenService = { list: jest.fn().mockReturnValue(of([{ id: 'token-1', name: 'CLI', createdAt: '' }])) };
    projectService = { list: jest.fn().mockReturnValue(of([{ id: 'p1', slug: 'demo-shop', name: 'Demo Shop' }])) };
    await TestBed.configureTestingModule({
      imports: [GettingStartedComponent],
      providers: [
        { provide: TokenService, useValue: tokenService },
        { provide: ProjectService, useValue: projectService },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(GettingStartedComponent);
    fixture.detectChanges();
  });

  it('shows the token step as done when the user has a token', () => {
    expect(fixture.componentInstance.hasToken()).toBe(true);
    expect(fixture.nativeElement.textContent).toContain('Token created');
  });

  it('allows the setup steps to be collapsed without dismissing onboarding', () => {
    const details = fixture.nativeElement.querySelector('details') as HTMLDetailsElement;
    expect(details.open).toBe(true);
    details.open = false;
    expect(fixture.nativeElement.querySelector('[data-testid="getting-started"]')).not.toBeNull();
    expect(localStorage.getItem('tpr.onboarding.dismissed')).toBeNull();
  });

  it('hides when the dismissed flag is set', () => {
    fixture.componentInstance.dismiss();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="getting-started"]')).toBeNull();
    expect(localStorage.getItem('tpr.onboarding.dismissed')).toBe('true');
  });

  it('copies the same project snippet as the Projects page', async () => {
    const writeText = jest.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
    fixture.componentInstance.copySnippet();
    expect(writeText).toHaveBeenCalledWith(createProjectSnippet('demo-shop'));
  });
});
