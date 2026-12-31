import React, { useState, useEffect, useMemo, useCallback, useRef, Suspense, lazy } from 'react';
import {
  Transaction,
  Wallet,
  Category,
  BudgetRecord,
  Debt,
  RecurringSchedule,
  CurrencyInfo,
  SettingsState,
  CustomTheme,
} from './types';
import { AppStorage } from './services/storage';
import { SecurityService } from './services/security';
import { ThemeService } from './services/themeService';
import { DriveSessionService } from './services/driveSession';
import { useSwipeNavigation } from './hooks/useSwipeNavigation';
import { TopNavbar } from './components/TopNavbar';
import { BottomNav } from './components/BottomNav';
import { StickyBalanceHeader, ActiveScrollDateSummary } from './components/StickyBalanceHeader';
import { SplashScreen } from './components/SplashScreen';
import { formatUpperDate } from './utils/money';
import { DashboardView } from './views/DashboardView';
import { TransactionsView } from './views/TransactionsView';
import { WalletsView } from './views/WalletsView';

// Lazy-load secondary views and modals for minimum startup time
const BudgetsView = lazy(() => import('./views/BudgetsView').then((m) => ({ default: m.BudgetsView })));
const DebtsView = lazy(() => import('./views/DebtsView').then((m) => ({ default: m.DebtsView })));
const ReportsView = lazy(() => import('./views/ReportsView').then((m) => ({ default: m.ReportsView })));
const SettingsView = lazy(() => import('./views/SettingsView').then((m) => ({ default: m.SettingsView })));
const AddTransactionModal = lazy(() =>
  import('./components/AddTransactionModal').then((m) => ({ default: m.AddTransactionModal }))
);
const PinLockModal = lazy(() =>
  import('./components/PinLockModal').then((m) => ({ default: m.PinLockModal }))
);
const CsvBackupModal = lazy(() =>
  import('./components/CsvBackupModal').then((m) => ({ default: m.CsvBackupModal }))
);
const SearchModal = lazy(() =>
  import('./components/SearchModal').then((m) => ({ default: m.SearchModal }))
);

const APP_TABS = [
  'dashboard',
  'transactions',
  'wallets',
  'budgets',
  'debts',
  'reports',
  'settings',
] as const;

