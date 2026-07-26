import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { ItemService, SubscriptionService, VersionService } from '@tpr/shared/api';
import {
  Enforcement,
  Subscription,
  TprItem,
  TprItemVersion,
} from '@tpr/shared/types';
import { ItemDetailComponent } from './item-detail.component';

const item: TprItem = {
  id: '11111111-1111-4111-8111-111111111111',
  name: 'code-review',
  displayName: 'Code Review',
  description: 'Reviews code',
  type: 'TOOL',
  scopeType: 'TENANT',
  enforcement: 'PFLICHT',
};

const publishedVersion: TprItemVersion = {
  id: '22222222-2222-4222-8222-222222222222',
  versionNumber: '1.0.0',
  channel: 'STABLE',
  lifecycle: 'PUBLISHED',
  contentType: 'MARKDOWN',
  content: '# Code Review',
};

const draftVersion: TprItemVersion = {
  id: '22222222-2222-4222-8222-222222222223',
  versionNumber: '2.0.0',
  channel: 'STABLE',
  lifecycle: 'DRAFT',
  contentType: 'MARKDOWN',
  content: '# Draft',
};

type Mocks = Partial<Record<keyof ItemService, jest.Mock>>;

interface Options {
  /** Overrides applied to the item returned by `getById`. */
  item?: Partial<TprItem>;
  versionService?: Partial<Record<keyof VersionService, jest.Mock>>;
  subscriptionService?: Partial<Record<keyof SubscriptionService, jest.Mock>>;
}

function setup(service: Mocks, options: Options = {}) {
  TestBed.resetTestingModule();
  const versionService = {
    list: jest.fn().mockReturnValue(of([])),
    ...options.versionService,
  };
  const subscriptionService = {
    getForItem: jest.fn().mockReturnValue(of(null)),
    set: jest.fn().mockReturnValue(of(null)),
    remove: jest.fn().mockReturnValue(of(void 0)),
    ...options.subscriptionService,
  };
  const resolved: TprItem = { ...item, ...options.item };
  const itemService: Mocks = {
    getById: jest.fn().mockReturnValue(of(resolved)),
    ...service,
  };

  TestBed.configureTestingModule({
    imports: [ItemDetailComponent, RouterTestingModule],
    providers: [
      { provide: ItemService, useValue: itemService },
      { provide: VersionService, useValue: versionService },
      { provide: SubscriptionService, useValue: subscriptionService },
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
  };
}

/** Shorthand for an item at a given enforcement with a given subscription. */
function setupWith(enforcement: Enforcement, subscription: Subscription | null) {
  return setup(
    {},
    {
      item: { enforcement },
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

describe('ItemDetailComponent', () => {
  it('loads the item for the route id', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const { component } = setup({ getById });
    expect(getById).toHaveBeenCalledWith(item.id);
    expect(component.item()).toEqual(item);
    expect(component.loading()).toBe(false);
  });

  it('surfaces a load error', () => {
    const getById = jest
      .fn()
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404, error: {} })));
    const { component } = setup({ getById });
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
      error: { error: 'CONFLICT', message: 'Cannot delete a PFLICHT item' },
    });
    const del = jest.fn().mockReturnValue(throwError(() => error));
    const { component, router } = setup({ delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(component.deleteError()).toBe('Cannot delete a PFLICHT item');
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

  // --- Metadata rendering --------------------------------------------------

  it('renders the item metadata in the detail grid', () => {
    const { fixture } = setup({});
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('Code Review');
    expect(text).toContain('code-review');
    expect(text).toContain('Reviews code');
    expect(text).toContain('PFLICHT');
  });

  // --- Versions ------------------------------------------------------------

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

  // --- Subscription --------------------------------------------------------

  it('shows a mandatory badge and no toggle for PFLICHT items', () => {
    const { fixture, component } = setupWith('PFLICHT', null);
    expect(component.canToggleSubscription()).toBe(false);
    expect(component.effectivelyActive()).toBe(true);
    expect(
      fixture.nativeElement.querySelector('[data-testid="mandatory-badge"]'),
    ).toBeTruthy();
    expect(
      fixture.nativeElement.querySelector('[data-testid="subscription-toggle"]'),
    ).toBeNull();
  });

  it('offers opt-out for a STANDARD item with no explicit record', () => {
    const { fixture, component } = setupWith('STANDARD', null);
    expect(component.subscriptionState()).toBe('NONE');
    expect(component.effectivelyActive()).toBe(true);
    expect(component.canToggleSubscription()).toBe(true);
    expect(component.toggleLabel()).toBe('Opt out');
    const toggle = fixture.nativeElement.querySelector(
      '[data-testid="subscription-toggle"]',
    );
    expect(toggle.textContent.trim()).toBe('Opt out');
  });

  it('offers opt-in for an OPTIONAL item with no explicit record', () => {
    const { component } = setupWith('OPTIONAL', null);
    expect(component.effectivelyActive()).toBe(false);
    expect(component.toggleLabel()).toBe('Opt in');
  });

  it('reflects an existing opt-out record on a STANDARD item', () => {
    const { component } = setupWith('STANDARD', sub(false));
    expect(component.subscriptionState()).toBe('OPTED_OUT');
    expect(component.effectivelyActive()).toBe(false);
    expect(component.toggleLabel()).toBe('Opt in');
  });

  it('opting out of a STANDARD item PUTs optedIn=false', () => {
    const set = jest.fn().mockReturnValue(of(sub(false)));
    const { component, subscriptionService } = setup(
      {},
      {
        item: { enforcement: 'STANDARD' },
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)), set },
      },
    );
    component.toggleSubscription();
    expect(subscriptionService.set).toHaveBeenCalledWith(item.id, false);
    expect(component.subscriptionState()).toBe('OPTED_OUT');
    expect(component.effectivelyActive()).toBe(false);
  });

  it('opting in to an OPTIONAL item PUTs optedIn=true', () => {
    const set = jest.fn().mockReturnValue(of(sub(true)));
    const { component, subscriptionService } = setup(
      {},
      {
        item: { enforcement: 'OPTIONAL' },
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)), set },
      },
    );
    component.toggleSubscription();
    expect(subscriptionService.set).toHaveBeenCalledWith(item.id, true);
    expect(component.effectivelyActive()).toBe(true);
  });

  it('never calls the API when toggling a PFLICHT item', () => {
    const { component, subscriptionService } = setupWith('PFLICHT', null);
    component.toggleSubscription();
    expect(subscriptionService.set).not.toHaveBeenCalled();
  });

  it('resetting removes the record and reverts to the default', () => {
    const { component, subscriptionService } = setupWith('OPTIONAL', sub(true));
    expect(component.effectivelyActive()).toBe(true);
    component.resetSubscription();
    expect(subscriptionService.remove).toHaveBeenCalledWith(item.id);
    expect(component.subscription()).toBeNull();
    expect(component.effectivelyActive()).toBe(false);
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
        item: { enforcement: 'OPTIONAL' },
        subscriptionService: { getForItem: jest.fn().mockReturnValue(of(null)), set },
      },
    );
    component.toggleSubscription();
    expect(component.subscriptionError()).toBe('Not allowed');
    expect(component.subscriptionSaving()).toBe(false);
  });
});
