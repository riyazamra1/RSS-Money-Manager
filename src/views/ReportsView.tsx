import React, { useState, useMemo } from 'react';
import { Transaction, Category, Wallet, CurrencyInfo } from '../types';
import { formatMinor, formatShortDate } from '../utils/money';
import {
  PieChart,
  BarChart3,
  Calendar,
  Wallet as WalletIcon,
  Layers,
  ArrowUpRight,
  ArrowDownRight,
  TrendingUp,
} from 'lucide-react';

interface ReportsViewProps {
  transactions: Transaction[];
  categories: Category[];
  wallets: Wallet[];
  currency: CurrencyInfo;
}

export const ReportsView: React.FC<ReportsViewProps> = ({
  transactions,
  categories,
  wallets,
  currency,
}) => {
  const [period, setPeriod] = useState<'month' | 'year' | 'all'>('month');

  // Filter transactions by period
  const filtered = useMemo(() => {
    const now = new Date();
    return transactions.filter((tx) => {
      const d = new Date(tx.date);
      if (period === 'month') {
        return d.getMonth() === now.getMonth() && d.getFullYear() === now.getFullYear();
      }
      if (period === 'year') {
        return d.getFullYear() === now.getFullYear();
      }
      return true;
    });
  }, [transactions, period]);

  // Aggregate income and expense
  const { totalIncome, totalExpense, netSavings } = useMemo(() => {
    let inc = 0;
    let exp = 0;
    filtered.forEach((tx) => {
      if (tx.type === 'Income') inc += tx.amount;
      if (tx.type === 'Expense') exp += tx.amount;
    });
    return { totalIncome: inc, totalExpense: exp, netSavings: inc - exp };
  }, [filtered]);

  // O(1) lookup maps
  const categoryMap = useMemo(() => {
    const map = new Map<string, Category>();
    for (let i = 0; i < categories.length; i++) {
      map.set(categories[i].name.toLowerCase(), categories[i]);
    }
    return map;
  }, [categories]);

  const walletMap = useMemo(() => {
    const map = new Map<string, Wallet>();
    for (let i = 0; i < wallets.length; i++) {
      map.set(wallets[i].name.toLowerCase(), wallets[i]);
    }
    return map;
  }, [wallets]);

  // Category Breakdown (Expenses)
  const categoryBreakdown = useMemo(() => {
    const map = new Map<string, { total: number; count: number }>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== 'Expense') continue;
      const cat = t.category || 'Other';
      const current = map.get(cat) || { total: 0, count: 0 };
      map.set(cat, { total: current.total + t.amount, count: current.count + 1 });
    }

    const list = Array.from(map.entries()).map(([name, data]) => {
      const catObj = categoryMap.get(name.toLowerCase());
      const pct = totalExpense > 0 ? Math.round((data.total / totalExpense) * 100) : 0;
      return {
        name,
        emoji: catObj?.emoji || '🏷️',
        color: catObj?.accentColor || '#3B82F6',
        total: data.total,
        count: data.count,
        percent: pct,
      };
    });

    return list.sort((a, b) => b.total - a.total);
  }, [filtered, categoryMap, totalExpense]);

  // Wallet Allocation
  const walletBreakdown = useMemo(() => {
    const map = new Map<string, number>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== 'Expense') continue;
      const arrowIdx = t.wallet.indexOf('→');
      const w = (arrowIdx !== -1 ? t.wallet.slice(0, arrowIdx) : t.wallet).trim() || 'Cash';
      map.set(w, (map.get(w) || 0) + t.amount);
    }

    return Array.from(map.entries())
      .map(([name, total]) => {
        const wObj = walletMap.get(name.toLowerCase());
        const pct = totalExpense > 0 ? Math.round((total / totalExpense) * 100) : 0;
        return {
          name,
          icon: wObj?.icon || '💵',
          color: wObj?.color || '#FF5722',
          total,
          percent: pct,
        };
      })
      .sort((a, b) => b.total - a.total);
  }, [filtered, walletMap, totalExpense]);

  // Daily Trends (last 10 days)
  const dailyTrends = useMemo(() => {
    const dayMap = new Map<string, { dateStr: string; amount: number }>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== 'Expense') continue;
      const d = new Date(t.date);
      const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
      const cur = dayMap.get(key);
      if (cur) {
        cur.amount += t.amount;
      } else {
        dayMap.set(key, { dateStr: formatShortDate(t.date), amount: t.amount });
      }
    }

    return Array.from(dayMap.values()).slice(-10);
  }, [filtered]);

  const maxDaily = Math.max(...dailyTrends.map((d) => d.amount), 1);

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Header & Period Switcher */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <PieChart className="w-5 h-5 text-amber-500" />
            <span>Financial Analytics & Reports</span>
          </h1>
          <p className="text-xs text-slate-500">
            Insights on spending trends, category allocation, and income ratios.
          </p>
        </div>

        {/* Period Selector Tabs */}
        <div className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl text-xs w-fit">
          <button
            onClick={() => setPeriod('month')}
            className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
              period === 'month'
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
            }`}
          >
            This Month
          </button>
          <button
            onClick={() => setPeriod('year')}
            className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
              period === 'year'
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
            }`}
          >
            This Year
          </button>
          <button
            onClick={() => setPeriod('all')}
            className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
              period === 'all'
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
            }`}
          >
            All Time
          </button>
        </div>
      </div>

      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
        <div className="bg-white dark:bg-slate-900 p-4.5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-emerald-600 dark:text-emerald-400 mb-1">
            <ArrowUpRight className="w-4 h-4" />
            <span>Period Income</span>
          </div>
          <div className="text-xl sm:text-2xl font-extrabold text-emerald-600 dark:text-emerald-400 tabular-nums">
            +{formatMinor(totalIncome, currency)}
          </div>
        </div>

        <div className="bg-white dark:bg-slate-900 p-4.5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-rose-600 dark:text-rose-400 mb-1">
            <ArrowDownRight className="w-4 h-4" />
            <span>Period Expenses</span>
          </div>
          <div className="text-xl sm:text-2xl font-extrabold text-rose-600 dark:text-rose-400 tabular-nums">
            -{formatMinor(totalExpense, currency)}
          </div>
        </div>

        <div className="bg-white dark:bg-slate-900 p-4.5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-slate-600 dark:text-slate-400 mb-1">
            <TrendingUp className="w-4 h-4" />
            <span>Net Savings Ratio</span>
          </div>
          <div
            className={`text-xl sm:text-2xl font-extrabold tabular-nums ${
              netSavings >= 0 ? 'text-slate-900 dark:text-slate-100' : 'text-rose-600 dark:text-rose-400'
            }`}
          >
            {formatMinor(netSavings, currency)}
          </div>
        </div>
      </div>

      {/* Category Spending Breakdown */}
      <div className="bg-white dark:bg-slate-900 p-6 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <span>Expenses by Category</span>
            <span className="text-xs font-normal text-slate-400">({categoryBreakdown.length})</span>
          </h2>
          <span className="text-xs text-slate-400">Total: {formatMinor(totalExpense, currency)}</span>
        </div>

        {categoryBreakdown.length === 0 ? (
          <div className="text-center py-8 text-xs text-slate-400">
            No expenses recorded in this period.
          </div>
        ) : (
          <div className="space-y-3">
            {categoryBreakdown.map((cat) => (
              <div key={cat.name} className="space-y-1.5">
                <div className="flex items-center justify-between text-xs">
                  <div className="flex items-center gap-2 font-semibold text-slate-800 dark:text-slate-200">
                    <span className="text-base">{cat.emoji}</span>
                    <span>{cat.name}</span>
                    <span className="text-[11px] text-slate-400 font-normal">({cat.count} txns)</span>
                  </div>
                  <div className="flex items-center gap-2 font-bold tabular-nums">
                    <span className="text-slate-900 dark:text-slate-100">
                      {formatMinor(cat.total, currency)}
                    </span>
                    <span className="text-[11px] text-slate-400 w-9 text-right">{cat.percent}%</span>
                  </div>
                </div>

                {/* Bar */}
                <div className="w-full bg-slate-100 dark:bg-slate-800 rounded-full h-2 overflow-hidden">
                  <div
                    className="h-full rounded-full transition-all duration-500"
                    style={{ width: `${cat.percent}%`, backgroundColor: cat.color }}
                  />
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Daily Spending Trend (Last 10 Active Days) */}
      {dailyTrends.length > 0 && (
        <div className="bg-white dark:bg-slate-900 p-6 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100">
            Daily Expense Pace (Recent Active Days)
          </h2>
          <div className="h-40 flex items-end gap-2 sm:gap-4 pt-6 pb-2">
            {dailyTrends.map((d) => {
              const heightPct = Math.max(8, Math.round((d.amount / maxDaily) * 100));
              return (
                <div key={d.dateStr} className="flex-1 flex flex-col items-center gap-2 h-full justify-end group">
                  <span className="text-[10px] font-bold text-slate-500 tabular-nums opacity-0 group-hover:opacity-100 transition-opacity">
                    {formatMinor(d.amount, currency)}
                  </span>
                  <div
                    className="w-full max-w-[36px] bg-amber-400 hover:bg-amber-300 rounded-t-lg transition-all duration-300"
                    style={{ height: `${heightPct}%` }}
                  />
                  <span className="text-[11px] text-slate-400 font-medium truncate">
                    {d.dateStr}
                  </span>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Wallet Allocation Breakdown */}
      <div className="bg-white dark:bg-slate-900 p-6 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4">
        <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
          <span>Expense Outflow by Wallet</span>
        </h2>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          {walletBreakdown.map((w) => (
            <div
              key={w.name}
              className="p-3.5 rounded-xl border border-slate-100 dark:border-slate-800 bg-slate-50/50 dark:bg-slate-800/40 flex items-center justify-between"
            >
              <div className="flex items-center gap-2.5">
                <span className="text-xl">{w.icon}</span>
                <div>
                  <div className="font-bold text-xs text-slate-900 dark:text-slate-100">{w.name}</div>
                  <div className="text-[11px] text-slate-400">{w.percent}% of total expenses</div>
                </div>
              </div>
              <div className="font-extrabold text-sm tabular-nums text-slate-900 dark:text-slate-100">
                {formatMinor(w.total, currency)}
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
