import React, { useState, useEffect, useRef } from 'react';
import {
  Transaction,
  Wallet,
  Category,
  CurrencyInfo,
  LineItemDraft,
  WalletSplit,
} from '../types';
import { formatMinor, parseMinor, encodeSplits } from '../utils/money';
import { smartMemory } from '../services/smartMemory';
import { NumericKeypad } from './NumericKeypad';
import {
  X,
  Calendar,
  Clock,
  Repeat,
  Plus,
  Trash2,
  Camera,
  Layers,
  ArrowRightLeft,
  ChevronDown,
  Sparkles,
  Calculator,
  Keyboard,
} from 'lucide-react';

interface AddTransactionModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSave: (tx: Transaction) => void;
  editingTransaction?: Transaction | null;
  wallets: Wallet[];
  categories: Category[];
  currency: CurrencyInfo;
}

export const AddTransactionModal: React.FC<AddTransactionModalProps> = ({
  isOpen,
  onClose,
  onSave,
  editingTransaction,
  wallets,
  categories,
  currency,
}) => {
  const [type, setType] = useState<'Expense' | 'Income' | 'Transfer'>('Expense');
  
  // 1. Date / Time / Recurring
  const [date, setDate] = useState<string>(new Date().toISOString().split('T')[0]);
  const [time, setTime] = useState<string>(new Date().toTimeString().substring(0, 5));
  const [isRecurring, setIsRecurring] = useState<boolean>(false);
  
  // 2. Count (default 1)
  const [count, setCount] = useState<number>(1);

  // 3. Amount (unit price in decimal input)
  const [unitAmountInput, setUnitAmountInput] = useState<string>('0.00');

  // Keypad state & target input refs for auto-selection
  const [isKeypadOpen, setIsKeypadOpen] = useState<boolean>(false);
  const [keypadTarget, setKeypadTarget] = useState<'amount' | 'count'>('amount');
  const amountInputRef = useRef<HTMLInputElement>(null);
  const countInputRef = useRef<HTMLInputElement>(null);

  const openKeypadForAmount = () => {
    setKeypadTarget('amount');
    setIsKeypadOpen(true);
    setTimeout(() => {
      amountInputRef.current?.focus();
      amountInputRef.current?.select();
    }, 50);
  };

  const openKeypadForCount = () => {
    setKeypadTarget('count');
    setIsKeypadOpen(true);
    setTimeout(() => {
      countInputRef.current?.focus();
      countInputRef.current?.select();
    }, 50);
  };

  const handleSwitchKeypadTarget = (newTarget: 'amount' | 'count') => {
    setKeypadTarget(newTarget);
    setTimeout(() => {
      if (newTarget === 'amount') {
        amountInputRef.current?.focus();
        amountInputRef.current?.select();
      } else {
        countInputRef.current?.focus();
        countInputRef.current?.select();
      }
    }, 50);
  };

  // 5. Description
  const [description, setDescription] = useState<string>('');
  const [smartSuggestion, setSmartSuggestion] = useState<{ category: string; unitMinor?: number } | null>(null);

  // 6. Optional Line Items (hidden when empty)
  const [lineItems, setLineItems] = useState<LineItemDraft[]>([]);
  const [showItemForm, setShowItemForm] = useState<boolean>(false);
  const [newItemName, setNewItemName] = useState<string>('');
  const [newItemQty, setNewItemQty] = useState<number>(1);
  const [newItemPrice, setNewItemPrice] = useState<string>('0.00');

  // 7. Category
  const [selectedCategory, setSelectedCategory] = useState<string>('');

  // 8. Wallet
  const [selectedWallet, setSelectedWallet] = useState<string>('Cash');
  const [transferToWallet, setTransferToWallet] = useState<string>('');
  const [transferFeeInput, setTransferFeeInput] = useState<string>('0.00');

  // Multi-wallet split mode
  const [isSplitWallet, setIsSplitWallet] = useState<boolean>(false);
  const [splits, setSplits] = useState<WalletSplit[]>([]);

  // 10. Memo + Photo Attachment
  const [memo, setMemo] = useState<string>('');
  const [photoPreview, setPhotoPreview] = useState<string>('');

  // Reset or populate on open
  useEffect(() => {
    if (!isOpen) return;

    if (editingTransaction) {
      setType(editingTransaction.type);
      const d = new Date(editingTransaction.date);
      setDate(d.toISOString().split('T')[0]);
      setTime(d.toTimeString().substring(0, 5));
      setIsRecurring(editingTransaction.recurring);
      setCount(editingTransaction.count || 1);
      setUnitAmountInput((editingTransaction.unitMinor / 100).toFixed(2));
      setDescription(editingTransaction.description);
      setSelectedCategory(editingTransaction.category);
      setMemo(editingTransaction.memo || '');
      setPhotoPreview(editingTransaction.photoPath || '');

      try {
        const parsedItems = JSON.parse(editingTransaction.itemsJson || '[]');
        setLineItems(parsedItems);
      } catch {
        setLineItems([]);
      }

      if (editingTransaction.type === 'Transfer') {
        const parts = editingTransaction.wallet.split('→').map((p) => p.trim());
        setSelectedWallet(parts[0] || wallets[0]?.name || 'Cash');
        setTransferToWallet(parts[1] || wallets[1]?.name || 'Commercial Bank');
      } else {
        setSelectedWallet(editingTransaction.wallet);
      }
    } else {
      setType('Expense');
      setDate(new Date().toISOString().split('T')[0]);
      setTime(new Date().toTimeString().substring(0, 5));
      setIsRecurring(false);
      setCount(1);
      setUnitAmountInput('');
      setDescription('');
      setSmartSuggestion(null);
      setLineItems([]);
      setShowItemForm(false);
      setSelectedCategory(categories.find((c) => c.type === 'Expense')?.name || 'Dining');
      setSelectedWallet(wallets[0]?.name || 'Cash');
      setTransferToWallet(wallets[1]?.name || 'Commercial Bank');
      setIsSplitWallet(false);
      setSplits([]);
      setMemo('');
      setPhotoPreview('');
      setIsKeypadOpen(false);
    }
  }, [isOpen, editingTransaction, categories, wallets]);

  // 4. Total (read-only: Count × Amount or sum of line items)
  const unitMinor = parseMinor(unitAmountInput);
  const itemsTotalMinor = lineItems.reduce((acc, item) => acc + item.lineTotalMinor, 0);
  const calculatedTotalMinor = lineItems.length > 0 ? itemsTotalMinor : count * unitMinor;

  // Smart Memory category & amount auto-suggestion as user types description
  const handleDescriptionChange = (val: string) => {
    setDescription(val);
    if (!val.trim()) {
      setSmartSuggestion(null);
      return;
    }
    const match = smartMemory.suggest(val);
    if (match) {
      setSmartSuggestion({
        category: match.category,
        unitMinor: match.lastUnitAmountMinor > 0 ? match.lastUnitAmountMinor : undefined,
      });
    } else {
      setSmartSuggestion(null);
    }
  };

  const applySmartSuggestion = () => {
    if (!smartSuggestion) return;
    if (smartSuggestion.category) {
      setSelectedCategory(smartSuggestion.category);
    }
    if (smartSuggestion.unitMinor && (!unitAmountInput || unitAmountInput === '0.00' || unitAmountInput === '0')) {
      setUnitAmountInput((smartSuggestion.unitMinor / 100).toFixed(2));
    }
    setSmartSuggestion(null);
  };

  // Add Line Item
  const handleAddLineItem = () => {
    if (!newItemName.trim()) return;
    const priceMinor = parseMinor(newItemPrice);
    const lineTotal = newItemQty * priceMinor;
    const newItem: LineItemDraft = {
      id: 'item_' + Date.now() + '_' + Math.random().toString(36).substring(2, 6),
      name: newItemName.trim(),
      quantity: newItemQty,
      unitMinor: priceMinor,
      lineTotalMinor: lineTotal,
    };
    const updated = [...lineItems, newItem];
    setLineItems(updated);
    setNewItemName('');
    setNewItemQty(1);
    setNewItemPrice('0.00');
    setShowItemForm(false);
  };

  const handleRemoveLineItem = (id: string) => {
    setLineItems(lineItems.filter((i) => i.id !== id));
  };

  const handlePhotoSelect = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      const reader = new FileReader();
      reader.onload = () => {
        setPhotoPreview(reader.result as string);
      };
      reader.readAsDataURL(file);
    }
  };

  // Submit Handler
  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    if (calculatedTotalMinor <= 0) {
      alert('Please enter a valid amount greater than 0.');
      return;
    }

    if (type === 'Transfer' && selectedWallet.toLowerCase() === transferToWallet.toLowerCase()) {
      alert('Source and destination wallets must be different for a transfer.');
      return;
    }

    const [year, month, day] = date.split('-').map(Number);
    const [hours, minutes] = time.split(':').map(Number);
    const timestamp = new Date(year, month - 1, day, hours || 0, minutes || 0).getTime();

    let finalWallet = selectedWallet;
    let splitsJson = '';
    if (type === 'Transfer') {
      finalWallet = `${selectedWallet} → ${transferToWallet}`;
    } else if (isSplitWallet && splits.length > 1) {
      splitsJson = encodeSplits(splits);
      finalWallet = splits.map((s) => s.wallet).join(' + ');
    }

    const tx: Transaction = {
      id: editingTransaction ? editingTransaction.id : 'tx_' + Date.now(),
      amount: calculatedTotalMinor,
      description: description.trim() || (type === 'Transfer' ? 'Transfer' : selectedCategory),
      category: type === 'Transfer' ? 'Transfer' : selectedCategory,
      date: timestamp,
      type,
      count,
      unitMinor: lineItems.length > 0 ? Math.round(calculatedTotalMinor / count) : unitMinor,
      wallet: finalWallet,
      memo: memo.trim(),
      recurring: isRecurring,
      itemsJson: JSON.stringify(lineItems),
      walletSplitsJson: splitsJson,
      photoPath: photoPreview,
      currencyCode: currency.code,
      lkrAmountMinor: calculatedTotalMinor,
      exchangeRateToLkrScaled: 100000000,
    };

    smartMemory.learnTransaction(tx);
    onSave(tx);
    onClose();
  };

  if (!isOpen) return null;

  const filteredCategories = categories.filter((c) => {
    if (type === 'Income') return c.type === 'Income';
    if (type === 'Expense') return c.type === 'Expense';
    return true;
  });

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-2 sm:p-4 animate-in fade-in duration-200">
      <div className="bg-white dark:bg-slate-900 w-full max-w-xl rounded-2xl shadow-2xl border border-slate-200 dark:border-slate-800 overflow-hidden flex flex-col max-h-[92vh]">
        {/* Header with Type Selector */}
        <div className="px-5 py-3 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50/80 dark:bg-slate-900/80 shrink-0">
          <div className="flex items-center gap-1.5 p-1 bg-slate-200/70 dark:bg-slate-800 rounded-xl">
            {(['Expense', 'Income', 'Transfer'] as const).map((t) => {
              const active = type === t;
              return (
                <button
                  key={t}
                  type="button"
                  onClick={() => {
                    setType(t);
                    if (t === 'Income') {
                      const firstInc = categories.find((c) => c.type === 'Income');
                      if (firstInc) setSelectedCategory(firstInc.name);
                    } else if (t === 'Expense') {
                      const firstExp = categories.find((c) => c.type === 'Expense');
                      if (firstExp) setSelectedCategory(firstExp.name);
                    }
                  }}
                  className={`px-3 py-1 text-xs font-bold rounded-lg transition-all ${
                    active
                      ? t === 'Expense'
                        ? 'bg-rose-500 text-white shadow-xs'
                        : t === 'Income'
                        ? 'bg-emerald-500 text-white shadow-xs'
                        : 'bg-blue-500 text-white shadow-xs'
                      : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                  }`}
                >
                  {t}
                </button>
              );
            })}
          </div>

          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 hover:bg-slate-200/50 dark:hover:bg-slate-800 transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Scrollable Form Body Following Mandatory 1–10 Specification */}
        <form onSubmit={handleSubmit} className="flex-1 overflow-y-auto p-5 space-y-4 text-xs sm:text-sm">
          {/* 1. Date / Time / Recurring */}
          <div className="bg-slate-50 dark:bg-slate-800/40 p-3 rounded-xl border border-slate-200/70 dark:border-slate-800 flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              {/* Date */}
              <div className="flex items-center gap-1.5 text-slate-600 dark:text-slate-300">
                <Calendar className="w-4 h-4 text-amber-500" />
                <input
                  type="date"
                  value={date}
                  onChange={(e) => setDate(e.target.value)}
                  className="bg-transparent font-medium border-none p-0 focus:outline-hidden text-slate-900 dark:text-slate-100 cursor-pointer"
                />
              </div>

              {/* Time */}
              <div className="flex items-center gap-1.5 text-slate-600 dark:text-slate-300 border-l border-slate-200 dark:border-slate-700 pl-3">
                <Clock className="w-4 h-4 text-amber-500" />
                <input
                  type="time"
                  value={time}
                  onChange={(e) => setTime(e.target.value)}
                  className="bg-transparent font-medium border-none p-0 focus:outline-hidden text-slate-900 dark:text-slate-100 cursor-pointer"
                />
              </div>
            </div>

            {/* Recurring Toggle */}
            <button
              type="button"
              onClick={() => setIsRecurring(!isRecurring)}
              className={`flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-xs font-semibold transition-colors ${
                isRecurring
                  ? 'bg-amber-500/20 text-amber-600 dark:text-amber-400 border border-amber-500/30'
                  : 'text-slate-500 dark:text-slate-400 hover:bg-slate-200/60 dark:hover:bg-slate-700/60'
              }`}
            >
              <Repeat className={`w-3.5 h-3.5 ${isRecurring ? 'animate-spin' : ''}`} style={{ animationIterationCount: 1 }} />
              <span>{isRecurring ? 'Recurring Active' : 'Recurring'}</span>
            </button>
          </div>

          {/* 2 & 3. Count & Amount Side-by-Side with Keyboard Trigger Icon + 4. Read-Only Total */}
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            {/* 2. Count (default 1) */}
            <div className="space-y-1">
              <div className="flex items-center justify-between">
                <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                  Count / Qty
                </label>
                <button
                  type="button"
                  onClick={openKeypadForCount}
                  title="Open number keypad for Quantity"
                  className={`p-0.5 transition-colors ${
                    isKeypadOpen && keypadTarget === 'count'
                      ? 'text-amber-500 font-bold'
                      : 'text-slate-400 hover:text-amber-500'
                  }`}
                >
                  <Keyboard className="w-3.5 h-3.5" />
                </button>
              </div>
              <div
                className={`flex items-center rounded-xl border px-3 py-2 cursor-pointer transition-all ${
                  isKeypadOpen && keypadTarget === 'count'
                    ? 'border-amber-500 ring-2 ring-amber-400/40 bg-amber-50/40 dark:bg-amber-950/20'
                    : 'border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/60'
                }`}
                onClick={openKeypadForCount}
              >
                <input
                  ref={countInputRef}
                  type="number"
                  min="1"
                  step="1"
                  value={count}
                  onFocus={openKeypadForCount}
                  onChange={(e) => setCount(Math.max(1, parseInt(e.target.value, 10) || 1))}
                  className="w-full bg-transparent font-bold text-slate-900 dark:text-slate-100 focus:outline-hidden text-sm"
                />
              </div>
            </div>

            {/* 3. Amount (unit price) with KEYBOARD ICON trigger */}
            <div className="space-y-1">
              <div className="flex items-center justify-between">
                <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                  Unit Amount ({currency.symbol})
                </label>
                <button
                  type="button"
                  onClick={openKeypadForAmount}
                  title="Open number keypad for Amount"
                  className={`p-0.5 flex items-center gap-1 font-bold text-[11px] transition-colors ${
                    isKeypadOpen && keypadTarget === 'amount'
                      ? 'text-amber-500 dark:text-amber-400 ring-1 ring-amber-400/30 rounded px-1'
                      : 'text-amber-600 dark:text-amber-400 hover:text-amber-500'
                  }`}
                >
                  <Keyboard className="w-3.5 h-3.5" />
                  <span>Keypad</span>
                </button>
              </div>
              <div
                className={`flex items-center rounded-xl border px-3 py-2 cursor-pointer transition-all ${
                  isKeypadOpen && keypadTarget === 'amount'
                    ? 'border-amber-500 ring-2 ring-amber-400/40 bg-amber-50/40 dark:bg-amber-950/20'
                    : 'border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/60'
                }`}
                onClick={openKeypadForAmount}
              >
                <span className="text-slate-400 font-semibold mr-1.5">{currency.symbol}</span>
                <input
                  ref={amountInputRef}
                  type="text"
                  placeholder="0.00"
                  value={unitAmountInput}
                  onFocus={openKeypadForAmount}
                  onChange={(e) => setUnitAmountInput(e.target.value)}
                  disabled={lineItems.length > 0}
                  className="w-full bg-transparent font-bold text-slate-900 dark:text-slate-100 focus:outline-hidden text-sm tabular-nums disabled:opacity-50"
                />
              </div>
            </div>

            {/* 4. Total (read-only Count × Amount) */}
            <div className="space-y-1">
              <label className="text-xs font-semibold text-slate-500 dark:text-slate-400 flex items-center justify-between">
                <span>Calculated Total</span>
                <span className="text-[10px] text-amber-600 dark:text-amber-400 font-normal">Count × Amount</span>
              </label>
              <div className="flex items-center bg-amber-500/10 dark:bg-amber-500/15 rounded-xl border border-amber-500/30 px-3 py-2">
                <span className="font-extrabold text-base text-amber-700 dark:text-amber-300 tabular-nums truncate">
                  {formatMinor(calculatedTotalMinor, currency)}
                </span>
              </div>
            </div>
          </div>

          {/* 5. Description + Smart Memory Suggestions */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                Description
              </label>
              {smartSuggestion && (
                <button
                  type="button"
                  onClick={applySmartSuggestion}
                  className="flex items-center gap-1 text-xs text-amber-600 dark:text-amber-400 hover:underline font-semibold"
                >
                  <Sparkles className="w-3.5 h-3.5" />
                  <span>Auto-fill: {smartSuggestion.category}</span>
                </button>
              )}
            </div>
            <input
              type="text"
              placeholder="e.g. Keells Super, Milk, Kottu, Fuel..."
              value={description}
              onChange={(e) => handleDescriptionChange(e.target.value)}
              className="w-full bg-slate-50 dark:bg-slate-800/60 rounded-xl border border-slate-200 dark:border-slate-700 px-3.5 py-2.5 text-slate-900 dark:text-slate-100 font-medium focus:ring-2 focus:ring-amber-400 focus:outline-hidden"
            />
          </div>

          {/* 6. Optional Items (hidden when empty, revealed on click or when items exist) */}
          <div className="space-y-2 border-t border-slate-100 dark:border-slate-800 pt-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-1.5">
                <Layers className="w-4 h-4 text-slate-400" />
                <span className="text-xs font-semibold text-slate-700 dark:text-slate-300">
                  Detailed Line Items ({lineItems.length})
                </span>
              </div>
              <button
                type="button"
                onClick={() => setShowItemForm(!showItemForm)}
                className="text-xs text-amber-600 dark:text-amber-400 hover:text-amber-700 font-semibold flex items-center gap-1"
              >
                <Plus className="w-3.5 h-3.5" />
                <span>{showItemForm ? 'Cancel' : 'Add Item'}</span>
              </button>
            </div>

            {/* List of active items */}
            {lineItems.length > 0 && (
              <div className="space-y-1.5 bg-slate-50 dark:bg-slate-800/40 p-2.5 rounded-xl border border-slate-200 dark:border-slate-800">
                {lineItems.map((item) => (
                  <div
                    key={item.id}
                    className="flex items-center justify-between text-xs py-1 border-b border-slate-200/50 dark:border-slate-700/50 last:border-none"
                  >
                    <div className="min-w-0 pr-2">
                      <div className="font-semibold text-slate-800 dark:text-slate-200 truncate">{item.name}</div>
                      <div className="text-[11px] text-slate-400">
                        {item.quantity} × {formatMinor(item.unitMinor, currency)}
                      </div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <span className="font-bold text-slate-900 dark:text-slate-100 tabular-nums">
                        {formatMinor(item.lineTotalMinor, currency)}
                      </span>
                      <button
                        type="button"
                        onClick={() => handleRemoveLineItem(item.id)}
                        className="p-1 text-slate-400 hover:text-rose-500 rounded transition-colors"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}

            {/* Add Item Subform */}
            {showItemForm && (
              <div className="bg-amber-500/5 dark:bg-amber-500/10 p-3 rounded-xl border border-amber-500/20 space-y-2.5 animate-in slide-in-from-top-1">
                <div className="text-xs font-bold text-amber-800 dark:text-amber-300">New Line Item</div>
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                  <input
                    type="text"
                    placeholder="Product / Item name"
                    value={newItemName}
                    onChange={(e) => setNewItemName(e.target.value)}
                    className="sm:col-span-1 bg-white dark:bg-slate-900 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs text-slate-900 dark:text-slate-100 focus:outline-hidden"
                  />
                  <input
                    type="number"
                    min="1"
                    placeholder="Qty"
                    value={newItemQty}
                    onChange={(e) => setNewItemQty(Math.max(1, parseInt(e.target.value, 10) || 1))}
                    className="bg-white dark:bg-slate-900 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs text-slate-900 dark:text-slate-100 focus:outline-hidden"
                  />
                  <input
                    type="number"
                    step="0.01"
                    placeholder="Unit price"
                    value={newItemPrice}
                    onChange={(e) => setNewItemPrice(e.target.value)}
                    className="bg-white dark:bg-slate-900 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs text-slate-900 dark:text-slate-100 focus:outline-hidden"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-1">
                  <button
                    type="button"
                    onClick={handleAddLineItem}
                    className="px-3 py-1 bg-amber-400 text-slate-950 font-bold rounded-lg text-xs hover:bg-amber-300 shadow-xs"
                  >
                    Confirm Item
                  </button>
                </div>
              </div>
            )}
          </div>

          {/* 7. Category List View */}
          {type !== 'Transfer' && (
            <div className="space-y-1.5 border-t border-slate-100 dark:border-slate-800 pt-3">
              <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                Category
              </label>
              <div className="grid grid-cols-3 sm:grid-cols-4 gap-2 max-h-36 overflow-y-auto pr-1">
                {filteredCategories.map((cat) => {
                  const isSelected = selectedCategory === cat.name;
                  return (
                    <button
                      key={cat.id}
                      type="button"
                      onClick={() => setSelectedCategory(cat.name)}
                      className={`flex items-center gap-2 p-2 rounded-xl border text-left transition-all ${
                        isSelected
                          ? 'border-amber-500 bg-amber-50 dark:bg-amber-950/40 font-bold shadow-xs'
                          : 'border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 hover:border-slate-300 dark:hover:border-slate-700'
                      }`}
                    >
                      <span className="text-base shrink-0">{cat.emoji}</span>
                      <span className="text-xs truncate">{cat.name}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* 8. Wallet List View / Transfer From-To */}
          <div className="space-y-2 border-t border-slate-100 dark:border-slate-800 pt-3">
            {type === 'Transfer' ? (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                    From Wallet
                  </label>
                  <select
                    value={selectedWallet}
                    onChange={(e) => setSelectedWallet(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800/60 rounded-xl border border-slate-200 dark:border-slate-700 px-3 py-2 text-xs sm:text-sm font-semibold text-slate-900 dark:text-slate-100 focus:outline-hidden"
                  >
                    {wallets.map((w) => (
                      <option key={w.id} value={w.name}>
                        {w.icon} {w.name}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                    To Wallet
                  </label>
                  <select
                    value={transferToWallet}
                    onChange={(e) => setTransferToWallet(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800/60 rounded-xl border border-slate-200 dark:border-slate-700 px-3 py-2 text-xs sm:text-sm font-semibold text-slate-900 dark:text-slate-100 focus:outline-hidden"
                  >
                    {wallets.map((w) => (
                      <option key={w.id} value={w.name}>
                        {w.icon} {w.name}
                      </option>
                    ))}
                  </select>
                </div>
              </div>
            ) : (
              <div className="space-y-1.5">
                <div className="flex items-center justify-between">
                  <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                    Payment Account / Wallet
                  </label>
                  {type === 'Expense' && (
                    <button
                      type="button"
                      onClick={() => {
                        const nextState = !isSplitWallet;
                        setIsSplitWallet(nextState);
                        if (nextState && splits.length === 0) {
                          setSplits([{ wallet: selectedWallet, amountMinor: calculatedTotalMinor }]);
                        }
                      }}
                      className="text-xs font-semibold text-amber-600 dark:text-amber-400 hover:underline"
                    >
                      {isSplitWallet ? 'Single Account' : 'Split Accounts'}
                    </button>
                  )}
                </div>

                {isSplitWallet ? (
                  <div className="space-y-2.5 bg-slate-50 dark:bg-slate-800/40 p-3 rounded-xl border border-slate-200 dark:border-slate-700">
                    <div className="flex items-center justify-between text-xs">
                      <span className="font-semibold text-slate-600 dark:text-slate-300">
                        Multi-Account Split
                      </span>
                      <span className="text-[11px] font-bold text-slate-500">
                        Target Total: {formatMinor(calculatedTotalMinor, currency)}
                      </span>
                    </div>

                    <div className="space-y-2">
                      {splits.map((sp, idx) => (
                        <div key={idx} className="flex items-center gap-2">
                          <select
                            value={sp.wallet}
                            onChange={(e) => {
                              const updated = [...splits];
                              updated[idx].wallet = e.target.value;
                              setSplits(updated);
                            }}
                            className="flex-1 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-lg px-2.5 py-1.5 text-xs font-semibold text-slate-900 dark:text-slate-100 focus:outline-hidden"
                          >
                            {wallets.map((w) => (
                              <option key={w.id} value={w.name}>
                                {w.icon} {w.name}
                              </option>
                            ))}
                          </select>

                          <div className="flex items-center bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-lg px-2 py-1 w-28 shrink-0">
                            <span className="text-slate-400 text-xs mr-1">{currency.symbol}</span>
                            <input
                              type="number"
                              step="0.01"
                              placeholder="0.00"
                              value={(sp.amountMinor / 100).toFixed(2)}
                              onChange={(e) => {
                                const parsed = parseMinor(e.target.value);
                                const updated = [...splits];
                                updated[idx].amountMinor = parsed;
                                setSplits(updated);
                              }}
                              className="w-full text-xs font-bold text-slate-900 dark:text-slate-100 bg-transparent focus:outline-hidden tabular-nums"
                            />
                          </div>

                          {splits.length > 1 && (
                            <button
                              type="button"
                              onClick={() => setSplits(splits.filter((_, i) => i !== idx))}
                              className="p-1 text-slate-400 hover:text-rose-500 transition-colors"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </button>
                          )}
                        </div>
                      ))}
                    </div>

                    <div className="flex items-center justify-between pt-1 border-t border-slate-200/60 dark:border-slate-700/60">
                      <button
                        type="button"
                        onClick={() => {
                          const unused = wallets.find((w) => !splits.some((s) => s.wallet === w.name)) || wallets[0];
                          setSplits([...splits, { wallet: unused.name, amountMinor: 0 }]);
                        }}
                        className="text-xs font-bold text-amber-600 dark:text-amber-400 hover:underline flex items-center gap-1"
                      >
                        <Plus className="w-3.5 h-3.5" />
                        <span>Add Account Split</span>
                      </button>

                      <button
                        type="button"
                        onClick={() => {
                          const currentSum = splits.reduce((acc, s) => acc + s.amountMinor, 0);
                          const remaining = calculatedTotalMinor - currentSum;
                          if (splits.length > 0 && remaining !== 0) {
                            const updated = [...splits];
                            updated[updated.length - 1].amountMinor += remaining;
                            setSplits(updated);
                          }
                        }}
                        className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 hover:text-amber-600"
                      >
                        Auto-balance remaining
                      </button>
                    </div>
                  </div>
                ) : (
                  /* Wallet Selector Cards */
                  <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
                    {wallets.map((w) => {
                      const isSelected = selectedWallet === w.name;
                      return (
                        <button
                          key={w.id}
                          type="button"
                          onClick={() => setSelectedWallet(w.name)}
                          className={`flex items-center gap-2.5 p-2 rounded-xl border text-left transition-all ${
                            isSelected
                              ? 'border-amber-500 bg-amber-50 dark:bg-amber-950/40 font-bold shadow-xs'
                              : 'border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 hover:border-slate-300 dark:hover:border-slate-700'
                          }`}
                        >
                          <span className="text-lg shrink-0">{w.icon}</span>
                          <div className="min-w-0">
                            <div className="text-xs truncate font-semibold text-slate-900 dark:text-slate-100">
                              {w.name}
                            </div>
                            <div className="text-[10px] text-slate-400 truncate">{w.type}</div>
                          </div>
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>
            )}
          </div>

          {/* 9. Separator */}
          <div className="border-t border-slate-200 dark:border-slate-800 my-2" />

          {/* 10. Memo + Photo Attachment */}
          <div className="space-y-3">
            <div className="space-y-1">
              <label className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                Memo & Notes
              </label>
              <textarea
                rows={2}
                placeholder="Optional notes, receipt numbers, tags..."
                value={memo}
                onChange={(e) => setMemo(e.target.value)}
                className="w-full bg-slate-50 dark:bg-slate-800/60 rounded-xl border border-slate-200 dark:border-slate-700 px-3 py-2 text-xs text-slate-900 dark:text-slate-100 focus:outline-hidden"
              />
            </div>

            <div className="flex items-center gap-3">
              <label className="flex items-center gap-2 px-3 py-2 bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-300 rounded-xl cursor-pointer hover:bg-slate-200 dark:hover:bg-slate-700 text-xs font-semibold transition-colors">
                <Camera className="w-4 h-4 text-slate-500" />
                <span>{photoPreview ? 'Change Photo' : 'Attach Receipt / Product Photo'}</span>
                <input
                  type="file"
                  accept="image/*"
                  onChange={handlePhotoSelect}
                  className="hidden"
                />
              </label>

              {photoPreview && (
                <div className="relative group">
                  <img
                    src={photoPreview}
                    alt="Receipt preview"
                    className="w-12 h-12 object-cover rounded-lg border border-slate-300 dark:border-slate-700"
                  />
                  <button
                    type="button"
                    onClick={() => setPhotoPreview('')}
                    className="absolute -top-1 -right-1 w-4 h-4 bg-rose-500 text-white rounded-full flex items-center justify-center text-[10px]"
                  >
                    ×
                  </button>
                </div>
              )}
            </div>
          </div>

          {/* Submit Action Button */}
          <div className="pt-2">
            <button
              type="submit"
              className="w-full py-3 px-4 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl shadow-md text-sm transition-all active:scale-[0.98]"
            >
              {editingTransaction ? 'Update Transaction' : 'Save Transaction'}
            </button>
          </div>
        </form>

        {/* Embedded / Floating Numeric Keypad with Tab Button Navigation */}
        <NumericKeypad
          isOpen={isKeypadOpen}
          onClose={() => setIsKeypadOpen(false)}
          targetField={keypadTarget}
          onSwitchTarget={handleSwitchKeypadTarget}
          currentValue={keypadTarget === 'amount' ? unitAmountInput : count.toString()}
          onChangeValue={(val) => {
            if (keypadTarget === 'amount') {
              setUnitAmountInput(val);
            } else {
              setCount(Math.max(1, parseInt(val, 10) || 1));
            }
          }}
          currencySymbol={currency.symbol}
        />
      </div>
    </div>
  );
};
