package de.papplic.ccr.metrics;

/** Counts of distinct stored Prüfstand run lifecycle events in the rolling window. */
public record ReviewEventCounts(long started, long completed, long failed) {}
