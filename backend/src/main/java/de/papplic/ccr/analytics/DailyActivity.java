package de.papplic.ccr.analytics;

import java.time.LocalDate;

/**
 * Number of usage events recorded on a single (UTC) calendar day.
 *
 * <p>Only days that actually carry events are returned — the series is sparse,
 * not gap-filled, so the client decides how to render empty days.
 */
public record DailyActivity(LocalDate date, long eventCount) {
}
