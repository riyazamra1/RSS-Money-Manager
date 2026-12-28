import React, { useState, useEffect, useMemo, useRef } from 'react';
import { AppStorage } from '../services/storage';
import {
  Transaction,
  Wallet,
  Category,
  CurrencyInfo,
  LineItemDraft,
  SmartMemoryEntry,
} from '../types';
import { formatMinor, parseMinor, minorToDecimalString } from '../utils/money';
import { useSwipeNavigation } from '../hooks/useSwipeNavigation';
import {
  X,
  Calendar,
  Repeat,
  Plus,
  Trash2,
  Camera,
  Calculator,
  ArrowRightLeft,
  Delete,
  Check,
  Sparkles,
} from 'lucide-react';

interface AddTransactionModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSave: (tx: Transaction) => void;
  editingTransaction: Transaction | null;
  wallets: Wallet[];
  categories: Category[];
  currency: CurrencyInfo;
}

const SMART_MEMORY_KEY = 'rss_mm_smart_memory_v1';

function normalizeSmartKey(text: string): string {
  return text
    .toLowerCase()
    .replace(/[\u{1F300}-\u{1FAFF}]/gu, '')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function loadSmartMemory(): SmartMemoryEntry[] {
  try {
    const raw = localStorage.getItem(SMART_MEMORY_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function saveSmartMemory(entries: SmartMemoryEntry[]): void {
  try {
    localStorage.setItem(SMART_MEMORY_KEY, JSON.stringify(entries.slice(0, 200)));
  } catch {}
}

function toLocalDateTimeInput(millis: number): string {
  const d = new Date(millis);
  const pad = (n: number) => n.toString().padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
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
  const [dateTimeStr, setDateTimeStr] = useState<string>(() => toLocalDateTimeInput(Date.now()));
  const [recurring, setRecurring] = useState<boolean>(false);
  const [countInput, setCountInput] = useState<string>('1');
  const [amountInput, setAmountInput] = useState<string>('0.00');
  const [description, setDescription] = useState<string>('');
  const [items, setItems] = useState<LineItemDraft[]>([]);
  const [category, setCategory] = useState<string>('House Expenses');
  const [wallet, setWallet] = useState<string>(wallets[0]?.name || 'Cash');
  const [toWallet, setToWallet] = useState<string>(wallets[1]?.name || wallets[0]?.name || 'Savings');
  const [memo, setMemo] = useState<string>('');
  const [photoPath, setPhotoPath] = useState<string>('');
  const [errorMsg, setErrorMsg] = useState<string>('');

  // Embedded numeric keypad state
  const [showKeypad, setShowKeypad] = useState<boolean>(false);
  const [keypadTarget, setKeypadTarget] = useState<'amount' | 'count'>('amount');
  const [keypadExpr, setKeypadExpr] = useState<string>('');
  const modalCardRef = useRef<HTMLDivElement>(null);
  const descriptionInputRef = useRef<HTMLInputElement>(null);

  useSwipeNavigation(modalCardRef, {
    tabs: ['Expense', 'Income', 'Transfer'] as const,
    activeTab: type,
    onSelectTab: (tab) => setType(tab as 'Expense' | 'Income' | 'Transfer'),
    disabled: !isOpen,
    minSwipeDistance: 56,
    allowInsideDialog: true,
    allowButtons: true,
  });

  useEffect(() => {
    if (!isOpen) return;
    setErrorMsg('');
    setShowKeypad(false);
    setKeypadExpr('');

    if (editingTransaction) {
      setType(editingTransaction.type);
      setDateTimeStr(toLocalDateTimeInput(editingTransaction.date));
      setRecurring(Boolean(editingTransaction.recurring));
      setCountInput(String(Math.max(1, editingTransaction.count || 1)));
      setAmountInput(minorToDecimalString(editingTransaction.unitMinor || editingTransaction.amount));
      setDescription(editingTransaction.description);
      setCategory(editingTransaction.category);
      if (editingTransaction.type === 'Transfer' && editingTransaction.wallet.includes('→')) {
        const [fromW, toW] = editingTransaction.wallet.split('→').map((s) => s.trim());
        setWallet(fromW || wallets[0]?.name || 'Cash');
        setToWallet(toW || wallets[1]?.name || 'Savings');
      } else {
        setWallet(editingTransaction.wallet || wallets[0]?.name || 'Cash');
      }
      setMemo(editingTransaction.memo || '');
      setPhotoPath(editingTransaction.photoPath || '');
      try {
        const parsedItems = editingTransaction.itemsJson
          ? JSON.parse(editingTransaction.itemsJson)
          : [];
        setItems(Array.isArray(parsedItems) ? parsedItems : []);
      } catch {
        setItems([]);
      }
    } else {
      setType('Expense');
      setDateTimeStr(toLocalDateTimeInput(Date.now()));
      setRecurring(false);
      setCountInput('1');
      setAmountInput('0.00');
      setDescription('');
      setItems([]);
      const firstExpenseCat = categories.find((c) => c.type === 'Expense')?.name || 'House Expenses';
      setCategory(firstExpenseCat);
      setWallet(wallets[0]?.name || 'Cash');
      setToWallet(wallets[1]?.name || wallets[0]?.name || 'Savings');
      setMemo('');
      setPhotoPath('');
      requestAnimationFrame(() => {
        descriptionInputRef.current?.focus();
        descriptionInputRef.current?.select();
      });
    }
  }, [isOpen, editingTransaction, wallets, categories]);

  const filteredCategories = useMemo(
    () => categories.filter((c) => c.type === (type === 'Income' ? 'Income' : 'Expense')),
    [categories, type]
  );

  // Ensure selected category belongs to active type
  useEffect(() => {
    if (type === 'Transfer') return;
    if (!filteredCategories.some((c) => c.name === category) && filteredCategories.length > 0) {
      setCategory(filteredCategories[0].name);
    }
  }, [type, filteredCategories, category]);

  // Smart Memory lookup for description (prioritize exact, then prefix, then substring)
  const [dismissedMemoryKey, setDismissedMemoryKey] = useState<string>('');
  const smartSuggestion = useMemo(() => {
    if (editingTransaction || type === 'Transfer') return null;
    const norm = normalizeSmartKey(description);
    if (norm.length < 2) return null;
    const entries = loadSmartMemory();
    return (
      entries.find((e) => e.normalizedKey === norm) ||
      entries.find((e) => e.normalizedKey.startsWith(norm)) ||
      entries.find((e) => e.normalizedKey.includes(norm) || norm.includes(e.normalizedKey)) ||
      null
    );
  }, [description, editingTransaction, type]);

  const applySmartSuggestion = (entry: SmartMemoryEntry) => {
    if (entry.transactionType === 'Income' || entry.transactionType === 'Expense') {
      setType(entry.transactionType);
    }
    if (entry.sampleDescription) {
      setDescription(entry.sampleDescription);
    }
    const targetAmt =
      entry.lastUnitAmountMinor > 0 ? entry.lastUnitAmountMinor : entry.lastTotalAmountMinor;
    if (targetAmt > 0) {
      setAmountInput(minorToDecimalString(targetAmt));
    }
    if (entry.lastCount > 0) {
      setCountInput(String(Math.max(1, entry.lastCount)));
    }

    const rawCat = (entry.category || '').trim();
    const sepIdx = rawCat.includes('/') ? rawCat.indexOf('/') : rawCat.indexOf('›');
    const parsedParent =
      sepIdx > 0 ? rawCat.slice(0, sepIdx).trim() : (entry.parentCategory || '').trim();
    const parsedChild = sepIdx > 0 ? rawCat.slice(sepIdx + 1).trim() : rawCat;
    const matchedCat =
      categories.find(
        (c) =>
          c.name.toLowerCase() === parsedChild.toLowerCase() &&
          (!parsedParent || (c.parentName || '').toLowerCase() === parsedParent.toLowerCase())
      ) || categories.find((c) => c.name.toLowerCase() === parsedChild.toLowerCase());
    if (matchedCat) {
      setCategory(matchedCat.name);
    } else if (parsedChild) {
      setCategory(parsedChild);
    }

    if (entry.wallet) setWallet(entry.wallet);
    if (entry.memo) setMemo(entry.memo);
    setRecurring(Boolean(entry.recurring));
    if (entry.itemsJson) {
      try {
        const parsedItems = JSON.parse(entry.itemsJson);
        if (Array.isArray(parsedItems)) setItems(parsedItems);
      } catch {}
    }
    setDismissedMemoryKey(entry.normalizedKey);
  };

  const walletBalances = useMemo(() => {
    return AppStorage.calculateDerivedBalances(wallets, AppStorage.getTransactions()).walletBalances;
  }, [wallets]);

  const countNum = Math.max(1, parseInt(countInput, 10) || 1);
  const unitMinor = parseMinor(amountInput);
  const itemsTotalMinor = useMemo(
    () => items.reduce((sum, item) => sum + item.lineTotalMinor, 0),
    [items]
  );
  const calculatedTotalMinor = items.length > 0 ? itemsTotalMinor : countNum * unitMinor;

  const handleAddItem = () => {
    setItems((prev) => [
      ...prev,
      {
        id: `item_${Date.now()}_${prev.length}`,
        name: '',
        quantity: 1,
        unitMinor: 0,
        lineTotalMinor: 0,
      },
    ]);
  };

  const handleUpdateItem = (id: string, patch: Partial<LineItemDraft>) => {
    setItems((prev) =>
      prev.map((item) => {
        if (item.id !== id) return item;
        const nextQty = patch.quantity !== undefined ? Math.max(1, patch.quantity) : item.quantity;
        const nextUnit = patch.unitMinor !== undefined ? Math.max(0, patch.unitMinor) : item.unitMinor;
        return {
          ...item,
          ...patch,
          quantity: nextQty,
          unitMinor: nextUnit,
          lineTotalMinor: nextQty * nextUnit,
        };
      })
    );
  };

  const handleRemoveItem = (id: string) => {
    setItems((prev) => prev.filter((item) => item.id !== id));
  };

  const handlePhotoUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setPhotoPath(reader.result);
      }
    };
    reader.readAsDataURL(file);
  };

  // Keypad helpers
  const activeKeypadVal = keypadTarget === 'amount' ? amountInput : countInput;
  const setActiveKeypadVal = (val: string) => {
    if (keypadTarget === 'amount') setAmountInput(val);
    else setCountInput(val);
  };

  const handleKeypadDigit = (digit: string) => {
    if (keypadExpr) {
      setKeypadExpr((prev) => prev + digit);
      return;
    }
    if (
      activeKeypadVal === '0' ||
      activeKeypadVal === '0.00' ||
      activeKeypadVal === '' ||
      (keypadTarget === 'count' && activeKeypadVal === '1')
    ) {
      setActiveKeypadVal(digit);
    } else {
      setActiveKeypadVal(activeKeypadVal + digit);
    }
  };

  const handleKeypadDot = () => {
    if (keypadTarget === 'count') return;
    if (keypadExpr) {
      if (!keypadExpr.endsWith('.')) setKeypadExpr((prev) => prev + '.');
    } else if (activeKeypadVal === '0.00' || activeKeypadVal === '0' || !activeKeypadVal) {
      setActiveKeypadVal('0.');
    } else if (!activeKeypadVal.includes('.')) {
      setActiveKeypadVal(activeKeypadVal + '.');
    }
  };

  const handleKeypadBackspace = () => {
    if (keypadExpr) {
      setKeypadExpr((prev) => prev.slice(0, -1));
    } else if (activeKeypadVal.length <= 1) {
      setActiveKeypadVal(keypadTarget === 'count' ? '1' : '0.00');
    } else {
      setActiveKeypadVal(activeKeypadVal.slice(0, -1));
    }
  };

  const evaluateKeypadExpr = () => {
    if (!keypadExpr) return;
    try {
      const sanitized = keypadExpr.replace(/×/g, '*').replace(/÷/g, '/').replace(/[^0-9+\-*/. ]/g, '');
      const result = Function(`"use strict"; return (${sanitized})`)();
      if (typeof result === 'number' && !isNaN(result) && isFinite(result)) {
        const formatted =
          keypadTarget === 'count'
            ? Math.max(1, Math.round(result)).toString()
            : Math.max(0, result).toFixed(2);
        setActiveKeypadVal(formatted);
        setKeypadExpr('');
      }
    } catch {}
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (calculatedTotalMinor <= 0) {
      setErrorMsg('Please enter an amount greater than 0.');
      return;
    }
    if (type === 'Transfer' && wallet === toWallet) {
      setErrorMsg('Source and destination wallets must be different.');
      return;
    }

    const parsedDate = new Date(dateTimeStr).getTime();
    const txDate = isNaN(parsedDate) ? Date.now() : parsedDate;
    const validItems = items.filter((it) => it.name.trim() || it.lineTotalMinor > 0);
    const itemsJson = validItems.length > 0 ? JSON.stringify(validItems) : '';

    const txWallet = type === 'Transfer' ? `${wallet} → ${toWallet}` : wallet;
    const txCategory = type === 'Transfer' ? 'Transfer' : category;
    const txDesc =
      description.trim() || (type === 'Transfer' ? `Transfer to ${toWallet}` : txCategory);
    const finalUnitMinor =
      validItems.length > 0 ? calculatedTotalMinor : unitMinor;
    const finalCount = validItems.length > 0 ? 1 : countNum;

    const tx: Transaction = {
      id: editingTransaction ? editingTransaction.id : `tx_${Date.now()}`,
      amount: calculatedTotalMinor,
      description: txDesc,
      category: txCategory,
      date: txDate,
      type,
      count: finalCount,
      unitMinor: finalUnitMinor,
      wallet: txWallet,
      memo: memo.trim(),
      recurring,
      itemsJson,
      walletSplitsJson: '',
      photoPath,
      currencyCode: currency.code,
      lkrAmountMinor: calculatedTotalMinor,
      exchangeRateToLkrScaled: 10000,
    };

    // Learn Smart Memory mapping locally for non-transfers
    if (type !== 'Transfer' && description.trim()) {
      const normKey = normalizeSmartKey(description);
      if (normKey) {
        const catObj = categories.find(
          (c) => c.name.toLowerCase() === txCategory.toLowerCase() && c.type === type
        );
        const entries = loadSmartMemory();
        const existingIdx = entries.findIndex((entry) => entry.normalizedKey === normKey);
        const nextEntry: SmartMemoryEntry = {
          normalizedKey: normKey,
          sampleDescription: description.trim(),
          category: txCategory,
          usageCount: existingIdx >= 0 ? entries[existingIdx].usageCount + 1 : 1,
          lastUsedMillis: Date.now(),
          lastUnitAmountMinor: finalUnitMinor,
          lastTotalAmountMinor: calculatedTotalMinor,
          transactionType: type,
          lastCount: finalCount,
          wallet: txWallet,
          memo: memo.trim(),
          recurring,
          itemsJson,
          walletSplitsJson: '',
          currencyCode: currency.code,
          exchangeRateToLkrScaled: 10000,
          parentCategory: catObj?.parentName || '',
        };
        if (existingIdx >= 0) entries[existingIdx] = nextEntry;
        else entries.unshift(nextEntry);
        saveSmartMemory(entries);
      }
    }

    onSave(tx);
    onClose();
  };

  if (!isOpen) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-end sm:items-center justify-center p-0 sm:p-4 animate-in fade-in">
      <div
        ref={modalCardRef}
        className="bg-white dark:bg-slate-900 w-full max-w-lg max-h-[92vh] rounded-t-3xl sm:rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl flex flex-col overflow-hidden"
      >
        {/* Modal Header */}
        <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50 shrink-0">
          <h3 className="font-bold text-sm sm:text-base text-slate-900 dark:text-slate-100">
            {editingTransaction ? 'Edit Transaction' : 'New Transaction'}
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-400 hover:text-slate-600 dark:hover:text-slate-200"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="overflow-y-auto p-4 sm:p-5 space-y-4 text-xs sm:text-sm">
          {errorMsg && (
            <div className="p-2.5 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-900/60 text-rose-600 dark:text-rose-300 text-xs font-semibold">
              {errorMsg}
            </div>
          )}

          {/* Type Selector */}
          <div className="grid grid-cols-3 gap-1.5 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl">
            {(['Expense', 'Income', 'Transfer'] as const).map((t) => (
              <button
                key={t}
                type="button"
                onClick={() => setType(t)}
                className={`py-2 rounded-lg text-xs font-bold transition-all ${
                  type === t
                    ? t === 'Expense'
                      ? 'bg-rose-500 text-white shadow-xs'
                      : t === 'Income'
                      ? 'bg-emerald-500 text-white shadow-xs'
                      : 'bg-blue-500 text-white shadow-xs'
                    : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
                }`}
              >
                {t}
              </button>
            ))}
          </div>

          {/* 1. Date & Time on left, Recurring icon on right */}
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 min-w-0">
              <Calendar className="w-4 h-4 text-amber-500 shrink-0" />
              <input
                type="datetime-local"
                value={dateTimeStr}
                onChange={(e) => setDateTimeStr(e.target.value)}
                aria-label="Transaction date and time"
                className="bg-transparent text-xs font-semibold text-slate-900 dark:text-slate-100 focus:outline-hidden"
              />
            </div>

            <button
              type="button"
              onClick={() => setRecurring((r) => !r)}
              aria-label="Toggle recurring schedule"
              title={recurring ? 'Recurring enabled (tap to disable)' : 'Toggle recurring schedule'}
              className={`ml-auto flex items-center justify-center w-10 h-10 rounded-xl border transition-colors shrink-0 ${
                recurring
                  ? 'border-amber-400 bg-amber-400/20 text-amber-600 dark:text-amber-300'
                  : 'border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800 text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <Repeat className="w-4 h-4" />
            </button>
          </div>

          {/* 2. Count, 3. Amount (unit price), 4. Total (read-only Count × Amount) */}
          <div className="grid grid-cols-12 gap-2.5">
            <div className="col-span-3 space-y-1">
              <label className="text-[11px] font-semibold text-slate-500">Count</label>
              <input
                type="number"
                min="1"
                value={countInput}
                onFocus={() => {
                  setKeypadTarget('count');
                }}
                onChange={(e) => setCountInput(e.target.value)}
                disabled={items.length > 0}
                className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-bold tabular-nums focus:outline-hidden disabled:opacity-50"
              />
            </div>

            <div className="col-span-5 space-y-1">
              <div className="flex items-center justify-between">
                <label className="text-[11px] font-semibold text-slate-500">
                  Amount ({currency.symbol})
                </label>
                <button
                  type="button"
                  onClick={() => {
                    setKeypadTarget('amount');
                    setShowKeypad((k) => !k);
                  }}
                  className="text-[11px] font-bold text-amber-600 dark:text-amber-400 flex items-center gap-0.5"
                >
                  <Calculator className="w-3 h-3" />
                  <span>Pad</span>
                </button>
              </div>
              <input
                type="number"
                step="0.01"
                value={amountInput}
                onFocus={() => {
                  setKeypadTarget('amount');
                }}
                onChange={(e) => setAmountInput(e.target.value)}
                disabled={items.length > 0}
                className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-bold tabular-nums focus:outline-hidden disabled:opacity-50"
              />
            </div>

            <div className="col-span-4 space-y-1">
              <label className="text-[11px] font-semibold text-slate-500">Total</label>
              <div className="w-full bg-slate-100 dark:bg-slate-800/80 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 font-extrabold tabular-nums text-slate-900 dark:text-slate-100 truncate">
                {formatMinor(calculatedTotalMinor, currency)}
              </div>
            </div>
          </div>

          {/* Embedded Numeric Keypad when toggled */}
          {showKeypad && items.length === 0 && (
            <div className="p-3 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 space-y-2">
              <div className="flex items-center justify-between text-xs">
                <span className="font-bold text-slate-600 dark:text-slate-300">
                  {keypadTarget === 'amount' ? `Unit Amount (${currency.symbol})` : 'Count / Qty'}
                  {keypadExpr ? ` · ${keypadExpr}` : ''}
                </span>
                <button
                  type="button"
                  onClick={() =>
                    setKeypadTarget((prev) => (prev === 'amount' ? 'count' : 'amount'))
                  }
                  className="inline-flex items-center gap-1 px-2.5 py-1 bg-amber-400 text-slate-950 rounded-lg font-bold"
                >
                  <ArrowRightLeft className="w-3 h-3" />
                  <span>Tab: {keypadTarget === 'amount' ? 'Qty' : 'Amount'}</span>
                </button>
              </div>
              <div className="grid grid-cols-4 gap-1.5 text-sm font-bold">
                {['7', '8', '9', '÷', '4', '5', '6', '×', '1', '2', '3', '-'].map((k) => {
                  const isOp = ['÷', '×', '-'].includes(k);
                  return (
                    <button
                      key={k}
                      type="button"
                      onClick={() =>
                        isOp
                          ? setKeypadExpr((prev) => (prev || activeKeypadVal || '0') + ` ${k} `)
                          : handleKeypadDigit(k)
                      }
                      className={`h-9 rounded-xl transition-transform active:scale-95 ${
                        isOp
                          ? 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
                          : 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 border border-slate-200 dark:border-slate-700'
                      }`}
                    >
                      {k}
                    </button>
                  );
                })}
                <button
                  type="button"
                  onClick={() => {
                    setKeypadExpr('');
                    setActiveKeypadVal(keypadTarget === 'count' ? '1' : '0.00');
                  }}
                  className="h-9 rounded-xl bg-rose-500/15 text-rose-600 dark:text-rose-400"
                >
                  C
                </button>
                <button
                  type="button"
                  onClick={() => handleKeypadDigit('0')}
                  className="h-9 rounded-xl bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 border border-slate-200 dark:border-slate-700"
                >
                  0
                </button>
                <button
                  type="button"
                  disabled={keypadTarget === 'count'}
                  onClick={handleKeypadDot}
                  className="h-9 rounded-xl bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 border border-slate-200 dark:border-slate-700 disabled:opacity-40"
                >
                  .
                </button>
                <button
                  type="button"
                  onClick={() =>
                    setKeypadExpr((prev) => (prev || activeKeypadVal || '0') + ' + ')
                  }
                  className="h-9 rounded-xl bg-amber-500/15 text-amber-700 dark:text-amber-300"
                >
                  +
                </button>
                <button
                  type="button"
                  onClick={handleKeypadBackspace}
                  className="h-9 rounded-xl bg-slate-200 dark:bg-slate-700 flex items-center justify-center"
                >
                  <Delete className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={evaluateKeypadExpr}
                  className="h-9 rounded-xl bg-slate-200 dark:bg-slate-700"
                >
                  =
                </button>
                <button
                  type="button"
                  onClick={() => {
                    evaluateKeypadExpr();
                    setShowKeypad(false);
                  }}
                  className="col-span-2 h-9 rounded-xl bg-amber-400 text-slate-950 flex items-center justify-center gap-1"
                >
                  <Check className="w-4 h-4" />
                  <span>Done</span>
                </button>
              </div>
            </div>
          )}

          {/* 5. Description */}
          <div className="space-y-1">
            <div className="flex items-center justify-between">
              <label className="text-[11px] font-semibold text-slate-500">Description</label>
              <button
                type="button"
                onClick={handleAddItem}
                className="text-[11px] font-bold text-amber-600 dark:text-amber-400 flex items-center gap-0.5 hover:underline"
              >
                <Plus className="w-3 h-3" />
                <span>Add Item</span>
              </button>
            </div>
            <input
              ref={descriptionInputRef}
              type="text"
              placeholder="e.g. Eggs 🥚 or Coffee"
              value={description}
              onChange={(e) => {
                setDescription(e.target.value);
                setDismissedMemoryKey('');
              }}
              className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
            />

            {smartSuggestion && dismissedMemoryKey !== smartSuggestion.normalizedKey && (() => {
              const matchedCat = categories.find(
                (c) => c.name.toLowerCase() === smartSuggestion.category.toLowerCase()
              );
              const parentLabel = smartSuggestion.parentCategory || matchedCat?.parentName || '';
              const categoryDisplay = parentLabel
                ? `${parentLabel}/${smartSuggestion.category}`
                : smartSuggestion.category;
              const amtMinor =
                smartSuggestion.lastUnitAmountMinor > 0
                  ? smartSuggestion.lastUnitAmountMinor
                  : smartSuggestion.lastTotalAmountMinor;
              return (
                <button
                  type="button"
                  onClick={() => applySmartSuggestion(smartSuggestion)}
                  className="mt-1 inline-flex flex-wrap items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-amber-50 dark:bg-amber-950/40 border border-amber-200 dark:border-amber-800 text-[11px] font-semibold text-amber-800 dark:text-amber-300 hover:bg-amber-100 dark:hover:bg-amber-900/50 transition-colors"
                >
                  <Sparkles className="w-3.5 h-3.5 shrink-0" />
                  <span>
                    Saved memory: <b>{smartSuggestion.sampleDescription}</b>
                    {amtMinor > 0 ? ` · ${formatMinor(amtMinor, currency)}` : ''}
                    {categoryDisplay ? ` · ${categoryDisplay}` : ''}
                  </span>
                </button>
              );
            })()}
          </div>

          {/* 6. Items — optional and hidden when empty */}
          {items.length > 0 && (
            <div className="space-y-2 p-3 rounded-xl bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700">
              <div className="flex items-center justify-between">
                <span className="text-xs font-bold text-slate-700 dark:text-slate-200">
                  Line Items ({items.length})
                </span>
                <button
                  type="button"
                  onClick={handleAddItem}
                  className="text-xs font-bold text-amber-600 dark:text-amber-400 flex items-center gap-1"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Add Another</span>
                </button>
              </div>
              <div className="space-y-2">
                {items.map((item) => (
                  <div key={item.id} className="grid grid-cols-12 gap-1.5 items-center">
                    <input
                      type="text"
                      placeholder="Item name"
                      value={item.name}
                      onChange={(e) => handleUpdateItem(item.id, { name: e.target.value })}
                      className="col-span-5 bg-white dark:bg-slate-900 px-2.5 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs"
                    />
                    <input
                      type="number"
                      min="1"
                      value={item.quantity}
                      onChange={(e) =>
                        handleUpdateItem(item.id, {
                          quantity: Math.max(1, parseInt(e.target.value, 10) || 1),
                        })
                      }
                      className="col-span-2 bg-white dark:bg-slate-900 px-2 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs tabular-nums"
                    />
                    <input
                      type="number"
                      step="0.01"
                      placeholder="0.00"
                      value={item.unitMinor ? minorToDecimalString(item.unitMinor) : ''}
                      onChange={(e) =>
                        handleUpdateItem(item.id, { unitMinor: parseMinor(e.target.value) })
                      }
                      className="col-span-4 bg-white dark:bg-slate-900 px-2 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 text-xs tabular-nums"
                    />
                    <button
                      type="button"
                      onClick={() => handleRemoveItem(item.id)}
                      className="col-span-1 p-1 text-slate-400 hover:text-rose-500 flex justify-center"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* 7. Category (List View) */}
          {type !== 'Transfer' && (
            <div className="space-y-1.5">
              <label className="text-[11px] font-semibold text-slate-500">Category</label>
              <div className="max-h-32 overflow-y-auto rounded-xl border border-slate-200 dark:border-slate-700 divide-y divide-slate-100 dark:divide-slate-800">
                {filteredCategories.map((c) => {
                  const selected = category === c.name;
                  return (
                    <button
                      key={c.id}
                      type="button"
                      onClick={() => setCategory(c.name)}
                      className={`w-full px-3 py-2 flex items-center justify-between text-left text-xs transition-colors ${
                        selected
                          ? 'bg-amber-400/15 text-slate-900 dark:text-slate-100 font-bold'
                          : 'bg-white dark:bg-slate-900 text-slate-700 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800/60'
                      }`}
                    >
                      <span className="flex items-center gap-2">
                        <span>{c.emoji}</span>
                        <span>
                          {c.parentName ? (
                            <>
                              <span className="text-slate-400 font-normal">{c.parentName} / </span>
                              <span>{c.name}</span>
                            </>
                          ) : (
                            c.name
                          )}
                        </span>
                      </span>
                      {selected && <Check className="w-3.5 h-3.5 text-amber-500" />}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* 8. Wallet (List View) */}
          <div className="space-y-1.5">
            <label className="text-[11px] font-semibold text-slate-500">
              {type === 'Transfer' ? 'From Wallet' : 'Wallet'}
            </label>
            <div className="max-h-28 overflow-y-auto rounded-xl border border-slate-200 dark:border-slate-700 divide-y divide-slate-100 dark:divide-slate-800">
              {wallets.map((w) => {
                const selected = wallet === w.name;
                const key = w.name.trim().toLowerCase();
                const bal = walletBalances.get(key) ?? w.openingMinor;
                return (
                  <button
                    key={w.id}
                    type="button"
                    onClick={() => setWallet(w.name)}
                    className={`w-full px-3 py-2 flex items-center justify-between text-left text-xs transition-colors ${
                      selected
                        ? 'bg-amber-400/15 text-slate-900 dark:text-slate-100 font-bold'
                        : 'bg-white dark:bg-slate-900 text-slate-700 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800/60'
                    }`}
                  >
                    <span className="flex items-center gap-2 min-w-0">
                      <span>{w.icon}</span>
                      <span className="truncate">{w.name}</span>
                    </span>
                    <span className="shrink-0 font-bold tabular-nums text-slate-600 dark:text-slate-400 ml-2">
                      {formatMinor(bal, currency)}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          {type === 'Transfer' && (
            <div className="space-y-1.5">
              <label className="text-[11px] font-semibold text-slate-500">To Wallet</label>
              <div className="max-h-28 overflow-y-auto rounded-xl border border-slate-200 dark:border-slate-700 divide-y divide-slate-100 dark:divide-slate-800">
                {wallets.map((w) => {
                  const selected = toWallet === w.name;
                  const key = w.name.trim().toLowerCase();
                  const bal = walletBalances.get(key) ?? w.openingMinor;
                  return (
                    <button
                      key={w.id}
                      type="button"
                      onClick={() => setToWallet(w.name)}
                      className={`w-full px-3 py-2 flex items-center justify-between text-left text-xs transition-colors ${
                        selected
                          ? 'bg-blue-500/15 text-slate-900 dark:text-slate-100 font-bold'
                          : 'bg-white dark:bg-slate-900 text-slate-700 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800/60'
                      }`}
                    >
                      <span className="flex items-center gap-2 min-w-0">
                        <span>{w.icon}</span>
                        <span className="truncate">{w.name}</span>
                      </span>
                      <span className="shrink-0 font-bold tabular-nums text-slate-600 dark:text-slate-400 ml-2">
                        {formatMinor(bal, currency)}
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* 9. Separator */}
          <hr className="border-slate-200 dark:border-slate-800" />

          {/* 10. Memo + camera/gallery photo attachment */}
          <div className="space-y-2.5">
            <div className="space-y-1">
              <label className="text-[11px] font-semibold text-slate-500">Memo & Attachment</label>
              <textarea
                rows={2}
                placeholder="Optional note or receipt details..."
                value={memo}
                onChange={(e) => setMemo(e.target.value)}
                className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 text-xs focus:outline-hidden resize-none"
              />
            </div>

            <div className="flex items-center justify-between gap-3">
              <label className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-xs font-semibold text-slate-700 dark:text-slate-200 cursor-pointer">
                <Camera className="w-4 h-4 text-amber-500" />
                <span>{photoPath ? 'Change Receipt Photo' : 'Attach Receipt Photo'}</span>
                <input
                  type="file"
                  accept="image/*"
                  onChange={handlePhotoUpload}
                  className="hidden"
                />
              </label>

              {photoPath && (
                <div className="flex items-center gap-2">
                  <img
                    src={photoPath}
                    alt="Receipt attachment"
                    className="w-10 h-10 rounded-lg object-cover border border-slate-200 dark:border-slate-700"
                  />
                  <button
                    type="button"
                    onClick={() => setPhotoPath('')}
                    className="text-xs font-semibold text-rose-500 hover:underline"
                  >
                    Remove
                  </button>
                </div>
              )}
            </div>
          </div>

          <button
            type="submit"
            className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
          >
            {editingTransaction ? 'Update Transaction' : 'Save Transaction'}
          </button>
        </form>
      </div>
    </div>
  );
};
