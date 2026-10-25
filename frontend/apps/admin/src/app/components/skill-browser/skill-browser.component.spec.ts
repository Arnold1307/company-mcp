import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { TprItem, UserProfile } from '@tpr/shared/types';
import { SkillBrowserComponent } from './skill-browser.component';

function item(over: Partial<TprItem> = {}): TprItem {
  return {
    id: 'id-1',
    name: 'code-review',
    displayName: 'Code Review',
    description: 'Reviews code',
    type: 'TOOL',
    scopeType: 'TENANT',
    scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
    ...over,
  };
}

const USER_ID = 'c3c3c3c3-0000-4000-8000-000000000001';

describe('SkillBrowserComponent', () => {
  let fixture: ComponentFixture<SkillBrowserComponent>;
  let component: SkillBrowserComponent;
  let itemService: { list: jest.Mock; listPaged?: jest.Mock };
  let queryParamMap: BehaviorSubject<ParamMap>;
  let currentUser: ReturnType<typeof signal<UserProfile | null>>;

  async function setup(params: Record<string, string> = {}): Promise<void> {
    queryParamMap = new BehaviorSubject<ParamMap>(convertToParamMap(params));
    await TestBed.configureTestingModule({
      imports: [SkillBrowserComponent, RouterTestingModule],
      providers: [
        { provide: ItemService, useValue: itemService },
        { provide: AuthService, useValue: { currentUser } },
        { provide: ActivatedRoute, useValue: { queryParamMap } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SkillBrowserComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => {
    itemService = { list: jest.fn().mockReturnValue(of([item()])) };
    currentUser = signal<UserProfile | null>(null);
  });

  it('loads all items on init and renders rows', async () => {
    await setup();
    expect(itemService.list).toHaveBeenCalledWith(undefined, undefined, undefined);
    expect(component.items().length).toBe(1);
    const rows = fixture.nativeElement.querySelectorAll('.browser__row');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Code Review');
  });

  it('links each row to the item detail route', async () => {
    await setup();
    const row: HTMLAnchorElement =
      fixture.nativeElement.querySelector('.browser__row');
    expect(row.getAttribute('href')).toBe('/admin/items/id-1');
  });

  it('filters server-side by the type query parameter', async () => {
    await setup({ type: 'PROMPT' });
    expect(component.activeType()).toBe('PROMPT');
    expect(itemService.list).toHaveBeenCalledWith('PROMPT', undefined, undefined);
  });

  it('re-fetches when the type query parameter changes', async () => {
    await setup();
    itemService.list.mockClear();
    queryParamMap.next(convertToParamMap({ type: 'RESOURCE' }));
    expect(itemService.list).toHaveBeenCalledWith('RESOURCE', undefined, undefined);
    expect(component.activeType()).toBe('RESOURCE');
  });

  it('filters server-side by the scope query parameter', async () => {
    await setup({ scope: 'USER' });
    expect(component.activeScope()).toBe('USER');
    expect(itemService.list).toHaveBeenCalledWith(undefined, 'USER', undefined);
  });

  it('re-fetches when the scope query parameter changes', async () => {
    await setup();
    itemService.list.mockClear();
    queryParamMap.next(convertToParamMap({ scope: 'TENANT' }));
    expect(itemService.list).toHaveBeenCalledWith(undefined, 'TENANT', undefined);
    expect(component.activeScope()).toBe('TENANT');
  });

  it('ignores an unknown type and loads everything', async () => {
    await setup({ type: 'NONSENSE' });
    expect(component.activeType()).toBeNull();
    expect(itemService.list).toHaveBeenCalledWith(undefined, undefined, undefined);
  });

  it('ignores an unknown scope and loads everything', async () => {
    await setup({ scope: 'BOGUS' });
    expect(component.activeScope()).toBeNull();
    expect(itemService.list).toHaveBeenCalledWith(undefined, undefined, undefined);
  });

  it('shows the empty state when no items come back', async () => {
    itemService.list.mockReturnValue(of([]));
    await setup();
    expect(fixture.nativeElement.querySelector('.browser__empty-title')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.browser__row')).toBeNull();
  });

  it('shows an error state with a working retry', async () => {
    itemService.list.mockReturnValue(throwError(() => new Error('boom')));
    await setup();
    expect(component.error()).toContain('Could not load');
    expect(fixture.nativeElement.querySelector('.browser__state--error')).not.toBeNull();

    itemService.list.mockReturnValue(of([item()]));
    component.retry();
    fixture.detectChanges();
    expect(component.error()).toBeNull();
    expect(component.items().length).toBe(1);
  });

  it('renders All + three type filter chips', async () => {
    await setup();
    const chips = fixture.nativeElement.querySelectorAll('[aria-label="Filter by type"] .browser__chip');
    expect(chips.length).toBe(4);
    expect(chips[0].textContent).toContain('All');
    expect(component.typeChips.map((c) => c.type)).toEqual([
      null,
      'TOOL',
      'PROMPT',
      'RESOURCE',
    ]);
  });

  it('renders All + three scope filter chips', async () => {
    await setup();
    const chips = fixture.nativeElement.querySelectorAll('[aria-label="Filter by scope"] .browser__chip');
    expect(chips.length).toBe(4);
    expect(chips[0].textContent.trim()).toBe('All Scopes');
    expect(component.scopeChips.map((c) => c.scope)).toEqual([
      null,
      'TENANT',
      'PROJECT',
      'USER',
    ]);
  });

  it('marks the active type chip from the current type', async () => {
    await setup({ type: 'TOOL' });
    const typeChips = fixture.nativeElement.querySelectorAll('[aria-label="Filter by type"] .browser__chip');
    const active = Array.from(typeChips).find((el) =>
      (el as HTMLElement).classList.contains('browser__chip--active'),
    ) as HTMLElement | undefined;
    expect(active).toBeDefined();
    expect(active?.textContent?.trim()).toBe('Tool');
  });

  it('does not show an Edit link for non-USER items', async () => {
    await setup();
    expect(fixture.nativeElement.querySelector('.browser__edit')).toBeNull();
  });

  it('shows an Edit link for items owned by the current user', async () => {
    currentUser.set({
      userId: USER_ID,
      tenantId: 't1',
      username: 'alice',
      authType: 'PAT',
      projects: [],
    });
    itemService.list.mockReturnValue(
      of([item({ scopeType: 'USER', scopeId: USER_ID })]),
    );
    await setup();
    fixture.detectChanges();
    const editLink = fixture.nativeElement.querySelector('.browser__edit');
    expect(editLink).not.toBeNull();
    expect(editLink.getAttribute('href')).toBe('/admin/items/id-1/edit');
  });

  it('does not show Edit for a USER item owned by someone else', async () => {
    currentUser.set({
      userId: USER_ID,
      tenantId: 't1',
      username: 'alice',
      authType: 'PAT',
      projects: [],
    });
    itemService.list.mockReturnValue(
      of([item({ scopeType: 'USER', scopeId: 'other-user-id' })]),
    );
    await setup();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.browser__edit')).toBeNull();
  });

  it('supports pagination via listPaged when provided', async () => {
    itemService.listPaged = jest.fn().mockReturnValue(
      of({
        items: [item()],
        totalCount: 30,
        totalPages: 3,
        page: 0,
        size: 12,
      })
    );

    await setup();
    expect(itemService.listPaged).toHaveBeenCalledWith(undefined, undefined, undefined, 0, 12);
    expect(component.totalCount()).toBe(30);
    expect(component.totalPages()).toBe(3);

    const paginationEl = fixture.nativeElement.querySelector('.browser__pagination');
    expect(paginationEl).not.toBeNull();
    expect(paginationEl.textContent).toContain('Showing 1 of 30 MCPs');
    expect(paginationEl.textContent).toContain('Page 1 of 3');

    // Next page
    component.nextPage();
    expect(itemService.listPaged).toHaveBeenCalledWith(undefined, undefined, undefined, 1, 12);

    // Prev page
    component.prevPage();
    expect(itemService.listPaged).toHaveBeenCalledWith(undefined, undefined, undefined, 0, 12);
  });
});
