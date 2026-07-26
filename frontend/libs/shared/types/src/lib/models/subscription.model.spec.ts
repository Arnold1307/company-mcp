import {
  Subscription,
  isEffectivelyActive,
  isSubscriptionToggleable,
  subscriptionState,
} from './subscription.model';
import { TprItemVersion, findPublished } from './version.model';

const sub = (optedIn: boolean): Subscription => ({
  id: 's1',
  itemId: 'i1',
  optedIn,
});

describe('subscriptionState', () => {
  it('reports NONE when there is no record', () => {
    expect(subscriptionState(null)).toBe('NONE');
    expect(subscriptionState(undefined)).toBe('NONE');
  });

  it('reports OPTED_IN / OPTED_OUT from the flag', () => {
    expect(subscriptionState(sub(true))).toBe('OPTED_IN');
    expect(subscriptionState(sub(false))).toBe('OPTED_OUT');
  });
});

describe('isEffectivelyActive', () => {
  it('keeps PFLICHT items active regardless of the record', () => {
    expect(isEffectivelyActive('PFLICHT', null)).toBe(true);
    expect(isEffectivelyActive('PFLICHT', sub(false))).toBe(true);
  });

  it('defaults STANDARD on and OPTIONAL off with no record', () => {
    expect(isEffectivelyActive('STANDARD', null)).toBe(true);
    expect(isEffectivelyActive('OPTIONAL', null)).toBe(false);
  });

  it('lets an explicit record override the default', () => {
    expect(isEffectivelyActive('STANDARD', sub(false))).toBe(false);
    expect(isEffectivelyActive('OPTIONAL', sub(true))).toBe(true);
  });
});

describe('isSubscriptionToggleable', () => {
  it('is false only for PFLICHT', () => {
    expect(isSubscriptionToggleable('PFLICHT')).toBe(false);
    expect(isSubscriptionToggleable('STANDARD')).toBe(true);
    expect(isSubscriptionToggleable('OPTIONAL')).toBe(true);
  });
});

describe('findPublished', () => {
  const version = (
    id: string,
    lifecycle: TprItemVersion['lifecycle'],
  ): TprItemVersion => ({
    id,
    versionNumber: '1.0.0',
    channel: 'STABLE',
    lifecycle,
    contentType: 'MARKDOWN',
    content: 'c',
  });

  it('returns the published version', () => {
    const pub = version('b', 'PUBLISHED');
    expect(findPublished([version('a', 'DRAFT'), pub])).toEqual(pub);
  });

  it('returns null when nothing is published', () => {
    expect(findPublished([version('a', 'DRAFT')])).toBeNull();
    expect(findPublished([])).toBeNull();
  });
});
