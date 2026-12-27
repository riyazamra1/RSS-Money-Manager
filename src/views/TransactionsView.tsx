import React, { useState, useMemo, useEffect, useRef } from 'react';
import {
  Transaction,
  Wallet,
  Category,
  CurrencyInfo,
} from '../types';
import {
  formatMinor,
  parseItemsCountCached,
  parseItemNamesLowerCached,
  formatShortDate,
  formatGroupDate,
  formatUpperDate,
} from '../utils/money';
import { RssBarcodeMark, ActiveScrollDateSummary } from '../components/StickyBalanceHeader';
import { useSwipeNavigation } from '../hooks/useSwipeNavigation';
import {
  Search,
  Filter,
  Layers,
  LayoutList,
  LayoutGrid,
  Trash2,
  Pencil,
  X,
  ArrowUpDown,
  Eye,
  EyeOff,
} from 'lucide-react';

const EDGE_SWIPE_ZONE_PX = 40;
const ROW_SWIPE_THRESHOLD_PX = 68;

interface SwipeableTransactionRowProps {
  tx: Transaction;
  onEdit: (tx: Transaction) => void;
  onRequestDelete: (tx: Transaction) => void;
  children: React.ReactNode;
}

const SwipeableTransactionRow: React.FC<SwipeableTransactionRowProps> = ({
  tx,
  onEdit,
  onRequestDelete,
  children,
}) => {
  const [offsetX, setOffsetX] = useState(0);
  const [isDragging, setIsDragging] = useState(false);
  const startXRef = useRef(0);
  const startYRef = useRef(0);
  const trackingRef = useRef(false);
  const lockedHorizontalRef = useRef(false);
  const didSwipeRef = useRef(false);
  const latestOffsetRef = useRef(0);

  const handleTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.touches.length !== 1) {
      trackingRef.current = false;
      return;
    }
    const touch = e.touches[0];
    const viewportWidth = typeof window !== 'undefined' ? window.innerWidth : 0;
    if (
      viewportWidth > 0 &&
      (touch.clientX <= EDGE_SWIPE_ZONE_PX || touch.clientX >= viewportWidth - EDGE_SWIPE_ZONE_PX)
    ) {
      // Reserve outer screen edge touches for horizontal tab navigation.
      trackingRef.current = false;
      return;
    }
    startXRef.current = touch.clientX;
    startYRef.current = touch.clientY;
    trackingRef.current = true;
    lockedHorizontalRef.current = false;
    didSwipeRef.current = false;
    latestOffsetRef.current = 0;
  };

  const handleTouchMove = (e: React.TouchEvent<HTMLDivElement>) => {
    if (!trackingRef.current || e.touches.length !== 1) return;
    const touch = e.touches[0];
    const dx = touch.clientX - startXRef.current;
    const dy = touch.clientY - startYRef.current;

    if (!lockedHorizontalRef.current) {
      if (Math.abs(dy) > 10 && Math.abs(dy) > Math.abs(dx) * 1.15) {
        trackingRef.current = false;
        latestOffsetRef.current = 0;
        setOffsetX(0);
        setIsDragging(false);
        return;
      }
      if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.25) {
        lockedHorizontalRef.current = true;
        didSwipeRef.current = true;
        setIsDragging(true);
      } else {
        return;
      }
    }

    const clamped = Math.max(-124, Math.min(124, dx));
    latestOffsetRef.current = clamped;
    setOffsetX(clamped);
  };

  const finishSwipe = () => {
    const finalOffset = latestOffsetRef.current;
    const wasHorizontal = lockedHorizontalRef.current;
    trackingRef.current = false;
    lockedHorizontalRef.current = false;
    latestOffsetRef.current = 0;
    setIsDragging(false);
    setOffsetX(0);

    if (!wasHorizontal) return;
    if (finalOffset <= -ROW_SWIPE_THRESHOLD_PX) {
      onEdit(tx);
    } else if (finalOffset >= ROW_SWIPE_THRESHOLD_PX) {
      onRequestDelete(tx);
    }
  };

  const showEditAction = offsetX < -8;
  const showDeleteAction = offsetX > 8;

  return (
    <div className="relative overflow-hidden select-none">
      {(showEditAction || showDeleteAction) && (
        <div
          className={`absolute inset-0 flex items-center px-4 text-xs font-bold text-white transition-colors ${
            showEditAction
              ? 'justify-end bg-emerald-600'
              : 'justify-start bg-rose-600'
          }`}
        >
          {showEditAction ? (
            <span className="inline-flex items-center gap-1.5">
              <Pencil className="w-3.5 h-3.5" />
              <span>Edit</span>
            </span>
          ) : (
            <span className="inline-flex items-center gap-1.5">
              <Trash2 className="w-3.5 h-3.5" />
              <span>Delete</span>
            </span>
          )}
        </div>
      )}
      <div
        onTouchStart={handleTouchStart}
        onTouchMove={handleTouchMove}
        onTouchEnd={finishSwipe}
        onTouchCancel={finishSwipe}
        onClick={() => {
          if (didSwipeRef.current) {
            didSwipeRef.current = false;
            return;
          }
          onEdit(tx);
        }}
        style={{
          transform: offsetX !== 0 ? `translateX(${offsetX}px)` : undefined,
        }}
        className={`relative bg-white dark:bg-slate-900 ${
          isDragging ? '' : 'transition-transform duration-150 ease-out'
        }`}
      >
        {children}
      </div>
    </div>
  );
};

