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
  return (
    <header
      className="sticky top-0 z-30 bg-white/95 dark:bg-slate-900/95 backdrop-blur-xl border-b border-slate-200/80 dark:border-slate-800/80 transition-colors"
      style={{ backgroundColor: 'var(--rss-header-bg, undefined)' }}
    >
      <div className="max-w-7xl mx-auto px-3 sm:px-6 lg:px-8">
        <div className="flex items-center justify-between h-14 gap-3">
          {/* Left: Hamburger menu icon + Logo + User Profile / All Transactions dropdowns */}
          <div className="flex items-center gap-2 sm:gap-3 shrink-0">
            {/* Hamburger button */}
            <button
              onClick={() => onSelectTab('settings')}
              className="p-1.5 text-blue-600 dark:text-blue-400 hover:bg-blue-50 dark:hover:bg-blue-950/40 rounded-xl transition-colors"
              title="Menu / Settings"
            >
              <div className="space-y-1 w-5">
                <div className="h-0.5 bg-blue-600 dark:bg-blue-400 rounded-full w-full" />
                <div className="h-0.5 bg-blue-600 dark:bg-blue-400 rounded-full w-3/4" />
                <div className="h-0.5 bg-blue-600 dark:bg-blue-400 rounded-full w-full" />
              </div>
            </button>

            {/* Logo Badge */}
            <button
              onClick={() => onSelectTab('dashboard')}
              className="flex items-center gap-2 text-left group active:scale-95 transition-transform"
            >
              <img
                src="/assets/rss_logo.png"
                alt="RSS"
                className="h-8 w-8 object-contain shrink-0 rounded-xl shadow-2xs"
                onError={(e) => {
                  (e.target as HTMLElement).style.display = 'none';
                }}
              />
            </button>

            {/* Profile & Transactions selectors */}
            <div className="flex flex-col">
              <div className="flex items-center gap-1 cursor-pointer group">
                <span className="w-2 h-2 rounded-full bg-blue-500 inline-block" />
                <span className="font-bold text-xs text-slate-900 dark:text-slate-100 group-hover:text-amber-600">
                  Riyazamra
                </span>
                <span className="text-[10px] text-slate-400">▼</span>
              </div>
              <div className="flex items-center gap-1 cursor-pointer group">
                <span className="font-extrabold text-[10px] tracking-wider uppercase text-slate-900 dark:text-slate-100">
                  ALL TRANSACTIONS
                </span>
                <span className="text-[9px] text-slate-400">▼</span>
              </div>
            </div>
          </div>

          {/* Right Actions: Search icon, Sun/Moon theme icon, Profile Avatar icon */}
          <div className="flex items-center gap-1 sm:gap-2 shrink-0">
            {/* Search */}
            <button
              onClick={onOpenSearchModal}
              title="Search transactions"
              className="p-2 text-slate-600 hover:text-amber-600 dark:text-slate-300 dark:hover:text-amber-400 hover:bg-slate-100 dark:hover:bg-slate-800 rounded-xl transition-colors"
            >
              <Search className="w-4 h-4 stroke-[2.2]" />
            </button>

            {/* Theme Sun / Moon */}
            <button
              onClick={onToggleTheme}
              title={`Switch theme (Current: ${theme})`}
              className="p-2 text-amber-500 hover:bg-amber-50 dark:hover:bg-amber-950/40 rounded-xl transition-colors"
            >
              {theme === 'dark' ? <Moon className="w-4 h-4 stroke-[2.2]" /> : <Sun className="w-4 h-4 stroke-[2.2]" />}
            </button>

            {/* User Avatar Circle */}
            <button
              onClick={() => onSelectTab('settings')}
              title="User Settings"
              className="w-8 h-8 rounded-full bg-teal-400/20 text-teal-600 dark:text-teal-300 border border-teal-400/30 flex items-center justify-center hover:scale-105 transition-transform"
            >
              <svg className="w-4 h-4" fill="currentColor" viewBox="0 0 20 20">
                <path fillRule="evenodd" d="M10 9a3 3 0 100-6 3 3 0 000 6zm-7 9a7 7 0 1114 0H3z" clipRule="evenodd" />
              </svg>
            </button>
          </div>
        </div>
      </div>
    </header>
  );
});
TopNavbar.displayName = 'TopNavbar';
