import React, { useState, useEffect } from 'react';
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

/**
 * Global full-width sticky balance header.
 * Smoothly compacts by ~45% height when scrolling (62px -> 34px)
 * while preserving all balance figures, typography, colors, and identity.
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
      // Hysteresis prevents flickering around the threshold
      setIsCompact((prev) => {
        if (!prev && y > 40) return true;
        if (prev && y < 16) return false;
        return prev;
      });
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
      className={`sticky top-14 z-20 w-full backdrop-blur-md bg-white/95 dark:bg-slate-900/95 border-b border-slate-200/90 dark:border-slate-800/90 shadow-xs transition-[background-color,border-color,box-shadow] duration-200 ${className}`}
      style={{
        backgroundColor: 'var(--rss-header-bg, undefined)',
      }}
    >
      <div
        className={`max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 transition-[padding] duration-200 ease-out ${
          isCompact ? 'py-1' : 'py-2.5'
        }`}
      >
        <div
          className={`flex items-center justify-between gap-x-3 transition-[min-height] duration-200 ease-out ${
            isCompact ? 'min-h-[26px]' : 'min-h-[42px] flex-wrap gap-y-1'
          }`}
        >
          {/* Left: Balance metric */}
          <div className="flex items-center gap-2 min-w-0">
            <div
              className={`rounded-lg bg-amber-500/10 dark:bg-amber-500/20 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0 transition-all duration-200 ${
                isCompact ? 'w-5 h-5' : 'w-7 h-7'
              }`}
            >
              <WalletIcon className={isCompact ? 'w-3 h-3' : 'w-3.5 h-3.5'} />
            </div>

            {isCompact ? (
              <div className="flex items-center gap-2 min-w-0">
                <span className="hidden sm:inline text-[10px] font-semibold text-slate-500 dark:text-slate-400 truncate max-w-[140px]">
                  {title || 'Total Balance'}
                </span>
                <span
                  className={`text-sm sm:text-base font-extrabold tracking-tight tabular-nums whitespace-nowrap ${
                    isNegative
                      ? 'text-rose-600 dark:text-rose-400'
                      : 'text-slate-900 dark:text-slate-100'
                  }`}
                >
                  {formatMinor(totalBalanceMinor, currency)}
                </span>
                <span className="hidden xs:inline text-[9px] font-bold tracking-wider uppercase text-slate-400 dark:text-slate-500 bg-slate-100 dark:bg-slate-800 px-1 py-0.2 rounded">
                  {currency.code}
                </span>
              </div>
            ) : (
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
            )}
          </div>

          {/* Right: Income & Expense metrics */}
          <div
            className={`flex items-center text-xs shrink-0 transition-all duration-200 ${
              isCompact ? 'gap-2.5 sm:gap-4' : 'gap-4 sm:gap-6'
            }`}
          >
            {/* Income */}
            <div className="flex items-center gap-1">
              <div
                className={`rounded-full bg-emerald-500/10 dark:bg-emerald-500/20 text-emerald-600 dark:text-emerald-400 flex items-center justify-center transition-all duration-200 ${
                  isCompact ? 'w-4 h-4' : 'w-5 h-5'
                }`}
              >
                <TrendingUp className={isCompact ? 'w-2.5 h-2.5' : 'w-3 h-3'} />
              </div>
              <div className="leading-tight flex items-center gap-1">
                {!isCompact && (
                  <div className="text-[10px] text-slate-400 dark:text-slate-500 font-medium">
                    Income
                  </div>
                )}
                <div
                  className={`font-bold text-emerald-600 dark:text-emerald-400 tabular-nums whitespace-nowrap ${
                    isCompact ? 'text-[11px] sm:text-xs' : 'text-xs sm:text-sm'
                  }`}
                >
                  +{formatMinor(totalIncomeMinor, currency)}
                </div>
              </div>
            </div>

            {/* Divider */}
            <div
              className={`w-px bg-slate-200 dark:bg-slate-800 transition-all duration-200 ${
                isCompact ? 'h-3.5' : 'h-6'
              }`}
            />

            {/* Expense */}
            <div className="flex items-center gap-1">
              <div
                className={`rounded-full bg-rose-500/10 dark:bg-rose-500/20 text-rose-600 dark:text-rose-400 flex items-center justify-center transition-all duration-200 ${
                  isCompact ? 'w-4 h-4' : 'w-5 h-5'
                }`}
              >
                <TrendingDown className={isCompact ? 'w-2.5 h-2.5' : 'w-3 h-3'} />
              </div>
              <div className="leading-tight flex items-center gap-1">
                {!isCompact && (
                  <div className="text-[10px] text-slate-400 dark:text-slate-500 font-medium">
                    Expenses
                  </div>
                )}
                <div
                  className={`font-semibold text-rose-600 dark:text-rose-400 tabular-nums whitespace-nowrap ${
                    isCompact ? 'text-[11px] sm:text-xs' : 'text-xs sm:text-sm'
                  }`}
                >
                  -{formatMinor(totalExpenseMinor, currency)}
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
});

StickyBalanceHeader.displayName = 'StickyBalanceHeader';
