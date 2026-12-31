import React, { useState, useMemo } from 'react';
import { Wallet, Transaction, CurrencyInfo } from '../types';
import { formatMinor, parseMinor, minorToDecimalString } from '../utils/money';
import { SUPPORTED_CURRENCIES } from '../data/initialData';
import { NumericKeypad } from '../components/NumericKeypad';
import {
  Wallet as WalletIcon,
  Plus,
  Trash2,
  X,
  ArrowUpRight,
  ArrowDownRight,
  Landmark,
  LayoutGrid,
  ListTree,
  GripVertical,
  Sparkles,
} from 'lucide-react';

interface WalletsViewProps {
  wallets: Wallet[];
  transactions?: Transaction[];
  walletBalances: Map<string, number>;
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  currency: CurrencyInfo;
  onSaveWallet: (wallet: Wallet) => void;
  onDeleteWallet: (walletName: string) => void;
  onReorderWallets?: (ordered: Wallet[]) => void;
  onOpenAddTransactionModal: () => void;
}

type WalletViewMode = 'grid' | 'tree' | 'icon';

const VIEW_MODE_KEY = 'rss_wallet_view_mode';
const WALLET_ICONS = ['💵', '🏦', '💳', '🐷', '💰', '📱', '🪙', '📈', '🏠', '🛒'];
const WALLET_COLORS = ['#10B981', '#2563EB', '#EC4899', '#F59E0B', '#8B5CF6', '#EF4444', '#06B6D4', '#475569'];
const WALLET_TYPES = ['Cash', 'Bank', 'Card', 'Savings', 'Credit', 'Investment', 'General'];

