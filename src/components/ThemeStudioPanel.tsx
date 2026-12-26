import React, { useState, useEffect, useRef } from 'react';
import { CustomTheme, CustomThemeColors } from '../types';
import {
  ThemeService,
  DEFAULT_LIGHT_COLORS,
  DEFAULT_DARK_COLORS,
} from '../services/themeService';
import { ColorWheelPicker } from './ColorWheelPicker';
import { useSwipeNavigation } from '../hooks/useSwipeNavigation';
import {
  Eye,
  Save,
  Trash2,
  Check,
  RotateCcw,
  Palette,
  X,
  TrendingUp,
  TrendingDown,
  Sun,
  Moon,
  Plus,
  ShoppingBag,
  ArrowDownLeft,
  Sliders,
} from 'lucide-react';

interface ThemeStudioPanelProps {
  currentThemeMode: 'light' | 'dark' | 'system';
  activeCustomThemeId: string | null | undefined;
  onApplyCustomTheme: (theme: CustomTheme | null) => void;
  onClose?: () => void;
}

interface PresetPalette {
  id: string;
  name: string;
  baseMode: 'light' | 'dark';
  colors: CustomThemeColors;
}

const PRESET_PALETTES: PresetPalette[] = [
  {
    id: 'preset_gold',
    name: 'Sunshine Gold',
    baseMode: 'light',
    colors: {
      primaryAccent: '#F5B800',
      headerBg: '#FFFFFF',
      surfaceBg: '#F6F7F9',
      cardBg: '#FFFFFF',
      incomeColor: '#16A34A',
      expenseColor: '#DC2626',
    },
  },
  {
    id: 'preset_emerald',
    name: 'Emerald Mint',
    baseMode: 'light',
    colors: {
      primaryAccent: '#10B981',
      headerBg: '#FFFFFF',
      surfaceBg: '#F2FBF7',
      cardBg: '#FFFFFF',
      incomeColor: '#059669',
      expenseColor: '#E11D48',
    },
  },
  {
    id: 'preset_ocean',
    name: 'Ocean Blue',
    baseMode: 'light',
    colors: {
      primaryAccent: '#2563EB',
      headerBg: '#FFFFFF',
      surfaceBg: '#F4F7FC',
      cardBg: '#FFFFFF',
      incomeColor: '#0D9488',
      expenseColor: '#E11D48',
    },
  },
  {
    id: 'preset_violet',
    name: 'Royal Violet',
    baseMode: 'light',
    colors: {
      primaryAccent: '#7C3AED',
      headerBg: '#FFFFFF',
      surfaceBg: '#F7F5FC',
      cardBg: '#FFFFFF',
      incomeColor: '#16A34A',
      expenseColor: '#EF4444',
    },
  },
  {
    id: 'preset_midnight',
    name: 'Midnight Gold',
    baseMode: 'dark',
    colors: {
      primaryAccent: '#FBBF24',
      headerBg: '#161920',
      surfaceBg: '#0D0F14',
      cardBg: '#1A1D24',
      incomeColor: '#22C55E',
      expenseColor: '#F87171',
    },
  },
  {
    id: 'preset_obsidian',
    name: 'Obsidian Teal',
    baseMode: 'dark',
    colors: {
      primaryAccent: '#14B8A6',
      headerBg: '#111827',
      surfaceBg: '#090D16',
      cardBg: '#141B29',
      incomeColor: '#34D399',
      expenseColor: '#FB7185',
    },
  },
];

const COLOR_SLOTS: { key: keyof CustomThemeColors; label: string }[] = [
  { key: 'primaryAccent', label: 'Accent' },
  { key: 'headerBg', label: 'Header' },
  { key: 'surfaceBg', label: 'Page' },
  { key: 'cardBg', label: 'Card' },
  { key: 'incomeColor', label: 'Income' },
  { key: 'expenseColor', label: 'Expense' },
];

function getReadableText(hex: string): string {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return '#111827';
  const r = parseInt(clean.slice(0, 2), 16) / 255;
  const g = parseInt(clean.slice(2, 4), 16) / 255;
  const b = parseInt(clean.slice(4, 6), 16) / 255;
  const lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
  return lum < 0.52 ? '#FFFFFF' : '#111827';
}

