import React, { useMemo } from 'react';
import {
  Transaction,
  Wallet,
  Category,
  BudgetRecord,
  CurrencyInfo,
} from '../types';
import { formatMinor, parseItemsCountCached, formatShortDate } from '../utils/money';
import {
  TrendingUp,
  TrendingDown,
  ArrowRightLeft,
  Plus,
  ChevronRight,
  Receipt,
  Layers,
  PieChart,
  Target,
  ArrowUpRight,
  ArrowDownRight,
  ShieldCheck,
} from 'lucide-react';

interface DashboardViewProps {
  transactions: Transaction[];
  wallets: Wallet[];
  categories: Category[];
  budgets: BudgetRecord[];
  currency: CurrencyInfo;
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  walletBalances: Map<string, number>;
  onOpenAddModal: () => void;
  onSelectTab: (tab: string) => void;
  onEditTransaction: (tx: Transaction) => void;
}

export const DashboardView: React.FC<DashboardViewProps> = React.memo(({
  transactions,
  wallets,
  categories,
  budgets,
  currency,
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  walletBalances,
  onOpenAddModal,
  onSelectTab,
  onEditTransaction,
}) => {
  const recentTransactions = useMemo(() => transactions.slice(0, 6), [transactions]);
  const currentMonthName = useMemo(
    () => new Date().toLocaleDateString('en-US', { month: 'long', year: 'numeric' }),
    []
  );
  const categoryMap = useMemo(() => {
    const map = new Map<string, Category>();
    for (let i = 0; i < categories.length; i++) {
      map.set(categories[i].name.toLowerCase(), categories[i]);
    }
    return map;
  }, [categories]);

  // Calculate overall budget spent
  const overallBudget = useMemo(
    () => budgets.find((b) => b.category.toLowerCase() === 'overall'),
    [budgets]
  );
  const budgetLimitMinor = overallBudget ? overallBudget.limitMinor : 0;
  const budgetSpentMinor = totalExpenseMinor;
  const budgetRemainingMinor = Math.max(0, budgetLimitMinor - budgetSpentMinor);
  const budgetPercent = budgetLimitMinor > 0 ? Math.min(100, Math.round((budgetSpentMinor / budgetLimitMinor) * 100)) : 0;

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Hero Overview Card */}
      <div className="bg-gradient-to-br from-slate-900 via-slate-850 to-slate-950 text-white rounded-3xl p-6 sm:p-8 shadow-xl relative overflow-hidden border border-slate-800">
        {/* Subtle background glow */}
        <div className="absolute -right-16 -top-16 w-64 h-64 bg-amber-500/10 rounded-full blur-3xl pointer-events-none" />
        <div className="absolute -left-16 -bottom-16 w-64 h-64 bg-emerald-500/10 rounded-full blur-3xl pointer-events-none" />

        <div className="relative z-10 flex flex-col md:flex-row md:items-center justify-between gap-6">
          {/* Net Balance */}
          <div>
            <div className="flex items-center gap-2 text-slate-400 text-xs font-semibold tracking-wider uppercase mb-1.5">
              <span>Total Net Balance</span>
              <span>·</span>
              <span className="text-amber-400 font-bold">{currentMonthName}</span>
            </div>
            <div className="text-3xl sm:text-4xl font-extrabold tracking-tight tabular-nums text-white">
              {formatMinor(totalBalanceMinor, currency)}
            </div>
            <div className="flex items-center gap-2 mt-2 text-xs text-slate-400">
              <span className="inline-flex items-center gap-1 text-emerald-400 font-semibold bg-emerald-950/60 border border-emerald-800/40 px-2 py-0.5 rounded-full">
                <ShieldCheck className="w-3.5 h-3.5" />
                <span>Verified Local Ledger</span>
              </span>
              <span>·</span>
              <span>{wallets.length} active wallets</span>
            </div>
          </div>

          {/* Quick Metrics (Income & Expenses) */}
          <div className="grid grid-cols-2 gap-3 sm:gap-4 shrink-0">
            {/* Income */}
            <div className="bg-white/5 border border-white/10 rounded-2xl p-3.5 sm:p-4 backdrop-blur-xs min-w-[140px]">
              <div className="flex items-center gap-1.5 text-xs text-slate-300 font-medium mb-1">
                <div className="w-4 h-4 rounded-full bg-emerald-500/20 text-emerald-400 flex items-center justify-center">
                  <ArrowUpRight className="w-3 h-3" />
                </div>
                <span>Total Income</span>
              </div>
              <div className="text-base sm:text-lg font-bold text-emerald-400 tabular-nums">
                +{formatMinor(totalIncomeMinor, currency)}
              </div>
            </div>

            {/* Expenses */}
            <div className="bg-white/5 border border-white/10 rounded-2xl p-3.5 sm:p-4 backdrop-blur-xs min-w-[140px]">
              <div className="flex items-center gap-1.5 text-xs text-slate-300 font-medium mb-1">
                <div className="w-4 h-4 rounded-full bg-rose-500/20 text-rose-400 flex items-center justify-center">
                  <ArrowDownRight className="w-3 h-3" />
                </div>
                <span>Total Expenses</span>
              </div>
              <div className="text-base sm:text-lg font-bold text-rose-400 tabular-nums">
                -{formatMinor(totalExpenseMinor, currency)}
              </div>
            </div>
          </div>
        </div>

        {/* Quick Action Strip */}
        <div className="relative z-10 flex flex-wrap items-center gap-2 sm:gap-3 mt-6 pt-6 border-t border-white/10">
          <button
            onClick={onOpenAddModal}
            className="flex items-center gap-2 px-4 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-all active:scale-95 shadow-xs"
          >
            <Plus className="w-4 h-4" />
            <span>Add Transaction</span>
          </button>
          <button
            onClick={() => onSelectTab('transactions')}
            className="flex items-center gap-2 px-3.5 py-2 bg-white/10 hover:bg-white/15 text-white font-semibold rounded-xl text-xs transition-colors"
          >
            <Receipt className="w-4 h-4" />
            <span>View All Records</span>
          </button>
          <button
            onClick={() => onSelectTab('budgets')}
            className="flex items-center gap-2 px-3.5 py-2 bg-white/10 hover:bg-white/15 text-white font-semibold rounded-xl text-xs transition-colors"
          >
            <Target className="w-4 h-4" />
            <span>Manage Budgets</span>
          </button>
          <button
            onClick={() => onSelectTab('reports')}
            className="flex items-center gap-2 px-3.5 py-2 bg-white/10 hover:bg-white/15 text-white font-semibold rounded-xl text-xs transition-colors"
          >
            <PieChart className="w-4 h-4" />
            <span>Analytics</span>
          </button>
        </div>
      </div>

      {/* Accounts & Wallets Carousel / Grid */}
      <div className="space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <span>Accounts & Wallets</span>
            <span className="text-xs font-normal text-slate-400">({wallets.length})</span>
          </h2>
          <button
            onClick={() => onSelectTab('wallets')}
            className="text-xs font-semibold text-amber-600 dark:text-amber-400 hover:underline flex items-center gap-0.5"
          >
            <span>Manage Wallets</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
          {wallets.map((wallet) => {
            const balance = walletBalances.get(wallet.name.trim().toLowerCase()) ?? wallet.openingMinor;
            const isNeg = balance < 0;
            return (
              <div
                key={wallet.id}
                onClick={() => onSelectTab('wallets')}
                className="bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/50 dark:hover:border-amber-400/50 transition-all cursor-pointer group"
              >
                <div className="flex items-center justify-between mb-3">
                  <div className="flex items-center gap-2.5">
                    <span className="text-2xl p-2 rounded-xl bg-slate-100 dark:bg-slate-800 shrink-0">
                      {wallet.icon}
                    </span>
                    <div>
                      <div className="font-bold text-sm text-slate-900 dark:text-slate-100 group-hover:text-amber-600 dark:group-hover:text-amber-400 transition-colors">
                        {wallet.name}
                      </div>
                      <div className="text-[11px] text-slate-400">{wallet.type}</div>
                    </div>
                  </div>
                </div>
                <div>
                  <div className="text-[10px] text-slate-400 uppercase font-semibold">Current Balance</div>
                  <div
                    className={`text-lg font-bold tabular-nums ${
                      isNeg ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
                    }`}
                  >
                    {formatMinor(balance, currency)}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      </div>

      {/* Monthly Budget Progress Card */}
      {overallBudget && budgetLimitMinor > 0 && (
        <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2">
              <span className="text-xs font-bold text-amber-600 dark:text-amber-400 uppercase tracking-wider">
                Monthly Spending Budget
              </span>
              <span className="text-xs text-slate-400">·</span>
              <span className="text-xs font-semibold text-slate-500">{budgetPercent}% Used</span>
            </div>
            <div className="text-lg font-bold text-slate-900 dark:text-slate-100">
              {formatMinor(budgetSpentMinor, currency)}
              <span className="text-xs font-normal text-slate-400 ml-1">
                of {formatMinor(budgetLimitMinor, currency)} limit
              </span>
            </div>
            <div className="text-xs text-slate-500">
              Remaining safe to spend: <span className="font-semibold text-emerald-600 dark:text-emerald-400">{formatMinor(budgetRemainingMinor, currency)}</span>
            </div>
          </div>

          <div className="w-full sm:w-48 space-y-1.5">
            <div className="w-full bg-slate-100 dark:bg-slate-800 rounded-full h-2.5 overflow-hidden">
              <div
                className={`h-full rounded-full transition-all duration-500 ${
                  budgetPercent > 90
                    ? 'bg-rose-500'
                    : budgetPercent > 70
                    ? 'bg-amber-500'
                    : 'bg-emerald-500'
                }`}
                style={{ width: `${budgetPercent}%` }}
              />
            </div>
            <div className="flex justify-between text-[11px] text-slate-400">
              <span>0%</span>
              <span>100%</span>
            </div>
          </div>
        </div>
      )}

      {/* Recent Transactions Section */}
      <div className="space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <span>Recent Transactions</span>
            <span className="text-xs font-normal text-slate-400">({transactions.length} total)</span>
          </h2>
          <button
            onClick={() => onSelectTab('transactions')}
            className="text-xs font-semibold text-amber-600 dark:text-amber-400 hover:underline flex items-center gap-0.5"
          >
            <span>View Full History</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>

        {recentTransactions.length === 0 ? (
          <div className="bg-white dark:bg-slate-900 p-8 rounded-2xl border border-slate-200 dark:border-slate-800 text-center">
            <Receipt className="w-10 h-10 text-slate-300 dark:text-slate-600 mx-auto mb-2" />
            <h3 className="font-bold text-sm text-slate-800 dark:text-slate-200">No transactions recorded yet</h3>
            <p className="text-xs text-slate-500 mt-1 mb-4">
              Tap the Add button to record your first income, expense, or transfer.
            </p>
            <button
              onClick={onOpenAddModal}
              className="px-4 py-2 bg-amber-400 text-slate-950 font-bold rounded-xl text-xs hover:bg-amber-300"
            >
              Record First Entry
            </button>
          </div>
        ) : (
          <div className="bg-white dark:bg-slate-900 rounded-2xl border border-slate-200 dark:border-slate-800 divide-y divide-slate-100 dark:divide-slate-800 overflow-hidden shadow-xs">
            {recentTransactions.map((tx) => {
              const cat = categoryMap.get(tx.category.toLowerCase());
              const isIncome = tx.type === 'Income';
              const isTransfer = tx.type === 'Transfer';
              const dateStr = formatShortDate(tx.date);
              const itemsCount = tx.itemsJson ? parseItemsCountCached(tx.itemsJson) : 0;

              return (
                <div
                  key={tx.id}
                  onClick={() => onEditTransaction(tx)}
                  className="p-3.5 sm:p-4 flex items-center justify-between hover:bg-slate-50/80 dark:hover:bg-slate-800/40 transition-colors cursor-pointer group"
                >
                  <div className="flex items-center gap-3 min-w-0 pr-3">
                    <div
                      className="w-10 h-10 rounded-xl flex items-center justify-center text-lg shrink-0 shadow-xs"
                      style={{
                        backgroundColor: cat?.softBgColor || (isTransfer ? '#EFF6FF' : '#F1F5F9'),
                      }}
                    >
                      {cat?.emoji || (isTransfer ? '⇄' : '🏷️')}
                    </div>

                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-bold text-sm text-slate-900 dark:text-slate-100 truncate group-hover:text-amber-600 dark:group-hover:text-amber-400 transition-colors">
                          {tx.description}
                        </span>
                        {itemsCount > 0 && (
                          <span className="text-[10px] font-semibold bg-amber-100 dark:bg-amber-950 text-amber-800 dark:text-amber-300 px-1.5 py-0.5 rounded-md flex items-center gap-1 shrink-0">
                            <Layers className="w-3 h-3" />
                            <span>{itemsCount} items</span>
                          </span>
                        )}
                      </div>

                      <div className="flex items-center gap-2 text-xs text-slate-500 mt-0.5">
                        <span>{tx.category}</span>
                        <span aria-hidden="true">·</span>
                        <span>{tx.wallet}</span>
                        <span aria-hidden="true">·</span>
                        <span>{dateStr}</span>
                      </div>
                    </div>
                  </div>

                  <div className="text-right shrink-0">
                    <div
                      className={`font-extrabold text-sm sm:text-base tabular-nums ${
                        isIncome
                          ? 'text-emerald-600 dark:text-emerald-400'
                          : isTransfer
                          ? 'text-blue-600 dark:text-blue-400'
                          : 'text-rose-600 dark:text-rose-400'
                      }`}
                    >
                      {isIncome ? '+' : isTransfer ? '' : '-'}
                      {formatMinor(tx.amount, currency)}
                    </div>
                    {tx.count > 1 && (
                      <div className="text-[11px] text-slate-400 font-medium">
                        Qty: {tx.count}
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
});
DashboardView.displayName = 'DashboardView';
