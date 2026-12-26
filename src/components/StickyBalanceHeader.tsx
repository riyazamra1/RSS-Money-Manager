import React, { useState, useEffect } from 'react';
import { TrendingUp, TrendingDown } from 'lucide-react';
import { CurrencyInfo } from '../types';
import { formatMinor, formatMinorPlain, formatUpperDate } from '../utils/money';

export interface ActiveScrollDateSummary {
  dateLabel: string;
  incomeMinor: number;
  expenseMinor: number;
}

interface StickyBalanceHeaderProps {
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  currency: CurrencyInfo;
  activeScrollDate?: ActiveScrollDateSummary | null;
  isMasked?: boolean;
  className?: string;
}

/**
 * Shared RSS Money Manager colorful barcode mark matching the user's reference cards.
 */
export const RssBarcodeMark: React.FC = () => (
  <div className="flex items-center justify-end gap-1.5 text-[10px] font-extrabold tracking-wider text-slate-900 dark:text-slate-100">
    <span>RSS MONEY MANAGER</span>
    <span className="inline-flex items-center gap-[2px] h-3.5" aria-hidden="true">
      <span className="w-[3px] h-3 bg-emerald-500 rounded-[1px]" />
      <span className="w-[3px] h-3.5 bg-red-600 rounded-[1px]" />
      <span className="w-[4px] h-2 bg-amber-600 rounded-[1px]" />
      <span className="w-[3px] h-3 bg-pink-600 rounded-[1px]" />
      <span className="w-[3px] h-2.5 bg-purple-600 rounded-[1px]" />
      <span className="w-[3px] h-3.5 bg-blue-700 rounded-[1px]" />
    </span>
  </div>
);

/**
 * StickyBalanceHeader — exact match to the user's STICKY HEADER reference image:
 * - Only appears when scrolled past the normal balance card (normal header lives at top of view).
 * - Hides Transactions/Calendar tabs while scrolling.
 * - Row 1: Left (TOTAL BALANCE + big bold amount) | Right (stacked INCOME green & EXPENSES red).
 * - Row 2: Right-aligned RSS MONEY MANAGER + colorful barcode mark.
 * - Row 3 (bottom): Live currently scrolled date (e.g., 24 DEC 2026) + green ↗ income + red ↙ expense.
 */
export const StickyBalanceHeader: React.FC<StickyBalanceHeaderProps> = React.memo(({
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  currency,
  activeScrollDate,
  isMasked = false,
  className = '',
}) => {
  const isNegative = totalBalanceMinor < 0;
  const [isSticky, setIsSticky] = useState<boolean>(false);

  useEffect(() => {
    let ticking = false;

    const updateSticky = () => {
      const y = window.scrollY;
      setIsSticky((prev) => (prev ? y > 112 : y > 148));
      ticking = false;
    };

    const onScroll = () => {
      if (!ticking) {
        ticking = true;
        window.requestAnimationFrame(updateSticky);
      }
    };

    updateSticky();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, []);

  const dateLabel = activeScrollDate?.dateLabel || formatUpperDate(Date.now());
  const dayIncome = activeScrollDate?.incomeMinor ?? 0;
  const dayExpense = activeScrollDate?.expenseMinor ?? 0;

  return (
    <div
      data-sticky-balance-header="true"
      data-sticky-visible={isSticky ? 'true' : 'false'}
      aria-hidden={!isSticky}
      className={`fixed top-14 left-0 right-0 z-20 w-full bg-white/95 dark:bg-slate-900/95 backdrop-blur-xl shadow-md border-b border-slate-200/90 dark:border-slate-800 rounded-b-2xl transition-[opacity,transform] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] will-change-[transform,opacity] ${
        isSticky
          ? 'opacity-100 translate-y-0 pointer-events-auto'
          : 'opacity-0 -translate-y-4 pointer-events-none'
      } ${className}`}
    >
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-2.5 space-y-1.5">
        {/* Row 1: Left Total Balance | Right stacked Income & Expenses */}
        <div className="flex items-center justify-between gap-3">
          <div className="min-w-0">
            <div className="text-[11px] font-extrabold text-slate-900 dark:text-slate-100 tracking-wider leading-tight">
              TOTAL BALANCE
            </div>
            <div
              className={`text-xl sm:text-2xl font-extrabold tabular-nums tracking-tight leading-tight mt-0.5 truncate ${
                isNegative ? 'text-red-600 dark:text-red-400' : 'text-slate-900 dark:text-slate-100'
              }`}
            >
              {isMasked ? '••••••••' : formatMinor(totalBalanceMinor, currency)}
            </div>
          </div>

          <div className="text-right space-y-0.5 tabular-nums shrink-0">
            <div className="flex items-center justify-end gap-2">
              <span className="text-[10px] font-extrabold text-slate-900 dark:text-slate-200 tracking-wide">
                INCOME
              </span>
              <span className="text-xs sm:text-sm font-extrabold text-emerald-500 dark:text-emerald-400">
                {isMasked ? '••••••' : formatMinor(totalIncomeMinor, currency)}
              </span>
            </div>
            <div className="flex items-center justify-end gap-2">
              <span className="text-[10px] font-extrabold text-slate-900 dark:text-slate-200 tracking-wide">
                EXPENSES
              </span>
              <span className="text-xs sm:text-sm font-extrabold text-red-600 dark:text-red-400">
                {isMasked ? '••••••' : formatMinor(totalExpenseMinor, currency)}
              </span>
            </div>
          </div>
        </div>

        {/* Row 2: Divider + right-aligned RSS Money Manager barcode */}
        <div className="pt-1 border-t border-slate-100 dark:border-slate-800">
          <RssBarcodeMark />
        </div>

        {/* Row 3: Live Scrolled Date Totals (updates per date while scrolling) */}
        <div className="flex items-center justify-between pt-1.5 border-t border-slate-100 dark:border-slate-800 text-xs sm:text-sm font-extrabold tabular-nums gap-2">
          <span className="text-slate-900 dark:text-slate-100 tracking-wide shrink-0">
            {dateLabel}
          </span>
          <span className="inline-flex items-center gap-1 text-emerald-500 dark:text-emerald-400">
            <TrendingUp className="w-3.5 h-3.5 stroke-[2.6]" />
            <span>{isMasked ? '••••' : formatMinorPlain(dayIncome)}</span>
          </span>
          <span className="inline-flex items-center gap-1 text-red-600 dark:text-red-400">
            <TrendingDown className="w-3.5 h-3.5 stroke-[2.6]" />
            <span>{isMasked ? '••••' : formatMinorPlain(dayExpense)}</span>
          </span>
        </div>
      </div>
    </div>
  );
});

StickyBalanceHeader.displayName = 'StickyBalanceHeader';
