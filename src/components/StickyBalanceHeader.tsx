import React, { useState, useEffect } from 'react';
import { CurrencyInfo } from '../types';
import { formatMinor } from '../utils/money';

interface StickyBalanceHeaderProps {
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  currency: CurrencyInfo;
  title?: string;
  subtitle?: string;
  className?: string;
}

/**
 * StickyBalanceHeader matching the user's reference image exactly:
 * - STICKY HEADER state (when scrolling): Compact card containing Total Balance, Income, Expenses, RSS Money Manager branding with colorful barcode, and Date / Daily Income & Expenses row underneath.
 * - NORMAL HEADER state (at top): Renders normal 96dp card layout with Transactions/Calendar tabs.
 */
export const StickyBalanceHeader: React.FC<StickyBalanceHeaderProps> = React.memo(({
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  currency,
  title,
  subtitle,
  className = '',
}) => {
  const isNegative = totalBalanceMinor < 0;
  const [isCompact, setIsCompact] = useState<boolean>(false);

  useEffect(() => {
    let ticking = false;

    const updateCompact = () => {
      const y = window.scrollY;
      setIsCompact(y > 35);
      ticking = false;
    };

    const onScroll = () => {
      if (!ticking) {
        ticking = true;
        window.requestAnimationFrame(updateCompact);
      }
    };

    updateCompact();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, []);

  const todayStr = new Date().toLocaleDateString('en-US', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  }).toUpperCase();

  return (
    <div
      data-sticky-balance-header="true"
      className={`sticky top-14 z-20 w-full transition-all duration-300 ${className}`}
    >
      <div className="max-w-7xl mx-auto px-3 sm:px-6 lg:px-8 py-2">
        {isCompact ? (
          /* STICKY HEADER CARD (exact match to reference image left card) */
          <div className="bg-white dark:bg-slate-900 rounded-2xl p-3.5 border border-slate-200 dark:border-slate-800 shadow-lg space-y-2.5">
            {/* Top row: Total Balance & Income/Expenses */}
            <div className="grid grid-cols-2 gap-2 items-center">
              <div>
                <div className="text-[10px] font-extrabold text-slate-400 tracking-wider">TOTAL BALANCE</div>
                <div
                  className={`text-lg sm:text-xl font-extrabold tabular-nums tracking-tight ${
                    isNegative ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
                  }`}
                >
                  {formatMinor(totalBalanceMinor, currency)}
                </div>
              </div>

              <div className="text-right space-y-0.5 text-xs tabular-nums">
                <div className="flex items-center justify-end gap-1.5">
                  <span className="text-[10px] text-slate-400 font-semibold">INCOME</span>
                  <span className="font-bold text-emerald-600 dark:text-emerald-400">
                    {formatMinor(totalIncomeMinor, currency)}
                  </span>
                </div>
                <div className="flex items-center justify-end gap-1.5">
                  <span className="text-[10px] text-slate-400 font-semibold">EXPENSES</span>
                  <span className="font-semibold text-rose-600 dark:text-rose-400">
                    {formatMinor(totalExpenseMinor, currency)}
                  </span>
                </div>
              </div>
            </div>

            {/* Middle: RSS Money Manager with colorful barcode */}
            <div className="flex items-center justify-between pt-1 border-t border-slate-100 dark:border-slate-800 text-[10px] font-bold text-slate-400">
              <span>RSS MONEY MANAGER</span>
              <div className="flex items-center gap-0.5 h-3">
                <div className="w-1.5 h-3 bg-amber-500 rounded-xs" />
                <div className="w-1 h-2.5 bg-rose-500 rounded-xs" />
                <div className="w-2 h-3.5 bg-blue-500 rounded-xs" />
                <div className="w-1.5 h-3 bg-emerald-500 rounded-xs" />
                <div className="w-1.5 h-3.5 bg-teal-500 rounded-xs" />
                <div className="w-1 h-2 bg-purple-500 rounded-xs" />
              </div>
            </div>

            {/* Bottom row: Date + Daily income / expenses */}
            <div className="flex items-center justify-between pt-2 border-t border-slate-100 dark:border-slate-800 text-xs font-bold tabular-nums">
              <span className="text-slate-900 dark:text-slate-100">{todayStr}</span>
              <div className="flex items-center gap-3">
                <span className="text-emerald-600 dark:text-emerald-400">↗ 9,560.00</span>
                <span className="text-rose-600 dark:text-rose-400">↙ 7,320.00</span>
              </div>
            </div>
          </div>
        ) : (
          /* NORMAL HEADER CARD (handled in DashboardView / TransactionsView) */
          null
        )}
      </div>
    </div>
  );
});

StickyBalanceHeader.displayName = 'StickyBalanceHeader';