export const App: React.FC = () => {
  // Global State Stores (parsed once on initial mount)
  const [transactions, setTransactions] = useState<Transaction[]>(() => AppStorage.getTransactions());
  const [wallets, setWallets] = useState<Wallet[]>(() => AppStorage.getWallets());
  const [categories, setCategories] = useState<Category[]>(() => AppStorage.getCategories());
  const [budgets, setBudgets] = useState<BudgetRecord[]>(() => AppStorage.getBudgets());
  const [debts, setDebts] = useState<Debt[]>(() => AppStorage.getDebts());
  const [recurring, setRecurring] = useState<RecurringSchedule[]>(() => AppStorage.getRecurring());
  const [settings, setSettings] = useState<SettingsState>(() => AppStorage.getSettings());
  const [currency, setCurrency] = useState<CurrencyInfo>(() => AppStorage.getCurrency());

  // UI Navigation & Modals
  const [activeTab, setActiveTab] = useState<string>(() => {
    const hash = window.location.hash.replace('#', '');
    return APP_TABS.includes(hash as any) ? hash : 'dashboard';
  });
  const [isAddModalOpen, setIsAddModalOpen] = useState<boolean>(false);
  const [editingTransaction, setEditingTransaction] = useState<Transaction | null>(null);
  const [isBackupModalOpen, setIsBackupModalOpen] = useState<boolean>(false);
  const [isSearchModalOpen, setIsSearchModalOpen] = useState<boolean>(false);
  const [searchQueryForTransactions, setSearchQueryForTransactions] = useState<string>('');
  const [focusSearchTrigger, setFocusSearchTrigger] = useState<number>(0);
  const mainRef = useRef<HTMLElement>(null);

  // PIN Lock State
  const [isLocked, setIsLocked] = useState<boolean>(() => {
    const s = AppStorage.getSettings();
    return SecurityService.shouldShowLockScreen(s);
  });
  const [showSplash, setShowSplash] = useState<boolean>(true);
  const handleSplashFinish = useCallback(() => setShowSplash(false), []);

  // Calculate derived balances (single-pass O(N + W))
  const { walletBalances, totalBalanceMinor, totalIncomeMinor, totalExpenseMinor } = useMemo(() => {
    return AppStorage.calculateDerivedBalances(wallets, transactions, settings.autoUpdateWalletEnabled ?? true);
  }, [wallets, transactions, settings.autoUpdateWalletEnabled]);

  // Active ledger totals for sticky header on transactions view
  const [txFilteredTotals, setTxFilteredTotals] = useState<{
    income: number;
    expense: number;
    count: number;
  }>(() => ({
    income: totalIncomeMinor,
    expense: totalExpenseMinor,
    count: transactions.length,
  }));

  // Keep txFilteredTotals synchronized when transactions change outside TransactionsView
  useEffect(() => {
    if (activeTab !== 'transactions') {
      setTxFilteredTotals({
        income: totalIncomeMinor,
        expense: totalExpenseMinor,
        count: transactions.length,
      });
    }
  }, [activeTab, totalIncomeMinor, totalExpenseMinor, transactions.length]);

  // Synchronized privacy mask & live scrolled date summary for StickyBalanceHeader
  const [isBalanceMasked, setIsBalanceMasked] = useState<boolean>(false);
  const [activeScrollDate, setActiveScrollDate] = useState<ActiveScrollDateSummary | null>(null);

  const fallbackDailySummary = useMemo<ActiveScrollDateSummary | null>(() => {
    if (transactions.length === 0) return null;
    let latestTs = transactions[0].date;
    for (let i = 1; i < transactions.length; i++) {
      if (transactions[i].date > latestTs) latestTs = transactions[i].date;
    }
    const target = new Date(latestTs);
    const y = target.getFullYear();
    const m = target.getMonth();
    const d = target.getDate();
    let inc = 0;
    let exp = 0;
    for (let i = 0; i < transactions.length; i++) {
      const tx = transactions[i];
      const td = new Date(tx.date);
      if (td.getFullYear() === y && td.getMonth() === m && td.getDate() === d) {
        if (tx.type === 'Income') inc += tx.amount;
        else if (tx.type === 'Expense') exp += tx.amount;
      }
    }
    return {
      dateLabel: formatUpperDate(latestTs),
      incomeMinor: inc,
      expenseMinor: exp,
    };
  }, [transactions]);

  const handleToggleBalanceMask = useCallback(() => {
    setIsBalanceMasked((prev) => !prev);
  }, []);

  // Navigate with browser history support for Android back navigation
  const handleSelectTab = useCallback((tab: string) => {
    setActiveTab((prev) => {
      if (prev === tab) return prev;
      try {
        if (window.location.hash !== `#${tab}`) {
          window.history.pushState({ tab }, '', `#${tab}`);
        }
      } catch {}
      return tab;
    });
    window.scrollTo({ top: 0, behavior: 'auto' });
  }, []);

  useEffect(() => {
    const onPopState = () => {
      const hash = window.location.hash.replace('#', '');
      if (APP_TABS.includes(hash as any)) {
        setActiveTab(hash);
      } else {
        setActiveTab('dashboard');
      }
    };
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  // Horizontal swipe navigation between tabs (disabled when dialogs/PIN lock are open)
  useSwipeNavigation(mainRef, {
    tabs: APP_TABS,
    activeTab,
    onSelectTab: handleSelectTab,
    disabled: isAddModalOpen || isBackupModalOpen || isSearchModalOpen || isLocked,
  });

  // Sync Theme & persisted custom theme with HTML documentElement
  useEffect(() => {
    if (settings.activeCustomThemeId) {
      const activeCustom = ThemeService.getSavedThemes().find(
        (t) => t.id === settings.activeCustomThemeId
      );
      if (activeCustom) {
        ThemeService.applyThemeVariables(activeCustom, true);
        return;
      }
    }

    ThemeService.applyThemeVariables(null, true);
    const root = document.documentElement;
    if (settings.theme === 'dark') {
      root.classList.add('dark');
    } else if (settings.theme === 'light') {
      root.classList.remove('dark');
    } else {
      const prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
      root.classList.toggle('dark', prefersDark);
    }
  }, [settings.theme, settings.activeCustomThemeId]);

  // Auto-lock on visibility change
  useEffect(() => {
    const handleVisibilityChange = () => {
      if (document.hidden) {
        SecurityService.recordActivity();
      } else if (SecurityService.shouldShowLockScreen(settings)) {
        setIsLocked(true);
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => document.removeEventListener('visibilitychange', handleVisibilityChange);
  }, [settings]);

  // Global search shortcut (Ctrl+K or Cmd+K)
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setIsSearchModalOpen((prev) => !prev);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, []);

  const instantSyncTimerRef = useRef<number | null>(null);

  const triggerLedgerAutoSync = useCallback(() => {
    DriveSessionService.markLocalChange();
    if (!settings.autoSyncEnabled) return;
    if ((settings.autoSyncIntervalMinutes ?? 0) === 0) {
      if (instantSyncTimerRef.current !== null) {
        window.clearTimeout(instantSyncTimerRef.current);
      }
      instantSyncTimerRef.current = window.setTimeout(() => {
        instantSyncTimerRef.current = null;
        void DriveSessionService.syncEncryptedBackupNow();
      }, 600);
    }
  }, [settings.autoSyncEnabled, settings.autoSyncIntervalMinutes]);

  useEffect(() => {
    return () => {
      if (instantSyncTimerRef.current !== null) {
        window.clearTimeout(instantSyncTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    if (!settings.autoSyncEnabled) return;
    const intervalMin = settings.autoSyncIntervalMinutes ?? 0;
    if (intervalMin === 0) {
      if (DriveSessionService.hasPendingChanges()) {
        void DriveSessionService.syncEncryptedBackupNow();
      }
      return;
    }
    const timer = window.setInterval(() => {
      if (DriveSessionService.hasPendingChanges()) {
        void DriveSessionService.syncEncryptedBackupNow();
      }
    }, intervalMin * 60_000);
    return () => window.clearInterval(timer);
  }, [settings.autoSyncEnabled, settings.autoSyncIntervalMinutes]);

  // Reload all data after restore or clear
  const reloadAllData = useCallback(() => {
    setTransactions(AppStorage.getTransactions());
    setWallets(AppStorage.getWallets());
    setCategories(AppStorage.getCategories());
    setBudgets(AppStorage.getBudgets());
    setDebts(AppStorage.getDebts());
    setRecurring(AppStorage.getRecurring());
    setSettings(AppStorage.getSettings());
    setCurrency(AppStorage.getCurrency());
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  // Transaction Handlers
  const handleSaveTransaction = useCallback((tx: Transaction) => {
    setTransactions((prev) => {
      const existingIndex = prev.findIndex((t) => t.id === tx.id);
      let updated: Transaction[];
      if (existingIndex >= 0) {
        updated = [...prev];
        updated[existingIndex] = tx;
      } else {
        updated = [tx, ...prev];
      }
      AppStorage.saveTransactions(updated);
      return updated;
    });
    setEditingTransaction(null);
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleDeleteTransaction = useCallback((id: string) => {
    setTransactions((prev) => {
      const updated = prev.filter((t) => t.id !== id);
      AppStorage.saveTransactions(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleEditTransaction = useCallback((tx: Transaction) => {
    setEditingTransaction(tx);
    setIsAddModalOpen(true);
  }, []);

  const handleOpenAddModal = useCallback(() => {
    SecurityService.markUnlocked();
    setIsLocked(false);
    setEditingTransaction(null);
    setIsAddModalOpen(true);
  }, []);

  // Wallet Handlers
  const handleSaveWallet = useCallback((wallet: Wallet) => {
    setWallets((prev) => {
      const idx = prev.findIndex((w) => w.id === wallet.id);
      let updated: Wallet[];
      if (idx >= 0) {
        updated = [...prev];
        updated[idx] = wallet;
      } else {
        updated = [...prev, wallet];
      }
      AppStorage.saveWallets(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleDeleteWallet = useCallback((walletName: string) => {
    setWallets((prev) => {
      const updated = prev.filter((w) => w.name.toLowerCase() !== walletName.toLowerCase());
      AppStorage.saveWallets(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleReorderWallets = useCallback((orderedWallets: Wallet[]) => {
    setWallets(orderedWallets);
    AppStorage.saveWallets(orderedWallets);
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  // Budget Handlers
  const handleSaveBudget = useCallback((budget: BudgetRecord) => {
    setBudgets((prev) => {
      const idx = prev.findIndex((b) => b.id === budget.id);
      let updated: BudgetRecord[];
      if (idx >= 0) {
        updated = [...prev];
        updated[idx] = budget;
      } else {
        updated = [...prev, budget];
      }
      AppStorage.saveBudgets(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleDeleteBudget = useCallback((id: string) => {
    setBudgets((prev) => {
      const updated = prev.filter((b) => b.id !== id);
      AppStorage.saveBudgets(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  // Debt Handlers
  const handleSaveDebt = useCallback((debt: Debt) => {
    setDebts((prev) => {
      const idx = prev.findIndex((d) => d.id === debt.id);
      let updated: Debt[];
      if (idx >= 0) {
        updated = [...prev];
        updated[idx] = debt;
      } else {
        updated = [debt, ...prev];
      }
      AppStorage.saveDebts(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  const handleDeleteDebt = useCallback((id: string) => {
    setDebts((prev) => {
      const updated = prev.filter((d) => d.id !== id);
      AppStorage.saveDebts(updated);
      return updated;
    });
    triggerLedgerAutoSync();
  }, [triggerLedgerAutoSync]);

  // Settings Handlers
  const handleUpdateSettings = useCallback((newSettings: SettingsState) => {
    setSettings((prev) => {
      // Switching base Light/Dark/System explicitly clears any active custom theme override
      const next: SettingsState =
        newSettings.theme !== prev.theme &&
        newSettings.activeCustomThemeId === prev.activeCustomThemeId
          ? { ...newSettings, activeCustomThemeId: null }
          : newSettings;
      AppStorage.saveSettings(next);
      return next;
    });
  }, []);

  const handleApplyCustomTheme = useCallback((theme: CustomTheme | null) => {
    setSettings((prev) => {
      const next: SettingsState = {
        ...prev,
        activeCustomThemeId: theme ? theme.id : null,
      };
      AppStorage.saveSettings(next);
      return next;
    });
    ThemeService.applyThemeVariables(theme, true);
  }, []);

  const handleSelectCurrency = useCallback((code: string) => {
    AppStorage.saveCurrency(code);
    setCurrency(AppStorage.getCurrency());
  }, []);

  const handleClearAllData = useCallback(() => {
    if (confirm('CRITICAL: Are you sure you want to clear all transactions, accounts, and budgets?')) {
      AppStorage.clearAllData();
      reloadAllData();
      alert('All local ledger data cleared.');
    }
  }, [reloadAllData]);

  const handleToggleTheme = useCallback(() => {
    setSettings((prev) => {
      const nextMode = prev.theme === 'light' ? 'dark' : prev.theme === 'dark' ? 'system' : 'light';
      const next: SettingsState = { ...prev, theme: nextMode, activeCustomThemeId: null };
      AppStorage.saveSettings(next);
      return next;
    });
  }, []);

  const handleOpenSearchModal = useCallback(() => setIsSearchModalOpen(true), []);
  const handleOpenBackupModal = useCallback(() => setIsBackupModalOpen(true), []);
  const handleLockApp = useCallback(() => setIsLocked(true), []);

  // Context metadata for global sticky balance header across every screen
  const headerMeta = useMemo(() => {
    switch (activeTab) {
      case 'transactions':
        return {
          title: 'Ledger Balance',
          subtitle: `${txFilteredTotals.count} records active`,
          income: txFilteredTotals.income,
          expense: txFilteredTotals.expense,
        };
      case 'wallets':
        return {
          title: 'Consolidated Net Worth',
          subtitle: `${wallets.length} accounts connected`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
      case 'budgets':
        return {
          title: 'Total Net Balance',
          subtitle: `${budgets.length} budgets active`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
      case 'debts':
        return {
          title: 'Total Net Balance',
          subtitle: `${debts.length} debt records`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
      case 'reports':
        return {
          title: 'Total Net Balance',
          subtitle: `${transactions.length} transactions`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
      case 'settings':
        return {
          title: 'Total Net Balance',
          subtitle: `${currency.code} ledger`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
      default:
        return {
          title: 'Total Net Balance',
          subtitle: `${wallets.length} active wallets`,
          income: totalIncomeMinor,
          expense: totalExpenseMinor,
        };
    }
  }, [
    activeTab,
    txFilteredTotals,
    wallets.length,
    budgets.length,
    debts.length,
    transactions.length,
    currency.code,
    totalIncomeMinor,
    totalExpenseMinor,
  ]);

  // Used to keep recurring reference cleanly loaded for backups/extensions
  void recurring;

  return (
    <div
      className={`${activeTab === 'transactions' ? 'h-[100dvh] overflow-hidden' : 'min-h-screen'} bg-slate-50 dark:bg-slate-950 text-slate-900 dark:text-slate-100 flex flex-col antialiased`}
      style={{ backgroundColor: 'var(--rss-surface-bg, undefined)' }}
    >
      {showSplash && <SplashScreen onFinish={handleSplashFinish} />}
      {/* Top Navbar */}
      <TopNavbar
        activeTab={activeTab}
        onSelectTab={handleSelectTab}
        onOpenAddModal={handleOpenAddModal}
        onOpenSearchModal={handleOpenSearchModal}
        onOpenBackupModal={handleOpenBackupModal}
        onLockApp={handleLockApp}
        isPinConfigured={settings.pinLockEnabled}
        theme={settings.theme}
        onToggleTheme={handleToggleTheme}
        currency={currency}
      />

      {/* Dedicated Compact Sticky Header Card (visible when scrolled; shows live scrolled date totals) */}
      <StickyBalanceHeader
        totalBalanceMinor={totalBalanceMinor}
        totalIncomeMinor={headerMeta.income}
        totalExpenseMinor={headerMeta.expense}
        currency={currency}
        activeScrollDate={fallbackDailySummary}
        isMasked={isBalanceMasked}
      />

      {/* Main Viewport Content (supports horizontal swipe to switch tabs) */}
      <main
        ref={mainRef}
        className={`flex-1 min-w-0 w-full max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 ${activeTab === 'transactions' ? 'min-h-0 overflow-hidden pt-1 pb-2' : 'py-5'}`}
      >
        <Suspense fallback={null}>
          {activeTab === 'dashboard' && (
            <DashboardView
              transactions={transactions}
              wallets={wallets}
              categories={categories}
              budgets={budgets}
              currency={currency}
              totalBalanceMinor={totalBalanceMinor}
              totalIncomeMinor={totalIncomeMinor}
              totalExpenseMinor={totalExpenseMinor}
              walletBalances={walletBalances}
              onOpenAddModal={handleOpenAddModal}
              onSelectTab={handleSelectTab}
              onEditTransaction={handleEditTransaction}
            />
          )}

          {activeTab === 'transactions' && (
            <TransactionsView
              transactions={transactions}
              wallets={wallets}
              categories={categories}
              currency={currency}
              totalBalanceMinor={totalBalanceMinor}
              totalIncomeMinor={totalIncomeMinor}
              totalExpenseMinor={totalExpenseMinor}
              onEditTransaction={handleEditTransaction}
              onDeleteTransaction={handleDeleteTransaction}
              onOpenAddModal={handleOpenAddModal}
              onSummaryChange={setTxFilteredTotals}
              onActiveScrollDateChange={setActiveScrollDate}
              isMasked={isBalanceMasked}
              onToggleMask={handleToggleBalanceMask}
              initialSearchQuery={searchQueryForTransactions}
              focusSearchTrigger={focusSearchTrigger}
            />
          )}

          {activeTab === 'wallets' && (
            <WalletsView
              wallets={wallets}
              transactions={transactions}
              walletBalances={walletBalances}
              totalBalanceMinor={totalBalanceMinor}
              totalIncomeMinor={totalIncomeMinor}
              totalExpenseMinor={totalExpenseMinor}
              currency={currency}
              onSaveWallet={handleSaveWallet}
              onDeleteWallet={handleDeleteWallet}
              onReorderWallets={handleReorderWallets}
              onOpenAddTransactionModal={handleOpenAddModal}
            />
          )}

          {activeTab === 'budgets' && (
            <BudgetsView
              budgets={budgets}
              categories={categories}
              transactions={transactions}
              currency={currency}
              onSaveBudget={handleSaveBudget}
              onDeleteBudget={handleDeleteBudget}
            />
          )}

          {activeTab === 'debts' && (
            <DebtsView
              debts={debts}
              currency={currency}
              wallets={wallets}
              onSaveDebt={handleSaveDebt}
              onDeleteDebt={handleDeleteDebt}
            />
          )}

          {activeTab === 'reports' && (
            <ReportsView
              transactions={transactions}
              categories={categories}
              wallets={wallets}
              currency={currency}
              onEditTransaction={handleEditTransaction}
            />
          )}

          {activeTab === 'settings' && (
            <SettingsView
              settings={settings}
              currency={currency}
              onUpdateSettings={handleUpdateSettings}
              onSelectCurrency={handleSelectCurrency}
              onOpenBackupModal={handleOpenBackupModal}
              onClearAllData={handleClearAllData}
              onApplyCustomTheme={handleApplyCustomTheme}
              onOpenPinSetup={() => {
                const entered = prompt('Set a new 4-digit PIN code:');
                if (entered && entered.length === 4 && /^\d+$/.test(entered)) {
                  SecurityService.setPin(entered).then(() => {
                    setSettings(AppStorage.getSettings());
                    alert('PIN lock successfully enabled!');
                  });
                } else if (entered) {
                  alert('PIN must be exactly 4 numeric digits.');
                }
              }}
            />
          )}
        </Suspense>
      </main>

      {/* Bottom Thumb Navigation (mobile viewport) */}
      <BottomNav
        activeTab={activeTab}
        onSelectTab={handleSelectTab}
        onOpenAddModal={handleOpenAddModal}
      />

      {/* Lazy-mounted Modals */}
      <Suspense fallback={null}>
        {isAddModalOpen && (
          <AddTransactionModal
            isOpen={isAddModalOpen}
            onClose={() => {
              setIsAddModalOpen(false);
              setEditingTransaction(null);
            }}
            onSave={handleSaveTransaction}
            editingTransaction={editingTransaction}
            wallets={wallets}
            categories={categories}
            currency={currency}
          />
        )}

        {isBackupModalOpen && (
          <CsvBackupModal
            isOpen={isBackupModalOpen}
            onClose={() => setIsBackupModalOpen(false)}
            transactions={transactions}
            wallets={wallets}
            categories={categories}
            currency={currency}
            onDataRestored={reloadAllData}
          />
        )}

        {isLocked && (
          <PinLockModal
            isOpen={isLocked}
            onUnlocked={() => setIsLocked(false)}
            storedPinHash={settings.pinHash}
            biometricEnabled={settings.biometricEnabled}
          />
        )}

        {isSearchModalOpen && (
          <SearchModal
            isOpen={isSearchModalOpen}
            onClose={() => setIsSearchModalOpen(false)}
            transactions={transactions}
            currency={currency}
            onSelectTransaction={handleEditTransaction}
            onViewAllInTransactions={(q) => {
              setSearchQueryForTransactions(q);
              handleSelectTab('transactions');
              setFocusSearchTrigger(Date.now());
            }}
          />
        )}
      </Suspense>
    </div>
  );
};
export default App;
