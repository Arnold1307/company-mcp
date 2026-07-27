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
  it('is active when there is no subscription record (default active)', () => {
    expect(isEffectivelyActive(null)).toBe(true);
    expect(isEffectivelyActive(undefined)).toBe(true);
  });

  it('is active when the record is opted in', () => {
    expect(isEffectivelyActive(sub(true))).toBe(true);
  });

  it('is inactive only when explicitly opted out', () => {
    expect(isEffectivelyActive(sub(false))).toBe(false);
  });
});

describe('isSubscriptionToggleable', () => {
  it('is always true (no enforcement enforcement levels)', () => {
    expect(isSubscriptionToggleable()).toBe(true);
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
