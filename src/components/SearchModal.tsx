import React, { useState, useMemo, useEffect, useRef } from 'react';
import { Transaction, CurrencyInfo } from '../types';
import { formatMinor } from '../utils/money';
import { Search, X, Calendar, Wallet as WalletIcon, ArrowUpRight, ArrowDownLeft, ArrowRightLeft, Layers } from 'lucide-react';

interface SearchModalProps {
  isOpen: boolean;
  onClose: () => void;
  transactions: Transaction[];
  currency: CurrencyInfo;
  onSelectTransaction: (tx: Transaction) => void;
  onViewAllInTransactions: (query: string) => void;
}

export const SearchModal: React.FC<SearchModalProps> = ({
  isOpen,
  onClose,
  transactions,
  currency,
  onSelectTransaction,
  onViewAllInTransactions,
}) => {
  const [query, setQuery] = useState<string>('');
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (isOpen) {
      setTimeout(() => {
        inputRef.current?.focus();
        inputRef.current?.select();
      }, 50);
    } else {
      setQuery('');
    }
  }, [isOpen]);

  // Keyboard shortcut listener (Escape to close)
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  // Comprehensive multi-field search
  const results = useMemo(() => {
    if (!query.trim()) return [];
    const q = query.toLowerCase().trim();

    return transactions.filter((tx) => {
      // 1. Description
      if (tx.description.toLowerCase().includes(q)) return true;

      // 2. Category
      if (tx.category.toLowerCase().includes(q)) return true;

      // 3. Wallet
      if (tx.wallet.toLowerCase().includes(q)) return true;

      // 4. Memo
      if (tx.memo && tx.memo.toLowerCase().includes(q)) return true;

      // 5. Amount (various string representations: minor units, decimal, formatted)
      const rawMinorStr = tx.amount.toString();
      const decimalStr = (tx.amount / 100).toString();
      const decimalFixed = (tx.amount / 100).toFixed(2);
      const formatted = formatMinor(tx.amount, currency).toLowerCase();
      if (rawMinorStr.includes(q) || decimalStr.includes(q) || decimalFixed.includes(q) || formatted.includes(q)) {
        return true;
      }

      // 6. Line item names if itemsJson is present
      if (tx.itemsJson) {
        try {
          const items = JSON.parse(tx.itemsJson);
          if (Array.isArray(items)) {
            const hasItemMatch = items.some((item) =>
              item?.name && item.name.toLowerCase().includes(q)
            );
            if (hasItemMatch) return true;
          }
        } catch {
          // ignore json parse error
        }
      }

      // 7. Date string
      const dateObj = new Date(tx.date);
      const dateLocal = dateObj.toLocaleDateString().toLowerCase();
      const dateIso = dateObj.toISOString().slice(0, 10);
      if (dateLocal.includes(q) || dateIso.includes(q)) return true;

      return false;
    }).slice(0, 20); // Top 20 results for fast response
  }, [transactions, query, currency]);

  if (!isOpen) return null;

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-slate-950/60 backdrop-blur-xs flex items-start justify-center p-3 sm:p-6 pt-12 sm:pt-20 animate-in fade-in duration-150">
      <div className="bg-white dark:bg-slate-900 w-full max-w-2xl rounded-2xl shadow-2xl border border-slate-200 dark:border-slate-800 overflow-hidden flex flex-col">
        {/* Search Input Bar */}
        <div className="p-3.5 sm:p-4 border-b border-slate-200 dark:border-slate-800 flex items-center gap-3 bg-slate-50/70 dark:bg-slate-800/40">
          <Search className="w-5 h-5 text-amber-500 shrink-0" />
          <input
            ref={inputRef}
            type="text"
            placeholder="Search by description, category, wallet, memo, amount, date, or item..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            className="flex-1 bg-transparent text-sm sm:text-base font-medium text-slate-900 dark:text-slate-100 placeholder:text-slate-400 focus:outline-hidden"
          />
          {query && (
            <button
              onClick={() => setQuery('')}
              className="p-1 text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 rounded-lg"
            >
              <X className="w-4 h-4" />
            </button>
          )}
          <button
            onClick={onClose}
            className="px-2.5 py-1 text-xs font-semibold text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200 bg-slate-100 dark:bg-slate-800 rounded-lg hover:bg-slate-200 dark:hover:bg-slate-700 transition-colors"
          >
            Esc
          </button>
        </div>

        {/* Results Area */}
        <div className="max-h-[60vh] overflow-y-auto p-2 sm:p-3 divide-y divide-slate-100 dark:divide-slate-800/60">
          {!query.trim() ? (
            <div className="py-10 text-center text-slate-400 text-xs sm:text-sm">
              <Search className="w-8 h-8 mx-auto mb-2 text-slate-300 dark:text-slate-600 stroke-[1.5]" />
              Type anything to instantly search across all transactions, amounts, accounts, and notes.
            </div>
          ) : results.length === 0 ? (
            <div className="py-10 text-center text-slate-400 text-xs sm:text-sm">
              No transactions found matching &ldquo;<span className="text-slate-700 dark:text-slate-200 font-semibold">{query}</span>&rdquo;
            </div>
          ) : (
            results.map((tx) => {
              const dateStr = new Date(tx.date).toLocaleDateString('en-US', {
                month: 'short',
                day: 'numeric',
                year: 'numeric',
              });

              return (
                <div
                  key={tx.id}
                  onClick={() => {
                    onSelectTransaction(tx);
                    onClose();
                  }}
                  className="p-3 rounded-xl hover:bg-slate-50 dark:hover:bg-slate-800/60 cursor-pointer transition-colors flex items-center justify-between gap-3 group"
                >
                  <div className="flex items-center gap-3 min-w-0">
                    <div
                      className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 ${
                        tx.type === 'Income'
                          ? 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400'
                          : tx.type === 'Expense'
                          ? 'bg-rose-500/10 text-rose-600 dark:text-rose-400'
                          : 'bg-blue-500/10 text-blue-600 dark:text-blue-400'
                      }`}
                    >
                      {tx.type === 'Income' && <ArrowDownLeft className="w-4 h-4" />}
                      {tx.type === 'Expense' && <ArrowUpRight className="w-4 h-4" />}
                      {tx.type === 'Transfer' && <ArrowRightLeft className="w-4 h-4" />}
                    </div>

                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-bold text-xs sm:text-sm text-slate-900 dark:text-slate-100 truncate group-hover:text-amber-600 dark:group-hover:text-amber-400 transition-colors">
                          {tx.description}
                        </span>
                        {tx.count > 1 && (
                          <span className="text-[10px] font-bold bg-slate-100 dark:bg-slate-800 text-slate-500 px-1.5 py-0.2 rounded">
                            ×{tx.count}
                          </span>
                        )}
                      </div>
                      <div className="flex items-center gap-2 text-[11px] text-slate-400 truncate mt-0.5">
                        <span className="text-slate-600 dark:text-slate-300 font-medium">
                          {tx.category}
                        </span>
                        <span>·</span>
                        <span>{tx.wallet}</span>
                        <span>·</span>
                        <span>{dateStr}</span>
                      </div>
                    </div>
                  </div>

                  <div className="text-right shrink-0">
                    <div
                      className={`text-xs sm:text-sm font-extrabold tabular-nums ${
                        tx.type === 'Income'
                          ? 'text-emerald-600 dark:text-emerald-400'
                          : tx.type === 'Expense'
                          ? 'text-rose-600 dark:text-rose-400'
                          : 'text-blue-600 dark:text-blue-400'
                      }`}
                    >
                      {tx.type === 'Income' ? '+' : tx.type === 'Expense' ? '-' : ''}
                      {formatMinor(tx.amount, currency)}
                    </div>
                    {tx.memo && (
                      <div className="text-[10px] text-slate-400 truncate max-w-[140px]">
                        {tx.memo}
                      </div>
                    )}
                  </div>
                </div>
              );
            })
          )}
        </div>

        {/* Bottom Bar: Action to view full results */}
        {query.trim() && results.length > 0 && (
          <div className="p-3 bg-slate-50 dark:bg-slate-800/40 border-t border-slate-200 dark:border-slate-800 flex items-center justify-between text-xs text-slate-500">
            <span>Showing top {results.length} matches</span>
            <button
              onClick={() => {
                onViewAllInTransactions(query);
                onClose();
              }}
              className="font-bold text-amber-600 dark:text-amber-400 hover:underline"
            >
              Filter in Transactions tab →
            </button>
          </div>
        )}
      </div>
    </div>
  );
};
