import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterTestingModule } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { ItemService, SubscriptionService } from '@tpr/shared/api';
import { Subscription, TprItem } from '@tpr/shared/types';
import { SubscriptionsComponent } from './subscriptions.component';

const tenantItem: TprItem = {
  id: 'item-tenant',
  name: 'code-review',
  displayName: 'Code Review',
  description: '',
  type: 'TOOL',
  scopeType: 'TENANT',
  scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
};

const projectItem: TprItem = {
  id: 'item-project',
  name: 'shop-linter',
  displayName: 'Shop Linter',
  description: '',
  type: 'PROMPT',
  scopeType: 'PROJECT',
  scopeId: 'b2b2b2b2-0000-4000-8000-000000000001',
};

const optedInSub: Subscription = {
  id: 'sub-1',
  itemId: tenantItem.id,
  optedIn: true,
};
const optedOutSub: Subscription = {
  id: 'sub-2',
  itemId: projectItem.id,
  optedIn: false,
};

function setup(
  subs: Partial<Record<keyof SubscriptionService, jest.Mock>> = {},
  items: Partial<Record<keyof ItemService, jest.Mock>> = {},
) {
  TestBed.resetTestingModule();
  const subscriptionService = {
    list: jest.fn().mockReturnValue(of([optedInSub, optedOutSub])),
    optOut: jest.fn().mockReturnValue(of({ ...optedInSub, optedIn: false })),
    remove: jest.fn().mockReturnValue(of(void 0)),
    ...subs,
  };
  const itemService = {
    list: jest.fn().mockReturnValue(of([tenantItem, projectItem])),
    ...items,
  };

  TestBed.configureTestingModule({
    imports: [SubscriptionsComponent, RouterTestingModule],
    providers: [
      { provide: SubscriptionService, useValue: subscriptionService },
      { provide: ItemService, useValue: itemService },
    ],
  });
  const fixture = TestBed.createComponent(SubscriptionsComponent);
  fixture.detectChanges();
  return {
    fixture,
    component: fixture.componentInstance,
    subscriptionService,
    itemService,
  };
}

describe('SubscriptionsComponent', () => {
  it('loads subscriptions and items on init', () => {
    const { component, subscriptionService, itemService } = setup();
    expect(subscriptionService.list).toHaveBeenCalled();
    expect(itemService.list).toHaveBeenCalled();
    expect(component.loading()).toBe(false);
    expect(component.rows().length).toBe(2);
  });

  it('joins each subscription with its item metadata', () => {
    const { component } = setup();
    const row = component.rows().find((r) => r.subscription.id === 'sub-1');
    expect(row?.item).toEqual(tenantItem);
    expect(row?.label).toBe('Code Review');
    expect(row?.scope).toBe('TENANT');
  });

  it('groups rows by scope in TENANT → PROJECT → USER order', () => {
    const { component } = setup();
    expect(component.groups().map((g) => g.scope)).toEqual(['TENANT', 'PROJECT']);
    expect(component.groups()[0].rows.length).toBe(1);
  });

  it('renders a scope heading and one row per subscription', () => {
    const { fixture } = setup();
    const headings = Array.from(
      fixture.nativeElement.querySelectorAll('.scope-group__heading'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(headings.length).toBe(2);
    expect(headings[0]).toContain('TENANT');
    expect(fixture.nativeElement.querySelectorAll('.sub-row').length).toBe(2);
  });

  it('shows the opted-in / opted-out state per row', () => {
    const { fixture } = setup();
    const states = Array.from(
      fixture.nativeElement.querySelectorAll('[data-testid="row-state"]'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    expect(states).toEqual(['Opted in', 'Opted out']);
  });

  it('falls back to the raw item id when the item cannot be resolved', () => {
    const { component } = setup({}, { list: jest.fn().mockReturnValue(of([])) });
    const row = component.rows()[0];
    expect(row.item).toBeNull();
    expect(row.label).toBe(tenantItem.id);
    expect(row.scope).toBe('USER');
  });

  it('opts out of a subscription and updates the row in place', () => {
    const { component, subscriptionService } = setup();
    const row = component.rows().find((r) => r.subscription.optedIn);
    if (!row) throw new Error('fixture has no opted-in row');
    component.optOut(row);
    expect(subscriptionService.optOut).toHaveBeenCalledWith(tenantItem.id);
    const updated = component
      .rows()
      .find((r) => r.subscription.itemId === tenantItem.id);
    expect(updated?.subscription.optedIn).toBe(false);
    expect(component.pendingItemId()).toBeNull();
  });

  it('renders an opt-out button only for opted-in rows', () => {
    const { fixture } = setup();
    expect(
      fixture.nativeElement.querySelectorAll('[data-testid="row-opt-out"]').length,
    ).toBe(1);
    expect(
      fixture.nativeElement.querySelectorAll('[data-testid="row-remove"]').length,
    ).toBe(2);
  });

  it('removes a subscription and drops the row from the list', () => {
    const { component, subscriptionService } = setup();
    const row = component.rows()[0];
    component.remove(row);
    expect(subscriptionService.remove).toHaveBeenCalledWith(tenantItem.id);
    expect(component.rows().length).toBe(1);
    expect(
      component.rows().some((r) => r.subscription.itemId === tenantItem.id),
    ).toBe(false);
  });

  it('surfaces an error from a failed opt-out and keeps the row', () => {
    const optOut = jest.fn().mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: { error: 'FORBIDDEN', message: 'Not allowed' },
          }),
      ),
    );
    const { component } = setup({ optOut });
    component.optOut(component.rows()[0]);
    expect(component.actionError()).toBe('Not allowed');
    expect(component.rows().length).toBe(2);
    expect(component.pendingItemId()).toBeNull();
  });

  it('shows the empty state with a browse CTA when there are no subscriptions', () => {
    const { fixture, component } = setup({ list: jest.fn().mockReturnValue(of([])) });
    expect(component.empty()).toBe(true);
    const empty = fixture.nativeElement.querySelector(
      '[data-testid="subscriptions-empty"]',
    );
    expect(empty).toBeTruthy();
    expect(empty.querySelector('a').getAttribute('href')).toBe('/admin/items');
  });

  it('surfaces a load error instead of the empty state', () => {
    const { fixture, component } = setup({
      list: jest
        .fn()
        .mockReturnValue(
          throwError(() => new HttpErrorResponse({ status: 500, error: {} })),
        ),
    });
    expect(component.loadError()).toBeTruthy();
    expect(component.empty()).toBe(false);
    expect(
      fixture.nativeElement.querySelector('[data-testid="subscriptions-empty"]'),
    ).toBeNull();
  });

  it('reload() refetches both collections', () => {
    const { component, subscriptionService, itemService } = setup();
    component.reload();
    expect(subscriptionService.list).toHaveBeenCalledTimes(2);
    expect(itemService.list).toHaveBeenCalledTimes(2);
  });
});
