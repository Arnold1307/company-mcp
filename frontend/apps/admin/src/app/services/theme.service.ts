import { Injectable, signal } from '@angular/core';

/** The three theme preferences the user can choose between. */
export type ThemePreference = 'system' | 'light' | 'dark';

const STORAGE_KEY = 'tpr_theme';

/**
 * Application-wide light/dark theme controller.
 *
 * The concrete look is driven by a `data-theme` attribute on the root `<html>`
 * element, consumed by CSS custom properties in `styles.scss`:
 *
 *  - `data-theme="light"` / `"dark"` — an explicit user override.
 *  - attribute absent (`system`)     — follows the OS via `prefers-color-scheme`.
 *
 * The preference is persisted in `localStorage` so it survives reloads. On first
 * visit no preference is stored, so the app honours the operating-system setting
 * (the accessibility-friendly default).
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  /** Current preference, exposed as a signal for template binding. */
  readonly preference = signal<ThemePreference>(this.readStoredPreference());

  constructor() {
    this.apply(this.preference());
  }

  /** Whether the *effective* theme (resolving `system`) is currently dark. */
  isDark(): boolean {
    const pref = this.preference();
    if (pref === 'system') {
      return this.prefersDark();
    }
    return pref === 'dark';
  }

  /** Sets an explicit preference and applies it immediately. */
  setPreference(pref: ThemePreference): void {
    this.preference.set(pref);
    if (pref === 'system') {
      localStorage.removeItem(STORAGE_KEY);
    } else {
      localStorage.setItem(STORAGE_KEY, pref);
    }
    this.apply(pref);
  }

  /**
   * Flips between light and dark based on what is *currently visible*. Any prior
   * `system` preference is resolved to a concrete value first, so the toggle is
   * always predictable for the user.
   */
  toggle(): void {
    this.setPreference(this.isDark() ? 'light' : 'dark');
  }

  private apply(pref: ThemePreference): void {
    const root = document.documentElement;
    if (pref === 'system') {
      root.removeAttribute('data-theme');
    } else {
      root.setAttribute('data-theme', pref);
    }
  }

  private prefersDark(): boolean {
    return (
      typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-color-scheme: dark)').matches
    );
  }

  private readStoredPreference(): ThemePreference {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored === 'light' || stored === 'dark' ? stored : 'system';
  }
}
