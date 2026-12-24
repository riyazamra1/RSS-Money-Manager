import { CustomTheme, CustomThemeColors } from '../types';

const CUSTOM_THEMES_KEY = 'rss_mm_custom_themes_v1';
const ACTIVE_THEME_CACHE_KEY = 'rss_mm_active_custom_theme_css_v1';

export const DEFAULT_LIGHT_COLORS: CustomThemeColors = {
  primaryAccent: '#F59E0B',
  headerBg: '#FFFFFF',
  surfaceBg: '#F8FAFC',
  cardBg: '#FFFFFF',
  incomeColor: '#10B981',
  expenseColor: '#F43F5E',
};

export const DEFAULT_DARK_COLORS: CustomThemeColors = {
  primaryAccent: '#FBBF24',
  headerBg: '#0F172A',
  surfaceBg: '#020617',
  cardBg: '#0F172A',
  incomeColor: '#34D399',
  expenseColor: '#FB7185',
};

export const HEX_REGEX = /^#([0-9A-Fa-f]{6})$/;

export function isValidHex(hex: string): boolean {
  return HEX_REGEX.test(hex.trim());
}

export function normalizeHex(hex: string, fallback: string): string {
  const cleaned = hex.trim().startsWith('#') ? hex.trim() : `#${hex.trim()}`;
  return isValidHex(cleaned) ? cleaned.toUpperCase() : fallback;
}

export class ThemeService {
  public static getSavedThemes(): CustomTheme[] {
    try {
      const raw = localStorage.getItem(CUSTOM_THEMES_KEY);
      if (!raw) return [];
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  }

  public static saveThemes(themes: CustomTheme[]): void {
    localStorage.setItem(CUSTOM_THEMES_KEY, JSON.stringify(themes));
  }

  public static createOrAddTheme(
    name: string,
    baseMode: 'light' | 'dark',
    colors: CustomThemeColors
  ): { themes: CustomTheme[]; created: CustomTheme; duplicate: boolean } {
    const trimmed = name.trim();
    const existing = this.getSavedThemes();
    const duplicate = existing.some(
      (t) => t.name.trim().toLowerCase() === trimmed.toLowerCase()
    );

    if (duplicate) {
      return { themes: existing, created: existing[0], duplicate: true };
    }

    const now = Date.now();
    const created: CustomTheme = {
      id: `theme_${now}_${Math.random().toString(36).slice(2, 6)}`,
      name: trimmed,
      baseMode,
      colors: { ...colors },
      createdAt: now,
      updatedAt: now,
    };

    const updated = [created, ...existing];
    this.saveThemes(updated);
    return { themes: updated, created, duplicate: false };
  }

  public static updateTheme(
    id: string,
    updates: Partial<Pick<CustomTheme, 'name' | 'baseMode' | 'colors'>>
  ): CustomTheme[] {
    const existing = this.getSavedThemes();
    const updated = existing.map((t) =>
      t.id === id
        ? {
            ...t,
            ...updates,
            colors: updates.colors ? { ...updates.colors } : t.colors,
            updatedAt: Date.now(),
          }
        : t
    );
    this.saveThemes(updated);
    return updated;
  }

  public static deleteTheme(id: string): CustomTheme[] {
    const existing = this.getSavedThemes();
    const updated = existing.filter((t) => t.id !== id);
    this.saveThemes(updated);
    return updated;
  }

  /**
   * Apply custom theme CSS variables onto documentElement.
   * When null is passed, clears all overrides so default Tailwind UI is untouched.
   */
  public static applyThemeVariables(theme: CustomTheme | null, persistCache = false): void {
    const root = document.documentElement;
    if (!theme) {
      root.style.removeProperty('--rss-accent');
      root.style.removeProperty('--rss-header-bg');
      root.style.removeProperty('--rss-surface-bg');
      root.style.removeProperty('--rss-card-bg');
      root.style.removeProperty('--rss-income-color');
      root.style.removeProperty('--rss-expense-color');
      root.removeAttribute('data-custom-theme');
      if (persistCache) {
        try {
          localStorage.removeItem(ACTIVE_THEME_CACHE_KEY);
        } catch {}
      }
      return;
    }

    const { colors, baseMode } = theme;
    root.style.setProperty('--rss-accent', colors.primaryAccent);
    root.style.setProperty('--rss-header-bg', colors.headerBg);
    root.style.setProperty('--rss-surface-bg', colors.surfaceBg);
    root.style.setProperty('--rss-card-bg', colors.cardBg);
    root.style.setProperty('--rss-income-color', colors.incomeColor);
    root.style.setProperty('--rss-expense-color', colors.expenseColor);
    root.setAttribute('data-custom-theme', theme.id);

    if (baseMode === 'dark') {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }

    if (persistCache) {
      try {
        localStorage.setItem(ACTIVE_THEME_CACHE_KEY, JSON.stringify(theme));
      } catch {}
    }
  }
}
