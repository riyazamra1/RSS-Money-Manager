import React, { useState } from 'react';
import { Wallet, CurrencyInfo, Transaction } from '../types';
import { formatMinor, parseMinor } from '../utils/money';
import { SRI_LANKAN_BANKS } from '../data/initialData';
import {
  Plus,
  Edit2,
  Trash2,
  ArrowRightLeft,
  X,
  CreditCard,
  Building,
  PiggyBank,
  Banknote,
  TrendingUp,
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
  const [isModalOpen, setIsModalOpen] = useState<boolean>(false);
  const [editingWallet, setEditingWallet] = useState<Wallet | null>(null);

  // Form State
  const [name, setName] = useState<string>('');
  const [type, setType] = useState<string>('Bank');
  const [openingBalanceInput, setOpeningBalanceInput] = useState<string>('0.00');
  const [selectedEmoji, setSelectedEmoji] = useState<string>('🏦');
  const [selectedColor, setSelectedColor] = useState<string>('#03A9F4');
  const [selectedBankLogoId, setSelectedBankLogoId] = useState<string>('');

  const walletTypeOptions = ['Cash', 'Bank', 'Savings', 'Card', 'Credit', 'Investment', 'General'];
  const emojiOptions = ['💵', '🏦', '🐷', '💳', '👛', '💰', '🪙', '📈', '📱', '🏛️', '🛡️', '💎'];
  const colorOptions = ['#FF5722', '#03A9F4', '#E91E63', '#F59E0B', '#10B981', '#8B5CF6', '#6366F1', '#64748B'];

  const handleOpenAdd = () => {
    setEditingWallet(null);
    setName('');
    setType('Bank');
    setOpeningBalanceInput('0.00');
    setSelectedEmoji('🏦');
    setSelectedColor('#03A9F4');
    setSelectedBankLogoId('');
    setIsModalOpen(true);
  };

  const handleOpenEdit = (w: Wallet) => {
    setEditingWallet(w);
    setName(w.name);
    setType(w.type);
    setOpeningBalanceInput((w.openingMinor / 100).toFixed(2));
    setSelectedEmoji(w.icon);
    setSelectedColor(w.color);
    setSelectedBankLogoId(w.bankLogoId || '');
    setIsModalOpen(true);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) {
      alert('Please enter an account name.');
      return;
    }

    const openingMinor = parseMinor(openingBalanceInput);
    const newWallet: Wallet = {
      id: editingWallet ? editingWallet.id : 'w_' + Date.now(),
      name: name.trim(),
      type,
      openingMinor,
      icon: selectedEmoji,
      color: selectedColor,
      currencyCode: currency.code,
      bankLogoId: selectedBankLogoId || undefined,
    };

    onSaveWallet(newWallet);
    setIsModalOpen(false);
  };

  const isPrimaryCash = (w: Wallet) => {
    // Primary cash check: the first Cash wallet in list cannot be deleted
    const firstCash = wallets.find((x) => x.type.toLowerCase() === 'cash');
    return firstCash?.id === w.id;
  };

  return (
    <div className="space-y-4 pb-20 animate-in fade-in duration-150">

      {/* Header Actions */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100">
            Accounts & Wallets
          </h1>
          <p className="text-xs text-slate-500">
            Manage your cash, bank accounts, cards, and savings balances.
          </p>
        </div>

        <button
          onClick={handleOpenAdd}
          className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs"
        >
          <Plus className="w-4 h-4" />
          <span>Add Account</span>
        </button>
      </div>

      {/* Wallets List Grid */}
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-3.5">
        {wallets.map((wallet) => {
          const balance = walletBalances.get(wallet.name.trim().toLowerCase()) ?? wallet.openingMinor;
          const isNeg = balance < 0;
          const bankLogo = wallet.bankLogoId ? SRI_LANKAN_BANKS.find((b) => b.id === wallet.bankLogoId) : null;

          return (
            <div
              key={wallet.id}
              className="bg-white dark:bg-slate-900 rounded-2xl p-5 border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/50 transition-all flex flex-col justify-between group"
            >
              <div>
                <div className="flex items-start justify-between gap-3 mb-3">
                  <div className="flex items-center gap-3">
                    <div
                      className="w-12 h-12 rounded-2xl flex items-center justify-center text-2xl shrink-0 shadow-xs"
                      style={{ backgroundColor: wallet.color + '20', color: wallet.color }}
                    >
                      {bankLogo?.imageUrl ? (
                        <img
                          src={bankLogo.imageUrl}
                          alt={bankLogo.name}
                          className="w-8 h-8 object-contain rounded"
                          onError={(e) => {
                            (e.target as HTMLElement).style.display = 'none';
                          }}
                        />
                      ) : (
                        wallet.icon
                      )}
                    </div>

                    <div>
                      <h3 className="font-bold text-slate-900 dark:text-slate-100 text-base leading-snug">
                        {wallet.name}
                      </h3>
                      <div className="flex items-center gap-2 text-xs text-slate-400 mt-0.5">
                        <span className="font-medium">{wallet.type}</span>
                        {bankLogo && (
                          <>
                            <span>·</span>
                            <span className="truncate max-w-[120px]">{bankLogo.name}</span>
                          </>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="flex items-center gap-1 opacity-0 group-hover:opacity-100 transition-opacity">
                    <button
                      onClick={() => handleOpenEdit(wallet)}
                      title="Edit Account"
                      className="p-1.5 text-slate-400 hover:text-slate-700 dark:hover:text-slate-200 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
                    >
                      <Edit2 className="w-3.5 h-3.5" />
                    </button>
                    {!isPrimaryCash(wallet) && (
                      <button
                        onClick={() => {
                          if (confirm(`Are you sure you want to delete "${wallet.name}"? Transactions using this wallet will remain in ledger.`)) {
                            onDeleteWallet(wallet.name);
                          }
                        }}
                        title="Delete Account"
                        className="p-1.5 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 dark:hover:bg-rose-950/40 transition-colors"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                </div>

                <div className="space-y-1 my-3 pt-2 border-t border-slate-100 dark:border-slate-800">
                  <div className="text-[11px] font-semibold text-slate-400 uppercase tracking-wider">
                    Current Balance
                  </div>
                  <div
                    className={`text-2xl font-extrabold tabular-nums tracking-tight ${
                      isNeg ? 'text-rose-600 dark:text-rose-400' : 'text-slate-900 dark:text-slate-100'
                    }`}
                  >
                    {formatMinor(balance, currency)}
                  </div>
                </div>
              </div>

              <div className="flex items-center justify-between pt-3 border-t border-slate-100 dark:border-slate-800 text-xs text-slate-400">
                <span>Start: {formatMinor(wallet.openingMinor, currency)}</span>
                <button
                  onClick={onOpenAddTransactionModal}
                  className="text-amber-600 dark:text-amber-400 hover:underline font-semibold flex items-center gap-1"
                >
                  <ArrowRightLeft className="w-3.5 h-3.5" />
                  <span>Transfer / Add</span>
                </button>
              </div>
            </div>
          );
        })}
      </div>

      {/* Add / Edit Wallet Modal */}
      {isModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                {editingWallet ? 'Edit Account' : 'Add New Account'}
              </h3>
              <button
                onClick={() => setIsModalOpen(false)}
                className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleSave} className="p-5 space-y-4 text-xs sm:text-sm">
              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Account Name</label>
                <input
                  type="text"
                  placeholder="e.g. Commercial Bank, Petty Cash, HNB..."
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
                    {walletTypeOptions.map((opt) => (
                      <option key={opt} value={opt}>
                        {opt}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Opening Balance</label>
                  <input
                    type="number"
                    step="0.01"
                    value={openingBalanceInput}
                    onChange={(e) => setOpeningBalanceInput(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold tabular-nums focus:outline-hidden"
                  />
                </div>
              </div>

              {/* Sri Lankan Bank Catalog Picker */}
              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Partner Bank (Optional Logo)</label>
                <select
                  value={selectedBankLogoId}
                  onChange={(e) => setSelectedBankLogoId(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium text-xs focus:outline-hidden"
                >
                  <option value="">No bank logo (use emoji)</option>
                  {SRI_LANKAN_BANKS.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.name}
                    </option>
                  ))}
                </select>
              </div>

              {/* Emoji Picker */}
              <div className="space-y-1.5">
                <label className="text-xs font-semibold text-slate-500">Account Icon</label>
                <div className="flex flex-wrap gap-2">
                  {emojiOptions.map((emoji) => (
                    <button
                      key={emoji}
                      type="button"
                      onClick={() => setSelectedEmoji(emoji)}
                      className={`w-9 h-9 rounded-xl flex items-center justify-center text-lg border transition-all ${
                        selectedEmoji === emoji
                          ? 'border-amber-500 bg-amber-50 dark:bg-amber-950 shadow-xs'
                          : 'border-slate-200 dark:border-slate-800'
                      }`}
                    >
                      {emoji}
                    </button>
                  ))}
                </div>
              </div>

              {/* Color Picker */}
              <div className="space-y-1.5">
                <label className="text-xs font-semibold text-slate-500">Accent Color</label>
                <div className="flex flex-wrap gap-2">
                  {colorOptions.map((color) => (
                    <button
                      key={color}
                      type="button"
                      onClick={() => setSelectedColor(color)}
                      className={`w-7 h-7 rounded-full border-2 transition-transform ${
                        selectedColor === color ? 'scale-110 border-slate-900 dark:border-white shadow-xs' : 'border-transparent'
                      }`}
                      style={{ backgroundColor: color }}
                    />
                  ))}
                </div>
              </div>

              <div className="pt-3">
                <button
                  type="submit"
                  className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
                >
                  {editingWallet ? 'Update Account' : 'Save Account'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
