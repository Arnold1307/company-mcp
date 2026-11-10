import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { of, throwError } from 'rxjs';
import { AuditService, ItemService, ProjectService, SubscriptionService, VersionService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import {
  Subscription,
  TprItem,
  TprItemVersion,
  AuditEvent,
  ResolvedMcpItem,
  UserProfile,
} from '@tpr/shared/types';
import { ItemDetailComponent } from './item-detail.component';

const USER_ID = 'c3c3c3c3-0000-4000-8000-000000000001';

const item: TprItem = {
  id: '11111111-1111-4111-8111-111111111111',
  name: 'code-review',
  displayName: 'Code Review',
  description: 'Reviews code',
  type: 'TOOL',
  scopeType: 'TENANT',
  scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
};

const publishedVersion: TprItemVersion = {
  id: '22222222-2222-4222-8222-222222222222',
  versionNumber: '1.0.0',
  channel: 'STABLE',
  lifecycle: 'PUBLISHED',
  contentType: 'MARKDOWN',
  content: '# Code Review\nLine 1\nLine 2',
};

const draftVersion: TprItemVersion = {
  id: '22222222-2222-4222-8222-222222222223',
  versionNumber: '2.0.0',
  channel: 'STABLE',
  lifecycle: 'DRAFT',
  contentType: 'MARKDOWN',
  content: '# Code Review\nLine 1\nLine 2 modified',
};

type Mocks = Partial<Record<keyof ItemService, jest.Mock>>;

interface Options {
  item?: Partial<TprItem>;
  versionService?: Partial<Record<keyof VersionService, jest.Mock>>;
  subscriptionService?: Partial<Record<keyof SubscriptionService, jest.Mock>>;
  auditService?: Partial<Record<keyof AuditService, jest.Mock>>;
  projectService?: Partial<Record<keyof ProjectService, jest.Mock>>;
  /** The authenticated user, or null for unauthenticated. */
  currentUser?: UserProfile | null;
}

function setup(service: Mocks, options: Options = {}) {
  TestBed.resetTestingModule();
  const versionService = {
    list: jest.fn().mockReturnValue(of([])),
    create: jest.fn().mockReturnValue(of(draftVersion)),
    publish: jest.fn().mockReturnValue(of(publishedVersion)),
    deprecate: jest.fn().mockReturnValue(of({ ...publishedVersion, lifecycle: 'DEPRECATED' })),
    archive: jest.fn().mockReturnValue(of({ ...publishedVersion, lifecycle: 'ARCHIVED' })),
    ...options.versionService,
  };
  const subscriptionService = {
    getForItem: jest.fn().mockReturnValue(of(null)),
    set: jest.fn().mockReturnValue(of(null)),
    remove: jest.fn().mockReturnValue(of(void 0)),
    ...options.subscriptionService,
  };
  const auditService = {
    list: jest.fn().mockReturnValue(of([])),
    ...options.auditService,
  };
  const projectService = {
    resolveEffectiveSet: jest.fn().mockReturnValue(of([])),
    ...options.projectService,
  };
  const resolved: TprItem = { ...item, ...options.item };
  const itemService: Mocks = {
    get: jest.fn().mockReturnValue(of(resolved)),
    exportBundle: jest.fn().mockReturnValue(of({
      formatVersion: '1.0', exportedAt: '2026-10-27T00:00:00Z',
      item: { name: resolved.name, displayName: resolved.displayName, type: resolved.type,
        scopeType: resolved.scopeType },
      versions: [],
    })),
    ...service,
  };
  const currentUserSignal = signal<UserProfile | null>(
    options.currentUser !== undefined ? options.currentUser : null,
  );

  TestBed.configureTestingModule({
    imports: [ItemDetailComponent, RouterTestingModule],
    providers: [
      { provide: ItemService, useValue: itemService },
      { provide: VersionService, useValue: versionService },
      { provide: SubscriptionService, useValue: subscriptionService },
      { provide: AuditService, useValue: auditService },
      { provide: ProjectService, useValue: projectService },
      { provide: AuthService, useValue: { currentUser: currentUserSignal } },
      {
        provide: ActivatedRoute,
        useValue: { paramMap: of(convertToParamMap({ id: item.id })) },
      },
    ],
  });
  const router = TestBed.inject(Router);
  const navigate = jest.spyOn(router, 'navigate').mockResolvedValue(true);
  const fixture = TestBed.createComponent(ItemDetailComponent);
  fixture.detectChanges();
  return {
    fixture,
    component: fixture.componentInstance,
    router: { navigate },
    versionService,
    subscriptionService,
    auditService,
    projectService,
    currentUserSignal,
  };
}

function setupWith(subscription: Subscription | null) {
  return setup(
    {},
    {
      subscriptionService: {
        getForItem: jest.fn().mockReturnValue(of(subscription)),
      },
    },
  );
}

const sub = (optedIn: boolean): Subscription => ({
  id: '33333333-3333-4333-8333-333333333333',
  itemId: item.id,
  optedIn,
});

function loggedInAs(userId: string): UserProfile {
  return { userId, tenantId: 't1', username: 'alice', authType: 'PAT', projects: [] };
}

describe('ItemDetailComponent', () => {
  it('shows item audit history in the admin-only History tab', () => {
    const event: AuditEvent = {
      id: 'e1', actorId: USER_ID, action: 'ITEM_UPDATED', targetType: 'ITEM', targetId: item.id,
      details: { displayName: 'Updated name' }, occurredAt: '2026-10-27T10:00:00Z',
    };
    const result = setup({}, {
      currentUser: { ...loggedInAs(USER_ID), role: 'ADMIN' },
      auditService: { list: jest.fn().mockReturnValue(of([event])) },
    });

    (result.fixture.nativeElement.querySelector('[data-testid="item-history-tab"]') as HTMLButtonElement).click();
    result.fixture.detectChanges();

    expect(result.auditService.list).toHaveBeenCalledWith({ targetId: item.id });
    expect(result.fixture.nativeElement.textContent).toContain('ITEM_UPDATED');
    expect(result.fixture.nativeElement.querySelector('[data-testid="item-audit-history"]')).not.toBeNull();
  });

  it('loads the item for the route id', () => {
    const get = jest.fn().mockReturnValue(of(item));
    const { component } = setup({ get });
    expect(get).toHaveBeenCalledWith(item.id);
    expect(component.item()).toEqual(item);
    expect(component.loading()).toBe(false);
  });

  it('surfaces a load error', () => {
    const get = jest
      .fn()
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404, error: {} })));
    const { component } = setup({ get });
    expect(component.item()).toBeNull();
    expect(component.loadError()).toBeTruthy();
  });

  it('navigates to the edit route on edit()', () => {
    const { component, router } = setup({});
    component.edit();
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items', item.id, 'edit']);
  });

  it('requires a confirmation before deleting', () => {
    const del = jest.fn().mockReturnValue(of(void 0));
    const { component } = setup({ delete: del });

    expect(component.confirmingDelete()).toBe(false);
    component.askDelete();
    expect(component.confirmingDelete()).toBe(true);
    expect(del).not.toHaveBeenCalled();
  });

  it('deletes then navigates back to the list on confirm', () => {
    const del = jest.fn().mockReturnValue(of(void 0));
    const { component, router } = setup({ delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(del).toHaveBeenCalledWith(item.id);
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items']);
  });

  it('surfaces a 409 conflict when the delete is rejected', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { error: 'CONFLICT', message: 'Cannot delete item with active subscriptions' },
    });
    const del = jest.fn().mockReturnValue(throwError(() => error));
    const { component, router } = setup({ delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(component.deleteError()).toBe('Cannot delete item with active subscriptions');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('surfaces a 403 when the principal lacks write permission', () => {
    const error = new HttpErrorResponse({
      status: 403,
      error: { error: 'FORBIDDEN', message: 'Admin role required' },
    });
    const del = jest.fn().mockReturnValue(throwError(() => error));
    const { component } = setup({ delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(component.deleteError()).toBe('Admin role required');
  });

  // --- canEdit ---------------------------------------------------------------

  it('canEdit is false for TENANT-scoped items', () => {
    const { component } = setup({}, { currentUser: loggedInAs(USER_ID) });
    expect(component.canEdit()).toBe(false);
  });

  it('canEdit is true for USER-scoped items owned by the current user', () => {
    const { component } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
      },
    );
    expect(component.canEdit()).toBe(true);
  });

  it('canEdit is false for USER-scoped items owned by another user', () => {
    const { component } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: 'other-user-id' },
        currentUser: loggedInAs(USER_ID),
      },
    );
    expect(component.canEdit()).toBe(false);
  });

  it('canEdit is false when not authenticated', () => {
    const { component } = setup(
      {},
      { item: { scopeType: 'USER', scopeId: USER_ID }, currentUser: null },
    );
    expect(component.canEdit()).toBe(false);
  });

  it('shows Edit and Delete buttons only when canEdit is true', () => {
    const { fixture } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
      },
    );
    const buttons = Array.from(
      fixture.nativeElement.querySelectorAll('.tpr-btn'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(buttons).toContain('Edit');
    expect(buttons).toContain('Delete');
  });

  it('hides Edit and Delete buttons when canEdit is false', () => {
    const { fixture } = setup({}, { currentUser: loggedInAs(USER_ID) });
    const buttons = Array.from(
      fixture.nativeElement.querySelectorAll('.tpr-btn'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(buttons).not.toContain('Edit');
    expect(buttons).not.toContain('Delete');
  });

  // --- Metadata rendering ----------------------------------------------------

  it('renders the item metadata in the detail grid', () => {
    const { fixture } = setup({});
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('Code Review');
    expect(text).toContain('code-review');
    expect(text).toContain('Reviews code');
    expect(text).toContain('TENANT');
  });

  // --- Versions ---------------------------------------------------------------

  it('loads the versions for the route id', () => {
    const { component, versionService } = setup({});
    expect(versionService.list).toHaveBeenCalledWith(item.id);
    expect(component.versionsLoading()).toBe(false);
  });

  it('splits the published version out of the history', () => {
    const { component } = setup(
      {},
      {
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion, publishedVersion])),
        },
      },
    );
    expect(component.publishedVersion()).toEqual(publishedVersion);
    expect(component.versionHistory()).toEqual([draftVersion]);
  });

  it('renders the published version content and lifecycle badges', () => {
    const { fixture } = setup(
      {},
      {
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion, publishedVersion])),
        },
      },
    );
    const content = fixture.nativeElement.querySelector(
      '[data-testid="published-content"]',
    );
    expect(content.textContent).toContain('# Code Review');
    const badges = Array.from(
      fixture.nativeElement.querySelectorAll('.tpr-version__badge'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(badges).toEqual(['PUBLISHED', 'DRAFT']);
  });

  it('allows inspecting a non-published version and switching back', () => {
    const { fixture, component } = setup(
      {},
      {
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion, publishedVersion])),
        },
      },
    );

    // Click to inspect draft version
    component.inspectVersion(draftVersion.id);
    fixture.detectChanges();

    expect(component.displayedVersion()).toEqual(draftVersion);
    const content = fixture.nativeElement.querySelector(
      '[data-testid="published-content"]',
    );
    expect(content.textContent).toContain('Line 2 modified');

    // Switch back to published
    component.inspectVersion(null);
    fixture.detectChanges();
    expect(component.displayedVersion()).toEqual(publishedVersion);
  });

  it('toggles compare mode and computes diff lines', () => {
    const { fixture, component } = setup(
      {},
      {
        versionService: {
          list: jest.fn().mockReturnValue(of([publishedVersion, draftVersion])),
        },
      },
    );

    expect(component.compareMode()).toBe(false);
    component.toggleCompareMode();
    fixture.detectChanges();

    expect(component.compareMode()).toBe(true);
    expect(fixture.nativeElement.querySelector('[data-testid="diff-panel"]')).toBeTruthy();

    const diff = component.diffLines();
    expect(diff.length).toBeGreaterThan(0);
    expect(diff.some((l) => l.type === 'removed')).toBe(true);
    expect(diff.some((l) => l.type === 'added')).toBe(true);
  });

  it('creates a new draft version and selects it via Version Studio', () => {
    const created: TprItemVersion = {
      id: '22222222-2222-4222-8222-222222222229',
      versionNumber: '3.0.0',
      channel: 'STABLE',
      lifecycle: 'DRAFT',
      contentType: 'TOOL_DEFINITION',
      content: '{"name":"code-review-v3"}',
    };
    const { fixture, component, versionService } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
        versionService: {
          list: jest.fn().mockReturnValue(of([publishedVersion])),
          create: jest.fn().mockReturnValue(of(created)),
        },
      },
    );

    component.openNewVersionForm();
    expect(component.showNewVersionForm()).toBe(true);
    expect(component.newVersionContentType()).toBe('TOOL_DEFINITION');

    component.newVersionNumber.set('3.0.0');
    component.newVersionContent.set('{"name":"code-review-v3"}');
    component.createDraftVersion();
    fixture.detectChanges();

    expect(versionService.create).toHaveBeenCalledWith(item.id, {
      versionNumber: '3.0.0',
      contentType: 'TOOL_DEFINITION',
      content: '{"name":"code-review-v3"}',
    });
    expect(component.showNewVersionForm()).toBe(false);
    expect(component.displayedVersion()).toEqual(created);
  });

  it('transitions a version lifecycle (publish / deprecate / archive)', () => {
    const { component, versionService } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion, publishedVersion])),
          publish: jest.fn().mockReturnValue(of({ ...draftVersion, lifecycle: 'PUBLISHED' })),
        },
      },
    );

    component.transitionVersion(draftVersion.id, 'publish');
    expect(versionService.publish).toHaveBeenCalledWith(item.id, draftVersion.id);
    expect(versionService.list).toHaveBeenCalledTimes(2);
  });

  it('opens publish preview modal and displays simulated impact before publishing', () => {
    const currentCatalog: ResolvedMcpItem[] = [
      {
        itemId: item.id,
        name: item.name,
        displayName: item.displayName,
        description: item.description,
        type: item.type,
        scopeType: item.scopeType,
        versionNumber: '1.0.0',
        contentType: 'MARKDOWN',
      },
    ];
    const simulatedCatalog: ResolvedMcpItem[] = [
      {
        ...currentCatalog[0],
        versionNumber: '2.0.0',
      },
    ];

    const resolveEffectiveSet = jest.fn().mockImplementation((projSlug, simVerId) => {
      if (simVerId === draftVersion.id) {
        return of(simulatedCatalog);
      }
      return of(currentCatalog);
    });

    const { fixture, component } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion, publishedVersion])),
        },
        projectService: { resolveEffectiveSet },
      },
    );

    component.inspectVersion(draftVersion.id);
    fixture.detectChanges();

    const publishBtn = fixture.nativeElement.querySelector('[data-testid="publish-version-btn"]');
    expect(publishBtn).toBeTruthy();
    publishBtn.click();
    fixture.detectChanges();

    expect(component.showPublishPreviewModal()).toBe(true);
    expect(resolveEffectiveSet).toHaveBeenCalledWith();
    expect(resolveEffectiveSet).toHaveBeenCalledWith(null, draftVersion.id);

    const modal = fixture.nativeElement.querySelector('[data-testid="publish-preview-dialog"]');
    expect(modal).toBeTruthy();

    expect(component.publishImpact()).toEqual({
      action: 'UPDATE',
      previousVersion: '1.0.0',
      newVersion: '2.0.0',
      itemName: 'Code Review',
      scopeType: 'USER',
      currentCount: 1,
      simulatedCount: 1,
    });

    const currCountEl = fixture.nativeElement.querySelector('[data-testid="preview-current-count"]');
    const simCountEl = fixture.nativeElement.querySelector('[data-testid="preview-simulated-count"]');
    expect(currCountEl.textContent).toContain('1 Elemente');
    expect(simCountEl.textContent).toContain('1 Elemente');
  });

  it('confirms publish from preview modal and invokes versionService.publish', () => {
    const resolveEffectiveSet = jest.fn().mockReturnValue(of([]));
    const { fixture, component, versionService } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion])),
          publish: jest.fn().mockReturnValue(of({ ...draftVersion, lifecycle: 'PUBLISHED' })),
        },
        projectService: { resolveEffectiveSet },
      },
    );

    component.openPublishPreview(draftVersion.id);
    fixture.detectChanges();
    expect(component.showPublishPreviewModal()).toBe(true);

    const confirmBtn = fixture.nativeElement.querySelector('[data-testid="confirm-publish-btn"]');
    expect(confirmBtn).toBeTruthy();
    confirmBtn.click();
    fixture.detectChanges();

    expect(versionService.publish).toHaveBeenCalledWith(item.id, draftVersion.id);
    expect(component.showPublishPreviewModal()).toBe(false);
  });

  it('cancels publish preview modal without publishing', () => {
    const resolveEffectiveSet = jest.fn().mockReturnValue(of([]));
    const { fixture, component, versionService } = setup(
      {},
      {
        item: { scopeType: 'USER', scopeId: USER_ID },
        currentUser: loggedInAs(USER_ID),
        versionService: {
          list: jest.fn().mockReturnValue(of([draftVersion])),
          publish: jest.fn(),
        },
        projectService: { resolveEffectiveSet },
      },
    );

    component.openPublishPreview(draftVersion.id);
    fixture.detectChanges();
    expect(component.showPublishPreviewModal()).toBe(true);

    const cancelBtn = fixture.nativeElement.querySelector('[data-testid="cancel-publish-preview-btn"]');
    expect(cancelBtn).toBeTruthy();
    cancelBtn.click();
    fixture.detectChanges();

    expect(versionService.publish).not.toHaveBeenCalled();
    expect(component.showPublishPreviewModal()).toBe(false);
  });
  it('triggers export bundle download', () => {
    const exportBundle = jest.fn().mockReturnValue(of({
      formatVersion: '1.0', exportedAt: '2026-10-27T00:00:00Z',
      item: { name: item.name, displayName: item.displayName, type: item.type, scopeType: item.scopeType },
      versions: [],
    }));
    const { component } = setup({ exportBundle });
    const origCreate = window.URL.createObjectURL;
    const origRevoke = window.URL.revokeObjectURL;

    const mockCreate = jest.fn().mockReturnValue('blob:test');
    const mockRevoke = jest.fn().mockImplementation((val) => val);
    window.URL.createObjectURL = mockCreate;
    window.URL.revokeObjectURL = mockRevoke;

    try {
      component.exportBundle();
      expect(exportBundle).toHaveBeenCalledWith(item.id);
      expect(mockCreate).toHaveBeenCalled();
      expect(mockRevoke).toHaveBeenCalledWith('blob:test');
    } finally {
      window.URL.createObjectURL = origCreate;
      window.URL.revokeObjectURL = origRevoke;
    }
  });

  it('shows an empty state when the item has no versions', () => {
    const { fixture, component } = setup({});
    expect(component.publishedVersion()).toBeNull();
    expect(
      fixture.nativeElement.querySelector('[data-testid="versions-empty"]'),
    ).toBeTruthy();
  });

  it('surfaces a version load error without blanking the item', () => {
    const { component } = setup(
      {},
      {
        versionService: {
          list: jest
            .fn()
            .mockReturnValue(
              throwError(() => new HttpErrorResponse({ status: 500, error: {} })),
            ),
        },
      },
    );
    expect(component.versionsError()).toBeTruthy();
    expect(component.item()).not.toBeNull();
  });

  // --- Subscription ----------------------------------------------------------

  it('shows a toggle for all items (no PFLICHT enforcement)', () => {
    const { fixture, component } = setupWith(null);
    expect(component.canToggleSubscription()).toBe(true);
    expect(component.effectivelyActive()).toBe(true);
    expect(
      fixture.nativeElement.querySelector('[data-testid="mandatory-badge"]'),
    ).toBeNull();
    expect(
      fixture.nativeElement.querySelector('[data-testid="subscription-toggle"]'),
    ).toBeTruthy();
  });

  it('is effectively active with no explicit subscription record', () => {
    const { component } = setupWith(null);
    expect(component.subscriptionState()).toBe('NONE');
    expect(component.effectivelyActive()).toBe(true);
    expect(component.canToggleSubscription()).toBe(true);
    expect(component.toggleLabel()).toBe('Opt out');
    const toggle = (setup({}, {
      subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)) },
    })).fixture.nativeElement.querySelector('[data-testid="subscription-toggle"]');
    expect(toggle.textContent.trim()).toBe('Opt out');
  });

  it('reflects an existing opt-out record', () => {
    const { component } = setupWith(sub(false));
    expect(component.subscriptionState()).toBe('OPTED_OUT');
    expect(component.effectivelyActive()).toBe(false);
    expect(component.toggleLabel()).toBe('Opt in');
  });

  it('reflects an existing opt-in record', () => {
    const { component } = setupWith(sub(true));
    expect(component.subscriptionState()).toBe('OPTED_IN');
    expect(component.effectivelyActive()).toBe(true);
    expect(component.toggleLabel()).toBe('Opt out');
  });

  it('toggling when active sends optedIn=false', () => {
    const set = jest.fn().mockReturnValue(of(sub(false)));
    const { component, subscriptionService } = setup(
      {},
      {
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)), set },
      },
    );
    component.toggleSubscription();
    expect(subscriptionService.set).toHaveBeenCalledWith(item.id, false);
    expect(component.subscriptionState()).toBe('OPTED_OUT');
    expect(component.effectivelyActive()).toBe(false);
  });

  it('toggling when opted-out sends optedIn=true', () => {
    const set = jest.fn().mockReturnValue(of(sub(true)));
    const { component, subscriptionService } = setup(
      {},
      {
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(sub(false))), set },
      },
    );
    component.toggleSubscription();
    expect(subscriptionService.set).toHaveBeenCalledWith(item.id, true);
    expect(component.effectivelyActive()).toBe(true);
  });

  it('resetting removes the record and reverts to active default', () => {
    const { component, subscriptionService } = setupWith(sub(true));
    expect(component.effectivelyActive()).toBe(true);
    component.resetSubscription();
    expect(subscriptionService.remove).toHaveBeenCalledWith(item.id);
    expect(component.subscription()).toBeNull();
    expect(component.effectivelyActive()).toBe(true);
  });

  it('resetting an opted-out record reverts to active default', () => {
    const { component, subscriptionService } = setupWith(sub(false));
    expect(component.effectivelyActive()).toBe(false);
    component.resetSubscription();
    expect(subscriptionService.remove).toHaveBeenCalledWith(item.id);
    expect(component.subscription()).toBeNull();
    expect(component.effectivelyActive()).toBe(true);
  });

  it('surfaces a subscription write error', () => {
    const set = jest.fn().mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: { error: 'FORBIDDEN', message: 'Not allowed' },
          }),
      ),
    );
    const { component } = setup(
      {},
      {
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)), set },
      },
    );
    component.toggleSubscription();
    expect(component.subscriptionError()).toBe('Not allowed');
    expect(component.subscriptionSaving()).toBe(false);
  });
});
