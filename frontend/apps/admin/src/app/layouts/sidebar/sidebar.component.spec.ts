import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { BehaviorSubject } from 'rxjs';
import { SidebarComponent } from './sidebar.component';

describe('SidebarComponent', () => {
  let fixture: ComponentFixture<SidebarComponent>;
  let component: SidebarComponent;
  let queryParamMap: BehaviorSubject<ParamMap>;

  beforeEach(async () => {
    queryParamMap = new BehaviorSubject<ParamMap>(convertToParamMap({}));
    await TestBed.configureTestingModule({
      imports: [SidebarComponent, RouterTestingModule],
      providers: [{ provide: ActivatedRoute, useValue: { queryParamMap } }],
    }).compileComponents();

    fixture = TestBed.createComponent(SidebarComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders the primary nav items including Subscriptions and Tokens', () => {
    const labels = Array.from(
      fixture.nativeElement.querySelectorAll('.sidebar__link:not(.sidebar__link--filter) .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(labels).toEqual([
      'Dashboard',
      'MCP',
      'Subscriptions',
      'Tokens',
      'Projects',
      'Governance',
    ]);
  });

  it('does not show a Settings entry', () => {
    const settingsEntry = component.navItems.find((i) => i.path.includes('settings'));
    expect(settingsEntry).toBeUndefined();
  });

  it('points the MCP nav item at /admin/items', () => {
    const entry = component.navItems.find((i) => i.label === 'MCP');
    expect(entry?.path).toBe('/admin/items');
  });

  it('points the Subscriptions nav item at /admin/subscriptions', () => {
    const entry = component.navItems.find((i) => i.label === 'Subscriptions');
    expect(entry?.path).toBe('/admin/subscriptions');
  });

  it('points the Tokens nav item at /admin/tokens', () => {
    const entry = component.navItems.find((i) => i.label === 'Tokens');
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
