/**
 * Analytics contracts for the `/api/v1/analytics/**` endpoints (Stage 2).
 *
 * These interfaces mirror the JSON produced by the backend records
 * `de.papplic.ccr.analytics.{TotalStats, ItemUsageStat, DailyActivity}`. All
 * counters are Java `long`s, which Jackson serialises as plain JSON numbers.
 */

import type { ItemType } from './item.model';

/**
 * Tenant-wide roll-up counters shown in the dashboard stats row.
 *
 * Every value is already scoped to the caller's tenant by PostgreSQL RLS, so
 * the client never passes a tenant id.
 */
export interface TotalStats {
  /** Rows in `tpr_item`. */
  totalItems: number;
  /** Rows in `tpr_item_version`, across all lifecycle states. */
  totalVersions: number;
  /** Rows in `app_user`. */
  totalUsers: number;
  /** Rows in `tpr_usage` (all time). */
  totalEvents: number;
  /** Rows in `subscription` with `optedIn = true`. */
  activeSubscriptions: number;
}

/**
 * Aggregated usage for a single catalog item, used by both the tenant-wide
 * "top items" widget and the per-user "my activity" widget.
 */
export interface ItemUsageStat {
  itemId: string;
  /** The item's technical name (`tpr_item.name`). */
  itemName: string;
  /**
   * TOOL / PROMPT / RESOURCE. Typed loosely as `string` on the wire; the value
   * is narrowed to {@link ItemType} for badge rendering.
   */
  itemType: ItemType | string;
  /** Number of usage events in the requested range. */
  eventCount: number;
  /** Distinct users that produced those events. */
  uniqueUsers: number;
}

/**
 * Number of usage events recorded on one UTC calendar day.
 *
 * The backend series is **sparse** — days without events are omitted — so any
 * chart that needs a continuous axis must gap-fill client-side (see
 * {@link fillDailyActivity}).
 */
export interface DailyActivity {
  /** ISO calendar day, `YYYY-MM-DD`. */
  date: string;
  eventCount: number;
}

/** Formats a `Date` as the ISO `YYYY-MM-DD` day used by the analytics API. */
export function toIsoDay(date: Date): string {
  return date.toISOString().slice(0, 10);
}

/**
 * Expands a sparse {@link DailyActivity} series into a continuous window of
 * `days` entries ending on `endDay` (inclusive), inserting zero-count days for
 * gaps. Entries outside the window are dropped.
 *
 * @param series raw response from `GET /api/v1/analytics/daily-activity`
 * @param days   window length, e.g. 14 for the dashboard sparkline
 * @param endDay last day of the window; defaults to today (UTC)
 */
export function fillDailyActivity(
  series: readonly DailyActivity[],
  days: number,
  endDay: Date = new Date(),
): DailyActivity[] {
  const counts = new Map<string, number>();
  for (const point of series ?? []) {
    counts.set(point.date, (counts.get(point.date) ?? 0) + point.eventCount);
  }

  const end = Date.UTC(
    endDay.getUTCFullYear(),
    endDay.getUTCMonth(),
    endDay.getUTCDate(),
  );
  const dayMs = 24 * 60 * 60 * 1000;

  const filled: DailyActivity[] = [];
  for (let offset = days - 1; offset >= 0; offset--) {
    const date = toIsoDay(new Date(end - offset * dayMs));
    filled.push({ date, eventCount: counts.get(date) ?? 0 });
  }
  return filled;
}
