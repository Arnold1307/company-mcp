import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { ItemBundle, TprItem } from '@tpr/shared/types';
import { ItemsComponent } from './items.component';

describe('ItemsComponent', () => {
  let itemService: { list: jest.Mock; create: jest.Mock; importBundle: jest.Mock };
  let router: Router;

  const mockItem: TprItem = {
    id: 'item-123',
    name: 'imported-tool',
    displayName: 'Imported Tool',
    description: 'Imported via bundle',
    type: 'TOOL',
    scopeType: 'TENANT',
    scopeId: 'tenant-123',
  };

  beforeEach(async () => {
    itemService = {
      list: jest.fn().mockReturnValue(of([])),
      create: jest.fn().mockReturnValue(of(mockItem)),
      importBundle: jest.fn().mockReturnValue(of({ imported: true, dryRun: false, itemId: mockItem.id, conflicts: [] })),
    };

    await TestBed.configureTestingModule({
      imports: [ItemsComponent, RouterTestingModule],
      providers: [
        { provide: ItemService, useValue: itemService },
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
  });

  it('renders the MCP heading and embeds the skill browser', () => {
    const fixture = TestBed.createComponent(ItemsComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-head__title')?.textContent).toContain('MCP');
    expect(el.querySelector('app-skill-browser')).not.toBeNull();
    expect(el.querySelector('.page-head__import')).not.toBeNull();
  });

  it('shows a server-reported conflict', () => {
    const fixture = TestBed.createComponent(ItemsComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();
    itemService.importBundle.mockReturnValue(of({ imported: false, dryRun: false, itemId: null, conflicts: ['INVALID_BUNDLE'] }));
    component.processImport({} as unknown as ItemBundle);
    expect(component.importError()).toContain('INVALID_BUNDLE');
    expect(itemService.importBundle).toHaveBeenCalled();
  });

  it('imports valid bundle with versions and navigates to item detail', () => {
    const fixture = TestBed.createComponent(ItemsComponent);
    const component = fixture.componentInstance;
    const navigateSpy = jest.spyOn(router, 'navigate');
    fixture.detectChanges();

    const bundle: ItemBundle = {
      formatVersion: '1.0',
      exportedAt: new Date().toISOString(),
      item: {
        name: 'imported-tool',
        displayName: 'Imported Tool',
        description: 'Imported description',
        type: 'TOOL',
        scopeType: 'TENANT',
      },
      versions: [
        {
          versionNumber: '1.0.0',
          channel: 'STABLE',
          lifecycle: 'PUBLISHED',
          contentType: 'MARKDOWN',
          content: '# Documentation',
        },
      ],
    };

    component.processImport(bundle);

    expect(itemService.importBundle).toHaveBeenCalledWith(bundle);
    expect(navigateSpy).toHaveBeenCalledWith(['/admin/items', 'item-123']);
  });
});
