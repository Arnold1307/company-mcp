import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import { signal } from '@angular/core';
import { AuthService } from '@tpr/shared/auth';
import { DashboardLayoutComponent } from './dashboard-layout.component';
import { ThemeService } from '../../services/theme.service';

describe('DashboardLayoutComponent', () => {
  let fixture: ComponentFixture<DashboardLayoutComponent>;
  let component: DashboardLayoutComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DashboardLayoutComponent, RouterTestingModule],
      providers: [
        { provide: AuthService, useValue: { logout: jest.fn().mockReturnValue(of(void 0)), currentUser: signal(null) } },
        { provide: ThemeService, useValue: { isDark: () => false, toggle: jest.fn() } },
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(DashboardLayoutComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders the navbar, sidebar and a router outlet', () => {
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('app-navbar')).not.toBeNull();
    expect(el.querySelector('app-page-help-button .help-button')?.getAttribute('aria-label'))
      .toBe('Hilfe zu dieser Seite');
    expect(el.querySelector('app-sidebar')).not.toBeNull();
    expect(el.querySelector('router-outlet')).not.toBeNull();
  });

  it('starts with the drawer closed', () => {
    expect(component.sidebarOpen()).toBe(false);
    expect(
      fixture.nativeElement.querySelector('.layout__sidebar--open'),
    ).toBeNull();
  });

  it('toggleSidebar opens the drawer and reveals the scrim', () => {
    component.toggleSidebar();
    fixture.detectChanges();
    expect(component.sidebarOpen()).toBe(true);
    expect(
      fixture.nativeElement.querySelector('.layout__sidebar--open'),
    ).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.layout__scrim')).not.toBeNull();
  });

  it('closeSidebar collapses an open drawer', () => {
    component.toggleSidebar();
    component.closeSidebar();
    fixture.detectChanges();
    expect(component.sidebarOpen()).toBe(false);
  });

  it('opening the drawer via the navbar hamburger works end to end', () => {
    fixture.nativeElement.querySelector('.navbar__hamburger').click();
    fixture.detectChanges();
    expect(component.sidebarOpen()).toBe(true);
  });
});