export const WalletsView: React.FC<WalletsViewProps> = ({
  wallets,
  transactions = [],
  walletBalances,
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  currency,
  onSaveWallet,
  onDeleteWallet,
  onReorderWallets,
  onOpenAddTransactionModal,
}) => {
  const [viewMode, setViewMode] = useState<WalletViewMode>(() => {
    try {
      const saved = localStorage.getItem(VIEW_MODE_KEY);
      if (saved === 'grid' || saved === 'tree' || saved === 'icon') return saved;
    } catch {}
    return 'grid';
  });
  const [draggedWalletId, setDraggedWalletId] = useState<string | null>(null);
  const [dragOverWalletId, setDragOverWalletId] = useState<string | null>(null);

  const [isModalOpen, setIsModalOpen] = useState(false);
  const [editingWallet, setEditingWallet] = useState<Wallet | null>(null);
  const [confirmDeleteName, setConfirmDeleteName] = useState<string | null>(null);

  const [name, setName] = useState('');
  const [type, setType] = useState('Cash');
  const [openingInput, setOpeningInput] = useState('0.00');
  const [icon, setIcon] = useState('💵');
  const [color, setColor] = useState('#10B981');
  const [currencyCode, setCurrencyCode] = useState(currency.code);
  const [excluded, setExcluded] = useState(false);
  const [formError, setFormError] = useState('');

  const selectViewMode = (mode: WalletViewMode) => {
    setViewMode(mode);
    try {
      localStorage.setItem(VIEW_MODE_KEY, mode);
    } catch {}
  };

  const { assetsMinor, debtsMinor } = useMemo(() => {
    let assets = 0;
    let debts = 0;
    for (const w of wallets) {
      if (w.excluded) continue;
      const bal = walletBalances.get(w.name.trim().toLowerCase()) ?? w.openingMinor;
      if (bal >= 0) assets += bal;
      else debts += bal;
    }
    return { assetsMinor: assets, debtsMinor: debts };
  }, [wallets, walletBalances]);

  const { walletIncomeMap, walletExpenseMap } = useMemo(() => {
    const inc = new Map<string, number>();
    const exp = new Map<string, number>();
    for (let i = 0; i < transactions.length; i++) {
      const tx = transactions[i];
      if (tx.type !== 'Income' && tx.type !== 'Expense') continue;
      const key = tx.wallet.trim().toLowerCase();
      if (tx.type === 'Income') inc.set(key, (inc.get(key) ?? 0) + tx.amount);
      else exp.set(key, (exp.get(key) ?? 0) + tx.amount);
    }
    return { walletIncomeMap: inc, walletExpenseMap: exp };
  }, [transactions]);

  const groupedWallets = useMemo(() => {
    const groups = new Map<string, Wallet[]>();
    for (const w of wallets) {
      const key = w.type || 'General';
      const arr = groups.get(key);
      if (arr) arr.push(w);
      else groups.set(key, [w]);
    }
    return Array.from(groups.entries());
  }, [wallets]);

  const handleDropReorder = (targetId: string) => {
    setDragOverWalletId(null);
    if (!draggedWalletId || draggedWalletId === targetId) {
      setDraggedWalletId(null);
      return;
    }
    const fromIdx = wallets.findIndex((w) => w.id === draggedWalletId);
    const toIdx = wallets.findIndex((w) => w.id === targetId);
    setDraggedWalletId(null);
    if (fromIdx < 0 || toIdx < 0 || fromIdx === toIdx) return;
    const next = [...wallets];
    const [moved] = next.splice(fromIdx, 1);
    next.splice(toIdx, 0, moved);
    onReorderWallets?.(next);
  };

  const openAddModal = () => {
    setEditingWallet(null);
    setName('');
    setType('Cash');
    setOpeningInput('0.00');
    setIcon('💵');
    setColor('#10B981');
    setCurrencyCode(currency.code);
    setExcluded(false);
    setFormError('');
    setIsModalOpen(true);
  };

  const openEditModal = (wallet: Wallet) => {
    setEditingWallet(wallet);
    setName(wallet.name);
    setType(wallet.type);
    setOpeningInput(minorToDecimalString(wallet.openingMinor));
    setIcon(wallet.icon || '💵');
    setColor(wallet.color || '#10B981');
    setCurrencyCode(wallet.currencyCode || currency.code);
    setExcluded(Boolean(wallet.excluded));
    setFormError('');
    setIsModalOpen(true);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) {
      setFormError('Wallet name is required.');
      return;
    }
    const duplicate = wallets.find(
      (w) => w.name.trim().toLowerCase() === trimmed.toLowerCase() && w.id !== editingWallet?.id
    );
    if (duplicate) {
      setFormError('A wallet with this name already exists.');
      return;
    }

    const wallet: Wallet = {
      id: editingWallet ? editingWallet.id : `w_${Date.now()}`,
      name: trimmed,
      type,
      openingMinor: parseMinor(openingInput),
      icon,
      color,
      currencyCode,
      excluded,
    };
    onSaveWallet(wallet);
    setIsModalOpen(false);
  };

  const dragHandlers = (w: Wallet) => ({
    draggable: true,
    onDragStart: (e: React.DragEvent) => {
      setDraggedWalletId(w.id);
      e.dataTransfer.effectAllowed = 'move';
      e.dataTransfer.setData('text/plain', w.id);
    },
    onDragOver: (e: React.DragEvent) => {
      e.preventDefault();
      e.dataTransfer.dropEffect = 'move';
      if (dragOverWalletId !== w.id) setDragOverWalletId(w.id);
    },
    onDragLeave: () => {
      if (dragOverWalletId === w.id) setDragOverWalletId(null);
    },
    onDrop: (e: React.DragEvent) => {
      e.preventDefault();
      handleDropReorder(w.id);
    },
    onDragEnd: () => {
      setDraggedWalletId(null);
      setDragOverWalletId(null);
    },
  });

  return (
    <div className="space-y-4 pb-20 animate-in fade-in duration-150">
      {/* Header + View Mode Switcher */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-base sm:text-lg font-extrabold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <WalletIcon className="w-5 h-5" style={{ color: 'var(--rss-accent, #F59E0B)' }} />
            <span>Wallets & Accounts</span>
          </h1>
          <p className="text-xs text-slate-500">
            Click any wallet to open or drag to reorder.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <div className="flex items-center p-1 bg-slate-100 dark:bg-slate-800 rounded-xl border border-slate-200/80 dark:border-slate-700/80">
            <button
              type="button"
              onClick={() => selectViewMode('grid')}
              title="Grid View"
              className={`p-1.5 rounded-lg transition-all ${
                viewMode === 'grid'
                  ? 'bg-white dark:bg-slate-900 text-sky-600 dark:text-sky-400 shadow-xs'
                  : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <LayoutGrid className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => selectViewMode('tree')}
              title="Tree View"
              className={`p-1.5 rounded-lg transition-all ${
                viewMode === 'tree'
                  ? 'bg-white dark:bg-slate-900 text-emerald-600 dark:text-emerald-400 shadow-xs'
                  : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <ListTree className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => selectViewMode('icon')}
              title="Icons View"
              className={`p-1.5 rounded-lg transition-all ${
                viewMode === 'icon'
                  ? 'bg-white dark:bg-slate-900 text-violet-600 dark:text-violet-400 shadow-xs'
                  : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <Sparkles className="w-3.5 h-3.5" />
            </button>
          </div>
          <button
            type="button"
            onClick={onOpenAddTransactionModal}
            className="hidden sm:inline-flex px-3 py-1.5 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-800 dark:text-slate-200 font-semibold rounded-xl text-xs transition-colors"
          >
            Entry
          </button>
          <button
            type="button"
            onClick={openAddModal}
            className="flex items-center gap-1.5 px-3 py-1.5 text-white font-bold rounded-xl text-xs transition-all shadow-xs hover:opacity-90 active:scale-95"
            style={{ backgroundColor: 'var(--rss-accent, #F59E0B)' }}
          >
            <Plus className="w-4 h-4" />
            <span>Add</span>
          </button>
        </div>
      </div>

      {/* Consolidated Net Worth Card */}
      <div className="bg-white dark:bg-slate-900 rounded-2xl p-4 sm:p-5 border border-slate-200 dark:border-slate-800 shadow-xs">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <div className="text-[11px] font-bold uppercase tracking-wider text-slate-400">
              Consolidated Net Worth · {wallets.length} accounts
            </div>
            <div
              className={`text-2xl sm:text-3xl font-extrabold tabular-nums mt-0.5 ${
                totalBalanceMinor < 0
                  ? 'text-rose-600 dark:text-rose-400'
                  : 'text-slate-900 dark:text-slate-100'
              }`}
            >
              {formatMinor(totalBalanceMinor, currency)}
            </div>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs">
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[10.5px] text-slate-400 font-semibold">Assets</div>
              <div className="font-bold text-slate-900 dark:text-slate-100 tabular-nums mt-0.5">
                {formatMinor(assetsMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[10.5px] text-slate-400 font-semibold">Debts</div>
              <div className="font-bold text-rose-600 dark:text-rose-400 tabular-nums mt-0.5">
                {formatMinor(debtsMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[10.5px] text-slate-400 font-semibold flex items-center gap-1">
                <ArrowUpRight className="w-3 h-3 text-emerald-500" />
                <span>Income</span>
              </div>
              <div className="font-bold text-emerald-600 dark:text-emerald-400 tabular-nums mt-0.5">
                {formatMinor(totalIncomeMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[10.5px] text-slate-400 font-semibold flex items-center gap-1">
                <ArrowDownRight className="w-3 h-3 text-rose-500" />
                <span>Expenses</span>
              </div>
              <div className="font-bold text-rose-600 dark:text-rose-400 tabular-nums mt-0.5">
                {formatMinor(totalExpenseMinor, currency)}
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* Empty State */}
      {wallets.length === 0 ? (
        <div className="bg-white dark:bg-slate-900 rounded-2xl p-8 border border-slate-200 dark:border-slate-800 text-center">
          <Landmark className="w-10 h-10 text-slate-300 dark:text-slate-600 mx-auto mb-2" />
          <h3 className="text-sm font-bold text-slate-800 dark:text-slate-200">No wallets configured</h3>
          <p className="text-xs text-slate-500 mt-1 mb-4">
            Create your first cash or bank account to start tracking balances.
          </p>
          <button
            type="button"
            onClick={openAddModal}
            className="px-4 py-2 text-white font-bold rounded-xl text-xs"
            style={{ backgroundColor: 'var(--rss-accent, #F59E0B)' }}
          >
            Add First Wallet
          </button>
        </div>
      ) : viewMode === 'grid' ? (
        /* SOLID COLOR GRID VIEW with WHITE CIRCLE ICON BADGE + drag-to-reorder + click anywhere */
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3">
          {wallets.map((w) => {
            const key = w.name.trim().toLowerCase();
            const balance = walletBalances.get(key) ?? w.openingMinor;
            const incBal = walletIncomeMap.get(key) ?? 0;
            const expBal = walletExpenseMap.get(key) ?? 0;
            const cardColor = w.color || '#10B981';
            const isOver = dragOverWalletId === w.id && draggedWalletId !== w.id;
            const isDragging = draggedWalletId === w.id;
            const isConfirming = confirmDeleteName === w.name;

            return (
              <div
                key={w.id}
                {...dragHandlers(w)}
                onClick={() => openEditModal(w)}
                style={{
                  background: `linear-gradient(145deg, ${cardColor} 0%, ${cardColor}DD 100%)`,
                }}
                className={`relative rounded-2xl p-3 text-white shadow-sm cursor-pointer select-none transition-all duration-150 flex flex-col justify-between min-h-[132px] hover:brightness-105 active:scale-[0.98] ${
                  isOver ? 'ring-2 ring-white scale-[0.96]' : ''
                } ${isDragging ? 'opacity-50 scale-95' : ''}`}
              >
                <div className="flex items-center justify-between">
                  <span
                    className="p-0.5 rounded text-white/80 cursor-grab active:cursor-grabbing"
                    title="Drag to reorder"
                  >
                    <GripVertical className="w-4 h-4" />
                  </span>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      setConfirmDeleteName(isConfirming ? null : w.name);
                    }}
                    title="Delete wallet"
                    className="w-5 h-5 rounded-full bg-black/25 hover:bg-black/45 flex items-center justify-center text-white text-xs font-bold transition-colors"
                  >
                    −
                  </button>
                </div>

                {isConfirming ? (
                  <div
                    onClick={(e) => e.stopPropagation()}
                    className="my-2 p-2 rounded-xl bg-black/35 text-center space-y-1.5 text-[11px]"
                  >
                    <div className="font-bold truncate">Delete {w.name}?</div>
                    <div className="flex justify-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setConfirmDeleteName(null)}
                        className="px-2 py-0.5 rounded bg-white/25 font-semibold"
                      >
                        No
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          onDeleteWallet(w.name);
                          setConfirmDeleteName(null);
                        }}
                        className="px-2 py-0.5 rounded bg-rose-600 font-bold"
                      >
                        Yes
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="flex flex-col items-center text-center my-1">
                    {/* Crisp White Circle Icon Background */}
                    <div className="w-11 h-11 rounded-full bg-white shadow-sm flex items-center justify-center text-xl mb-1.5">
                      {w.icon || '💵'}
                    </div>
                    <div className="font-bold text-xs sm:text-[13px] leading-tight line-clamp-1 w-full">
                      {w.name}
                    </div>
                    <div className="font-extrabold text-sm sm:text-[15px] tabular-nums leading-tight mt-0.5">
                      {formatMinor(balance, currency)}
                    </div>
                  </div>
                )}

                <div className="flex items-center justify-between gap-1 text-[9.5px] font-bold tabular-nums pt-1">
                  <span className="text-emerald-100 truncate">↗ {formatMinor(incBal, currency)}</span>
                  <span className="text-rose-100 truncate">↙ {formatMinor(expBal, currency)}</span>
                </div>
              </div>
            );
          })}

          {/* Add Wallet Card */}
          <button
            type="button"
            onClick={openAddModal}
            className="rounded-2xl border-2 border-dashed border-slate-300 dark:border-slate-700 hover:border-amber-400 hover:bg-amber-50/40 dark:hover:bg-amber-950/15 transition-all min-h-[132px] flex flex-col items-center justify-center gap-1 text-slate-500 hover:text-amber-600 dark:hover:text-amber-400"
          >
            <Plus className="w-6 h-6" />
            <span className="text-xs font-bold">Add Wallet</span>
          </button>
        </div>
      ) : viewMode === 'tree' ? (
        /* TREE VIEW grouped by account type */
        <div className="space-y-3">
          {groupedWallets.map(([groupType, groupItems]) => {
            const groupTotal = groupItems.reduce(
              (acc, w) => acc + (walletBalances.get(w.name.trim().toLowerCase()) ?? w.openingMinor),
              0
            );
            const groupAccent = groupItems[0]?.color || '#10B981';

            return (
              <div key={groupType} className="space-y-1.5">
                <div
                  className="flex items-center justify-between px-3 py-2 rounded-xl border"
                  style={{
                    backgroundColor: `${groupAccent}14`,
                    borderColor: `${groupAccent}45`,
                  }}
                >
                  <div className="flex items-center gap-2">
                    <span
                      className="w-2.5 h-2.5 rounded-full"
                      style={{ backgroundColor: groupAccent }}
                    />
                    <span className="text-xs font-extrabold uppercase tracking-wider text-slate-900 dark:text-slate-100">
                      {groupType}
                    </span>
                  </div>
                  <span className="text-[11px] font-bold tabular-nums px-2 py-0.5 rounded-full bg-white dark:bg-slate-900 text-slate-700 dark:text-slate-200 border border-slate-200/70 dark:border-slate-700">
                    {groupItems.length} · {formatMinor(groupTotal, currency)}
                  </span>
                </div>

                <div className="pl-3 space-y-1.5">
                  {groupItems.map((w) => {
                    const key = w.name.trim().toLowerCase();
                    const balance = walletBalances.get(key) ?? w.openingMinor;
                    const incBal = walletIncomeMap.get(key) ?? 0;
                    const expBal = walletExpenseMap.get(key) ?? 0;
                    const accent = w.color || '#10B981';
                    const isOver = dragOverWalletId === w.id && draggedWalletId !== w.id;
                    const isDragging = draggedWalletId === w.id;

                    return (
                      <div
                        key={w.id}
                        {...dragHandlers(w)}
                        onClick={() => openEditModal(w)}
                        className={`flex items-center gap-3 bg-white dark:bg-slate-900 rounded-xl px-3 py-2.5 border border-slate-200 dark:border-slate-800 shadow-2xs hover:shadow-xs cursor-pointer select-none transition-all ${
                          isOver ? 'ring-2 ring-sky-500 scale-[0.99]' : ''
                        } ${isDragging ? 'opacity-50' : ''}`}
                      >
                        <span
                          className="w-1 h-7 rounded-full shrink-0"
                          style={{ backgroundColor: accent }}
                        />
                        <div className="w-9 h-9 rounded-full bg-white shadow-xs ring-1 ring-slate-200 dark:ring-slate-700 flex items-center justify-center text-lg shrink-0">
                          {w.icon || '💵'}
                        </div>
                        <div className="min-w-0 flex-1">
                          <div className="font-bold text-sm text-slate-900 dark:text-slate-100 truncate">
                            {w.name}
                            {w.excluded && (
                              <span className="ml-1.5 text-[10px] font-semibold text-amber-600 dark:text-amber-400">
                                (Excluded)
                              </span>
                            )}
                          </div>
                          <div className="flex items-center gap-2 text-[10.5px] font-semibold tabular-nums">
                            <span className="text-emerald-600 dark:text-emerald-400">
                              ↗ {formatMinor(incBal, currency)}
                            </span>
                            <span className="text-rose-600 dark:text-rose-400">
                              ↙ {formatMinor(expBal, currency)}
                            </span>
                          </div>
                        </div>
                        <div
                          className={`font-extrabold text-sm tabular-nums shrink-0 ${
                            balance < 0
                              ? 'text-rose-600 dark:text-rose-400'
                              : 'text-slate-900 dark:text-slate-100'
                          }`}
                        >
                          {formatMinor(balance, currency)}
                        </div>
                        <GripVertical className="w-4 h-4 text-slate-400 cursor-grab active:cursor-grabbing shrink-0" />
                      </div>
                    );
                  })}
                </div>
              </div>
            );
          })}
        </div>
      ) : (
        /* COMPACT ICON VIEW */
        <div className="grid grid-cols-3 sm:grid-cols-4 lg:grid-cols-6 gap-2.5">
          {wallets.map((w) => {
            const key = w.name.trim().toLowerCase();
            const balance = walletBalances.get(key) ?? w.openingMinor;
            const incBal = walletIncomeMap.get(key) ?? 0;
            const expBal = walletExpenseMap.get(key) ?? 0;
            const accent = w.color || '#10B981';
            const isOver = dragOverWalletId === w.id && draggedWalletId !== w.id;
            const isDragging = draggedWalletId === w.id;

            return (
              <div
                key={w.id}
                {...dragHandlers(w)}
                onClick={() => openEditModal(w)}
                style={{
                  backgroundColor: `${accent}0F`,
                  borderColor: `${accent}45`,
                }}
                className={`relative rounded-2xl border p-2.5 flex flex-col items-center text-center cursor-pointer select-none transition-all hover:shadow-xs active:scale-95 ${
                  isOver ? 'ring-2 ring-sky-500 scale-95' : ''
                } ${isDragging ? 'opacity-50' : ''}`}
              >
                <GripVertical className="w-3.5 h-3.5 text-slate-400 absolute top-1.5 right-1.5 cursor-grab active:cursor-grabbing" />
                <div
                  className="w-11 h-11 rounded-full bg-white shadow-xs flex items-center justify-center text-xl mt-1"
                  style={{ boxShadow: `0 0 0 2px ${accent}AA` }}
                >
                  {w.icon || '💵'}
                </div>
                <div className="font-bold text-xs text-slate-900 dark:text-slate-100 truncate w-full mt-1.5">
                  {w.name}
                </div>
                <div
                  className="font-extrabold text-[11px] tabular-nums truncate w-full mt-0.5"
                  style={{ color: balance < 0 ? '#DC2626' : accent }}
                >
                  {formatMinor(balance, currency)}
                </div>
                <div className="text-[9px] text-slate-500 tabular-nums truncate w-full mt-0.5">
                  ↗{formatMinor(incBal, currency)} ↙{formatMinor(expBal, currency)}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Add / Edit Wallet Modal */}
      {isModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                {editingWallet ? 'Edit Wallet' : 'Add New Wallet'}
              </h3>
              <div className="flex items-center gap-1">
                {editingWallet && (
                  <button
                    type="button"
                    onClick={() => {
                      const target = editingWallet.name;
                      setIsModalOpen(false);
                      onDeleteWallet(target);
                    }}
                    title="Delete wallet"
                    className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 dark:hover:bg-rose-950/40"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => setIsModalOpen(false)}
                  className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>
            </div>

            <form onSubmit={handleSave} className="p-5 space-y-4 text-xs sm:text-sm">
              {formError && (
                <div className="p-2.5 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-900/60 text-rose-600 dark:text-rose-300 text-xs font-semibold">
                  {formError}
                </div>
              )}

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Account Name</label>
                <input
                  type="text"
                  placeholder="e.g. Commercial Bank"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Account Type</label>
                  <select
                    value={type}
                    onChange={(e) => setType(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                  >
                    {WALLET_TYPES.map((t) => (
                      <option key={t} value={t}>
                        {t}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="space-y-3">
                  <div className="space-y-1">
                    <label className="text-xs font-semibold text-slate-500">Opening Balance</label>
                    <input
                      type="number"
                      step="0.01"
                      value={openingInput}
                      onChange={(e) => setOpeningInput(e.target.value)}
                      className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold tabular-nums focus:outline-hidden"
                    />
                  </div>
                  <NumericKeypad
                    value={openingInput}
                    onChange={setOpeningInput}
                    currencySymbol={currency.symbol}
                  />
                </div>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Currency</label>
                <select
                  value={currencyCode}
                  onChange={(e) => setCurrencyCode(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                >
                  {SUPPORTED_CURRENCIES.map((c) => (
                    <option key={c.code} value={c.code}>
                      {c.code} ({c.symbol}) - {c.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="space-y-1.5">
                <label className="text-xs font-semibold text-slate-500">Icon</label>
                <div className="flex flex-wrap gap-1.5">
                  {WALLET_ICONS.map((em) => (
                    <button
                      key={em}
                      type="button"
                      onClick={() => setIcon(em)}
                      className={`w-9 h-9 rounded-xl text-lg flex items-center justify-center border transition-all ${
                        icon === em
                          ? 'border-amber-400 bg-amber-400/15 scale-105'
                          : 'border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800'
                      }`}
                    >
                      {em}
                    </button>
                  ))}
                </div>
              </div>

              <div className="space-y-1.5">
                <label className="text-xs font-semibold text-slate-500">Card Color</label>
                <div className="flex flex-wrap gap-2">
                  {WALLET_COLORS.map((hex) => (
                    <button
                      key={hex}
                      type="button"
                      onClick={() => setColor(hex)}
                      aria-label={`Color ${hex}`}
                      className={`w-7 h-7 rounded-full border-2 transition-transform ${
                        color === hex ? 'border-slate-900 dark:border-white scale-110' : 'border-transparent'
                      }`}
                      style={{ backgroundColor: hex }}
                    />
                  ))}
                </div>
              </div>

              <label className="flex items-center gap-2.5 pt-1 cursor-pointer text-xs font-medium text-slate-700 dark:text-slate-300">
                <input
                  type="checkbox"
                  checked={excluded}
                  onChange={(e) => setExcluded(e.target.checked)}
                  className="rounded border-slate-300 text-amber-500 focus:ring-amber-400"
                />
                <span>Exclude this wallet from Consolidated Net Worth</span>
              </label>

              <div className="pt-2">
                <button
                  type="submit"
                  className="w-full py-2.5 text-white font-bold rounded-xl text-sm transition-all shadow-md hover:opacity-90 active:scale-95"
                  style={{ backgroundColor: 'var(--rss-accent, #F59E0B)' }}
                >
                  {editingWallet ? 'Update Wallet' : 'Save Wallet'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
