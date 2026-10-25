import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { of } from 'rxjs';
import { ItemService, VersionService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { ItemBundle, TprItem, UserProfile } from '@tpr/shared/types';
import { ItemsComponent } from './items.component';

describe('ItemsComponent', () => {
  let itemService: { list: jest.Mock; create: jest.Mock };
  let versionService: { create: jest.Mock; publish: jest.Mock };
  let router: Router;
  let currentUser: ReturnType<typeof signal<UserProfile | null>>;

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
    };
    versionService = {
      create: jest.fn().mockReturnValue(
        of({
          id: 'ver-1',
          versionNumber: '1.0.0',
          channel: 'STABLE',
          lifecycle: 'DRAFT',
          contentType: 'MARKDOWN',
          content: '# Docs',
        })
      ),
      publish: jest.fn().mockReturnValue(
        of({
          id: 'ver-1',
          versionNumber: '1.0.0',
          channel: 'STABLE',
          lifecycle: 'PUBLISHED',
          contentType: 'MARKDOWN',
          content: '# Docs',
        })
      ),
    };
    currentUser = signal<UserProfile | null>({
      userId: 'user-1',
      tenantId: 'tenant-123',
      username: 'alice',
      authType: 'PAT',
      projects: [],
    });

    await TestBed.configureTestingModule({
      imports: [ItemsComponent, RouterTestingModule],
      providers: [
        { provide: ItemService, useValue: itemService },
        { provide: VersionService, useValue: versionService },
        { provide: AuthService, useValue: { currentUser } },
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

  it('shows error if bundle is missing required fields', () => {
    const fixture = TestBed.createComponent(ItemsComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    component.processImport({} as unknown as ItemBundle);
    expect(component.importError()).toContain('missing required item fields');
    expect(itemService.create).not.toHaveBeenCalled();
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

    expect(itemService.create).toHaveBeenCalledWith({
      name: 'imported-tool',
      displayName: 'Imported Tool',
      description: 'Imported description',
      type: 'TOOL',
      scopeType: 'TENANT',
      scopeId: 'tenant-123',
    });

    expect(versionService.create).toHaveBeenCalledWith('item-123', {
      versionNumber: '1.0.0',
      contentType: 'MARKDOWN',
      content: '# Documentation',
    });

    expect(versionService.publish).toHaveBeenCalledWith('item-123', 'ver-1');
    expect(navigateSpy).toHaveBeenCalledWith(['/admin/items', 'item-123']);
  });
});
