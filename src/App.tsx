import React, { useState, useEffect, useMemo } from 'react';
import {
  Transaction,
  Wallet,
  Category,
  BudgetRecord,
  Debt,
  RecurringSchedule,
  CurrencyInfo,
  SettingsState,
} from './types';
import { AppStorage } from './services/storage';
import { SecurityService } from './services/security';
import { TopNavbar } from './components/TopNavbar';
import { BottomNav } from './components/BottomNav';
import { DashboardView } from './views/DashboardView';
import { TransactionsView } from './views/TransactionsView';
import { WalletsView } from './views/WalletsView';
import { BudgetsView } from './views/BudgetsView';
import { DebtsView } from './views/DebtsView';
import { ReportsView } from './views/ReportsView';
import { SettingsView } from './views/SettingsView';
import { AddTransactionModal } from './components/AddTransactionModal';
import { PinLockModal } from './components/PinLockModal';
import { CsvBackupModal } from './components/CsvBackupModal';
import { StickyBalanceHeader } from './components/StickyBalanceHeader';
import { SearchModal } from './components/SearchModal';

export const App: React.FC = () => {
  // Global State Stores
  const [transactions, setTransactions] = useState<Transaction[]>(() => AppStorage.getTransactions());
  const [wallets, setWallets] = useState<Wallet[]>(() => AppStorage.getWallets());
  const [categories, setCategories] = useState<Category[]>(() => AppStorage.getCategories());
  const [budgets, setBudgets] = useState<BudgetRecord[]>(() => AppStorage.getBudgets());
  const [debts, setDebts] = useState<Debt[]>(() => AppStorage.getDebts());
  const [recurring, setRecurring] = useState<RecurringSchedule[]>(() => AppStorage.getRecurring());
  const [settings, setSettings] = useState<SettingsState>(() => AppStorage.getSettings());
  const [currency, setCurrency] = useState<CurrencyInfo>(() => AppStorage.getCurrency());

  // UI Navigation & Modals
  const [activeTab, setActiveTab] = useState<string>('dashboard');
  const [isAddModalOpen, setIsAddModalOpen] = useState<boolean>(false);
  const [editingTransaction, setEditingTransaction] = useState<Transaction | null>(null);
  const [isBackupModalOpen, setIsBackupModalOpen] = useState<boolean>(false);
  const [isSearchModalOpen, setIsSearchModalOpen] = useState<boolean>(false);
  const [searchQueryForTransactions, setSearchQueryForTransactions] = useState<string>('');
  const [focusSearchTrigger, setFocusSearchTrigger] = useState<number>(0);

  // Active ledger totals for sticky header on transactions view
  const [txFilteredTotals, setTxFilteredTotals] = useState<{ income: number; expense: number; count: number }>(() => {
    let inc = 0;
    let exp = 0;
    const initialTxs = AppStorage.getTransactions();
    initialTxs.forEach((t) => {
      if (t.type === 'Income') inc += t.amount;
      if (t.type === 'Expense') exp += t.amount;
    });
    return { income: inc, expense: exp, count: initialTxs.length };
  });

  // PIN Lock State
  const [isLocked, setIsLocked] = useState<boolean>(() => {
    const s = AppStorage.getSettings();
    return SecurityService.shouldShowLockScreen(s);
  });

  // Calculate derived balances
  const { walletBalances, totalBalanceMinor, totalIncomeMinor, totalExpenseMinor } = useMemo(() => {
    return AppStorage.calculateDerivedBalances(wallets, transactions);
  }, [wallets, transactions]);

  // Sync Theme with HTML documentElement
  useEffect(() => {
    const root = document.documentElement;
    if (settings.theme === 'dark') {
      root.classList.add('dark');
    } else if (settings.theme === 'light') {
      root.classList.remove('dark');
    } else {
      // System
      const prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
      if (prefersDark) root.classList.add('dark');
      else root.classList.remove('dark');
    }
  }, [settings.theme]);

  // Auto-lock on visibility change
  useEffect(() => {
    const handleVisibilityChange = () => {
      if (document.hidden) {
        SecurityService.recordActivity();
      } else {
        if (SecurityService.shouldShowLockScreen(settings)) {
          setIsLocked(true);
        }
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => document.removeEventListener('visibilitychange', handleVisibilityChange);
  }, [settings]);

  // Reload all data after restore or clear
  const reloadAllData = () => {
    setTransactions(AppStorage.getTransactions());
    setWallets(AppStorage.getWallets());
    setCategories(AppStorage.getCategories());
    setBudgets(AppStorage.getBudgets());
    setDebts(AppStorage.getDebts());
    setRecurring(AppStorage.getRecurring());
    setSettings(AppStorage.getSettings());
    setCurrency(AppStorage.getCurrency());
  };

  // Transaction Handlers
  const handleSaveTransaction = (tx: Transaction) => {
    const existingIndex = transactions.findIndex((t) => t.id === tx.id);
    let updated: Transaction[];
    if (existingIndex >= 0) {
      updated = [...transactions];
      updated[existingIndex] = tx;
    } else {
      updated = [tx, ...transactions];
    }
    setTransactions(updated);
    AppStorage.saveTransactions(updated);
    setEditingTransaction(null);
  };

  const handleDeleteTransaction = (id: string) => {
    const updated = transactions.filter((t) => t.id !== id);
    setTransactions(updated);
    AppStorage.saveTransactions(updated);
  };

  const handleEditTransaction = (tx: Transaction) => {
    setEditingTransaction(tx);
    setIsAddModalOpen(true);
  };

  // Wallet Handlers
  const handleSaveWallet = (wallet: Wallet) => {
    const idx = wallets.findIndex((w) => w.id === wallet.id);
    let updated: Wallet[];
    if (idx >= 0) {
      updated = [...wallets];
      updated[idx] = wallet;
    } else {
      updated = [...wallets, wallet];
    }
    setWallets(updated);
    AppStorage.saveWallets(updated);
  };

  const handleDeleteWallet = (walletName: string) => {
    const updated = wallets.filter((w) => w.name.toLowerCase() !== walletName.toLowerCase());
    setWallets(updated);
    AppStorage.saveWallets(updated);
  };

  // Budget Handlers
  const handleSaveBudget = (budget: BudgetRecord) => {
    const idx = budgets.findIndex((b) => b.id === budget.id);
    let updated: BudgetRecord[];
    if (idx >= 0) {
      updated = [...budgets];
      updated[idx] = budget;
    } else {
      updated = [...budgets, budget];
    }
    setBudgets(updated);
    AppStorage.saveBudgets(updated);
  };

  const handleDeleteBudget = (id: string) => {
    const updated = budgets.filter((b) => b.id !== id);
    setBudgets(updated);
    AppStorage.saveBudgets(updated);
  };

  // Debt Handlers
  const handleSaveDebt = (debt: Debt) => {
    const idx = debts.findIndex((d) => d.id === debt.id);
    let updated: Debt[];
    if (idx >= 0) {
      updated = [...debts];
      updated[idx] = debt;
    } else {
      updated = [debt, ...debts];
    }
    setDebts(updated);
    AppStorage.saveDebts(updated);
  };

  const handleDeleteDebt = (id: string) => {
    const updated = debts.filter((d) => d.id !== id);
    setDebts(updated);
    AppStorage.saveDebts(updated);
  };

  // Settings Handlers
  const handleUpdateSettings = (newSettings: SettingsState) => {
    setSettings(newSettings);
    AppStorage.saveSettings(newSettings);
  };

  const handleSelectCurrency = (code: string) => {
    AppStorage.saveCurrency(code);
    setCurrency(AppStorage.getCurrency());
  };

  const handleClearAllData = () => {
    if (confirm('CRITICAL: Are you sure you want to clear all transactions, accounts, and budgets?')) {
      AppStorage.clearAllData();
      reloadAllData();
      alert('All local ledger data cleared.');
    }
  };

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

  return (
    <div className="min-h-screen bg-slate-50 dark:bg-slate-950 text-slate-900 dark:text-slate-100 flex flex-col antialiased">
      {/* Top Navbar */}
      <TopNavbar
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        onOpenAddModal={() => {
          setEditingTransaction(null);
          setIsAddModalOpen(true);
        }}
        onOpenSearchModal={() => setIsSearchModalOpen(true)}
        onOpenBackupModal={() => setIsBackupModalOpen(true)}
        onLockApp={() => setIsLocked(true)}
        isPinConfigured={settings.pinLockEnabled}
        theme={settings.theme}
        onToggleTheme={() => {
          const next = settings.theme === 'light' ? 'dark' : settings.theme === 'dark' ? 'system' : 'light';
          handleUpdateSettings({ ...settings, theme: next });
        }}
        currency={currency}
      />

      {/* Pinned Sticky Balance Header for Transaction History & Accounts/Wallets screens (Website sticky header style, full width) */}
      {activeTab === 'transactions' && (
        <StickyBalanceHeader
          totalBalanceMinor={totalBalanceMinor}
          totalIncomeMinor={txFilteredTotals.income}
          totalExpenseMinor={txFilteredTotals.expense}
          currency={currency}
          title="Ledger Balance"
          subtitle={`${txFilteredTotals.count} records active`}
        />
      )}
      {activeTab === 'wallets' && (
        <StickyBalanceHeader
          totalBalanceMinor={totalBalanceMinor}
          totalIncomeMinor={totalIncomeMinor}
          totalExpenseMinor={totalExpenseMinor}
          currency={currency}
          title="Consolidated Net Worth"
          subtitle={`${wallets.length} accounts connected`}
        />
      )}

      {/* Main Viewport Content */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-5">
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
            onOpenAddModal={() => {
              setEditingTransaction(null);
              setIsAddModalOpen(true);
            }}
            onSelectTab={setActiveTab}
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
            onOpenAddModal={() => {
              setEditingTransaction(null);
              setIsAddModalOpen(true);
            }}
            onSummaryChange={setTxFilteredTotals}
            initialSearchQuery={searchQueryForTransactions}
            focusSearchTrigger={focusSearchTrigger}
          />
        )}

        {activeTab === 'wallets' && (
          <WalletsView
            wallets={wallets}
            walletBalances={walletBalances}
            totalBalanceMinor={totalBalanceMinor}
            totalIncomeMinor={totalIncomeMinor}
            totalExpenseMinor={totalExpenseMinor}
            currency={currency}
            onSaveWallet={handleSaveWallet}
            onDeleteWallet={handleDeleteWallet}
            onOpenAddTransactionModal={() => {
              setEditingTransaction(null);
              setIsAddModalOpen(true);
            }}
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
          />
        )}

        {activeTab === 'settings' && (
          <SettingsView
            settings={settings}
            currency={currency}
            onUpdateSettings={handleUpdateSettings}
            onSelectCurrency={handleSelectCurrency}
            onOpenBackupModal={() => setIsBackupModalOpen(true)}
            onClearAllData={handleClearAllData}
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
      </main>

      {/* Bottom Thumb Navigation (mobile viewport) */}
      <BottomNav
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        onOpenAddModal={() => {
          setEditingTransaction(null);
          setIsAddModalOpen(true);
        }}
      />

      {/* Global Add / Edit Transaction Full-Page Modal with Numeric Keyboard */}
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

      {/* Universal CSV and JSON Backup Modal */}
      <CsvBackupModal
        isOpen={isBackupModalOpen}
        onClose={() => setIsBackupModalOpen(false)}
        transactions={transactions}
        wallets={wallets}
        categories={categories}
        currency={currency}
        onDataRestored={reloadAllData}
      />

      {/* PIN Lock Screen Overlay (Canva Reference Design) */}
      <PinLockModal
        isOpen={isLocked}
        onUnlocked={() => setIsLocked(false)}
        storedPinHash={settings.pinHash}
        biometricEnabled={settings.biometricEnabled}
      />

      {/* Universal Search Modal (Instant Spotlight Search) */}
      <SearchModal
        isOpen={isSearchModalOpen}
        onClose={() => setIsSearchModalOpen(false)}
        transactions={transactions}
        currency={currency}
        onSelectTransaction={handleEditTransaction}
        onViewAllInTransactions={(q) => {
          setSearchQueryForTransactions(q);
          setActiveTab('transactions');
          setFocusSearchTrigger(Date.now());
        }}
      />
    </div>
  );
};
export default App;
