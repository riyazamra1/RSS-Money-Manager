import React, { useState, useEffect } from 'react';
import { CurrencyInfo } from '../types';
import { formatMinor } from '../utils/money';
import { TrendingUp, TrendingDown } from 'lucide-react';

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
  * Sticky Balance Header matching the user's reference image exactly:
  * - Expanded: Full 96dp card layout with centered TOTAL BALANCE, INCOME, EXPENSES, and colorful RSS barcode.
  * - Compact (Sticky on scroll): Collapses by ~40-45% into a clean single-row header.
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
      setIsCompact(y > 30);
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

  return (
    <div
      data-sticky-balance-header="true"
      className={`sticky top-14 z-20 w-full backdrop-blur-xl bg-white/90 dark:bg-slate-900/90 border-b border-slate-200/80 dark:border-slate-800/80 shadow-xs transition-all duration-300 ${className}`}
      style={{
        backgroundColor: 'var(--rss-header-bg, undefined)',
      }}
    >
      <div className="max-w-7xl mx-auto px-3 sm:px-6 lg:px-8 py-2">
        {isCompact ? (
          /* COMPACT STICKY MODE (~40-45% collapsed single row) */
          <div className="flex items-center justify-between text-xs py-0.5">
            {/* Total Balance Left */}
            <div className="flex items-center gap-2 min-w-0">
              <span className="text-[10px] font-bold text-slate-500 dark:text-slate-400 uppercase tracking-wider">
                TOTAL BALANCE
              </span>
              <span
                className={`font-extrabold text-sm sm:text-base tabular-nums tracking-tight ${
                  isNegative ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
                }`}
              >
                {formatMinor(totalBalanceMinor, currency)}
              </span>
            </div>

            {/* Income & Expenses Right */}
            <div className="flex items-center gap-3 text-xs shrink-0 tabular-nums">
              <div className="flex items-center gap-1">
                <span className="text-[10px] text-slate-400">INCOME</span>
                <span className="font-bold text-emerald-600 dark:text-emerald-400">
                  +{formatMinor(totalIncomeMinor, currency)}
                </span>
              </div>
              <div className="text-slate-300 dark:text-slate-700">·</div>
              <div className="flex items-center gap-1">
                <span className="text-[10px] text-slate-400">EXPENSES</span>
                <span className="font-semibold text-rose-600 dark:text-rose-400">
                  -{formatMinor(totalExpenseMinor, currency)}
                </span>
              </div>
            </div>
          </div>
        ) : (
          /* EXPANDED NORMAL MODE (96dp balanced card with RSS Barcode) */
          <div className="bg-slate-50/80 dark:bg-slate-800/40 rounded-2xl p-3 border border-slate-200/60 dark:border-slate-700/60 text-center space-y-2">
            <div className="text-[11px] font-extrabold uppercase tracking-widest text-slate-400 dark:text-slate-500">
              TOTAL BALANCE
            </div>
            <div
              className={`text-2xl sm:text-3xl font-extrabold tabular-nums tracking-tight ${
                isNegative ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
              }`}
            >
              {formatMinor(totalBalanceMinor, currency)}
            </div>

            <div className="flex items-center justify-between pt-2 border-t border-slate-200/60 dark:border-slate-700/60 text-xs tabular-nums">
              <div>
                <span className="text-[10px] font-bold text-slate-400 uppercase mr-1">INCOME</span>
                <span className="font-bold text-emerald-600 dark:text-emerald-400">
                  +{formatMinor(totalIncomeMinor, currency)}
                </span>
              </div>

              {/* Colorful RSS Barcode */}
              <div className="flex items-center gap-0.5">
                <span className="text-[9px] font-bold text-slate-400 mr-1 hidden sm:inline">RSS MONEY MANAGER</span>
                <div className="flex items-center gap-0.5 h-3">
                  <div className="w-1 h-3 bg-amber-500 rounded-xs" />
                  <div className="w-1 h-2 bg-rose-500 rounded-xs" />
                  <div className="w-1.5 h-3.5 bg-blue-500 rounded-xs" />
                  <div className="w-1 h-2.5 bg-emerald-500 rounded-xs" />
                  <div className="w-1 h-3 bg-teal-500 rounded-xs" />
                  <div className="w-1 h-2 bg-purple-500 rounded-xs" />
                </div>
              </div>

              <div>
                <span className="text-[10px] font-bold text-slate-400 uppercase mr-1">EXPENSES</span>
                <span className="font-semibold text-rose-600 dark:text-rose-400">
                  -{formatMinor(totalExpenseMinor, currency)}
                </span>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
});

StickyBalanceHeader.displayName = 'StickyBalanceHeader';
