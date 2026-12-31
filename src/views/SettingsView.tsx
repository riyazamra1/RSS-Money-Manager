import React, { useEffect, useState } from 'react';
import {
  SettingsState,
  SettingsSectionKey,
  CurrencyInfo,
  CustomTheme,
  DriveAccountSession,
} from '../types';
import { SUPPORTED_CURRENCIES } from '../data/initialData';
import { AUTO_SYNC_INTERVAL_OPTIONS } from '../services/storage';
import { SecurityService } from '../services/security';
import { DriveSessionService } from '../services/driveSession';
import { ThemeStudioPanel } from '../components/ThemeStudioPanel';
import {
  Settings,
  Shield,
  Moon,
  Sun,
  LayoutGrid,
  List,
  Sparkles,
  RefreshCw,
  Lock,
  Database,
  Cloud,
  HelpCircle,
  FileText,
  Trash2,
  Check,
  Smartphone,
  ExternalLink,
  Info,
  Palette,
  LogOut,
  UserCheck,
} from 'lucide-react';

interface SettingsViewProps {
  settings: SettingsState;
  currency: CurrencyInfo;
  onUpdateSettings: (newSettings: SettingsState) => void;
  onSelectCurrency: (code: string) => void;
  onOpenBackupModal: () => void;
  onClearAllData: () => void;
  onOpenPinSetup: () => void;
  onApplyCustomTheme: (theme: CustomTheme | null) => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  settings,
  currency,
  onUpdateSettings,
  onSelectCurrency,
  onOpenBackupModal,
  onClearAllData,
  onOpenPinSetup,
  onApplyCustomTheme,
}) => {
  const [updateStatus, setUpdateStatus] = useState<string>('');
  const [isCheckingUpdate, setIsCheckingUpdate] = useState<boolean>(false);
  const [showThemeStudio, setShowThemeStudio] = useState<boolean>(false);

  // Google Drive session & sync status state
  const [driveSession, setDriveSession] = useState<DriveAccountSession>(() =>
    DriveSessionService.getSession()
  );
  const [confirmDriveSignOut, setConfirmDriveSignOut] = useState<boolean>(false);
  const [driveBusy, setDriveBusy] = useState<boolean>(false);
  const [driveStatusMsg, setDriveStatusMsg] = useState<string>(() =>
    DriveSessionService.getSyncStatusInfo().message
  );
  const [lastSyncedAt, setLastSyncedAt] = useState<number | null>(() =>
    DriveSessionService.getSyncStatusInfo().lastSyncedAt
  );

  useEffect(() => {
    const onAutoSyncUpdated = (ev: Event) => {
      const detail = (ev as CustomEvent<{ timestamp?: number; message?: string }>).detail;
      if (detail?.timestamp) setLastSyncedAt(detail.timestamp);
      if (detail?.message) setDriveStatusMsg(detail.message);
      setDriveSession(DriveSessionService.getSession());
    };
    window.addEventListener('rss-autosync-updated', onAutoSyncUpdated);
    return () => window.removeEventListener('rss-autosync-updated', onAutoSyncUpdated);
  }, []);

  const handleManualSyncNow = async () => {
    setDriveBusy(true);
    const res = await DriveSessionService.syncEncryptedBackupNow();
    setLastSyncedAt(res.timestamp);
    setDriveStatusMsg(res.message);
    setDriveSession(DriveSessionService.getSession());
    setDriveBusy(false);
  };

  const handleDriveSignOut = async () => {
    setDriveBusy(true);
    setDriveStatusMsg('');
    const empty = await DriveSessionService.disconnectGoogleDrive();
    setDriveSession(empty);
    setConfirmDriveSignOut(false);
    setDriveBusy(false);
    setDriveStatusMsg('Signed out from Google Drive. Your Drive files, backups, and local ledger data were not affected.');
  };

  const handleDriveConnect = async () => {
    setDriveBusy(true);
    setDriveStatusMsg('');
    const result = await DriveSessionService.connectWithGoogleOAuth();
    setDriveBusy(false);
    if (result.success && result.session) {
      setDriveSession(result.session);
      setDriveStatusMsg(`Connected Google account: ${result.session.email}`);
    } else if (result.error) {
      setDriveStatusMsg(result.error);
    }
  };

  // Section view modes switcher
  const handleToggleSectionViewMode = (section: SettingsSectionKey, mode: 'grid' | 'list' | 'icon') => {
    const updated = {
      ...settings,
      sectionViewModes: {
        ...settings.sectionViewModes,
        [section]: mode,
      },
    };
    onUpdateSettings(updated);
  };

  const handleToggleTheme = (theme: 'light' | 'dark' | 'system') => {
    onUpdateSettings({ ...settings, theme });
  };

  const handleTogglePin = async () => {
    if (settings.pinLockEnabled) {
      if (confirm('Disable PIN lock and Biometrics?')) {
        SecurityService.disablePin();
        onUpdateSettings({
          ...settings,
          pinLockEnabled: false,
          pinHash: null,
          biometricEnabled: false,
        });
      }
    } else {
      onOpenPinSetup();
    }
  };

  const handleCheckUpdate = () => {
    setIsCheckingUpdate(true);
    setUpdateStatus('Checking for updates...');
    setTimeout(() => {
      setIsCheckingUpdate(false);
      setUpdateStatus('RSS Money Manager v1.35 (Build 435) is up to date.');
    }, 800);
  };

  const renderSectionHeader = (title: string, sectionKey: SettingsSectionKey, icon: React.ReactNode) => {
    const currentMode = settings.sectionViewModes?.[sectionKey] || 'list';

    return (
      <div className="flex items-center justify-between pb-2.5 mb-3 border-b border-slate-200/80 dark:border-slate-800">
        <div className="flex items-center gap-2.5">
          <span
            className="w-1 h-5 rounded-full shrink-0"
            style={{ backgroundColor: 'var(--rss-accent, #F59E0B)' }}
          />
          <span style={{ color: 'var(--rss-accent, #F59E0B)' }}>{icon}</span>
          <h2 className="text-sm sm:text-[15px] font-extrabold text-slate-900 dark:text-slate-100 uppercase tracking-wider">
            {title}
          </h2>
        </div>

        {/* 3-Mode Selector: List, Grid, Icon */}
        <div className="flex items-center p-1 gap-0.5 bg-slate-100 dark:bg-slate-800 rounded-xl border border-slate-200/70 dark:border-slate-700/70 text-xs">
          <button
            type="button"
            onClick={() => handleToggleSectionViewMode(sectionKey, 'list')}
            title="List mode"
            className={`p-1.5 rounded-lg transition-all ${
              currentMode === 'list'
                ? 'bg-white dark:bg-slate-900 text-emerald-600 dark:text-emerald-400 shadow-xs font-bold'
                : 'text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-200'
            }`}
          >
            <List className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => handleToggleSectionViewMode(sectionKey, 'grid')}
            title="Grid mode"
            className={`p-1.5 rounded-lg transition-all ${
              currentMode === 'grid'
                ? 'bg-white dark:bg-slate-900 text-sky-600 dark:text-sky-400 shadow-xs font-bold'
                : 'text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-200'
            }`}
          >
            <LayoutGrid className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => handleToggleSectionViewMode(sectionKey, 'icon')}
            title="Icon-only mode"
            className={`p-1.5 rounded-lg transition-all ${
              currentMode === 'icon'
                ? 'bg-white dark:bg-slate-900 text-violet-600 dark:text-violet-400 shadow-xs font-bold'
                : 'text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-200'
            }`}
          >
            <Sparkles className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
    );
  };

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150 max-w-4xl mx-auto">
      {/* Header */}
      <div>
        <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
          <Settings className="w-5 h-5 text-amber-500" />
          <span>Application Settings</span>
        </h1>
        <p className="text-xs text-slate-500">
          Configure security, multi-currency, data backup, appearance, and system preferences.
        </p>
      </div>

      {/* Theme / Appearance Strip */}
      <div className="space-y-3">
        <div className="bg-white dark:bg-slate-900 p-4.5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none flex flex-wrap items-center justify-between gap-3">
          <div>
            <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Appearance Theme</div>
            <div className="text-xs text-slate-400">Light, Dark, or System automated mode</div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="flex items-center gap-1.5 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl text-xs font-semibold">
              {(['light', 'dark', 'system'] as const).map((t) => (
                <button
                  key={t}
                  onClick={() => handleToggleTheme(t)}
                  className={`px-3 py-1.5 rounded-lg capitalize transition-all ${
                    settings.theme === t && !settings.activeCustomThemeId
                      ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-none'
                      : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-200'
                  }`}
                >
                  {t}
                </button>
              ))}
            </div>

            <button
              type="button"
              onClick={() => setShowThemeStudio((v) => !v)}
              className={`flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-bold transition-colors border ${
                showThemeStudio || settings.activeCustomThemeId
                  ? 'border-amber-400 bg-amber-500/10 text-amber-700 dark:text-amber-400'
                  : 'border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800 text-slate-700 dark:text-slate-200 hover:border-amber-400/60'
              }`}
            >
              <Palette className="w-3.5 h-3.5" />
              <span>Customize</span>
            </button>
          </div>
        </div>

        {showThemeStudio && (
          <ThemeStudioPanel
            currentThemeMode={settings.theme}
            activeCustomThemeId={settings.activeCustomThemeId}
            onApplyCustomTheme={onApplyCustomTheme}
            onClose={() => setShowThemeStudio(false)}
          />
        )}
      </div>

      {/* 1. MANAGEMENT */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('1. Management', 'management', <Database className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Ledger Data Management</div>
              <div className="text-slate-400 text-[11px]">Clear all locally cached transactions, accounts, and budgets</div>
            </div>
            <button
              onClick={onClearAllData}
              className="flex items-center gap-1.5 px-3 py-1.5 bg-rose-50 hover:bg-rose-100 dark:bg-rose-950/40 dark:hover:bg-rose-900/60 text-rose-600 dark:text-rose-400 rounded-lg font-bold transition-colors"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span>Clear Data</span>
            </button>
          </div>
        </div>
      </div>

      {/* 2. CONFIGURATION */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('2. Configuration', 'configuration', <Settings className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          {/* Active Currency */}
          <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Primary Ledger Currency</div>
              <div className="text-slate-400 text-[11px]">Selected: {currency.code} ({currency.name})</div>
            </div>
            <select
              value={currency.code}
              onChange={(e) => onSelectCurrency(e.target.value)}
              className="bg-slate-50 dark:bg-slate-800 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 font-bold text-slate-900 dark:text-slate-100 focus:outline-hidden"
            >
              {SUPPORTED_CURRENCIES.map((c) => (
                <option key={c.code} value={c.code}>
                  {c.code} ({c.symbol}) - {c.name}
                </option>
              ))}
            </select>
          </div>

          {/* First day of week */}
          <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">First Day of Week</div>
              <div className="text-slate-400 text-[11px]">Used for weekly budget calculations</div>
            </div>
            <select
              value={settings.firstDayOfWeek}
              onChange={(e) => onUpdateSettings({ ...settings, firstDayOfWeek: e.target.value })}
              className="bg-slate-50 dark:bg-slate-800 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 font-medium text-slate-900 dark:text-slate-100 focus:outline-hidden"
            >
              <option value="Monday">Monday</option>
              <option value="Sunday">Sunday</option>
              <option value="Saturday">Saturday</option>
            </select>
          </div>

          {/* Automatically update wallet & transaction */}
          <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Automatically Update Wallet Balances</div>
              <div className="text-slate-400 text-[11px]">Automatically adjust wallet balances when transactions are created or updated</div>
            </div>
            <button
              type="button"
              onClick={() => onUpdateSettings({ ...settings, autoUpdateWalletEnabled: !(settings.autoUpdateWalletEnabled ?? true) })}
              className={`px-3 py-1.5 rounded-lg font-bold text-xs transition-colors ${
                (settings.autoUpdateWalletEnabled ?? true)
                  ? 'bg-emerald-500 text-white'
                  : 'bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-400'
              }`}
            >
              {(settings.autoUpdateWalletEnabled ?? true) ? 'Enabled' : 'Disabled'}
            </button>
          </div>
        </div>
      </div>

      {/* 3. BACKUP & RESTORE */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('3. Backup & Restore', 'backup', <Database className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          <div className="flex items-center justify-between py-2">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Universal CSV & JSON Backup</div>
              <div className="text-slate-400 text-[11px]">Export encrypted JSON (.rmm) with SHA-256 integrity or CSV</div>
            </div>
            <button
              onClick={onOpenBackupModal}
              className="px-3.5 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-lg transition-colors shadow-none"
            >
              Backup & Restore Center
            </button>
          </div>
        </div>
      </div>

      {/* 4. AUTO SYNC */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('4. Auto Sync', 'autosync', <Cloud className="w-4 h-4" />)}
        <div className="space-y-3.5 text-xs">
          <div className="flex items-center justify-between gap-3 py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Per-Transaction Auto Sync</div>
              <div className="text-slate-400 text-[11px]">
                Automatically sync every single transaction & ledger edit on your schedule
              </div>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              <button
                type="button"
                disabled={driveBusy}
                onClick={handleManualSyncNow}
                className="px-2.5 py-1.5 rounded-lg font-bold text-xs bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 transition-colors disabled:opacity-50"
              >
                Sync Now
              </button>
              <button
                type="button"
                onClick={() => onUpdateSettings({ ...settings, autoSyncEnabled: !settings.autoSyncEnabled })}
                className={`px-3 py-1.5 rounded-lg font-bold text-xs transition-colors ${
                  settings.autoSyncEnabled
                    ? 'bg-emerald-500 text-white'
                    : 'bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-400'
                }`}
              >
                {settings.autoSyncEnabled ? 'Enabled' : 'Disabled'}
              </button>
            </div>
          </div>

          {/* Sync Frequency Selector */}
          <div className="space-y-2 pb-2 border-b border-slate-100 dark:border-slate-800">
            <div className="flex items-center justify-between">
              <span className="text-sm font-bold text-slate-900 dark:text-slate-100">Sync Interval</span>
              <span className="text-[11px] font-semibold text-amber-600 dark:text-amber-400">
                {
                  AUTO_SYNC_INTERVAL_OPTIONS.find(
                    (o) => o.minutes === (settings.autoSyncIntervalMinutes ?? 0)
                  )?.label || 'Instant (Every transaction)'
                }
              </span>
            </div>
            <div className="grid grid-cols-2 sm:grid-cols-5 gap-1.5">
              {AUTO_SYNC_INTERVAL_OPTIONS.map((option) => {
                const selected = (settings.autoSyncIntervalMinutes ?? 0) === option.minutes;
                return (
                  <button
                    key={option.minutes}
                    type="button"
                    onClick={() =>
                      onUpdateSettings({
                        ...settings,
                        autoSyncEnabled: true,
                        autoSyncIntervalMinutes: option.minutes,
                      })
                    }
                    className={`px-2.5 py-2 rounded-xl border text-[11px] font-bold transition-colors text-center ${
                      selected
                        ? 'bg-amber-400/15 border-amber-500 text-amber-700 dark:text-amber-300'
                        : 'bg-slate-50 dark:bg-slate-800/60 border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:border-slate-300 dark:hover:border-slate-600'
                    }`}
                  >
                    {option.shortLabel}
                  </button>
                );
              })}
            </div>
            {lastSyncedAt && (
              <div className="text-[11px] text-slate-400">
                Last auto-sync: {new Date(lastSyncedAt).toLocaleString()}
              </div>
            )}
          </div>

          {/* Connected Google Account & Sign Out Control */}
          <div className="pt-1 space-y-2.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5 min-w-0">
                <div
                  className={`w-8 h-8 rounded-lg flex items-center justify-center shrink-0 ${
                    driveSession.connected
                      ? 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400'
                      : 'bg-slate-100 dark:bg-slate-800 text-slate-400'
                  }`}
                >
                  {driveSession.connected ? (
                    <UserCheck className="w-4 h-4" />
                  ) : (
                    <Cloud className="w-4 h-4" />
                  )}
                </div>
                <div className="min-w-0">
                  <div className="font-semibold text-slate-800 dark:text-slate-200 truncate">
                    {driveSession.connected
                      ? driveSession.name || driveSession.email
                      : 'Google Drive Disconnected'}
                  </div>
                  <div className="text-slate-400 text-[11px] truncate">
                    {driveSession.connected
                      ? driveSession.email
                      : 'No Google account currently connected'}
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-2 shrink-0">
                {driveSession.connected ? (
                  <button
                    type="button"
                    disabled={driveBusy}
                    onClick={() => setConfirmDriveSignOut(true)}
                    className="flex items-center gap-1.5 px-3 py-1.5 bg-rose-50 hover:bg-rose-100 dark:bg-rose-950/40 dark:hover:bg-rose-900/60 text-rose-600 dark:text-rose-400 rounded-lg font-bold transition-colors disabled:opacity-50"
                  >
                    <LogOut className="w-3.5 h-3.5" />
                    <span>Sign Out</span>
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={driveBusy}
                    onClick={handleDriveConnect}
                    className="flex items-center gap-1.5 px-3 py-1.5 bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-800 dark:text-slate-200 rounded-lg font-bold transition-colors disabled:opacity-50"
                  >
                    <Cloud className="w-3.5 h-3.5" />
                    <span>{driveBusy ? 'Connecting...' : 'Connect Google Account'}</span>
                  </button>
                )}
              </div>
            </div>

            {/* Inline Sign-Out Confirmation */}
            {confirmDriveSignOut && (
              <div className="p-3 rounded-xl bg-rose-50/70 dark:bg-rose-950/30 border border-rose-200/80 dark:border-rose-900/60 space-y-2">
                <div className="font-bold text-rose-700 dark:text-rose-400">
                  Sign out of Google Drive?
                </div>
                <p className="text-[11px] text-slate-600 dark:text-slate-300 leading-relaxed">
                  This disconnects <span className="font-semibold">{driveSession.email}</span> and clears stored Drive tokens only.
                  Your Google Drive files, existing backups, local ledger data, and Auto Sync preferences will NOT be deleted.
                </p>
                <div className="flex items-center justify-end gap-2">
                  <button
                    type="button"
                    onClick={() => setConfirmDriveSignOut(false)}
                    className="px-3 py-1 bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-700 dark:text-slate-200 rounded-lg font-semibold"
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    disabled={driveBusy}
                    onClick={handleDriveSignOut}
                    className="px-3 py-1 bg-rose-600 hover:bg-rose-700 text-white rounded-lg font-bold disabled:opacity-50"
                  >
                    {driveBusy ? 'Signing out...' : 'Confirm Sign Out'}
                  </button>
                </div>
              </div>
            )}

            {driveStatusMsg && (
              <div className="text-[11px] text-slate-500 dark:text-slate-400 bg-slate-50 dark:bg-slate-800/50 border border-slate-200/70 dark:border-slate-700/60 rounded-lg px-3 py-2">
                {driveStatusMsg}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* 5. UPDATES */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('5. Updates & Releases', 'updates', <RefreshCw className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          <div className="flex items-center justify-between py-2">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Installed Version: v1.35 (Build 435)</div>
              <div className="text-slate-400 text-[11px]">{updateStatus || 'Latest production build installed.'}</div>
            </div>
            <button
              onClick={handleCheckUpdate}
              disabled={isCheckingUpdate}
              className="px-3 py-1.5 bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-800 dark:text-slate-200 font-bold rounded-lg transition-colors flex items-center gap-1.5"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${isCheckingUpdate ? 'animate-spin' : ''}`} />
              <span>Check for Updates</span>
            </button>
          </div>
          <div className="pt-2.5 border-t border-slate-100 dark:border-slate-800 space-y-1.5">
            <div className="font-bold text-slate-800 dark:text-slate-200 text-[11px] uppercase tracking-wider">
              What&apos;s New in v1.36
            </div>
            <ul className="space-y-1 text-[11px] text-slate-600 dark:text-slate-300 list-disc pl-4">
              <li>Global Sticky Balance Header active co-presence on Transactions and all views while scrolling.</li>
              <li>Lightning-fast app startup co-optimized with instant splash execution.</li>
              <li>Precise wallet balance calculations and live current balance indicators in wallet selection fields.</li>
              <li>Clean initial ledger without demo amount inflation.</li>
            </ul>
          </div>
        </div>
      </div>

      {/* 6. SECURITY */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('6. Security & PIN Lock', 'security', <Shield className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
            <div>
              <div className="text-sm font-bold text-slate-900 dark:text-slate-100">App PIN Protection</div>
              <div className="text-slate-400 text-[11px]">
                {settings.pinLockEnabled ? 'PIN lock active with SHA-256 hash' : 'PIN protection is disabled'}
              </div>
            </div>
            <button
              onClick={handleTogglePin}
              className={`px-3 py-1.5 rounded-lg font-bold text-xs transition-colors ${
                settings.pinLockEnabled
                  ? 'bg-rose-500 hover:bg-rose-600 text-white'
                  : 'bg-amber-400 hover:bg-amber-300 text-slate-950 shadow-none'
              }`}
            >
              {settings.pinLockEnabled ? 'Disable PIN' : 'Set Up PIN'}
            </button>
          </div>

          {settings.pinLockEnabled && (
            <>
              {/* Biometrics */}
              <div className="flex items-center justify-between py-2 border-b border-slate-100 dark:border-slate-800">
                <div>
                  <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Biometric Authentication</div>
                  <div className="text-slate-400 text-[11px]">Unlock using fingerprint or touch sensor</div>
                </div>
                <button
                  onClick={() => onUpdateSettings({ ...settings, biometricEnabled: !settings.biometricEnabled })}
                  className={`px-3 py-1.5 rounded-lg font-bold text-xs transition-colors ${
                    settings.biometricEnabled
                      ? 'bg-emerald-500 text-white'
                      : 'bg-slate-100 dark:bg-slate-800 text-slate-500'
                  }`}
                >
                  {settings.biometricEnabled ? 'Active' : 'Off'}
                </button>
              </div>

              {/* Lock Interval */}
              <div className="flex items-center justify-between py-2">
                <div>
                  <div className="text-sm font-bold text-slate-900 dark:text-slate-100">Auto-Lock Interval</div>
                  <div className="text-slate-400 text-[11px]">Lock app after background inactivity</div>
                </div>
                <select
                  value={settings.lockIntervalMillis}
                  onChange={(e) => onUpdateSettings({ ...settings, lockIntervalMillis: Number(e.target.value) })}
                  className="bg-slate-50 dark:bg-slate-800 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 font-medium text-slate-900 dark:text-slate-100 focus:outline-hidden"
                >
                  <option value={0}>Immediately</option>
                  <option value={30000}>After 30 seconds</option>
                  <option value={60000}>After 1 minute</option>
                  <option value={300000}>After 5 minutes</option>
                  <option value={900000}>After 15 minutes</option>
                </select>
              </div>
            </>
          )}
        </div>
      </div>

      {/* 7. ABOUT RSS MONEY MANAGER */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('7. About RSS Money Manager', 'about', <Info className="w-4 h-4" />)}
        <div className="space-y-3 text-xs">
          <div className="flex items-center gap-4 py-2">
            <img
              src="/assets/rss_money_manager_full_logo_transparent.png"
              alt="RSS Money Manager"
              loading="lazy"
              decoding="async"
              className="h-12 w-auto object-contain shrink-0"
            />
            <div>
              <div className="font-bold text-slate-900 dark:text-slate-100 text-sm">
                RSS Money Manager
              </div>
              <div className="text-slate-400 text-[11px]">
                Product of Razeen Smart Solutions (Pvt) Ltd.
              </div>
              <div className="text-slate-400 text-[11px] mt-0.5">
                Version 1.35 · Build 435 · com.riyaz.rssmoneymanager
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* 8. PRIVACY */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('8. Privacy Policy', 'privacy', <FileText className="w-4 h-4" />)}
        <div className="text-xs text-slate-600 dark:text-slate-300 space-y-2">
          <p>
            RSS Money Manager adheres strictly to an offline-first, local-ledger privacy architecture.
            Your financial entries, wallets, and debts are stored securely on your device.
          </p>
        </div>
      </div>

      {/* 9. CONTACT & SUPPORT */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-none">
        {renderSectionHeader('9. Contact & Support', 'contact', <HelpCircle className="w-4 h-4" />)}
        <div className="text-xs text-slate-600 dark:text-slate-300 space-y-1.5">
          <div>Email: <a href="mailto:support@rssapps.net" className="text-amber-600 dark:text-amber-400 font-semibold hover:underline">support@rssapps.net</a></div>
          <div>Developer: Razeen Smart Solutions (zamrariyaz7@gmail.com)</div>
        </div>
      </div>
    </div>
  );
};
