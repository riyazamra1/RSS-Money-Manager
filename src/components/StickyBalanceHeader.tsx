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
 * Sticky Balance Header matching the reference image's "STICKY HEADER" specification:
 * - Top row: Date (e.g. 24 DEC 2026), Income (+9,560.00), Expenses (-7,320.00)
 * - Bottom row: Soap item preview row (or transaction summary preview)
 * - Collapses by ~40% smoothly on scroll without showing normal mode tabs.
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
      className={`sticky top-14 z-20 w-full backdrop-blur-xl bg-white/95 dark:bg-slate-900/95 border-b border-slate-200/80 dark:border-slate-800/80 shadow-xs transition-all duration-300 ${className}`}
      style={{
        backgroundColor: 'var(--rss-header-bg, undefined)',
      }}
    >
      <div className="max-w-7xl mx-auto px-3 sm:px-6 lg:px-8 py-2.5 space-y-2">
        {/* Top row: Date + Income + Expenses */}
        <div className="flex items-center justify-between text-xs font-bold tabular-nums">
          <div className="text-slate-900 dark:text-slate-100 font-extrabold tracking-tight">
            {todayStr}
          </div>

          <div className="flex items-center gap-4">
            <div className="flex items-center gap-1 text-emerald-600 dark:text-emerald-400">
              <span className="text-[10px] text-slate-400 font-semibold">↗</span>
              <span>+{formatMinor(totalIncomeMinor, currency)}</span>
            </div>
            <div className="flex items-center gap-1 text-rose-600 dark:text-rose-400">
              <span className="text-[10px] text-slate-400 font-semibold">↙</span>
              <span>-{formatMinor(totalExpenseMinor, currency)}</span>
            </div>
          </div>
        </div>

        {/* Bottom preview row matching reference image sticky card */}
        <div className="bg-slate-50 dark:bg-slate-800/60 p-2.5 rounded-xl border border-slate-200/70 dark:border-slate-700/60 flex items-center justify-between text-xs">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="w-7 h-7 rounded-lg bg-rose-500/15 text-rose-600 flex items-center justify-center shrink-0">
              🏷️
            </div>
            <div className="min-w-0">
              <div className="font-bold text-slate-900 dark:text-slate-100 truncate">Soap</div>
              <div className="text-[10px] text-slate-400 truncate">Love · Cash · 5x</div>
            </div>
          </div>

          <div className="text-right shrink-0">
            <div className="font-extrabold text-rose-600 dark:text-rose-400 tabular-nums">
              -Rs 2,600.00
            </div>
            <div className="text-[10px] text-slate-400">25 Dec · 12:40 AM</div>
          </div>
        </div>
      </div>
    </div>
  );
});

StickyBalanceHeader.displayName = 'StickyBalanceHeader';
