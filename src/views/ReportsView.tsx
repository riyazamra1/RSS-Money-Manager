import React, { useState, useMemo, useRef } from 'react';
import { Transaction, Category, Wallet, CurrencyInfo } from '../types';
import { formatMinor, formatShortDate, parseItemsCountCached } from '../utils/money';
import { useSwipeNavigation } from '../hooks/useSwipeNavigation';
import {
  PieChart,
  ChevronLeft,
  ChevronRight,
  ChevronRight as RowChevron,
  ArrowUpRight,
  ArrowDownRight,
  TrendingUp,
  X,
  Calendar,
} from 'lucide-react';

interface ReportsViewProps {
  transactions: Transaction[];
  categories: Category[];
  wallets: Wallet[];
  currency: CurrencyInfo;
  onEditTransaction?: (tx: Transaction) => void;
}

const STAT_TYPES = ['Expense', 'Income'] as const;
const STAT_PERIODS = ['month', 'year', 'all'] as const;

export const ReportsView: React.FC<ReportsViewProps> = ({
  transactions,
  categories,
  wallets,
  currency,
  onEditTransaction,
}) => {
  const [period, setPeriod] = useState<'month' | 'year' | 'all'>('month');
  const [periodOffset, setPeriodOffset] = useState<number>(0);
  const [selectedType, setSelectedType] = useState<'Expense' | 'Income'>('Expense');
  const [detailTarget, setDetailTarget] = useState<{
    kind: 'category' | 'wallet';
    name: string;
  } | null>(null);

  const typeTabsRef = useRef<HTMLDivElement>(null);
  const periodTabsRef = useRef<HTMLDivElement>(null);
  const detailModalRef = useRef<HTMLDivElement>(null);

  useSwipeNavigation(typeTabsRef, {
    tabs: STAT_TYPES,
    activeTab: selectedType,
    onSelectTab: (tab) => setSelectedType(tab as 'Expense' | 'Income'),
    minSwipeDistance: 32,
    allowButtons: true,
  });

  useSwipeNavigation(periodTabsRef, {
    tabs: STAT_PERIODS,
    activeTab: period,
    onSelectTab: (tab) => {
      setPeriod(tab as 'month' | 'year' | 'all');
      setPeriodOffset(0);
    },
    minSwipeDistance: 32,
    allowButtons: true,
  });

  useSwipeNavigation(detailModalRef, {
    tabs: STAT_TYPES,
    activeTab: selectedType,
    onSelectTab: (tab) => setSelectedType(tab as 'Expense' | 'Income'),
    disabled: !detailTarget,
    minSwipeDistance: 48,
    allowInsideDialog: true,
    allowButtons: true,
  });

  const { targetDate, periodLabel } = useMemo(() => {
    const now = new Date();
    if (period === 'month') {
      const target = new Date(now.getFullYear(), now.getMonth() + periodOffset, 1);
      const label = target.toLocaleDateString(undefined, { month: 'short', year: 'numeric' });
      return { targetDate: target, periodLabel: label };
    }
    if (period === 'year') {
      const targetYear = now.getFullYear() + periodOffset;
      const target = new Date(targetYear, 0, 1);
      return { targetDate: target, periodLabel: String(targetYear) };
    }
    return { targetDate: now, periodLabel: 'All Time' };
  }, [period, periodOffset]);

  // Filter transactions by selected period and date offset
  const filtered = useMemo(() => {
    return transactions.filter((tx) => {
      const d = new Date(tx.date);
      if (period === 'month') {
        return (
          d.getMonth() === targetDate.getMonth() &&
          d.getFullYear() === targetDate.getFullYear()
        );
      }
      if (period === 'year') {
        return d.getFullYear() === targetDate.getFullYear();
      }
      return true;
    });
  }, [transactions, period, targetDate]);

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

  const activeTypeTotal = selectedType === 'Expense' ? totalExpense : totalIncome;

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

  // Category Breakdown for selectedType (Expense or Income)
  const categoryBreakdown = useMemo(() => {
    const map = new Map<string, { total: number; count: number }>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== selectedType) continue;
      const cat = (t.category || 'Other').trim() || 'Other';
      const current = map.get(cat) || { total: 0, count: 0 };
      map.set(cat, { total: current.total + t.amount, count: current.count + 1 });
    }

    const list = Array.from(map.entries()).map(([name, data]) => {
      const catObj = categoryMap.get(name.toLowerCase());
      const pct = activeTypeTotal > 0 ? Math.round((data.total / activeTypeTotal) * 100) : 0;
      return {
        name,
        emoji: catObj?.emoji || '🏷️',
        color: catObj?.accentColor || (selectedType === 'Income' ? '#10B981' : '#3B82F6'),
        total: data.total,
        count: data.count,
        percent: pct,
      };
    });

    return list.sort((a, b) => b.total - a.total);
  }, [filtered, categoryMap, selectedType, activeTypeTotal]);

  // Wallet Allocation for selectedType
  const walletBreakdown = useMemo(() => {
    const map = new Map<string, { total: number; count: number }>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== selectedType) continue;
      const arrowIdx = t.wallet.indexOf('→');
      const w = (arrowIdx !== -1 ? t.wallet.slice(0, arrowIdx) : t.wallet).trim() || 'Cash';
      const cur = map.get(w) || { total: 0, count: 0 };
      map.set(w, { total: cur.total + t.amount, count: cur.count + 1 });
    }

    return Array.from(map.entries())
      .map(([name, data]) => {
        const wObj = walletMap.get(name.toLowerCase());
        const pct = activeTypeTotal > 0 ? Math.round((data.total / activeTypeTotal) * 100) : 0;
        return {
          name,
          icon: wObj?.icon || '💵',
          color: wObj?.color || '#FF5722',
          total: data.total,
          count: data.count,
          percent: pct,
        };
      })
      .sort((a, b) => b.total - a.total);
  }, [filtered, walletMap, selectedType, activeTypeTotal]);

  // Daily Trends for selectedType (last 10 active days)
  const dailyTrends = useMemo(() => {
    const dayMap = new Map<string, { dateStr: string; amount: number }>();
    for (let i = 0; i < filtered.length; i++) {
      const t = filtered[i];
      if (t.type !== selectedType) continue;
      const d = new Date(t.date);
      const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(
        d.getDate()
      ).padStart(2, '0')}`;
      const cur = dayMap.get(key);
      if (cur) {
        cur.amount += t.amount;
      } else {
        dayMap.set(key, { dateStr: formatShortDate(t.date), amount: t.amount });
      }
    }

    return Array.from(dayMap.values()).slice(-10);
  }, [filtered, selectedType]);

  const maxDaily = Math.max(...dailyTrends.map((d) => d.amount), 1);

  // Drill-down transactions for clicked Category / Wallet strictly filtered by active Statistics date & option
  const detailTransactions = useMemo(() => {
    if (!detailTarget) return [];
    const targetLower = detailTarget.name.trim().toLowerCase();
    return filtered
      .filter((tx) => {
        if (tx.type !== selectedType) return false;
        if (detailTarget.kind === 'wallet') {
          const arrowIdx = tx.wallet.indexOf('→');
          const primaryWallet =
            (arrowIdx !== -1 ? tx.wallet.slice(0, arrowIdx) : tx.wallet).trim() || 'Cash';
          return primaryWallet.toLowerCase() === targetLower;
        }
        const cat = (tx.category || 'Other').trim() || 'Other';
        return cat.toLowerCase() === targetLower;
      })
      .sort((a, b) => b.date - a.date);
  }, [detailTarget, filtered, selectedType]);

  const detailTotalMinor = useMemo(
    () => detailTransactions.reduce((sum, tx) => sum + tx.amount, 0),
    [detailTransactions]
  );

  const detailPercent =
    activeTypeTotal > 0 ? Math.round((detailTotalMinor / activeTypeTotal) * 100) : 0;

  const detailMeta = useMemo(() => {
    if (!detailTarget) return { emoji: '🏷️', color: '#3B82F6' };
    if (detailTarget.kind === 'wallet') {
      const wObj = walletMap.get(detailTarget.name.toLowerCase());
      return { emoji: wObj?.icon || '💵', color: wObj?.color || '#FF5722' };
    }
    const cObj = categoryMap.get(detailTarget.name.toLowerCase());
    return {
      emoji: cObj?.emoji || '🏷️',
      color: cObj?.accentColor || (selectedType === 'Income' ? '#10B981' : '#3B82F6'),
    };
  }, [detailTarget, categoryMap, walletMap, selectedType]);

  return (
    <div
      className="space-y-6 pb-20 bg-slate-50 dark:bg-slate-950 rounded-2xl animate-in fade-in duration-150"
      style={{ backgroundColor: 'var(--rss-surface-bg, undefined)' }}
    >
      {/* Header & Controls */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <PieChart className="w-5 h-5 text-amber-500" />
            <span>Financial Analytics &amp; Reports</span>
          </h1>
          <p className="text-xs text-slate-500">
            Tap any category or wallet below to inspect transactions for {periodLabel}.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {/* Expense / Income Option Toggle (swipeable & clickable) */}
          <div
            ref={typeTabsRef}
            data-no-swipe="true"
            className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl text-xs"
          >
            {STAT_TYPES.map((t) => (
              <button
                key={t}
                type="button"
                onClick={() => setSelectedType(t)}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                  selectedType === t
                    ? t === 'Expense'
                      ? 'bg-rose-500 text-white shadow-xs'
                      : 'bg-emerald-500 text-white shadow-xs'
                    : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                {t}
              </button>
            ))}
          </div>

          {/* Period Selector Tabs (swipeable & clickable) */}
          <div
            ref={periodTabsRef}
            data-no-swipe="true"
            className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl text-xs w-fit"
          >
            <button
              type="button"
              onClick={() => {
                setPeriod('month');
                setPeriodOffset(0);
              }}
              className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                period === 'month'
                  ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                  : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              Month
            </button>
            <button
              type="button"
              onClick={() => {
                setPeriod('year');
                setPeriodOffset(0);
              }}
              className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                period === 'year'
                  ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                  : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              Year
            </button>
            <button
              type="button"
              onClick={() => {
                setPeriod('all');
                setPeriodOffset(0);
              }}
              className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                period === 'all'
                  ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                  : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              All Time
            </button>
          </div>

          {/* Date Stepper */}
          {period !== 'all' && (
            <div className="flex items-center gap-1 px-1.5 py-1 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 rounded-xl text-xs">
              <button
                type="button"
                onClick={() => setPeriodOffset((o) => o - 1)}
                className="p-1 rounded-lg text-slate-500 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800"
                aria-label="Previous period"
              >
                <ChevronLeft className="w-3.5 h-3.5" />
              </button>
              <span className="px-2 font-bold text-slate-800 dark:text-slate-100 min-w-[76px] text-center">
                {periodLabel}
              </span>
              <button
                type="button"
                onClick={() => setPeriodOffset((o) => o + 1)}
                className="p-1 rounded-lg text-slate-500 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800"
                aria-label="Next period"
              >
                <ChevronRight className="w-3.5 h-3.5" />
              </button>
            </div>
          )}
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

      {/* Category Spending / Income Breakdown */}
      <div className="bg-white dark:bg-slate-900 p-6 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <span>{selectedType === 'Income' ? 'Income by Category' : 'Expenses by Category'}</span>
            <span className="text-xs font-normal text-slate-400">({categoryBreakdown.length})</span>
          </h2>
          <span className="text-xs text-slate-400">
            {periodLabel} · Total: {formatMinor(activeTypeTotal, currency)}
          </span>
        </div>

        {categoryBreakdown.length === 0 ? (
          <div className="text-center py-8 text-xs text-slate-400">
            No {selectedType.toLowerCase()} recorded for {periodLabel}.
          </div>
        ) : (
          <div className="space-y-2">
            {categoryBreakdown.map((cat) => (
              <button
                key={cat.name}
                type="button"
                onClick={() => setDetailTarget({ kind: 'category', name: cat.name })}
                className="w-full text-left p-2.5 -mx-2.5 rounded-xl hover:bg-slate-50 dark:hover:bg-slate-800/70 transition-colors space-y-1.5 group cursor-pointer"
              >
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
                    <RowChevron className="w-3.5 h-3.5 text-slate-300 group-hover:text-slate-500 dark:group-hover:text-slate-300 transition-colors" />
                  </div>
                </div>

                {/* Bar */}
                <div className="w-full bg-slate-100 dark:bg-slate-800 rounded-full h-2 overflow-hidden">
                  <div
                    className="h-full rounded-full transition-all duration-500"
                    style={{ width: `${cat.percent}%`, backgroundColor: cat.color }}
                  />
                </div>
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Daily Trend (Last 10 Active Days) */}
      {dailyTrends.length > 0 && (
        <div className="bg-white dark:bg-slate-900 p-6 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-4">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100">
            Daily {selectedType} Pace ({periodLabel})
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
                    className={`w-full max-w-[36px] rounded-t-lg transition-all duration-300 ${
                      selectedType === 'Income'
                        ? 'bg-emerald-400 hover:bg-emerald-300'
                        : 'bg-amber-400 hover:bg-amber-300'
                    }`}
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
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <span>{selectedType === 'Income' ? 'Income Inflow by Wallet' : 'Expense Outflow by Wallet'}</span>
          </h2>
          <span className="text-xs text-slate-400">{periodLabel}</span>
        </div>

        {walletBreakdown.length === 0 ? (
          <div className="text-center py-6 text-xs text-slate-400">
            No {selectedType.toLowerCase()} transactions in this period.
          </div>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            {walletBreakdown.map((w) => (
              <button
                key={w.name}
                type="button"
                onClick={() => setDetailTarget({ kind: 'wallet', name: w.name })}
                className="w-full text-left p-3.5 rounded-xl border border-slate-100 dark:border-slate-800 bg-slate-50/50 dark:bg-slate-800/40 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors flex items-center justify-between cursor-pointer"
              >
                <div className="flex items-center gap-2.5">
                  <span className="text-xl">{w.icon}</span>
                  <div>
                    <div className="font-bold text-xs text-slate-900 dark:text-slate-100">{w.name}</div>
                    <div className="text-[11px] text-slate-400">
                      {w.percent}% · {w.count} txns
                    </div>
                  </div>
                </div>
                <div className="flex items-center gap-1.5 font-extrabold text-sm tabular-nums text-slate-900 dark:text-slate-100">
                  <span>{formatMinor(w.total, currency)}</span>
                  <RowChevron className="w-4 h-4 text-slate-400" />
                </div>
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Category / Wallet Details Drill-down Modal */}
      {detailTarget && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`${detailTarget.name} details`}
          className="fixed inset-0 z-50 bg-slate-950/75 backdrop-blur-xs flex items-end sm:items-center justify-center p-0 sm:p-4 animate-in fade-in"
          onClick={() => setDetailTarget(null)}
        >
          <div
            ref={detailModalRef}
            onClick={(e) => e.stopPropagation()}
            className="bg-white dark:bg-slate-900 w-full max-w-xl max-h-[88vh] rounded-t-3xl sm:rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl flex flex-col overflow-hidden"
          >
            {/* Modal Header */}
            <div className="px-4 py-3.5 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3 bg-slate-50 dark:bg-slate-800/60 shrink-0">
              <div className="flex items-center gap-2.5 min-w-0">
                <span
                  className="w-9 h-9 rounded-xl flex items-center justify-center text-lg shrink-0"
                  style={{ backgroundColor: `${detailMeta.color}20` }}
                >
                  {detailMeta.emoji}
                </span>
                <div className="min-w-0">
                  <h3 className="font-bold text-sm sm:text-base text-slate-900 dark:text-slate-100 truncate">
                    {detailTarget.name}
                  </h3>
                  <div className="text-[11px] font-semibold text-slate-500 flex items-center gap-1.5">
                    <span>{selectedType}</span>
                    <span>·</span>
                    <span className="inline-flex items-center gap-1">
                      <Calendar className="w-3 h-3" />
                      {periodLabel}
                    </span>
                  </div>
                </div>
              </div>

              <button
                type="button"
                onClick={() => setDetailTarget(null)}
                className="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 dark:hover:text-slate-200"
                aria-label="Close details"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {/* Option & Period Switch Bar inside Modal */}
            <div className="px-4 py-2.5 border-b border-slate-100 dark:border-slate-800 flex flex-wrap items-center justify-between gap-2 bg-slate-50/40 dark:bg-slate-900 shrink-0">
              <div className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-lg text-xs">
                {STAT_TYPES.map((t) => (
                  <button
                    key={t}
                    type="button"
                    onClick={() => setSelectedType(t)}
                    className={`px-2.5 py-1 rounded-md font-bold transition-colors ${
                      selectedType === t
                        ? t === 'Expense'
                          ? 'bg-rose-500 text-white'
                          : 'bg-emerald-500 text-white'
                        : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-200'
                    }`}
                  >
                    {t}
                  </button>
                ))}
              </div>

              {period !== 'all' && (
                <div className="flex items-center gap-1 text-xs font-bold">
                  <button
                    type="button"
                    onClick={() => setPeriodOffset((o) => o - 1)}
                    className="p-1 rounded-md hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-500"
                    aria-label="Previous period"
                  >
                    <ChevronLeft className="w-4 h-4" />
                  </button>
                  <span className="px-1.5 text-slate-700 dark:text-slate-200">{periodLabel}</span>
                  <button
                    type="button"
                    onClick={() => setPeriodOffset((o) => o + 1)}
                    className="p-1 rounded-md hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-500"
                    aria-label="Next period"
                  >
                    <ChevronRight className="w-4 h-4" />
                  </button>
                </div>
              )}
            </div>

            {/* Summary Strip */}
            <div className="px-4 py-3 bg-slate-50/70 dark:bg-slate-800/30 border-b border-slate-100 dark:border-slate-800 flex items-center justify-between shrink-0">
              <div>
                <div className="text-[11px] font-semibold text-slate-500">
                  {detailTransactions.length} transaction{detailTransactions.length === 1 ? '' : 's'} · {detailPercent}% of period {selectedType.toLowerCase()}
                </div>
                <div
                  className={`text-lg sm:text-xl font-extrabold tabular-nums mt-0.5 ${
                    selectedType === 'Income'
                      ? 'text-emerald-600 dark:text-emerald-400'
                      : 'text-rose-600 dark:text-rose-400'
                  }`}
                >
                  {selectedType === 'Income' ? '+' : '-'}
                  {formatMinor(detailTotalMinor, currency)}
                </div>
              </div>
              <span className="text-[10px] font-semibold text-slate-400">
                Swipe left/right to switch Expense ↔ Income
              </span>
            </div>

            {/* Transaction Rows */}
            <div className="flex-1 overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800 p-2">
              {detailTransactions.length === 0 ? (
                <div className="py-12 text-center text-xs text-slate-400">
                  No {selectedType.toLowerCase()} transactions in {detailTarget.name} for {periodLabel}.
                </div>
              ) : (
                detailTransactions.map((tx) => {
                  const itemsCount = parseItemsCountCached(tx.itemsJson);
                  return (
                    <button
                      key={tx.id}
                      type="button"
                      onClick={() => onEditTransaction?.(tx)}
                      className="w-full text-left px-3 py-2.5 rounded-xl hover:bg-slate-50 dark:hover:bg-slate-800/60 transition-colors flex items-center justify-between gap-3"
                    >
                      <div className="min-w-0">
                        <div className="font-semibold text-xs sm:text-sm text-slate-900 dark:text-slate-100 truncate">
                          {tx.description || tx.category}
                        </div>
                        <div className="text-[11px] text-slate-400 flex items-center gap-1.5 mt-0.5">
                          <span>{formatShortDate(tx.date)}</span>
                          <span>·</span>
                          <span>{tx.wallet}</span>
                          {itemsCount > 0 && (
                            <>
                              <span>·</span>
                              <span className="text-amber-600 dark:text-amber-400 font-semibold">
                                {itemsCount} items
                              </span>
                            </>
                          )}
                        </div>
                      </div>
                      <div
                        className={`font-extrabold text-xs sm:text-sm tabular-nums shrink-0 ${
                          tx.type === 'Income'
                            ? 'text-emerald-600 dark:text-emerald-400'
                            : 'text-rose-600 dark:text-rose-400'
                        }`}
                      >
                        {tx.type === 'Income' ? '+' : '-'}
                        {formatMinor(tx.amount, currency)}
                      </div>
                    </button>
                  );
                })
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
