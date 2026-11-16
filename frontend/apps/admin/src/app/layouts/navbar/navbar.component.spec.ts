import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '@tpr/shared/auth';
import { SearchService } from '@tpr/shared/api';
import { SearchHit } from '@tpr/shared/types';
import { NavbarComponent } from './navbar.component';
import { ThemeService } from '../../services/theme.service';

describe('NavbarComponent', () => {
  let fixture: ComponentFixture<NavbarComponent>;
  let component: NavbarComponent;
  let auth: { logout: jest.Mock };
  let router: { navigateByUrl: jest.Mock; navigate: jest.Mock };
  let theme: { isDark: jest.Mock; toggle: jest.Mock };
  let searchService: { search: jest.Mock };

  const sampleHit: SearchHit = {
    itemId: 'item-123',
    versionId: 'ver-123',
    itemName: 'code-review',
    score: 1.0,
    snippet: 'Automated code reviews',
  };

  beforeEach(async () => {
    auth = { logout: jest.fn().mockReturnValue(of(void 0)) };
    router = { navigateByUrl: jest.fn(), navigate: jest.fn() };
    theme = { isDark: jest.fn().mockReturnValue(false), toggle: jest.fn() };
    searchService = { search: jest.fn().mockReturnValue(of([sampleHit])) };

    await TestBed.configureTestingModule({
      imports: [NavbarComponent],
      providers: [
        { provide: AuthService, useValue: auth },
        { provide: Router, useValue: router },
        { provide: ActivatedRoute, useValue: {} },
        { provide: ThemeService, useValue: theme },
        { provide: SearchService, useValue: searchService },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(NavbarComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('creates and renders the brand wordmark', () => {
    expect(component).toBeTruthy();
    const brand = fixture.nativeElement.querySelector('.navbar__logo');
    expect(brand?.textContent).toContain('TPR');
  });

  it('emits toggleSidebar when the hamburger is clicked', () => {
    const spy = jest.fn();
    component.toggleSidebar.subscribe(spy);
    fixture.nativeElement.querySelector('.navbar__hamburger').click();
    expect(spy).toHaveBeenCalled();
  });

  it('emits the trimmed query when searching and queries SearchService', () => {
    const spy = jest.fn();
    component.searchChange.subscribe(spy);
    component.onSearch('  code  ');
    expect(component.query()).toBe('  code  ');
    expect(spy).toHaveBeenCalledWith('code');
    expect(searchService.search).toHaveBeenCalledWith('code', undefined, 5);
    expect(component.searchHits()).toEqual([sampleHit]);

    fixture.detectChanges();
    const hitEl = fixture.nativeElement.querySelector('.navbar__search-item');
    expect(hitEl).not.toBeNull();
    expect(hitEl.textContent).toContain('code-review');
    expect(hitEl.textContent).toContain('Skill');
  });

  it('selectHit navigates to item detail and clears hits', () => {
    component.selectHit(sampleHit);
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items', 'item-123']);
    expect(component.searchHits()).toEqual([]);
    expect(component.query()).toBe('');
  });

  it('toggles the theme via ThemeService', () => {
    component.toggleTheme();
    expect(theme.toggle).toHaveBeenCalled();
  });

  it('reflects the effective dark state for the toggle', () => {
    theme.isDark.mockReturnValue(true);
    expect(component.isDark).toBe(true);
  });

  it('opens and closes the user menu', () => {
    expect(component.userMenuOpen()).toBe(false);
    component.toggleUserMenu();
    expect(component.userMenuOpen()).toBe(true);
    component.closeUserMenu();
    expect(component.userMenuOpen()).toBe(false);
  });

  it('logout signs out via AuthService and navigates to /login', () => {
    component.logout();
    expect(auth.logout).toHaveBeenCalled();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/login');
    expect(component.userMenuOpen()).toBe(false);
  });

  it('renders the Sign out action only when the menu is open', () => {
    expect(fixture.nativeElement.querySelector('.navbar__menu')).toBeNull();
    component.toggleUserMenu();
    fixture.detectChanges();
    const signOut = fixture.nativeElement.querySelector(
      '.navbar__menu-item--danger',
    );
    expect(signOut?.textContent).toContain('Sign out');
  });
});
