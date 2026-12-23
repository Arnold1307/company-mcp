import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { BehaviorSubject } from 'rxjs';
import { signal } from '@angular/core';
import { AuthService } from '@tpr/shared/auth';
import { UserProfile } from '@tpr/shared/types';
import { SidebarComponent } from './sidebar.component';

describe('SidebarComponent', () => {
  let fixture: ComponentFixture<SidebarComponent>;
  let component: SidebarComponent;
  let queryParamMap: BehaviorSubject<ParamMap>;
  let currentUser: ReturnType<typeof signal<UserProfile | null>>;

  beforeEach(async () => {
    queryParamMap = new BehaviorSubject<ParamMap>(convertToParamMap({}));
    currentUser = signal<UserProfile | null>({
      userId: 'user-1', tenantId: 'tenant-1', username: 'alice', authType: 'oauth2',
      role: 'ADMIN', projects: [],
    });
    await TestBed.configureTestingModule({
      imports: [SidebarComponent, RouterTestingModule],
      providers: [
        { provide: ActivatedRoute, useValue: { queryParamMap } },
        { provide: AuthService, useValue: { currentUser } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SidebarComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders the primary nav items including Subscriptions and Tokens', () => {
    const labels = Array.from(
      fixture.nativeElement.querySelectorAll('.sidebar__link:not(.sidebar__link--filter):not(.sidebar__link--skill) .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(labels).toEqual([
      'Dashboard',
      'MCP',
      'Subscriptions',
      'Tokens',
      'Projects',
      'Governance',
      'Nachweise',
      'Members',
      'Audit Log',
      'Service Tokens',
    ]);
  });

  it('renders the Skills & Governance links and restricts AI & Audit Ops to ADMIN', () => {
    const skillLabels = Array.from(
      fixture.nativeElement.querySelectorAll('.sidebar__link--skill .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(skillLabels).toEqual([
      'Skill Catalog',
      'My Skills',
      'Discover Repos',
      'Eval Lab',
      'Rule Proposals',
      'Submissions',
      'Installations',
      'Notifications',
      'AI & Audit Ops',
    ]);

    currentUser.set({ userId: 'user-2', tenantId: 'tenant-1', username: 'bob', authType: 'oauth2', role: 'EDITOR', projects: [] });
    fixture.detectChanges();
    expect(component.skillHubItems().some((i) => i.label === 'AI & Audit Ops')).toBe(false);
  });

  it('shows Members only when the current user has the tenant ADMIN role', () => {
    expect(component.adminNavItems().some((i) => i.label === 'Members')).toBe(true);
    expect(fixture.nativeElement.querySelector('[aria-labelledby="sidebar-admin-heading"]').textContent).toContain('Members');
    expect(component.adminNavItems().some((i) => i.label === 'Audit Log')).toBe(true);
    expect(component.adminNavItems().some((i) => i.path === '/admin/service-tokens')).toBe(true);

    currentUser.set({ userId: 'user-2', tenantId: 'tenant-1', username: 'bob', authType: 'oauth2', role: 'EDITOR', projects: [] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).not.toContain('Members');
    expect(fixture.nativeElement.textContent).not.toContain('Audit Log');
    expect(fixture.nativeElement.querySelector('[aria-labelledby="sidebar-admin-heading"]')).toBeNull();

    currentUser.set({ userId: 'user-2', tenantId: 'tenant-1', username: 'bob', authType: 'oauth2', projects: [] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).not.toContain('Members');
    expect(fixture.nativeElement.textContent).not.toContain('Audit Log');
  });

  it('does not show a Settings entry', () => {
    expect(component.navItems().some((i) => i.path.endsWith('settings'))).toBe(false);
  });

  it('points the MCP nav item at /admin/items', () => {
    const entry = component.navItems().find((i) => i.label === 'MCP');
    expect(entry?.path).toBe('/admin/items');
  });

  it('points the Subscriptions nav item at /admin/subscriptions', () => {
    const entry = component.navItems().find((i) => i.label === 'Subscriptions');
    expect(entry?.path).toBe('/admin/subscriptions');
  });

  it('points the Tokens nav item at /admin/tokens', () => {
    const entry = component.navItems().find((i) => i.label === 'Tokens');
    expect(entry?.path).toBe('/admin/tokens');
  });

  it('renders All + the three type filters', () => {
    const filterLabels = Array.from(
      fixture.nativeElement.querySelectorAll('[aria-labelledby="sidebar-filter-heading"] .sidebar__link--filter .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(filterLabels).toEqual(['All types', 'Tools', 'Prompts', 'Resources']);
  });

  it('renders All + the three scope filters', () => {
    const scopeLabels = Array.from(
      fixture.nativeElement.querySelectorAll('[aria-labelledby="sidebar-scope-heading"] .sidebar__link--filter .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(scopeLabels).toEqual(['All scopes', 'Company', 'Groups', 'User']);
  });

  it('marks no filter active when no query params are present', () => {
    const active = fixture.nativeElement.querySelectorAll('.sidebar__link--filter.sidebar__link--active');
    expect(active.length).toBe(2);
    expect(active[0].textContent).toContain('All types');
    expect(active[1].textContent).toContain('All scopes');
  });

  it('marks the active type filter when type query param is set', () => {
    queryParamMap.next(convertToParamMap({ type: 'TOOL' }));
    fixture.detectChanges();
    const active = fixture.nativeElement.querySelector('[aria-labelledby="sidebar-filter-heading"] .sidebar__link--active');
    expect(active?.textContent).toContain('Tools');
  });

  it('marks the active scope filter when scope query param is set', () => {
    queryParamMap.next(convertToParamMap({ scope: 'PROJECT' }));
    fixture.detectChanges();
    const active = fixture.nativeElement.querySelector('[aria-labelledby="sidebar-scope-heading"] .sidebar__link--active');
    expect(active?.textContent).toContain('Groups');
  });
});
