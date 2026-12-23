import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withXhr } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { of, throwError } from 'rxjs';
import { ItemService, API_CONFIG, ProjectService, TokenService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { DashboardComponent } from './dashboard.component';

const mockUser = {
  userId: 'u1',
  tenantId: 't1',
  username: 'alice',
  authType: 'pat',
  projects: [
    { id: 'p1', slug: 'demo-shop', name: 'Demo Shop', role: 'EDITOR' as const },
  ],
};

describe('DashboardComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DashboardComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withXhr()),
        provideHttpClientTesting(),
        { provide: API_CONFIG, useValue: { backendUrl: '' } },
        {
          provide: ItemService,
          useValue: { list: jest.fn().mockReturnValue(of([])) },
        },
        { provide: TokenService, useValue: { list: jest.fn().mockReturnValue(of([])) } },
        { provide: ProjectService, useValue: { list: jest.fn().mockReturnValue(of([])) } },
        {
          provide: AuthService,
          useValue: { currentUser: signal(mockUser) },
        },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('renders the Dashboard heading', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-head__title')?.textContent).toContain('Dashboard');
  });

  it('shows the welcome message with the current user name', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-head__subtitle')?.textContent).toContain('alice');
  });

  it('renders three stat tiles for MCP Overview', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    const tiles = fixture.nativeElement.querySelectorAll('.dash-tile');
    expect(tiles.length).toBe(3);
  });

  it('shows a retryable error instead of zero counts when loading fails', () => {
    const items = TestBed.inject(ItemService);
    jest.spyOn(items, 'list').mockReturnValueOnce(throwError(() => new Error('unavailable'))).mockReturnValueOnce(of([]));
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Could not load MCP counts.');
    expect(fixture.nativeElement.querySelectorAll('.dash-tile').length).toBe(0);
    fixture.nativeElement.querySelector('.dash-error button').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('.dash-tile').length).toBe(3);
  });

  it('renders project chips in My Groups', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    const chips = fixture.nativeElement.querySelectorAll('.dash-group-chip');
    expect(chips.length).toBe(1);
    expect(chips[0].textContent).toContain('Demo Shop');
  });

  it('shows empty state when no projects', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    // Override user to one with no projects
    const authService = TestBed.inject(AuthService);
    (authService.currentUser as ReturnType<typeof signal>).set({ ...mockUser, projects: [] });
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('You are not a member of any project yet.');
  });

  it('shows activity entries when data arrives', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([
      { itemId: 'i1', itemName: 'code-reviewer', eventCount: 42 },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('code-reviewer');
    expect(fixture.nativeElement.textContent).toContain('42');
  });

  it('shows "No activity yet." when activity list is empty', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No activity yet.');
  });

  it('shows error message when activity request fails', () => {
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/v1/analytics/user-activity?limit=5').flush(
      'error',
      { status: 500, statusText: 'Server Error' }
    );
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Could not load activity.');
  });
});