interface TransactionsViewProps {
  transactions: Transaction[];
  wallets: Wallet[];
  categories: Category[];
  currency: CurrencyInfo;
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  onEditTransaction: (tx: Transaction) => void;
  onDeleteTransaction: (id: string) => void;
  onOpenAddModal: () => void;
  onSummaryChange?: (summary: { income: number; expense: number; count: number }) => void;
  onActiveScrollDateChange?: (summary: ActiveScrollDateSummary | null) => void;
  isMasked?: boolean;
  onToggleMask?: () => void;
  initialSearchQuery?: string;
  focusSearchTrigger?: number;
}

export const TransactionsView: React.FC<TransactionsViewProps> = ({
  transactions,
  wallets,
  categories,
  currency,
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  onEditTransaction,
  onDeleteTransaction,
  onOpenAddModal,
  onSummaryChange,
  onActiveScrollDateChange,
  isMasked: externalMasked,
  onToggleMask,
  initialSearchQuery,
  focusSearchTrigger,
}) => {
  const [searchQuery, setSearchQuery] = useState<string>(initialSearchQuery || '');
  const [typeFilter, setTypeFilter] = useState<'All' | 'Expense' | 'Income' | 'Transfer'>('All');
  const [selectedWallet, setSelectedWallet] = useState<string>('All');
  const [selectedCategory, setSelectedCategory] = useState<string>('All');
  const [periodFilter, setPeriodFilter] = useState<'All' | 'Today' | 'Week' | 'Month' | 'Year'>('All');
  const [layoutMode, setLayoutMode] = useState<'list' | 'grid'>('list');
  const [subTab, setSubTab] = useState<'transactions' | 'calendar'>('transactions');
  const [localMasked, setLocalMasked] = useState<boolean>(false);
  const [sortNewestFirst, setSortNewestFirst] = useState<boolean>(true);
  const isMasked = externalMasked !== undefined ? externalMasked : localMasked;
  const handleToggleMask = () => {
    if (onToggleMask) onToggleMask();
    else setLocalMasked((m) => !m);
  };

  const [isCompactHeader, setIsCompactHeader] = useState<boolean>(false);
  const [activeScrollDate, setActiveScrollDate] = useState<ActiveScrollDateSummary | null>(null);
  const [pendingDeleteTx, setPendingDeleteTx] = useState<Transaction | null>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const listContainerRef = useRef<HTMLDivElement>(null);
  const subSwitcherRef = useRef<HTMLDivElement>(null);
  const lastActiveDateKeyRef = useRef<string>('');

  // Scroll jump-to-top & double pull-down restore tracking
  const savedScrollTopRef = useRef<number>(0);
  const pullDownCountRef = useRef<number>(0);
  const lastPullDownTimeRef = useRef<number>(0);
  const touchStartYRef = useRef<number>(0);
  const lastTouchDeltaYRef = useRef<number>(0);

  const handleListWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    const el = listContainerRef.current;
    if (!el) return;
    if (el.scrollTop > 200) {
      savedScrollTopRef.current = el.scrollTop;
    }
    // Deep upward scroll gesture: suddenly jump to top
    if (el.scrollTop > 340 && e.deltaY < -130) {
      savedScrollTopRef.current = el.scrollTop;
      el.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    // Double pull-down at top: restore last transaction place and normal balance card
    if (el.scrollTop <= 4 && e.deltaY > 50) {
      const now = Date.now();
      if (now - lastPullDownTimeRef.current < 900) {
        pullDownCountRef.current += 1;
        if (pullDownCountRef.current >= 2 && savedScrollTopRef.current > 40) {
          setIsCompactHeader(false);
          el.scrollTo({ top: savedScrollTopRef.current, behavior: 'smooth' });
          pullDownCountRef.current = 0;
        }
      } else {
        pullDownCountRef.current = 1;
        lastPullDownTimeRef.current = now;
      }
    }
  };

  const handleListTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.touches.length === 1) {
      touchStartYRef.current = e.touches[0].clientY;
      lastTouchDeltaYRef.current = 0;
    }
  };

  const handleListTouchMove = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.touches.length === 1) {
      const dy = e.touches[0].clientY - touchStartYRef.current;
      lastTouchDeltaYRef.current = dy;
      const el = listContainerRef.current;
      if (el && el.scrollTop > 200) {
        savedScrollTopRef.current = el.scrollTop;
      }
    }
  };

  const handleListTouchEnd = () => {
    const el = listContainerRef.current;
    if (!el) return;
    const dy = lastTouchDeltaYRef.current;
    // Strong downward fling from deep down (finger moves down, scrolling back to top)
    if (el.scrollTop > 380 && dy > 190) {
      savedScrollTopRef.current = el.scrollTop;
      el.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    // Pull down twice when already at top
    if (el.scrollTop <= 4 && dy > 40) {
      const now = Date.now();
      if (now - lastPullDownTimeRef.current < 900) {
        pullDownCountRef.current += 1;
        if (pullDownCountRef.current >= 2 && savedScrollTopRef.current > 40) {
          setIsCompactHeader(false);
          el.scrollTo({ top: savedScrollTopRef.current, behavior: 'smooth' });
          pullDownCountRef.current = 0;
        }
      } else {
        pullDownCountRef.current = 1;
        lastPullDownTimeRef.current = now;
      }
    }
  };

  useSwipeNavigation(subSwitcherRef, {
    tabs: ['transactions', 'calendar'] as const,
    activeTab: subTab,
    onSelectTab: (tab) => setSubTab(tab as 'transactions' | 'calendar'),
    minSwipeDistance: 32,
    allowButtons: true,
  });

  useEffect(() => {
    if (initialSearchQuery !== undefined) {
      setSearchQuery(initialSearchQuery);
    }
  }, [initialSearchQuery]);

  useEffect(() => {
    if (focusSearchTrigger && searchInputRef.current) {
      searchInputRef.current.focus();
      searchInputRef.current.select();
    }
  }, [focusSearchTrigger]);

  // O(1) category lookup map
  const categoryMap = useMemo(() => {
    const map = new Map<string, Category>();
    for (let i = 0; i < categories.length; i++) {
      map.set(categories[i].name.toLowerCase(), categories[i]);
    }
    return map;
  }, [categories]);

  // Filtered transactions
  const filteredTransactions = useMemo(() => {
    const hasQuery = searchQuery.trim().length > 0;
    const q = hasQuery ? searchQuery.toLowerCase().trim() : '';
    const normWallet = selectedWallet !== 'All' ? selectedWallet.toLowerCase() : '';
    const normCat = selectedCategory !== 'All' ? selectedCategory.toLowerCase() : '';
    const now = periodFilter !== 'All' ? new Date() : null;
    const nowDateStr = now && periodFilter === 'Today' ? now.toDateString() : '';
    const nowTime = now ? now.getTime() : 0;
    const nowMonth = now ? now.getMonth() : -1;
    const nowYear = now ? now.getFullYear() : -1;

    return transactions.filter((tx) => {
      // Type
      if (typeFilter !== 'All' && tx.type !== typeFilter) return false;

      // Wallet
      if (normWallet) {
        if (tx.type === 'Transfer') {
          const arrowIdx = tx.wallet.indexOf('→');
          if (arrowIdx === -1) return false;
          const from = tx.wallet.slice(0, arrowIdx).trim().toLowerCase();
          const to = tx.wallet.slice(arrowIdx + 1).trim().toLowerCase();
          if (from !== normWallet && to !== normWallet) return false;
        } else if (!tx.wallet.toLowerCase().includes(normWallet)) {
          return false;
        }
      }

      // Category
      if (normCat && tx.category.toLowerCase() !== normCat) return false;

      // Period
      if (now) {
        const txDate = new Date(tx.date);
        if (periodFilter === 'Today') {
          if (txDate.toDateString() !== nowDateStr) return false;
        } else if (periodFilter === 'Week') {
          const diffDays = Math.floor((nowTime - tx.date) / 86400000);
          if (diffDays > 7 || diffDays < 0) return false;
        } else if (periodFilter === 'Month') {
          if (txDate.getMonth() !== nowMonth || txDate.getFullYear() !== nowYear) return false;
        } else if (periodFilter === 'Year') {
          if (txDate.getFullYear() !== nowYear) return false;
        }
      }

      // Enhanced Multi-Field Search Query
      if (hasQuery) {
        if (tx.description.toLowerCase().includes(q)) return true;
        if (tx.category.toLowerCase().includes(q)) return true;
        if (tx.wallet.toLowerCase().includes(q)) return true;
        if (tx.memo && tx.memo.toLowerCase().includes(q)) return true;

        const matchRawAmount = tx.amount.toString().includes(q);
        if (matchRawAmount) return true;
        const matchDecimal =
          (tx.amount / 100).toString().includes(q) ||
          (tx.amount / 100).toFixed(2).includes(q);
        if (matchDecimal) return true;
        if (formatMinor(tx.amount, currency).toLowerCase().includes(q)) return true;

        if (tx.itemsJson) {
          const itemNames = parseItemNamesLowerCached(tx.itemsJson);
          for (let i = 0; i < itemNames.length; i++) {
            if (itemNames[i].includes(q)) return true;
          }
        }

        const txDate = new Date(tx.date);
        if (
          txDate.toLocaleDateString().toLowerCase().includes(q) ||
          txDate.toISOString().slice(0, 10).includes(q)
        ) {
          return true;
        }

        return false;
      }

      return true;
    });
  }, [transactions, typeFilter, selectedWallet, selectedCategory, periodFilter, searchQuery, currency]);

  // Compute filtered totals
  const { filteredIncome, filteredExpense } = useMemo(() => {
    let inc = 0;
    let exp = 0;
    filteredTransactions.forEach((tx) => {
      if (tx.type === 'Income') inc += tx.amount;
      if (tx.type === 'Expense') exp += tx.amount;
    });
    return { filteredIncome: inc, filteredExpense: exp };
  }, [filteredTransactions]);

  // Notify parent of summary changes for top-level sticky balance header
  useEffect(() => {
    onSummaryChange?.({
      income: filteredIncome,
      expense: filteredExpense,
      count: filteredTransactions.length,
    });
  }, [filteredIncome, filteredExpense, filteredTransactions.length, onSummaryChange]);

  // Group by local calendar day (YYYY-MM-DD) using cached formatter
  const groupedByDate = useMemo(() => {
    const groups = new Map<
      string,
      { key: string; date: Date; dateStr: string; upperDateLabel: string; items: Transaction[]; dayIncome: number; dayExpense: number; dayTransfer: number }
    >();
    const currentYear = new Date().getFullYear();
    const sorted = sortNewestFirst
      ? filteredTransactions
      : [...filteredTransactions].reverse();

    for (let i = 0; i < sorted.length; i++) {
      const tx = sorted[i];
      const d = new Date(tx.date);
      const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

      let g = groups.get(key);
      if (!g) {
        g = {
          key,
          date: d,
          dateStr: formatGroupDate(tx.date, currentYear),
          upperDateLabel: formatUpperDate(tx.date),
          items: [],
          dayIncome: 0,
          dayExpense: 0,
          dayTransfer: 0,
        };
        groups.set(key, g);
      }

      g.items.push(tx);
      if (tx.type === 'Income') g.dayIncome += tx.amount;
      else if (tx.type === 'Expense') g.dayExpense += tx.amount;
      else if (tx.type === 'Transfer') g.dayTransfer += tx.amount;
    }

    return Array.from(groups.values());
  }, [filteredTransactions, sortNewestFirst]);

  // Seed & dynamically track which date group is currently scrolled under the sticky header
  useEffect(() => {
    if (!onActiveScrollDateChange) return;
    if (groupedByDate.length === 0) {
      lastActiveDateKeyRef.current = '';
      setActiveScrollDate(null);
      onActiveScrollDateChange(null);
      return;
    }

    const reportActiveGroup = () => {
      const container = listContainerRef.current;
      if (!container) {
        const first = groupedByDate[0];
        if (lastActiveDateKeyRef.current !== first.key) {
          lastActiveDateKeyRef.current = first.key;
          onActiveScrollDateChange({
            dateLabel: first.upperDateLabel,
            incomeMinor: first.dayIncome,
            expenseMinor: first.dayExpense,
          });
        }
        return;
      }

      const nodes = container.querySelectorAll<HTMLElement>('[data-date-group="true"]');
      // The records pane is the only scrolling surface. Its top edge is the
      // boundary below the permanently visible tabs and balance card.
      const stickyThresholdY = container.getBoundingClientRect().top + 4;
      const scrollTop = container.scrollTop;
      setIsCompactHeader((prev) => (prev ? scrollTop > 12 : scrollTop > 24));
      if (nodes.length === 0) return;

      // Pick the first date group whose bottom still extends below the sticky header
      let chosen: HTMLElement = nodes[nodes.length - 1];
      for (let i = 0; i < nodes.length; i++) {
        const rect = nodes[i].getBoundingClientRect();
        if (rect.bottom > stickyThresholdY) {
          chosen = nodes[i];
          break;
        }
      }

      const key = chosen.dataset.dateKey || '';
      if (key && key !== lastActiveDateKeyRef.current) {
        lastActiveDateKeyRef.current = key;
        const summary = {
          dateLabel: chosen.dataset.dateLabel || '',
          incomeMinor: Number(chosen.dataset.dateIncome || 0),
          expenseMinor: Number(chosen.dataset.dateExpense || 0),
        };
        setActiveScrollDate(summary);
        onActiveScrollDateChange(summary);
      }
    };

    let ticking = false;
    const onScroll = () => {
      if (!ticking) {
        ticking = true;
        window.requestAnimationFrame(() => {
          reportActiveGroup();
          ticking = false;
        });
      }
    };

    lastActiveDateKeyRef.current = '';
    reportActiveGroup();
    const scrollContainer = listContainerRef.current;
    scrollContainer?.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onScroll, { passive: true });
    return () => {
      scrollContainer?.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', onScroll);
    };
  }, [groupedByDate, onActiveScrollDateChange]);

  const isNegative = totalBalanceMinor < 0;

  return (
    <div className={`h-full min-h-0 flex flex-col overflow-hidden animate-in fade-in duration-150 ${isCompactHeader ? 'gap-1' : 'gap-2'}`}>
      {/* Normal Header Section (smoothly fades/slides away as StickyBalanceHeader arrives) */}
      <div className={`shrink-0 ${isCompactHeader ? 'space-y-1' : 'space-y-2'}`}>
        {/* Transactions / Calendar Pill Switcher (smoothly collapses on scroll so balance moves up) */}
        <div
          ref={subSwitcherRef}
          data-no-swipe="true"
          className={`grid grid-cols-2 gap-2 overflow-hidden transition-[max-height,opacity,transform,margin] duration-200 ease-out ${
            isCompactHeader && subTab === 'transactions'
              ? 'max-h-0 opacity-0 -translate-y-2 pointer-events-none !mt-0 !mb-0'
              : 'max-h-14 opacity-100 translate-y-0'
          }`}
        >
          <button
            type="button"
            onClick={() => setSubTab('transactions')}
            className={`py-2.5 text-center text-sm font-extrabold tracking-wide rounded-full transition-all ${
              subTab === 'transactions'
                ? 'bg-[#7C3AED] text-white shadow-sm'
                : 'bg-[#DDD6DF] dark:bg-slate-800 text-slate-900 dark:text-slate-200'
            }`}
          >
            TRANSACTIONS
          </button>
          <button
            type="button"
            onClick={() => setSubTab('calendar')}
            className={`py-2.5 text-center text-sm font-extrabold tracking-wide rounded-full transition-all ${
              subTab === 'calendar'
                ? 'bg-[#7C3AED] text-white shadow-sm'
                : 'bg-[#DDD6DF] dark:bg-slate-800 text-slate-900 dark:text-slate-200'
            }`}
          >
            CALENDAR
          </button>
        </div>

        {/* Normal Balance Card */}
        <div className={`rounded-2xl border border-slate-200/80 dark:border-slate-800 shadow-sm transition-[padding,background-color,backdrop-filter] duration-200 ${isCompactHeader ? 'bg-white/75 dark:bg-slate-900/75 backdrop-blur-xl supports-[backdrop-filter]:bg-white/65 supports-[backdrop-filter]:dark:bg-slate-900/65' : 'bg-white dark:bg-slate-900'} ${isCompactHeader ? 'px-3 pt-2 pb-1' : 'px-4 pt-3.5 pb-2.5'}`}>
          {/* Top Section: Centered TOTAL BALANCE + big amount | right-side Eye toggle */}
          <div className={`relative flex items-center justify-center ${isCompactHeader ? 'pb-1' : 'pb-2.5'}`}>
            <div className="text-center px-10">
              <div className="text-[11px] font-extrabold text-slate-900 dark:text-slate-100 tracking-wider">
                TOTAL BALANCE
              </div>
              <div
                className={`font-extrabold tabular-nums tracking-tight mt-0.5 transition-[font-size] duration-200 ${isCompactHeader ? 'text-lg' : 'text-2xl sm:text-3xl'} ${
                  isNegative ? 'text-red-600 dark:text-red-400' : 'text-slate-900 dark:text-slate-100'
                }`}
              >
                {isMasked ? '••••••••' : formatMinor(totalBalanceMinor, currency)}
              </div>
            </div>
            <button
              type="button"
              onClick={handleToggleMask}
              className="absolute right-0 top-1/2 -translate-y-1/2 text-blue-600 dark:text-blue-400 hover:bg-blue-50 dark:hover:bg-blue-950/40 p-2 rounded-full transition-colors"
              title={isMasked ? 'Show balance' : 'Hide balance'}
            >
              {isMasked ? <EyeOff className="w-5 h-5" /> : <Eye className="w-5 h-5" />}
            </button>
          </div>

          {/* Middle Section: 2 Centered Columns INCOME | EXPENSES */}
          <div className={`grid grid-cols-2 gap-3 border-t border-slate-100 dark:border-slate-800 text-center tabular-nums transition-[padding] duration-200 ${isCompactHeader ? 'py-1' : 'py-2.5'}`}>
            <div>
              <div className="text-[10px] font-extrabold text-slate-900 dark:text-slate-200 tracking-wider">
                INCOME
              </div>
              <div className={`font-extrabold text-emerald-500 dark:text-emerald-400 mt-0.5 transition-[font-size] duration-200 ${isCompactHeader ? 'text-xs' : 'text-sm sm:text-base'}`}>
                {isMasked ? '••••••' : formatMinor(totalIncomeMinor, currency)}
              </div>
            </div>
            <div>
              <div className="text-[10px] font-extrabold text-slate-900 dark:text-slate-200 tracking-wider">
                EXPENSES
              </div>
              <div className={`font-extrabold text-[#6D4AFF] dark:text-violet-400 mt-0.5 transition-[font-size] duration-200 ${isCompactHeader ? 'text-xs' : 'text-sm sm:text-base'}`}>
                {isMasked ? '••••••' : formatMinor(totalExpenseMinor, currency)}
              </div>
            </div>
          </div>

          {/* Bottom Section: Right-aligned RSS Money Manager Barcode */}
          {!isCompactHeader && (
            <div className="pt-1.5 border-t border-slate-100 dark:border-slate-800">
              <RssBarcodeMark />
            </div>
          )}
          <div className={`flex items-center justify-between gap-2 border-t border-slate-100 dark:border-slate-800 tabular-nums whitespace-nowrap overflow-hidden ${isCompactHeader ? 'pt-1 text-[10px]' : 'pt-1.5 text-[11px]'}`}>
            <span className="min-w-0 truncate font-semibold text-slate-700 dark:text-slate-200">
              {activeScrollDate?.dateLabel || groupedByDate[0]?.upperDateLabel || formatUpperDate(Date.now())}
            </span>
            <span className="shrink-0 font-semibold text-emerald-600 dark:text-emerald-400">
              ↗ {isMasked ? '••••' : formatMinor(activeScrollDate?.incomeMinor ?? groupedByDate[0]?.dayIncome ?? 0, currency)}
            </span>
            <span className="shrink-0 font-semibold text-rose-600 dark:text-rose-400">
              ↙ {isMasked ? '••••' : formatMinor(activeScrollDate?.expenseMinor ?? groupedByDate[0]?.dayExpense ?? 0, currency)}
            </span>
          </div>
        </div>

        {/* Count & Quick Layout/Sort Icons Row */}
        <div className="flex items-center justify-between px-1 pt-0.5">
          <span className="text-xs font-extrabold tracking-wide text-slate-500 dark:text-slate-400 uppercase">
            {filteredTransactions.length} TRANSACTIONS
          </span>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => setLayoutMode('grid')}
              title="Grid View"
              className={`p-1.5 rounded-lg border transition-colors ${
                layoutMode === 'grid'
                  ? 'border-purple-400 bg-purple-50 dark:bg-purple-950/40 text-purple-600'
                  : 'border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-500'
              }`}
            >
              <LayoutGrid className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => setLayoutMode('list')}
              title="List View"
              className={`p-1.5 rounded-lg border transition-colors ${
                layoutMode === 'list'
                  ? 'border-purple-400 bg-purple-50 dark:bg-purple-950/40 text-purple-600'
                  : 'border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-500'
              }`}
            >
              <LayoutList className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => setSortNewestFirst((v) => !v)}
              title={sortNewestFirst ? 'Newest first' : 'Oldest first'}
              className="p-1.5 rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-600 dark:text-slate-300 hover:border-purple-400 transition-colors"
            >
              <ArrowUpDown className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>
      </div>

      {/* Filter & Search Toolbar */}
      <div className="shrink-0 bg-white dark:bg-slate-900 p-3 sm:p-3.5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs space-y-2.5">
        {/* Top row: Search input + View layout toggle */}
        <div className="flex items-center gap-2">
          <div className="relative flex-1">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              ref={searchInputRef}
              type="text"
              placeholder="Search description, category, wallet, amount, date, or memo..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-9 pr-8 py-2 bg-slate-50 dark:bg-slate-800/60 rounded-xl border border-slate-200 dark:border-slate-700 text-xs sm:text-sm text-slate-900 dark:text-slate-100 focus:outline-hidden focus:ring-2 focus:ring-amber-400"
            />
            {searchQuery && (
              <button
                onClick={() => setSearchQuery('')}
                className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600"
              >
                <X className="w-4 h-4" />
              </button>
            )}
          </div>

          {/* List vs Grid Layout Switcher */}
          <div className="flex items-center p-1 bg-slate-100 dark:bg-slate-800 rounded-xl shrink-0">
            <button
              onClick={() => setLayoutMode('list')}
              title="List View"
              className={`p-1.5 rounded-lg transition-colors ${
                layoutMode === 'list'
                  ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                  : 'text-slate-400 hover:text-slate-700'
              }`}
            >
              <LayoutList className="w-4 h-4" />
            </button>
            <button
              onClick={() => setLayoutMode('grid')}
              title="Grid View"
              className={`p-1.5 rounded-lg transition-colors ${
                layoutMode === 'grid'
                  ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                  : 'text-slate-400 hover:text-slate-700'
              }`}
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Second row: Segmented Type Filters + Dropdowns */}
        <div className="flex flex-wrap items-center justify-between gap-2 pt-1 border-t border-slate-100 dark:border-slate-800 text-xs">
          {/* Type Tabs */}
          <div className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-lg">
            {(['All', 'Expense', 'Income', 'Transfer'] as const).map((t) => {
              const active = typeFilter === t;
              return (
                <button
                  key={t}
                  onClick={() => setTypeFilter(t)}
                  className={`px-2.5 py-1 text-xs font-semibold rounded-md transition-all ${
                    active
                      ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                      : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
                  }`}
                >
                  {t}
                </button>
              );
            })}
          </div>

          {/* Quick Selectors (Period, Wallet, Category) */}
          <div className="flex items-center gap-2">
            {/* Period */}
            <select
              value={periodFilter}
              onChange={(e) => setPeriodFilter(e.target.value as any)}
              className="bg-slate-50 dark:bg-slate-800 px-2.5 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 focus:outline-hidden"
            >
              <option value="All">All Time</option>
              <option value="Today">Today</option>
              <option value="Week">This Week</option>
              <option value="Month">This Month</option>
              <option value="Year">This Year</option>
            </select>

            {/* Wallet Filter */}
            <select
              value={selectedWallet}
              onChange={(e) => setSelectedWallet(e.target.value)}
              className="bg-slate-50 dark:bg-slate-800 px-2.5 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 focus:outline-hidden"
            >
              <option value="All">All Wallets</option>
              {wallets.map((w) => (
                <option key={w.id} value={w.name}>
                  {w.name}
                </option>
              ))}
            </select>

            {/* Category Filter */}
            <select
              value={selectedCategory}
              onChange={(e) => setSelectedCategory(e.target.value)}
              className="bg-slate-50 dark:bg-slate-800 px-2.5 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 focus:outline-hidden"
            >
              <option value="All">All Categories</option>
              {categories.map((c) => (
                <option key={c.id} value={c.name}>
                  {c.emoji} {c.name}
                </option>
              ))}
            </select>
          </div>
        </div>
      </div>

      {/* Transactions List or Grid */}
      {filteredTransactions.length === 0 ? (
        <div className="bg-white dark:bg-slate-900 p-12 rounded-2xl border border-slate-200 dark:border-slate-800 text-center">
          <Filter className="w-10 h-10 text-slate-300 dark:text-slate-600 mx-auto mb-2" />
          <h3 className="font-bold text-sm text-slate-800 dark:text-slate-200">No transactions match your filters</h3>
          <p className="text-xs text-slate-500 mt-1 mb-4">
            Try adjusting your search criteria, type, period, or wallet filters.
          </p>
          <button
            onClick={() => {
              setSearchQuery('');
              setTypeFilter('All');
              setSelectedWallet('All');
              setSelectedCategory('All');
              setPeriodFilter('All');
            }}
            className="px-4 py-2 bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 font-bold rounded-xl text-xs transition-colors mr-2"
          >
            Reset Filters
          </button>
          <button
            onClick={onOpenAddModal}
            className="px-4 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors"
          >
            New Transaction
          </button>
        </div>
      ) : layoutMode === 'list' ? (
        /* LIST VIEW: ALL TRANSACTIONS IN ONE UNIFIED CARD */
        <div
          ref={listContainerRef}
          data-edge-swipe-only="true"
          onWheel={handleListWheel}
          onTouchStart={handleListTouchStart}
          onTouchMove={handleListTouchMove}
          onTouchEnd={handleListTouchEnd}
          className="flex-1 min-h-0 overflow-y-auto overscroll-contain pb-4 scroll-smooth"
        >
          <div className="space-y-3">
            {groupedByDate.map((group) => (
              <div
                key={group.key}
                data-date-group="true"
                data-date-key={group.key}
                data-date-label={group.upperDateLabel}
                data-date-income={group.dayIncome}
                data-date-expense={group.dayExpense}
                className="bg-white dark:bg-slate-900 rounded-2xl border border-slate-200 dark:border-slate-800 overflow-hidden shadow-xs divide-y divide-slate-100 dark:divide-slate-800"
              >
                {/* Tiny single-line day header: Date left, Income / Expenses / Transfer right */}
                <div className="flex items-center justify-between gap-2 px-3 py-1 bg-slate-50/90 dark:bg-slate-800/60 border-b border-slate-100 dark:border-slate-800">
                  <span className="text-[10.5px] font-bold text-slate-800 dark:text-slate-200 truncate">
                    {group.dateStr}
                  </span>

                  <div className="flex items-center gap-2 font-bold tabular-nums text-[9.5px] shrink-0 whitespace-nowrap">
                    {group.dayIncome > 0 && (
                      <span className="text-emerald-600 dark:text-emerald-400">
                        ↗{formatMinor(group.dayIncome, currency)}
                      </span>
                    )}
                    {group.dayExpense > 0 && (
                      <span className="text-red-600 dark:text-red-400">
                        ↙{formatMinor(group.dayExpense, currency)}
                      </span>
                    )}
                    {group.dayTransfer > 0 && (
                      <span className="text-blue-600 dark:text-blue-400">
                        ⇄{formatMinor(group.dayTransfer, currency)}
                      </span>
                    )}
                  </div>
                </div>

                {/* Transactions in this Day */}
                {group.items.map((tx) => {
                  const cat = categoryMap.get(tx.category.toLowerCase());
                  const isIncome = tx.type === 'Income';
                  const isTransfer = tx.type === 'Transfer';
                  const itemsCount = tx.itemsJson ? parseItemsCountCached(tx.itemsJson) : 0;

                  return (
                    <SwipeableTransactionRow
                      key={tx.id}
                      tx={tx}
                      onEdit={onEditTransaction}
                      onRequestDelete={setPendingDeleteTx}
                    >
                      <div className="p-3.5 flex items-center justify-between hover:bg-slate-50/80 dark:hover:bg-slate-800/40 transition-colors cursor-pointer group">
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
                              {tx.memo && (
                                <>
                                  <span aria-hidden="true">·</span>
                                  <span className="truncate italic text-slate-400">"{tx.memo}"</span>
                                </>
                              )}
                            </div>
                          </div>
                        </div>

                        <div className="flex items-center gap-3 shrink-0">
                          <div className="text-right">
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
                              <div className="text-[11px] text-slate-400">
                                {tx.count} × {formatMinor(tx.unitMinor, currency)}
                              </div>
                            )}
                          </div>

                          {/* Quick Delete */}
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setPendingDeleteTx(tx);
                            }}
                            className="opacity-0 group-hover:opacity-100 p-1.5 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 dark:hover:bg-rose-950/40 transition-all"
                            title="Delete transaction"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </div>
                      </div>
                    </SwipeableTransactionRow>
                  );
                })}
              </div>
            ))}
          </div>
        </div>
      ) : (
        /* GRID VIEW */
        <div
          ref={listContainerRef}
          data-edge-swipe-only="true"
          className="flex-1 min-h-0 overflow-y-auto overscroll-contain grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3 pb-3 scroll-smooth"
        >
          {filteredTransactions.map((tx) => {
            const cat = categoryMap.get(tx.category.toLowerCase());
            const isIncome = tx.type === 'Income';
            const isTransfer = tx.type === 'Transfer';
            const dateStr = formatShortDate(tx.date);

            return (
              <div
                key={tx.id}
                onClick={() => onEditTransaction(tx)}
                className="bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/60 dark:hover:border-amber-400/60 transition-all cursor-pointer group flex flex-col justify-between"
              >
                <div>
                  <div className="flex items-center justify-between mb-2">
                    <span
                      className="w-9 h-9 rounded-xl flex items-center justify-center text-lg"
                      style={{
                        backgroundColor: cat?.softBgColor || (isTransfer ? '#EFF6FF' : '#F1F5F9'),
                      }}
                    >
                      {cat?.emoji || (isTransfer ? '⇄' : '🏷️')}
                    </span>
                    <span className="text-[11px] font-medium text-slate-400">{dateStr}</span>
                  </div>

                  <div className="font-bold text-sm text-slate-900 dark:text-slate-100 group-hover:text-amber-600 transition-colors line-clamp-1">
                    {tx.description}
                  </div>
                  <div className="text-xs text-slate-500 mt-0.5">
                    {tx.category} · {tx.wallet}
                  </div>
                </div>

                <div className="mt-4 pt-2 border-t border-slate-100 dark:border-slate-800 flex items-center justify-between">
                  <span className="text-[11px] text-slate-400">Qty: {tx.count}</span>
                  <div
                    className={`font-bold text-sm tabular-nums ${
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
                </div>
              </div>
            );
          })}
        </div>
      )}

      {pendingDeleteTx && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/50 backdrop-blur-xs p-4"
          onClick={() => setPendingDeleteTx(null)}
        >
          <div
            className="w-full max-w-sm rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 p-5 shadow-xl space-y-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="space-y-1">
              <h3 className="text-base font-bold text-slate-900 dark:text-slate-100">
                Delete Transaction?
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Delete "{pendingDeleteTx.description || pendingDeleteTx.category}" (
                {formatMinor(pendingDeleteTx.amount, currency)})?
              </p>
            </div>
            <div className="flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDeleteTx(null)}
                className="px-4 py-2 rounded-xl text-xs font-bold bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 transition-colors"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  const id = pendingDeleteTx.id;
                  setPendingDeleteTx(null);
                  onDeleteTransaction(id);
                }}
                className="px-4 py-2 rounded-xl text-xs font-bold bg-rose-600 hover:bg-rose-500 text-white transition-colors"
              >
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
