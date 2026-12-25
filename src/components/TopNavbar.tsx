import React from 'react';
import { CurrencyInfo } from '../types';
import {
  Plus,
  Moon,
  Sun,
  Lock,
  Search,
  Download,
  Upload,
} from 'lucide-react';

interface TopNavbarProps {
  activeTab: string;
  onSelectTab: (tab: string) => void;
  onOpenAddModal: () => void;
  onOpenSearchModal: () => void;
  onOpenBackupModal: () => void;
  onLockApp: () => void;
  isPinConfigured: boolean;
  theme: 'light' | 'dark' | 'system';
  onToggleTheme: () => void;
  currency: CurrencyInfo;
}

export const TopNavbar: React.FC<TopNavbarProps> = React.memo(({
  activeTab,
  onSelectTab,
  onOpenAddModal,
  onOpenSearchModal,
  onOpenBackupModal,
  onLockApp,
  isPinConfigured,
  theme,
  onToggleTheme,
  currency,
}) => {
  const navItems = [
    { id: 'dashboard', label: 'Dashboard' },
    { id: 'transactions', label: 'Transactions' },
    { id: 'wallets', label: 'Accounts' },
    { id: 'budgets', label: 'Budgets' },
    { id: 'debts', label: 'Debts' },
    { id: 'reports', label: 'Reports' },
    { id: 'settings', label: 'Settings' },
  ];

  return (
    <header
      className="sticky top-0 z-30 bg-white/95 dark:bg-slate-900/95 backdrop-blur-md border-b border-slate-200/90 dark:border-slate-800/90 transition-colors"
      style={{ backgroundColor: 'var(--rss-header-bg, undefined)' }}
    >
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="flex items-center justify-between h-14 gap-4">
          {/* Zone 1: Brand Wordmark / Logo */}
          <div className="flex items-center gap-3 shrink-0">
            <button
              onClick={() => onSelectTab('dashboard')}
              className="flex items-center gap-2.5 text-left group transition-transform active:scale-95"
            >
              <img
                src="/assets/rss_money_manager_full_logo_transparent.png"
                alt="RSS Money Manager"
                className="h-8 w-auto object-contain shrink-0 drop-shadow-xs"
                onError={(e) => {
                  // Fallback if image fails to load
                  (e.target as HTMLElement).style.display = 'none';
                }}
              />
              <span className="font-extrabold text-slate-900 dark:text-slate-100 text-base tracking-tight whitespace-nowrap">
                RSS Money Manager
              </span>
            </button>
          </div>

          {/* Zone 2: Navigation Links (hidden on mobile, visible on desktop/tablet) */}
          <nav className="hidden md:flex items-center gap-1 lg:gap-2">
            {navItems.map((item) => {
              const isActive = activeTab === item.id;
              return (
                <button
                  key={item.id}
                  onClick={() => onSelectTab(item.id)}
                  className={`px-3 py-1.5 text-xs font-semibold rounded-lg transition-all whitespace-nowrap ${
                    isActive
                      ? 'bg-amber-500/10 text-amber-700 dark:bg-amber-500/20 dark:text-amber-400'
                      : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800/60'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          {/* Zone 3: Actions (Search, Lock, Backup, Theme, Primary Add Button) */}
          <div className="flex items-center gap-1.5 sm:gap-2 shrink-0">
            {/* Search */}
            <button
              onClick={onOpenSearchModal}
              title="Search transactions"
              className="p-2 text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 rounded-lg transition-colors"
            >
              <Search className="w-4 h-4" />
            </button>

            {/* Backup & CSV */}
            <button
              onClick={onOpenBackupModal}
              title="Backup, Restore & CSV"
              className="hidden sm:flex p-2 text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 rounded-lg transition-colors"
            >
              <Upload className="w-4 h-4" />
            </button>

            {/* Lock (if PIN enabled) */}
            {isPinConfigured && (
              <button
                onClick={onLockApp}
                title="Lock App"
                className="p-2 text-slate-500 hover:text-amber-600 dark:text-slate-400 dark:hover:text-amber-400 hover:bg-slate-100 dark:hover:bg-slate-800 rounded-lg transition-colors"
              >
                <Lock className="w-4 h-4" />
              </button>
            )}

            {/* Theme Switcher */}
            <button
              onClick={onToggleTheme}
              title={`Switch theme (Current: ${theme})`}
              className="p-2 text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 rounded-lg transition-colors"
            >
              {theme === 'dark' ? <Sun className="w-4 h-4 text-amber-400" /> : <Moon className="w-4 h-4" />}
            </button>

            {/* Primary Action: Add Transaction Button */}
            <button
              onClick={onOpenAddModal}
              className="flex items-center gap-1.5 px-3 py-1.5 sm:px-3.5 sm:py-2 text-xs font-bold text-slate-950 bg-amber-400 hover:bg-amber-300 dark:bg-amber-400 dark:hover:bg-amber-300 rounded-lg shadow-xs transition-all active:scale-95 shrink-0"
            >
              <Plus className="w-4 h-4 stroke-[2.5]" />
              <span className="hidden sm:inline">Add Entry</span>
              <span className="sm:hidden">Add</span>
            </button>
          </div>
        </div>
      </div>
    </header>
  );
});
TopNavbar.displayName = 'TopNavbar';
