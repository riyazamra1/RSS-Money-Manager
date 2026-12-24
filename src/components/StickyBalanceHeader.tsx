import React from 'react';
import { CurrencyInfo } from '../types';
import { formatMinor } from '../utils/money';
import { TrendingUp, TrendingDown, Wallet as WalletIcon } from 'lucide-react';

interface StickyBalanceHeaderProps {
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  currency: CurrencyInfo;
  title?: string;
  subtitle?: string;
  className?: string;
}

export const StickyBalanceHeader: React.FC<StickyBalanceHeaderProps> = ({
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  currency,
  title,
  subtitle,
  className = '',
}) => {
  const isNegative = totalBalanceMinor < 0;

  return (
    <div
      className={`sticky top-14 z-20 w-full backdrop-blur-md bg-white/95 dark:bg-slate-900/95 border-b border-slate-200/90 dark:border-slate-800/90 transition-all duration-200 shadow-xs ${className}`}
    >
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-2">
        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          {/* Left: Balance metric */}
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="w-7 h-7 rounded-lg bg-amber-500/10 dark:bg-amber-500/20 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0">
              <WalletIcon className="w-3.5 h-3.5" />
            </div>
            <div className="min-w-0">
              <div className="flex items-center gap-1.5 text-[11px] text-slate-500 dark:text-slate-400 leading-tight">
                <span className="font-semibold truncate">{title || 'Total Balance'}</span>
                {subtitle && (
                  <>
                    <span className="text-slate-300 dark:text-slate-700">·</span>
                    <span className="text-slate-400 dark:text-slate-500 text-[10px] truncate">{subtitle}</span>
                  </>
                )}
              </div>
              <div className="flex items-baseline gap-1.5 leading-tight">
                <span
                  className={`text-base sm:text-lg font-extrabold tracking-tight tabular-nums truncate ${
                    isNegative
                      ? 'text-rose-600 dark:text-rose-400'
                      : 'text-slate-900 dark:text-slate-100'
                  }`}
                >
                  {formatMinor(totalBalanceMinor, currency)}
                </span>
                <span className="text-[10px] font-bold tracking-wider uppercase text-slate-400 dark:text-slate-500 bg-slate-100 dark:bg-slate-800 px-1.5 py-0.5 rounded">
                  {currency.code}
                </span>
              </div>
            </div>
          </div>

          {/* Right: Income & Expense metrics (compact website header style) */}
          <div className="flex items-center gap-4 sm:gap-6 text-xs shrink-0">
            {/* Income */}
            <div className="flex items-center gap-1.5">
              <div className="w-5 h-5 rounded-full bg-emerald-500/10 dark:bg-emerald-500/20 text-emerald-600 dark:text-emerald-400 flex items-center justify-center">
                <TrendingUp className="w-3 h-3" />
              </div>
              <div className="leading-tight">
                <div className="text-[10px] text-slate-400 dark:text-slate-500 font-medium">Income</div>
                <div className="font-bold text-emerald-600 dark:text-emerald-400 tabular-nums text-xs sm:text-sm">
                  +{formatMinor(totalIncomeMinor, currency)}
                </div>
              </div>
            </div>

            {/* Divider */}
            <div className="h-6 w-px bg-slate-200 dark:bg-slate-800" />

            {/* Expense */}
            <div className="flex items-center gap-1.5">
              <div className="w-5 h-5 rounded-full bg-rose-500/10 dark:bg-rose-500/20 text-rose-600 dark:text-rose-400 flex items-center justify-center">
                <TrendingDown className="w-3 h-3" />
              </div>
              <div className="leading-tight">
                <div className="text-[10px] text-slate-400 dark:text-slate-500 font-medium">Expenses</div>
                <div className="font-semibold text-rose-600 dark:text-rose-400 tabular-nums text-xs sm:text-sm">
                  -{formatMinor(totalExpenseMinor, currency)}
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
