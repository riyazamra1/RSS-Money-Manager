import React, { useState, useEffect } from 'react';
import { CustomTheme, CustomThemeColors } from '../types';
import {
  ThemeService,
  DEFAULT_LIGHT_COLORS,
  DEFAULT_DARK_COLORS,
} from '../services/themeService';
import { ColorWheelPicker } from './ColorWheelPicker';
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
  Wallet as WalletIcon,
} from 'lucide-react';

interface ThemeStudioPanelProps {
  currentThemeMode: 'light' | 'dark' | 'system';
  activeCustomThemeId: string | null | undefined;
  onApplyCustomTheme: (theme: CustomTheme | null) => void;
  onClose?: () => void;
}

const COLOR_SLOTS: { key: keyof CustomThemeColors; label: string }[] = [
  { key: 'primaryAccent', label: 'Primary Accent' },
  { key: 'headerBg', label: 'Header Background' },
  { key: 'surfaceBg', label: 'Page Background' },
  { key: 'cardBg', label: 'Card Background' },
  { key: 'incomeColor', label: 'Income Color' },
  { key: 'expenseColor', label: 'Expense Color' },
];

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
  const [themeName, setThemeName] = useState<string>('');
  const [statusMessage, setStatusMessage] = useState<{ text: string; type: 'ok' | 'err' } | null>(null);
  const [isLivePreview, setIsLivePreview] = useState<boolean>(false);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);

  // Restore saved active theme on unmount if user left live preview enabled without applying
  useEffect(() => {
    return () => {
      if (isLivePreview) {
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
      }
    };
  }, [isLivePreview, activeCustomThemeId, currentThemeMode]);

  // Apply live preview variables immediately when enabled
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
      // Cancel live preview and restore previously applied theme
      const previous = activeCustomThemeId
        ? savedThemes.find((t) => t.id === activeCustomThemeId) || null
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
      setIsLivePreview(false);
      setStatusMessage({ text: 'Preview cancelled — restored previously applied theme.', type: 'ok' });
    } else {
      setIsLivePreview(true);
      setStatusMessage({ text: 'Live preview active. Changes are not saved yet.', type: 'ok' });
    }
  };

  const handleColorChange = (hex: string) => {
    setDraftColors((prev) => ({
      ...prev,
      [activeSlot]: hex,
    }));
  };

  const handleBaseModeChange = (mode: 'light' | 'dark') => {
    setBaseMode(mode);
    setDraftColors(mode === 'dark' ? { ...DEFAULT_DARK_COLORS } : { ...DEFAULT_LIGHT_COLORS });
  };

  const handleSaveTheme = () => {
    const trimmed = themeName.trim();
    if (!trimmed) {
      setStatusMessage({ text: 'Please enter a name for your custom theme.', type: 'err' });
      return;
    }

    const result = ThemeService.createOrAddTheme(trimmed, baseMode, draftColors);
    if (result.duplicate) {
      setStatusMessage({
        text: `A theme named "${trimmed}" already exists. Choose a different name to avoid overwriting it.`,
        type: 'err',
      });
      return;
    }

    setSavedThemes(result.themes);
    setThemeName('');
    setIsLivePreview(false);
    onApplyCustomTheme(result.created);
    setStatusMessage({ text: `Saved and applied "${result.created.name}".`, type: 'ok' });
  };

  const handleApplySaved = (theme: CustomTheme) => {
    setIsLivePreview(false);
    setBaseMode(theme.baseMode);
    setDraftColors({ ...theme.colors });
    onApplyCustomTheme(theme);
    setStatusMessage({ text: `Applied "${theme.name}".`, type: 'ok' });
  };

  const handleLoadIntoEditor = (theme: CustomTheme) => {
    setBaseMode(theme.baseMode);
    setDraftColors({ ...theme.colors });
    setThemeName(`${theme.name} Copy`);
    setStatusMessage({ text: `Loaded "${theme.name}" into editor for customization.`, type: 'ok' });
  };

  const handleResetDefault = () => {
    setIsLivePreview(false);
    onApplyCustomTheme(null);
    setDraftColors(resolveBaseMode() === 'dark' ? { ...DEFAULT_DARK_COLORS } : { ...DEFAULT_LIGHT_COLORS });
    setStatusMessage({ text: 'Restored default RSS Money Manager theme.', type: 'ok' });
  };

  const handleDeleteTheme = (id: string) => {
    const updated = ThemeService.deleteTheme(id);
    setSavedThemes(updated);
    setConfirmDeleteId(null);
    if (activeCustomThemeId === id) {
      onApplyCustomTheme(null);
    }
    setStatusMessage({ text: 'Custom theme deleted.', type: 'ok' });
  };

  const isPreviewDark = baseMode === 'dark';

  return (
    <div
      data-no-swipe="true"
      className="bg-white dark:bg-slate-900 p-4 sm:p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4"
    >
      {/* Header */}
      <div className="flex items-center justify-between pb-2 border-b border-slate-100 dark:border-slate-800">
        <div className="flex items-center gap-2">
          <Palette className="w-4 h-4 text-amber-500" />
          <h3 className="text-xs font-bold text-slate-800 dark:text-slate-200 uppercase tracking-wider">
            Theme Studio · Preview &amp; Custom Colors
          </h3>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleResetDefault}
            className="flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-semibold text-slate-500 hover:text-slate-800 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
            title="Restore default RSS theme"
          >
            <RotateCcw className="w-3 h-3" />
            <span>Default</span>
          </button>
          {onClose && (
            <button
              type="button"
              onClick={() => {
                if (isLivePreview) handleToggleLivePreview();
                onClose();
              }}
              className="p-1 text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 rounded-lg"
              aria-label="Close Theme Studio"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>
      </div>

      {/* Status Banner */}
      {statusMessage && (
        <div
          className={`px-3 py-2 rounded-xl text-xs font-medium flex items-center justify-between ${
            statusMessage.type === 'err'
              ? 'bg-rose-50 dark:bg-rose-950/40 text-rose-600 dark:text-rose-400 border border-rose-200/70 dark:border-rose-800/60'
              : 'bg-emerald-50 dark:bg-emerald-950/30 text-emerald-700 dark:text-emerald-400 border border-emerald-200/70 dark:border-emerald-800/50'
          }`}
        >
          <span>{statusMessage.text}</span>
          <button
            type="button"
            onClick={() => setStatusMessage(null)}
            className="ml-2 opacity-70 hover:opacity-100"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* A. Realistic Theme Preview Mode */}
      <div className="space-y-2">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="text-[11px] font-bold text-slate-600 dark:text-slate-300 uppercase tracking-wider">
            Live Interface Preview
          </div>
          <div className="flex items-center gap-1.5">
            <div className="flex items-center p-0.5 bg-slate-100 dark:bg-slate-800 rounded-lg text-[11px] font-semibold">
              {(['light', 'dark'] as const).map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => handleBaseModeChange(m)}
                  className={`px-2.5 py-1 rounded-md capitalize transition-all ${
                    baseMode === m
                      ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-2xs'
                      : 'text-slate-500'
                  }`}
                >
                  {m}
                </button>
              ))}
            </div>

            <button
              type="button"
              onClick={handleToggleLivePreview}
              className={`flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-bold transition-colors ${
                isLivePreview
                  ? 'bg-rose-500 text-white hover:bg-rose-600'
                  : 'bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-200 hover:bg-slate-200 dark:hover:bg-slate-700'
              }`}
            >
              {isLivePreview ? (
                <>
                  <X className="w-3 h-3" />
                  <span>Cancel Preview</span>
                </>
              ) : (
                <>
                  <Eye className="w-3 h-3" />
                  <span>Preview on App</span>
                </>
              )}
            </button>
          </div>
        </div>

        {/* Realistic Mini-App Preview Card */}
        <div
          className="rounded-xl border border-slate-200 dark:border-slate-700 overflow-hidden shadow-inner transition-colors"
          style={{
            backgroundColor: draftColors.surfaceBg,
            color: isPreviewDark ? '#F1F5F9' : '#0F172A',
          }}
        >
          {/* Preview Sticky Header */}
          <div
            className="px-3.5 py-2 border-b flex items-center justify-between"
            style={{
              backgroundColor: draftColors.headerBg,
              borderColor: isPreviewDark ? 'rgba(148,163,184,0.18)' : 'rgba(15,23,42,0.08)',
            }}
          >
            <div className="flex items-center gap-2">
              <div
                className="w-5 h-5 rounded-md flex items-center justify-center"
                style={{ backgroundColor: `${draftColors.primaryAccent}22`, color: draftColors.primaryAccent }}
              >
                <WalletIcon className="w-3 h-3" />
              </div>
              <span className="text-xs font-extrabold tabular-nums">Rs 124,500.00</span>
            </div>
            <div className="flex items-center gap-3 text-[10px] font-bold tabular-nums">
              <span className="flex items-center gap-0.5" style={{ color: draftColors.incomeColor }}>
                <TrendingUp className="w-3 h-3" /> +85,000
              </span>
              <span className="flex items-center gap-0.5" style={{ color: draftColors.expenseColor }}>
                <TrendingDown className="w-3 h-3" /> -32,400
              </span>
            </div>
          </div>

          {/* Preview Body */}
          <div className="p-3 grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            <div
              className="p-2.5 rounded-xl border flex items-center justify-between"
              style={{
                backgroundColor: draftColors.cardBg,
                borderColor: isPreviewDark ? 'rgba(148,163,184,0.18)' : 'rgba(15,23,42,0.08)',
              }}
            >
              <div>
                <div className="text-[10px] opacity-60">Monthly Salary</div>
                <div className="text-xs font-bold">Income · Bank</div>
              </div>
              <span className="text-xs font-extrabold tabular-nums" style={{ color: draftColors.incomeColor }}>
                +Rs 85,000
              </span>
            </div>

            <div
              className="p-2.5 rounded-xl border flex items-center justify-between"
              style={{
                backgroundColor: draftColors.cardBg,
                borderColor: isPreviewDark ? 'rgba(148,163,184,0.18)' : 'rgba(15,23,42,0.08)',
              }}
            >
              <div>
                <div className="text-[10px] opacity-60">Groceries Market</div>
                <div className="text-xs font-bold">Expense · Cash</div>
              </div>
              <span className="text-xs font-extrabold tabular-nums" style={{ color: draftColors.expenseColor }}>
                -Rs 4,250
              </span>
            </div>
          </div>

          <div className="px-3 pb-3 flex items-center justify-between text-[10px]">
            <span className="opacity-60">
              {isLivePreview ? 'Previewing live — not saved' : 'Preview only — tap Save to apply'}
            </span>
            <span
              className="px-2.5 py-1 rounded-lg font-bold text-slate-950"
              style={{ backgroundColor: draftColors.primaryAccent }}
            >
              + Add Entry
            </span>
          </div>
        </div>
      </div>

      {/* B. Color Slot Selector + Interactive Color Wheel Picker */}
      <div className="space-y-2.5">
        <div className="grid grid-cols-2 sm:grid-cols-3 gap-1.5">
          {COLOR_SLOTS.map((slot) => {
            const active = activeSlot === slot.key;
            return (
              <button
                key={slot.key}
                type="button"
                onClick={() => setActiveSlot(slot.key)}
                className={`flex items-center gap-2 px-2.5 py-2 rounded-xl border text-left text-[11px] font-semibold transition-all ${
                  active
                    ? 'border-amber-500 bg-amber-500/10 text-slate-900 dark:text-slate-100'
                    : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-400 hover:border-slate-300 dark:hover:border-slate-600'
                }`}
              >
                <span
                  className="w-4 h-4 rounded-md border border-slate-300 dark:border-slate-600 shrink-0"
                  style={{ backgroundColor: draftColors[slot.key] }}
                />
                <span className="truncate">{slot.label}</span>
              </button>
            );
          })}
        </div>

        <ColorWheelPicker
          label={COLOR_SLOTS.find((s) => s.key === activeSlot)?.label || 'Color'}
          value={draftColors[activeSlot]}
          onChange={handleColorChange}
        />
      </div>

      {/* C. Save Theme Option */}
      <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2 pt-2 border-t border-slate-100 dark:border-slate-800">
        <input
          type="text"
          value={themeName}
          onChange={(e) => setThemeName(e.target.value)}
          placeholder="Custom theme name (e.g. Emerald Gold)"
          maxLength={40}
          className="flex-1 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800 text-xs font-medium text-slate-900 dark:text-slate-100 focus:outline-hidden focus:ring-2 focus:ring-amber-400"
        />
        <button
          type="button"
          onClick={handleSaveTheme}
          className="flex items-center justify-center gap-1.5 px-4 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs shrink-0"
        >
          <Save className="w-3.5 h-3.5" />
          <span>Save &amp; Apply Theme</span>
        </button>
      </div>

      {/* Saved Custom Themes List */}
      {savedThemes.length > 0 && (
        <div className="space-y-2 pt-2 border-t border-slate-100 dark:border-slate-800">
          <div className="text-[11px] font-bold text-slate-600 dark:text-slate-300 uppercase tracking-wider">
            Saved Custom Themes ({savedThemes.length})
          </div>
          <div className="space-y-2">
            {savedThemes.map((t) => {
              const isActive = activeCustomThemeId === t.id;
              const isConfirming = confirmDeleteId === t.id;
              return (
                <div
                  key={t.id}
                  className={`flex flex-wrap items-center justify-between gap-2 p-2.5 rounded-xl border text-xs ${
                    isActive
                      ? 'border-amber-400 bg-amber-50/50 dark:bg-amber-950/20'
                      : 'border-slate-200 dark:border-slate-800 bg-slate-50/60 dark:bg-slate-800/40'
                  }`}
                >
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div className="flex -space-x-1 shrink-0">
                      <span
                        className="w-4 h-4 rounded-full border border-white dark:border-slate-900"
                        style={{ backgroundColor: t.colors.primaryAccent }}
                      />
                      <span
                        className="w-4 h-4 rounded-full border border-white dark:border-slate-900"
                        style={{ backgroundColor: t.colors.headerBg }}
                      />
                      <span
                        className="w-4 h-4 rounded-full border border-white dark:border-slate-900"
                        style={{ backgroundColor: t.colors.incomeColor }}
                      />
                    </div>
                    <div className="min-w-0">
                      <div className="font-bold text-slate-900 dark:text-slate-100 truncate">
                        {t.name}
                      </div>
                      <div className="text-[10px] text-slate-400 capitalize">
                        {t.baseMode} base
                        {isActive ? ' · Active' : ''}
                      </div>
                    </div>
                  </div>

                  <div className="flex items-center gap-1.5 shrink-0">
                    {isConfirming ? (
                      <>
                        <button
                          type="button"
                          onClick={() => handleDeleteTheme(t.id)}
                          className="px-2 py-1 bg-rose-500 hover:bg-rose-600 text-white font-bold rounded-lg text-[11px]"
                        >
                          Confirm Delete
                        </button>
                        <button
                          type="button"
                          onClick={() => setConfirmDeleteId(null)}
                          className="px-2 py-1 bg-slate-200 dark:bg-slate-700 text-slate-700 dark:text-slate-200 font-semibold rounded-lg text-[11px]"
                        >
                          Cancel
                        </button>
                      </>
                    ) : (
                      <>
                        <button
                          type="button"
                          onClick={() => handleLoadIntoEditor(t)}
                          className="px-2 py-1 bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 font-semibold rounded-lg text-[11px]"
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          onClick={() => handleApplySaved(t)}
                          className={`px-2.5 py-1 rounded-lg font-bold text-[11px] flex items-center gap-1 ${
                            isActive
                              ? 'bg-emerald-500 text-white'
                              : 'bg-amber-400 hover:bg-amber-300 text-slate-950'
                          }`}
                        >
                          {isActive && <Check className="w-3 h-3" />}
                          <span>{isActive ? 'Active' : 'Apply'}</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => setConfirmDeleteId(t.id)}
                          className="p-1 text-slate-400 hover:text-rose-500 rounded-lg transition-colors"
                          title="Delete saved theme"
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
        </div>
      )}
    </div>
  );
};
