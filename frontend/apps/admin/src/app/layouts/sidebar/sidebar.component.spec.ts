import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { BehaviorSubject } from 'rxjs';
import { SidebarComponent } from './sidebar.component';

describe('SidebarComponent', () => {
  let fixture: ComponentFixture<SidebarComponent>;
  let component: SidebarComponent;
  let queryParamMap: BehaviorSubject<ParamMap>;

  async function setup(params: Record<string, string> = {}): Promise<void> {
    queryParamMap = new BehaviorSubject<ParamMap>(convertToParamMap(params));
    await TestBed.configureTestingModule({
      imports: [SidebarComponent, RouterTestingModule],
      providers: [{ provide: ActivatedRoute, useValue: { queryParamMap } }],
    }).compileComponents();

    fixture = TestBed.createComponent(SidebarComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => setup());

  it('renders the primary nav items including Subscriptions', () => {
    const labels = Array.from(
      fixture.nativeElement.querySelectorAll('.sidebar__link:not(.sidebar__link--filter) .sidebar__label'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(labels).toEqual([
      'Dashboard',
      'MCP',
      'Subscriptions',
      'Projects',
      'Settings',
    ]);
  });

  it('points the MCP nav item at /admin/items', () => {
    const entry = component.navItems.find((i) => i.label === 'MCP');
    expect(entry?.path).toBe('/admin/items');
  });

  it('points the Subscriptions nav item at /admin/subscriptions', () => {
    const entry = component.navItems.find((i) => i.label === 'Subscriptions');
    expect(entry?.path).toBe('/admin/subscriptions');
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

  it('treats "All types" as active when no type query param is set', () => {
    expect(component.activeType()).toBeNull();
  });

  it('treats "All scopes" as active when no scope query param is set', () => {
    expect(component.activeScope()).toBeNull();
  });

  it('marks the matching type filter active from the query param', () => {
    queryParamMap.next(convertToParamMap({ type: 'PROMPT' }));
    fixture.detectChanges();
    expect(component.activeType()).toBe('PROMPT');
  });

  it('marks the matching scope filter active from the query param', () => {
    queryParamMap.next(convertToParamMap({ scope: 'USER' }));
    fixture.detectChanges();
    expect(component.activeScope()).toBe('USER');
  });

  it('ignores an unknown type query param', () => {
    queryParamMap.next(convertToParamMap({ type: 'BOGUS' }));
    fixture.detectChanges();
    expect(component.activeType()).toBeNull();
  });

  it('ignores an unknown scope query param', () => {
    queryParamMap.next(convertToParamMap({ scope: 'BOGUS' }));
    fixture.detectChanges();
    expect(component.activeScope()).toBeNull();
  });

  it('emits navigate when a link is activated', () => {
    const spy = jest.fn();
    component.navigate.subscribe(spy);
    component.onNavigate();
    expect(spy).toHaveBeenCalled();
  });
});
