import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { TprItem } from '@tpr/shared/types';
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

describe('SkillBrowserComponent', () => {
  let fixture: ComponentFixture<SkillBrowserComponent>;
  let component: SkillBrowserComponent;
  let itemService: { list: jest.Mock };
  let queryParamMap: BehaviorSubject<ParamMap>;

  async function setup(params: Record<string, string> = {}): Promise<void> {
    queryParamMap = new BehaviorSubject<ParamMap>(convertToParamMap(params));
    await TestBed.configureTestingModule({
      imports: [SkillBrowserComponent, RouterTestingModule],
      providers: [
        { provide: ItemService, useValue: itemService },
        { provide: ActivatedRoute, useValue: { queryParamMap } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SkillBrowserComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => {
    itemService = { list: jest.fn().mockReturnValue(of([item()])) };
  });

  it('loads all items on init and renders rows', async () => {
    await setup();
    expect(itemService.list).toHaveBeenCalledWith(undefined);
    expect(component.items().length).toBe(1);
    const rows = fixture.nativeElement.querySelectorAll('.browser__row');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Code Review');
  });

  it('links each row to the item detail placeholder route', async () => {
    await setup();
    const row: HTMLAnchorElement =
      fixture.nativeElement.querySelector('.browser__row');
    expect(row.getAttribute('href')).toBe('/admin/items/id-1');
  });

  it('filters server-side by the type query parameter', async () => {
    await setup({ type: 'PROMPT' });
    expect(component.activeType()).toBe('PROMPT');
    expect(itemService.list).toHaveBeenCalledWith('PROMPT');
  });

  it('re-fetches when the type query parameter changes', async () => {
    await setup();
    itemService.list.mockClear();
    queryParamMap.next(convertToParamMap({ type: 'RESOURCE' }));
    expect(itemService.list).toHaveBeenCalledWith('RESOURCE');
    expect(component.activeType()).toBe('RESOURCE');
  });

  it('ignores an unknown type and loads everything', async () => {
    await setup({ type: 'NONSENSE' });
    expect(component.activeType()).toBeNull();
    expect(itemService.list).toHaveBeenCalledWith(undefined);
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
    const chips = fixture.nativeElement.querySelectorAll('.browser__chip');
    expect(chips.length).toBe(4);
    expect(chips[0].textContent).toContain('All');
    expect(component.chips.map((c) => c.type)).toEqual([
      null,
      'TOOL',
      'PROMPT',
      'RESOURCE',
    ]);
  });

  it('marks the active chip from the current type', async () => {
    await setup({ type: 'TOOL' });
    const active = fixture.nativeElement.querySelector('.browser__chip--active');
    expect(active.textContent.trim()).toBe('Tool');
  });
});