export const ThemeStudioPanel: React.FC<ThemeStudioPanelProps> = ({
  currentThemeMode,
  activeCustomThemeId,
  onApplyCustomTheme,
  onClose,
}) => {
  const resolveBaseMode = (): 'light' | 'dark' => {
    if (currentThemeMode === 'dark') return 'dark';
    if (currentThemeMode === 'light') return 'light';
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  };

  const [savedThemes, setSavedThemes] = useState<CustomTheme[]>(() =>
    ThemeService.getSavedThemes()
  );
  const [baseMode, setBaseMode] = useState<'light' | 'dark'>(resolveBaseMode);
  const [draftColors, setDraftColors] = useState<CustomThemeColors>(() => {
    if (activeCustomThemeId) {
      const existing = ThemeService.getSavedThemes().find((t) => t.id === activeCustomThemeId);
      if (existing) return { ...existing.colors };
    }
    return resolveBaseMode() === 'dark' ? { ...DEFAULT_DARK_COLORS } : { ...DEFAULT_LIGHT_COLORS };
  });
  const [activeSlot, setActiveSlot] = useState<keyof CustomThemeColors>('primaryAccent');
  const [selectedPresetId, setSelectedPresetId] = useState<string | null>(null);
  const [previewTab, setPreviewTab] = useState<'home' | 'wallets' | 'ledger'>('home');
  const [themeName, setThemeName] = useState<string>('');
  const [statusMessage, setStatusMessage] = useState<{ text: string; type: 'ok' | 'err' } | null>(null);
  const [isLivePreview, setIsLivePreview] = useState<boolean>(false);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const previewShellRef = useRef<HTMLDivElement>(null);

  useSwipeNavigation(previewShellRef, {
    tabs: ['home', 'wallets', 'ledger'] as const,
    activeTab: previewTab,
    onSelectTab: (tab) => setPreviewTab(tab as 'home' | 'wallets' | 'ledger'),
    minSwipeDistance: 36,
    allowButtons: true,
    allowInsideDialog: true,
  });

  const restoreAppliedTheme = () => {
    const previous = activeCustomThemeId
      ? ThemeService.getSavedThemes().find((t) => t.id === activeCustomThemeId) || null
      : null;
    ThemeService.applyThemeVariables(previous, false);
    if (!previous) {
      const root = document.documentElement;
      if (currentThemeMode === 'dark') root.classList.add('dark');
      else if (currentThemeMode === 'light') root.classList.remove('dark');
      else {
        const prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
        root.classList.toggle('dark', prefersDark);
      }
    }
  };

  useEffect(() => {
    return () => {
      if (isLivePreview) restoreAppliedTheme();
    };
  }, [isLivePreview, activeCustomThemeId, currentThemeMode]);

  useEffect(() => {
    if (!isLivePreview) return;
    ThemeService.applyThemeVariables(
      {
        id: '__preview__',
        name: 'Preview',
        baseMode,
        colors: draftColors,
        createdAt: 0,
        updatedAt: 0,
      },
      false
    );
  }, [isLivePreview, baseMode, draftColors]);

  const handleToggleLivePreview = () => {
    if (isLivePreview) {
      restoreAppliedTheme();
      setIsLivePreview(false);
      setStatusMessage({ text: 'Preview ended — restored your saved theme.', type: 'ok' });
    } else {
      setIsLivePreview(true);
      setStatusMessage({ text: 'Live preview is active across the app. Not saved yet.', type: 'ok' });
    }
  };

  const handleSelectPreset = (preset: PresetPalette) => {
    setSelectedPresetId(preset.id);
    setBaseMode(preset.baseMode);
    setDraftColors({ ...preset.colors });
    setThemeName(preset.name);
    setStatusMessage({ text: `Loaded "${preset.name}" into preview.`, type: 'ok' });
  };

  const handleColorChange = (hex: string) => {
    setSelectedPresetId(null);
    setDraftColors((prev) => ({
      ...prev,
      [activeSlot]: hex,
    }));
  };

  const handleBaseModeChange = (mode: 'light' | 'dark') => {
    setSelectedPresetId(null);
    setBaseMode(mode);
    setDraftColors(mode === 'dark' ? { ...DEFAULT_DARK_COLORS } : { ...DEFAULT_LIGHT_COLORS });
  };

  const handleSaveTheme = () => {
    const trimmed = themeName.trim();
    if (!trimmed) {
      setStatusMessage({ text: 'Enter a name for your theme before saving.', type: 'err' });
      return;
    }

    const result = ThemeService.createOrAddTheme(trimmed, baseMode, draftColors);
    if (result.duplicate) {
      setStatusMessage({
        text: `A theme named "${trimmed}" already exists. Try a different name.`,
        type: 'err',
      });
      return;
    }

    setSavedThemes(result.themes);
    setThemeName('');
    setSelectedPresetId(null);
    setIsLivePreview(false);
    onApplyCustomTheme(result.created);
    setStatusMessage({ text: `Saved and applied "${result.created.name}".`, type: 'ok' });
  };

  const handleApplySaved = (theme: CustomTheme) => {
    setIsLivePreview(false);
    setSelectedPresetId(null);
    setBaseMode(theme.baseMode);
    setDraftColors({ ...theme.colors });
    onApplyCustomTheme(theme);
    setStatusMessage({ text: `Applied "${theme.name}".`, type: 'ok' });
  };

  const handleLoadIntoEditor = (theme: CustomTheme) => {
    setSelectedPresetId(null);
    setBaseMode(theme.baseMode);
    setDraftColors({ ...theme.colors });
    setThemeName(`${theme.name} Copy`);
    setStatusMessage({ text: `Loaded "${theme.name}" into the Color Studio.`, type: 'ok' });
  };

  const handleResetDefault = () => {
    setIsLivePreview(false);
    setSelectedPresetId(null);
    onApplyCustomTheme(null);
    const mode = resolveBaseMode();
    setBaseMode(mode);
    setDraftColors(mode === 'dark' ? { ...DEFAULT_DARK_COLORS } : { ...DEFAULT_LIGHT_COLORS });
    setStatusMessage({ text: 'Restored default RSS Money Manager theme.', type: 'ok' });
  };

  const handleDeleteTheme = (id: string) => {
    const updated = ThemeService.deleteTheme(id);
    setSavedThemes(updated);
    setConfirmDeleteId(null);
    if (activeCustomThemeId === id) {
      onApplyCustomTheme(null);
    }
    setStatusMessage({ text: 'Saved theme deleted.', type: 'ok' });
  };

  const isPreviewDark = baseMode === 'dark';
  const accentText = getReadableText(draftColors.primaryAccent);
  const previewBorder = isPreviewDark ? 'rgba(148,163,184,0.18)' : 'rgba(15,23,42,0.08)';
  const previewText = isPreviewDark ? '#F1F5F9' : '#0F172A';
  const previewMuted = isPreviewDark ? '#94A3B8' : '#64748B';

  return (
    <div
      data-no-swipe="true"
      className="bg-white dark:bg-slate-900 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-sm overflow-hidden"
    >
      {/* Header Bar */}
      <div className="px-5 py-4 border-b border-slate-100 dark:border-slate-800 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="w-9 h-9 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0">
            <Palette className="w-4.5 h-4.5" />
          </div>
          <div>
            <h3 className="text-sm font-bold text-slate-900 dark:text-slate-100">
              Theme Studio
            </h3>
            <p className="text-[11px] text-slate-500 dark:text-slate-400">
              Choose a curated palette or craft your own color scheme with live preview
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleResetDefault}
            className="flex items-center gap-1.5 px-3 min-h-[38px] rounded-xl text-xs font-semibold text-slate-600 dark:text-slate-300 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 transition-colors"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            <span>Reset</span>
          </button>
          {onClose && (
            <button
              type="button"
              onClick={() => {
                if (isLivePreview) handleToggleLivePreview();
                onClose();
              }}
              className="w-9 h-9 rounded-xl flex items-center justify-center text-slate-500 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
              aria-label="Close Theme Studio"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>
      </div>

      <div className="p-4 sm:p-5 space-y-6">
        {/* Feedback Banner */}
        {statusMessage && (
          <div
            className={`px-3.5 py-2.5 rounded-xl text-xs font-medium flex items-center justify-between border ${
              statusMessage.type === 'err'
                ? 'bg-rose-50 dark:bg-rose-950/40 text-rose-700 dark:text-rose-300 border-rose-200/70 dark:border-rose-900/60'
                : 'bg-emerald-50 dark:bg-emerald-950/30 text-emerald-700 dark:text-emerald-300 border-emerald-200/70 dark:border-emerald-900/60'
            }`}
          >
            <span>{statusMessage.text}</span>
            <button
              type="button"
              onClick={() => setStatusMessage(null)}
              className="ml-3 opacity-70 hover:opacity-100"
              aria-label="Dismiss message"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        )}

        {/* 1. Curated Preset Themes Gallery */}
        <section className="space-y-3">
          <div className="flex items-center justify-between">
            <h4 className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
              Curated Presets
            </h4>
            <span className="text-[11px] text-slate-500 dark:text-slate-400">
              Tap a preset to preview
            </span>
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
            {PRESET_PALETTES.map((preset) => {
              const isSelected = selectedPresetId === preset.id;
              return (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => handleSelectPreset(preset)}
                  className={`group text-left p-3 rounded-2xl border transition-all ${
                    isSelected
                      ? 'border-amber-500 bg-amber-50/50 dark:bg-amber-950/20 ring-1 ring-amber-400/50'
                      : 'border-slate-200 dark:border-slate-800 bg-slate-50/70 dark:bg-slate-800/40 hover:border-slate-300 dark:hover:border-slate-700'
                  }`}
                >
                  {/* Visual Swatch Strip */}
                  <div className="h-8 rounded-lg overflow-hidden flex border border-black/10 dark:border-white/10 mb-2.5">
                    <div className="flex-[2.2]" style={{ backgroundColor: preset.colors.primaryAccent }} />
                    <div className="flex-1" style={{ backgroundColor: preset.colors.cardBg }} />
                    <div className="flex-1" style={{ backgroundColor: preset.colors.surfaceBg }} />
                    <div className="flex-1" style={{ backgroundColor: preset.colors.incomeColor }} />
                  </div>
                  <div className="flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
                        {preset.name}
                      </div>
                      <div className="text-[10px] text-slate-500 dark:text-slate-400 capitalize">
                        {preset.baseMode} · {preset.colors.primaryAccent}
                      </div>
                    </div>
                    {isSelected && (
                      <span className="w-5 h-5 rounded-full bg-amber-500 text-slate-950 flex items-center justify-center shrink-0">
                        <Check className="w-3 h-3 stroke-[3]" />
                      </span>
                    )}
                  </div>
                </button>
              );
            })}
          </div>
        </section>

        {/* 2. Side-by-side Preview & Custom Color Studio */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 pt-2 border-t border-slate-100 dark:border-slate-800">
          {/* Left: Live Interactive App Preview */}
          <section className="lg:col-span-6 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h4 className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                Live Preview
              </h4>
              <div className="flex items-center gap-2">
                <div className="flex items-center p-0.5 bg-slate-100 dark:bg-slate-800 rounded-xl border border-slate-200 dark:border-slate-700 text-[11px] font-semibold">
                  <button
                    type="button"
                    onClick={() => handleBaseModeChange('light')}
                    className={`flex items-center gap-1 px-2.5 py-1 rounded-lg transition-colors ${
                      !isPreviewDark
                        ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-2xs'
                        : 'text-slate-500 dark:text-slate-400'
                    }`}
                  >
                    <Sun className="w-3 h-3" />
                    <span>Light</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => handleBaseModeChange('dark')}
                    className={`flex items-center gap-1 px-2.5 py-1 rounded-lg transition-colors ${
                      isPreviewDark
                        ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-2xs'
                        : 'text-slate-500 dark:text-slate-400'
                    }`}
                  >
                    <Moon className="w-3 h-3" />
                    <span>Dark</span>
                  </button>
                </div>

                <button
                  type="button"
                  onClick={handleToggleLivePreview}
                  className={`flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-[11px] font-bold transition-colors ${
                    isLivePreview
                      ? 'bg-rose-600 text-white hover:bg-rose-700'
                      : 'bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-900 hover:opacity-90'
                  }`}
                >
                  {isLivePreview ? <X className="w-3 h-3" /> : <Eye className="w-3 h-3" />}
                  <span>{isLivePreview ? 'Stop Preview' : 'Preview on App'}</span>
                </button>
              </div>
            </div>

            {/* Realistic Mini App Shell */}
            <div
              ref={previewShellRef}
              data-no-swipe="true"
              className="rounded-2xl overflow-hidden border transition-colors"
              style={{
                backgroundColor: draftColors.surfaceBg,
                borderColor: previewBorder,
                color: previewText,
              }}
            >
              {/* Mini Top Header */}
              <div
                className="px-4 py-3 border-b flex items-center justify-between"
                style={{ backgroundColor: draftColors.headerBg, borderColor: previewBorder }}
              >
                <div className="text-xs font-bold">RSS Money Manager</div>
                <div className="flex items-center gap-1 text-[10px] font-semibold" style={{ color: previewMuted }}>
                  <span>LKR</span>
                </div>
              </div>

              <div className="p-4 space-y-3">
                {/* Hero Balance Banner */}
                <div
                  className="p-4 rounded-2xl"
                  style={{ backgroundColor: draftColors.primaryAccent, color: accentText }}
                >
                  <div className="text-[10px] font-bold uppercase tracking-wider opacity-80">
                    {previewTab === 'wallets'
                      ? 'Consolidated Wallets'
                      : previewTab === 'ledger'
                      ? 'Ledger Balance'
                      : 'Total Balance'}
                  </div>
                  <div className="text-2xl font-extrabold tabular-nums mt-0.5">
                    Rs 124,500.00
                  </div>
                </div>

                {/* Income / Expense Metrics */}
                <div className="grid grid-cols-2 gap-2.5">
                  <div
                    className="p-3 rounded-xl border"
                    style={{ backgroundColor: draftColors.cardBg, borderColor: previewBorder }}
                  >
                    <div className="flex items-center gap-1 text-[10px] font-bold uppercase tracking-wider" style={{ color: previewMuted }}>
                      <TrendingUp className="w-3 h-3" style={{ color: draftColors.incomeColor }} />
                      <span>Income</span>
                    </div>
                    <div className="text-sm font-extrabold tabular-nums mt-1" style={{ color: draftColors.incomeColor }}>
                      +Rs 85,000
                    </div>
                  </div>
                  <div
                    className="p-3 rounded-xl border"
                    style={{ backgroundColor: draftColors.cardBg, borderColor: previewBorder }}
                  >
                    <div className="flex items-center gap-1 text-[10px] font-bold uppercase tracking-wider" style={{ color: previewMuted }}>
                      <TrendingDown className="w-3 h-3" style={{ color: draftColors.expenseColor }} />
                      <span>Expense</span>
                    </div>
                    <div className="text-sm font-extrabold tabular-nums mt-1" style={{ color: draftColors.expenseColor }}>
                      -Rs 32,400
                    </div>
                  </div>
                </div>

                {/* Sample Transactions */}
                <div className="space-y-2">
                  <div
                    className="p-3 rounded-xl border flex items-center justify-between"
                    style={{ backgroundColor: draftColors.cardBg, borderColor: previewBorder }}
                  >
                    <div className="flex items-center gap-2.5 min-w-0">
                      <div
                        className="w-8 h-8 rounded-full flex items-center justify-center shrink-0"
                        style={{ backgroundColor: `${draftColors.incomeColor}1F`, color: draftColors.incomeColor }}
                      >
                        <ArrowDownLeft className="w-4 h-4" />
                      </div>
                      <div className="min-w-0">
                        <div className="text-xs font-bold truncate">Monthly Salary</div>
                        <div className="text-[10px]" style={{ color: previewMuted }}>Income · Bank</div>
                      </div>
                    </div>
                    <span className="text-xs font-extrabold tabular-nums shrink-0" style={{ color: draftColors.incomeColor }}>
                      +85,000
                    </span>
                  </div>

                  <div
                    className="p-3 rounded-xl border flex items-center justify-between"
                    style={{ backgroundColor: draftColors.cardBg, borderColor: previewBorder }}
                  >
                    <div className="flex items-center gap-2.5 min-w-0">
                      <div
                        className="w-8 h-8 rounded-full flex items-center justify-center shrink-0"
                        style={{ backgroundColor: `${draftColors.expenseColor}1F`, color: draftColors.expenseColor }}
                      >
                        <ShoppingBag className="w-4 h-4" />
                      </div>
                      <div className="min-w-0">
                        <div className="text-xs font-bold truncate">Groceries Market</div>
                        <div className="text-[10px]" style={{ color: previewMuted }}>Expense · Cash</div>
                      </div>
                    </div>
                    <span className="text-xs font-extrabold tabular-nums shrink-0" style={{ color: draftColors.expenseColor }}>
                      -4,250
                    </span>
                  </div>
                </div>

                {/* Primary Button */}
                <button
                  type="button"
                  onClick={() => {}}
                  className="w-full py-2.5 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5"
                  style={{ backgroundColor: draftColors.primaryAccent, color: accentText }}
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>
                    {previewTab === 'wallets' ? 'Add Wallet' : previewTab === 'ledger' ? 'New Entry' : 'Quick Add Transaction'}
                  </span>
                </button>

                {/* Preview Tab Switcher */}
                <div
                  className="grid grid-cols-3 gap-1 p-1 rounded-xl border"
                  style={{ backgroundColor: draftColors.cardBg, borderColor: previewBorder }}
                >
                  {(['home', 'wallets', 'ledger'] as const).map((tab) => {
                    const active = previewTab === tab;
                    return (
                      <button
                        key={tab}
                        type="button"
                        onClick={() => setPreviewTab(tab)}
                        className="py-1.5 rounded-lg text-[11px] font-bold capitalize transition-colors"
                        style={{
                          backgroundColor: active ? `${draftColors.primaryAccent}22` : 'transparent',
                          color: active ? draftColors.primaryAccent : previewMuted,
                        }}
                      >
                        {tab}
                      </button>
                    );
                  })}
                </div>
              </div>
            </div>
          </section>

          {/* Right: Custom Color Studio */}
          <section className="lg:col-span-6 space-y-3.5">
            <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
              <Sliders className="w-3.5 h-3.5" />
              <span>Customize Colors</span>
            </div>

            <div className="grid grid-cols-3 gap-2">
              {COLOR_SLOTS.map((slot) => {
                const active = activeSlot === slot.key;
                return (
                  <button
                    key={slot.key}
                    type="button"
                    onClick={() => setActiveSlot(slot.key)}
                    className={`flex items-center gap-2 px-2.5 py-2 rounded-xl border text-left transition-all ${
                      active
                        ? 'border-amber-500 bg-amber-500/10 text-slate-900 dark:text-slate-100'
                        : 'border-slate-200 dark:border-slate-800 bg-slate-50/70 dark:bg-slate-800/40 text-slate-600 dark:text-slate-300 hover:border-slate-300 dark:hover:border-slate-700'
                    }`}
                  >
                    <span
                      className="w-5 h-5 rounded-md border border-black/15 dark:border-white/15 shrink-0"
                      style={{ backgroundColor: draftColors[slot.key] }}
                    />
                    <div className="min-w-0">
                      <div className="text-[11px] font-bold leading-tight truncate">{slot.label}</div>
                      <div className="text-[9px] font-mono opacity-65 truncate">
                        {draftColors[slot.key].toUpperCase()}
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            <div className="p-3.5 rounded-2xl border border-slate-200 dark:border-slate-800 bg-slate-50/70 dark:bg-slate-800/30">
              <ColorWheelPicker
                label={COLOR_SLOTS.find((s) => s.key === activeSlot)?.label || 'Color'}
                value={draftColors[activeSlot]}
                onChange={handleColorChange}
              />
            </div>

            {/* Save & Apply Bar */}
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5 pt-1">
              <input
                type="text"
                value={themeName}
                onChange={(e) => setThemeName(e.target.value)}
                placeholder="Name your theme (e.g. Emerald Gold)"
                maxLength={40}
                className="flex-1 min-h-[44px] px-3.5 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800 text-xs font-medium text-slate-900 dark:text-slate-100 placeholder:text-slate-400 focus:outline-hidden focus:ring-2 focus:ring-amber-400"
              />
              <button
                type="button"
                onClick={handleSaveTheme}
                className="min-h-[44px] px-5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs flex items-center justify-center gap-1.5 shrink-0"
              >
                <Save className="w-4 h-4" />
                <span>Save &amp; Apply</span>
              </button>
            </div>
          </section>
        </div>

        {/* 3. Saved Custom Themes */}
        {savedThemes.length > 0 && (
          <section className="space-y-3 pt-4 border-t border-slate-100 dark:border-slate-800">
            <h4 className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
              Saved Custom Themes ({savedThemes.length})
            </h4>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              {savedThemes.map((t) => {
                const isActive = activeCustomThemeId === t.id;
                const isConfirming = confirmDeleteId === t.id;
                return (
                  <div
                    key={t.id}
                    className={`p-3 rounded-2xl border flex flex-wrap items-center justify-between gap-2.5 ${
                      isActive
                        ? 'border-amber-500 bg-amber-50/40 dark:bg-amber-950/20'
                        : 'border-slate-200 dark:border-slate-800 bg-slate-50/60 dark:bg-slate-800/40'
                    }`}
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      <div className="flex -space-x-1.5 shrink-0">
                        <span
                          className="w-5 h-5 rounded-full border-2 border-white dark:border-slate-900"
                          style={{ backgroundColor: t.colors.primaryAccent }}
                        />
                        <span
                          className="w-5 h-5 rounded-full border-2 border-white dark:border-slate-900"
                          style={{ backgroundColor: t.colors.cardBg }}
                        />
                        <span
                          className="w-5 h-5 rounded-full border-2 border-white dark:border-slate-900"
                          style={{ backgroundColor: t.colors.incomeColor }}
                        />
                      </div>
                      <div className="min-w-0">
                        <div className="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
                          {t.name}
                        </div>
                        <div className="text-[10px] text-slate-500 dark:text-slate-400 capitalize">
                          {t.baseMode} base{isActive ? ' · Active' : ''}
                        </div>
                      </div>
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                      {isConfirming ? (
                        <>
                          <button
                            type="button"
                            onClick={() => handleDeleteTheme(t.id)}
                            className="px-2.5 py-1.5 bg-rose-600 hover:bg-rose-700 text-white font-bold rounded-lg text-[11px]"
                          >
                            Delete
                          </button>
                          <button
                            type="button"
                            onClick={() => setConfirmDeleteId(null)}
                            className="px-2.5 py-1.5 bg-slate-200 dark:bg-slate-700 text-slate-700 dark:text-slate-200 font-semibold rounded-lg text-[11px]"
                          >
                            Cancel
                          </button>
                        </>
                      ) : (
                        <>
                          <button
                            type="button"
                            onClick={() => handleLoadIntoEditor(t)}
                            className="px-2.5 py-1.5 bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 font-semibold rounded-lg text-[11px]"
                          >
                            Edit
                          </button>
                          <button
                            type="button"
                            onClick={() => handleApplySaved(t)}
                            className={`px-3 py-1.5 rounded-lg font-bold text-[11px] flex items-center gap-1 ${
                              isActive
                                ? 'bg-emerald-600 text-white'
                                : 'bg-amber-400 hover:bg-amber-300 text-slate-950'
                            }`}
                          >
                            {isActive && <Check className="w-3 h-3" />}
                            <span>{isActive ? 'Active' : 'Apply'}</span>
                          </button>
                          <button
                            type="button"
                            onClick={() => setConfirmDeleteId(t.id)}
                            className="p-1.5 text-slate-500 dark:text-slate-400 hover:text-rose-500 rounded-lg transition-colors"
                            aria-label={`Delete ${t.name}`}
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          </section>
        )}
      </div>
    </div>
  );
};
