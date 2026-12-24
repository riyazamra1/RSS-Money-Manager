import React, { useState, useMemo } from 'react';
import { Wallet, CurrencyInfo } from '../types';
import { formatMinor, parseMinor, minorToDecimalString } from '../utils/money';
import { SUPPORTED_CURRENCIES } from '../data/initialData';
import {
  Wallet as WalletIcon,
  Plus,
  Edit2,
  Trash2,
  X,
  EyeOff,
  ArrowUpRight,
  ArrowDownRight,
  Landmark,
} from 'lucide-react';

interface WalletsViewProps {
  wallets: Wallet[];
  walletBalances: Map<string, number>;
  totalBalanceMinor: number;
  totalIncomeMinor: number;
  totalExpenseMinor: number;
  currency: CurrencyInfo;
  onSaveWallet: (wallet: Wallet) => void;
  onDeleteWallet: (walletName: string) => void;
  onOpenAddTransactionModal: () => void;
}

const WALLET_ICONS = ['💵', '🏦', '💳', '🐷', '💰', '📱', '🪙', '📈', '🏠', '🛒'];
const WALLET_COLORS = ['#10B981', '#2563EB', '#EC4899', '#F59E0B', '#8B5CF6', '#EF4444', '#06B6D4', '#475569'];
const WALLET_TYPES = ['Cash', 'Bank', 'Card', 'Savings', 'Credit', 'Investment', 'General'];

export const WalletsView: React.FC<WalletsViewProps> = ({
  wallets,
  walletBalances,
  totalBalanceMinor,
  totalIncomeMinor,
  totalExpenseMinor,
  currency,
  onSaveWallet,
  onDeleteWallet,
  onOpenAddTransactionModal,
}) => {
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

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <WalletIcon className="w-5 h-5 text-amber-500" />
            <span>Wallets & Accounts</span>
          </h1>
          <p className="text-xs text-slate-500">
            Track cash, bank accounts, cards, and savings balances in real time.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={onOpenAddTransactionModal}
            className="px-3 py-1.5 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-800 dark:text-slate-200 font-semibold rounded-xl text-xs transition-colors"
          >
            Record Entry
          </button>
          <button
            type="button"
            onClick={openAddModal}
            className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs"
          >
            <Plus className="w-4 h-4" />
            <span>Add Wallet</span>
          </button>
        </div>
      </div>

      {/* Consolidated Net Worth Card */}
      <div className="bg-white dark:bg-slate-900 rounded-2xl p-5 sm:p-6 border border-slate-200 dark:border-slate-800 shadow-xs">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 pb-4 border-b border-slate-100 dark:border-slate-800">
          <div>
            <div className="text-xs font-bold uppercase tracking-wider text-slate-400">
              Consolidated Net Worth · {wallets.length} accounts
            </div>
            <div
              className={`text-2xl sm:text-3xl font-extrabold tabular-nums mt-1 ${
                totalBalanceMinor < 0
                  ? 'text-rose-600 dark:text-rose-400'
                  : 'text-slate-900 dark:text-slate-100'
              }`}
            >
              {formatMinor(totalBalanceMinor, currency)}
            </div>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-slate-400">Assets</div>
              <div className="font-bold text-slate-900 dark:text-slate-100 tabular-nums mt-0.5">
                {formatMinor(assetsMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-slate-400">Overdrawn</div>
              <div className="font-bold text-rose-600 dark:text-rose-400 tabular-nums mt-0.5">
                {formatMinor(debtsMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-slate-400 flex items-center gap-1">
                <ArrowUpRight className="w-3 h-3 text-emerald-500" />
                <span>Income</span>
              </div>
              <div className="font-bold text-emerald-600 dark:text-emerald-400 tabular-nums mt-0.5">
                {formatMinor(totalIncomeMinor, currency)}
              </div>
            </div>
            <div className="bg-slate-50 dark:bg-slate-800/60 px-3 py-2 rounded-xl border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-slate-400 flex items-center gap-1">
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

      {/* Wallets Grid */}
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
            className="px-4 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs"
          >
            Add First Wallet
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
          {wallets.map((w) => {
            const balance = walletBalances.get(w.name.trim().toLowerCase()) ?? w.openingMinor;
            const isNeg = balance < 0;
            const isConfirmingDelete = confirmDeleteName === w.name;

            return (
              <div
                key={w.id}
                className="bg-white dark:bg-slate-900 rounded-2xl p-4 border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/50 transition-all flex flex-col justify-between group"
              >
                <div>
                  <div className="flex items-start justify-between gap-2 mb-3">
                    <div className="flex items-center gap-3 min-w-0">
                      <span
                        className="w-11 h-11 rounded-xl flex items-center justify-center text-2xl shrink-0"
                        style={{ backgroundColor: `${w.color || '#F59E0B'}20` }}
                      >
                        {w.icon || '💵'}
                      </span>
                      <div className="min-w-0">
                        <div className="font-bold text-sm text-slate-900 dark:text-slate-100 truncate">
                          {w.name}
                        </div>
                        <div className="text-xs text-slate-400 flex items-center gap-1.5">
                          <span>{w.type}</span>
                          <span>·</span>
                          <span>{w.currencyCode || currency.code}</span>
                          {w.excluded && (
                            <>
                              <span>·</span>
                              <span className="inline-flex items-center gap-0.5 text-amber-600 dark:text-amber-400">
                                <EyeOff className="w-3 h-3" />
                                Excluded
                              </span>
                            </>
                          )}
                        </div>
                      </div>
                    </div>

                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => openEditModal(w)}
                        title="Edit wallet"
                        className="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800"
                      >
                        <Edit2 className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => setConfirmDeleteName(isConfirmingDelete ? null : w.name)}
                        title="Delete wallet"
                        className="p-1.5 rounded-lg text-slate-400 hover:text-rose-500 hover:bg-rose-50 dark:hover:bg-rose-950/30"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>

                  {isConfirmingDelete && (
                    <div className="mb-3 p-2.5 rounded-xl bg-rose-50 dark:bg-rose-950/30 border border-rose-200 dark:border-rose-900/60 text-xs space-y-2">
                      <div className="font-semibold text-rose-700 dark:text-rose-300">
                        Delete &ldquo;{w.name}&rdquo;?
                      </div>
                      <div className="flex items-center justify-end gap-2">
                        <button
                          type="button"
                          onClick={() => setConfirmDeleteName(null)}
                          className="px-2.5 py-1 rounded-lg bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 font-semibold"
                        >
                          Cancel
                        </button>
                        <button
                          type="button"
                          onClick={() => {
                            onDeleteWallet(w.name);
                            setConfirmDeleteName(null);
                          }}
                          className="px-2.5 py-1 rounded-lg bg-rose-600 text-white font-bold"
                        >
                          Delete
                        </button>
                      </div>
                    </div>
                  )}
                </div>

                <div className="pt-3 border-t border-slate-100 dark:border-slate-800 flex items-end justify-between">
                  <div>
                    <div className="text-[11px] text-slate-400 font-medium">Current Balance</div>
                    <div
                      className={`text-lg font-extrabold tabular-nums ${
                        isNeg ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
                      }`}
                    >
                      {formatMinor(balance, currency)}
                    </div>
                  </div>
                  <div className="text-[11px] text-slate-400 tabular-nums">
                    Opening: {formatMinor(w.openingMinor, currency)}
                  </div>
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
              <button
                type="button"
                onClick={() => setIsModalOpen(false)}
                className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
              >
                <X className="w-5 h-5" />
              </button>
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
                <label className="text-xs font-semibold text-slate-500">Accent Color</label>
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
                  className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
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
