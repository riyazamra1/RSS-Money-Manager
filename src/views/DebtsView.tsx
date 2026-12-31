import React, { useState, useMemo, useRef } from 'react';
import { Debt, CurrencyInfo, Wallet, DebtRepayment } from '../types';
import { formatMinor, parseMinor, minorToDecimalString, formatShortDate } from '../utils/money';
import { useSwipeNavigation } from '../hooks/useSwipeNavigation';
import { NumericKeypad } from '../components/NumericKeypad';
import {
  Handshake,
  Plus,
  Edit2,
  Trash2,
  X,
  CheckCircle2,
  Clock,
  ArrowDownLeft,
  ArrowUpRight,
} from 'lucide-react';

interface DebtsViewProps {
  debts: Debt[];
  currency: CurrencyInfo;
  wallets: Wallet[];
  onSaveDebt: (debt: Debt) => void;
  onDeleteDebt: (id: string) => void;
}

export const DebtsView: React.FC<DebtsViewProps> = ({
  debts,
  currency,
  wallets,
  onSaveDebt,
  onDeleteDebt,
}) => {
  const [filterType, setFilterType] = useState<'All' | 'Lent' | 'Borrowed' | 'Settled'>('All');
  const filterTabsRef = useRef<HTMLDivElement>(null);
  useSwipeNavigation(filterTabsRef, {
    tabs: ['All', 'Lent', 'Borrowed', 'Settled'] as const,
    activeTab: filterType,
    onSelectTab: (tab) => setFilterType(tab as 'All' | 'Lent' | 'Borrowed' | 'Settled'),
    minSwipeDistance: 32,
    allowButtons: true,
  });
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [editingDebt, setEditingDebt] = useState<Debt | null>(null);
  const [repayingDebt, setRepayingDebt] = useState<Debt | null>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);

  // Add/Edit Debt form state
  const [personName, setPersonName] = useState('');
  const [type, setType] = useState<'Lent' | 'Borrowed'>('Lent');
  const [amountInput, setAmountInput] = useState('0.00');
  const [dueDate, setDueDate] = useState('');
  const [walletName, setWalletName] = useState(wallets[0]?.name || 'Cash');
  const [notes, setNotes] = useState('');
  const [formError, setFormError] = useState('');

  // Repayment form state
  const [repayInput, setRepayInput] = useState('0.00');
  const [repayNote, setRepayNote] = useState('');
  const [repayError, setRepayError] = useState('');

  const { totalLentRemaining, totalBorrowedRemaining } = useMemo(() => {
    let lent = 0;
    let borrowed = 0;
    for (const d of debts) {
      if (d.isSettled) continue;
      if (d.type === 'Lent') lent += d.remainingMinor;
      else borrowed += d.remainingMinor;
    }
    return { totalLentRemaining: lent, totalBorrowedRemaining: borrowed };
  }, [debts]);

  const filteredDebts = useMemo(() => {
    return debts.filter((d) => {
      if (filterType === 'All') return true;
      if (filterType === 'Settled') return d.isSettled;
      return !d.isSettled && d.type === filterType;
    });
  }, [debts, filterType]);

  const openAddModal = () => {
    setEditingDebt(null);
    setPersonName('');
    setType('Lent');
    setAmountInput('0.00');
    setDueDate(new Date(Date.now() + 86400000 * 30).toISOString().slice(0, 10));
    setWalletName(wallets[0]?.name || 'Cash');
    setNotes('');
    setFormError('');
    setIsModalOpen(true);
  };

  const openEditModal = (d: Debt) => {
    setEditingDebt(d);
    setPersonName(d.personName);
    setType(d.type);
    setAmountInput(minorToDecimalString(d.initialMinor));
    setDueDate(d.dueDate || '');
    setWalletName(d.walletName || wallets[0]?.name || 'Cash');
    setNotes(d.notes || '');
    setFormError('');
    setIsModalOpen(true);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    if (!personName.trim()) {
      setFormError('Person or counter-party name is required.');
      return;
    }
    const initialMinor = parseMinor(amountInput);
    if (initialMinor <= 0) {
      setFormError('Enter an amount greater than zero.');
      return;
    }

    const repaidSoFar = editingDebt
      ? editingDebt.repayments.reduce((acc, r) => acc + r.amountMinor, 0)
      : 0;
    const remainingMinor = Math.max(0, initialMinor - repaidSoFar);

    const record: Debt = {
      id: editingDebt ? editingDebt.id : `d_${Date.now()}`,
      personName: personName.trim(),
      type,
      initialMinor,
      remainingMinor,
      dueDate,
      notes: notes.trim(),
      isSettled: remainingMinor === 0,
      timestampMillis: editingDebt ? editingDebt.timestampMillis : Date.now(),
      icon: type === 'Lent' ? '🤝' : '🛠️',
      color: type === 'Lent' ? '#10B981' : '#EF4444',
      walletName,
      dontUseWallet: true,
      repayments: editingDebt ? editingDebt.repayments : [],
    };
    onSaveDebt(record);
    setIsModalOpen(false);
  };

  const handleRecordRepayment = (e: React.FormEvent) => {
    e.preventDefault();
    if (!repayingDebt) return;
    const amt = parseMinor(repayInput);
    if (amt <= 0) {
      setRepayError('Enter a valid repayment amount.');
      return;
    }
    const nextRepayments: DebtRepayment[] = [
      ...repayingDebt.repayments,
      {
        id: `rep_${Date.now()}`,
        amountMinor: amt,
        timestampMillis: Date.now(),
        note: repayNote.trim() || `Installment via ${repayingDebt.walletName}`,
      },
    ];
    const nextRemaining = Math.max(0, repayingDebt.remainingMinor - amt);
    onSaveDebt({
      ...repayingDebt,
      repayments: nextRepayments,
      remainingMinor: nextRemaining,
      isSettled: nextRemaining === 0,
    });
    setRepayingDebt(null);
  };

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <Handshake className="w-5 h-5 text-amber-500" />
            <span>Debt & Loan Manager</span>
          </h1>
          <p className="text-xs text-slate-500">
            Track money lent to friends or borrowed from lenders with partial repayments.
          </p>
        </div>

        <button
          type="button"
          onClick={openAddModal}
          className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs"
        >
          <Plus className="w-4 h-4" />
          <span>Add Debt Record</span>
        </button>
      </div>

      {/* Summary Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
        <div className="bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="text-xs text-slate-400 flex items-center gap-1.5">
            <ArrowDownLeft className="w-3.5 h-3.5 text-emerald-500" />
            <span>Receivable (Lent)</span>
          </div>
          <div className="text-xl font-extrabold text-emerald-600 dark:text-emerald-400 tabular-nums mt-1">
            {formatMinor(totalLentRemaining, currency)}
          </div>
        </div>

        <div className="bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="text-xs text-slate-400 flex items-center gap-1.5">
            <ArrowUpRight className="w-3.5 h-3.5 text-rose-500" />
            <span>Payable (Borrowed)</span>
          </div>
          <div className="text-xl font-extrabold text-rose-600 dark:text-rose-400 tabular-nums mt-1">
            {formatMinor(totalBorrowedRemaining, currency)}
          </div>
        </div>

        <div className="bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
          <div className="text-xs text-slate-400">Net Debt Position</div>
          <div
            className={`text-xl font-extrabold tabular-nums mt-1 ${
              totalLentRemaining - totalBorrowedRemaining < 0
                ? 'text-rose-600 dark:text-rose-400'
                : 'text-slate-900 dark:text-slate-100'
            }`}
          >
            {formatMinor(totalLentRemaining - totalBorrowedRemaining, currency)}
          </div>
        </div>
      </div>

      {/* Filter Tabs */}
      <div
        ref={filterTabsRef}
        data-no-swipe="true"
        className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl w-fit text-xs font-semibold"
      >
        {(['All', 'Lent', 'Borrowed', 'Settled'] as const).map((tab) => (
          <button
            key={tab}
            type="button"
            onClick={() => setFilterType(tab)}
            className={`px-3 py-1.5 rounded-lg transition-colors whitespace-nowrap shrink-0 ${
              filterType === tab
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
            }`}
          >
            {tab}
          </button>
        ))}
      </div>

      {/* Debts List */}
      {filteredDebts.length === 0 ? (
        <div className="bg-white dark:bg-slate-900 p-8 rounded-2xl border border-slate-200 dark:border-slate-800 text-center">
          <Handshake className="w-10 h-10 text-slate-300 dark:text-slate-600 mx-auto mb-2" />
          <h3 className="text-sm font-bold text-slate-800 dark:text-slate-200">
            No {filterType === 'All' ? '' : filterType.toLowerCase()} debt records
          </h3>
          <p className="text-xs text-slate-500 mt-1">
            Add a record to keep track of amounts lent or borrowed.
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {filteredDebts.map((debt) => {
            const paidMinor = Math.max(0, debt.initialMinor - debt.remainingMinor);
            const pct =
              debt.initialMinor > 0
                ? Math.min(100, Math.round((paidMinor / debt.initialMinor) * 100))
                : 0;
            const isConfirmingDelete = confirmDeleteId === debt.id;

            return (
              <div
                key={debt.id}
                className="bg-white dark:bg-slate-900 rounded-2xl p-4 border border-slate-200 dark:border-slate-800 shadow-xs space-y-3"
              >
                <div className="flex items-start justify-between gap-2">
                  <div className="flex items-center gap-3 min-w-0">
                    <span
                      className="w-10 h-10 rounded-xl flex items-center justify-center text-xl shrink-0"
                      style={{ backgroundColor: `${debt.color}20` }}
                    >
                      {debt.icon || (debt.type === 'Lent' ? '🤝' : '🛠️')}
                    </span>
                    <div className="min-w-0">
                      <div className="font-bold text-sm text-slate-900 dark:text-slate-100 truncate">
                        {debt.personName}
                      </div>
                      <div className="text-xs text-slate-400 flex items-center gap-1.5">
                        <span
                          className={
                            debt.type === 'Lent'
                              ? 'text-emerald-600 dark:text-emerald-400 font-semibold'
                              : 'text-rose-600 dark:text-rose-400 font-semibold'
                          }
                        >
                          {debt.type}
                        </span>
                        <span>·</span>
                        <span>{debt.walletName || 'Cash'}</span>
                        {debt.dueDate && (
                          <>
                            <span>·</span>
                            <span>Due {debt.dueDate}</span>
                          </>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => openEditModal(debt)}
                      className="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 dark:hover:text-slate-200"
                    >
                      <Edit2 className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => setConfirmDeleteId(isConfirmingDelete ? null : debt.id)}
                      className="p-1.5 rounded-lg text-slate-400 hover:text-rose-500"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                {isConfirmingDelete && (
                  <div className="p-2.5 rounded-xl bg-rose-50 dark:bg-rose-950/30 border border-rose-200 dark:border-rose-900/60 text-xs flex items-center justify-between gap-2">
                    <span className="font-semibold text-rose-700 dark:text-rose-300">
                      Remove this debt record?
                    </span>
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setConfirmDeleteId(null)}
                        className="px-2.5 py-1 rounded-lg bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700"
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          onDeleteDebt(debt.id);
                          setConfirmDeleteId(null);
                        }}
                        className="px-2.5 py-1 rounded-lg bg-rose-600 text-white font-bold"
                      >
                        Delete
                      </button>
                    </div>
                  </div>
                )}

                {debt.notes && (
                  <p className="text-xs text-slate-500 dark:text-slate-400">{debt.notes}</p>
                )}

                <div className="space-y-1.5">
                  <div className="w-full h-2 bg-slate-100 dark:bg-slate-800 rounded-full overflow-hidden">
                    <div
                      className={`h-full rounded-full transition-all ${
                        debt.isSettled ? 'bg-emerald-500' : 'bg-amber-400'
                      }`}
                      style={{ width: `${pct}%` }}
                    />
                  </div>
                  <div className="flex items-center justify-between text-xs tabular-nums">
                    <span className="text-slate-400">
                      Paid {formatMinor(paidMinor, currency)} of {formatMinor(debt.initialMinor, currency)}
                    </span>
                    <span className="font-bold text-slate-900 dark:text-slate-100">
                      Left: {formatMinor(debt.remainingMinor, currency)}
                    </span>
                  </div>
                </div>

                {debt.repayments.length > 0 && (
                  <div className="pt-2 border-t border-slate-100 dark:border-slate-800 space-y-1">
                    {debt.repayments.slice(-2).map((rep) => (
                      <div
                        key={rep.id}
                        className="flex items-center justify-between text-[11px] text-slate-400 tabular-nums"
                      >
                        <span className="truncate pr-2">
                          {formatShortDate(rep.timestampMillis)} · {rep.note}
                        </span>
                        <span className="font-semibold text-slate-600 dark:text-slate-300 shrink-0">
                          {formatMinor(rep.amountMinor, currency)}
                        </span>
                      </div>
                    ))}
                  </div>
                )}

                <div className="pt-2 border-t border-slate-100 dark:border-slate-800 flex items-center justify-between">
                  <span className="inline-flex items-center gap-1 text-xs font-semibold">
                    {debt.isSettled ? (
                      <>
                        <CheckCircle2 className="w-3.5 h-3.5 text-emerald-500" />
                        <span className="text-emerald-600 dark:text-emerald-400">Settled</span>
                      </>
                    ) : (
                      <>
                        <Clock className="w-3.5 h-3.5 text-amber-500" />
                        <span className="text-amber-600 dark:text-amber-400">Open Balance</span>
                      </>
                    )}
                  </span>

                  {!debt.isSettled && (
                    <button
                      type="button"
                      onClick={() => {
                        setRepayingDebt(debt);
                        setRepayInput(minorToDecimalString(debt.remainingMinor));
                        setRepayNote('');
                        setRepayError('');
                      }}
                      className="px-3 py-1 bg-slate-900 dark:bg-amber-400 text-white dark:text-slate-950 font-bold rounded-lg text-xs hover:opacity-90 transition-opacity"
                    >
                      Record Payment
                    </button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Add / Edit Debt Modal */}
      {isModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                {editingDebt ? 'Edit Debt Record' : 'New Debt Record'}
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

              <div className="grid grid-cols-2 gap-2 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl">
                {(['Lent', 'Borrowed'] as const).map((t) => (
                  <button
                    key={t}
                    type="button"
                    onClick={() => setType(t)}
                    className={`py-2 rounded-lg text-xs font-bold transition-colors ${
                      type === t
                        ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                        : 'text-slate-500'
                    }`}
                  >
                    {t === 'Lent' ? 'Money Lent' : 'Money Borrowed'}
                  </button>
                ))}
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Person / Counterparty</label>
                <input
                  type="text"
                  placeholder="e.g. Ahmed Malik"
                  value={personName}
                  onChange={(e) => setPersonName(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
                />
              </div>

              <div className="space-y-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Amount ({currency.symbol})</label>
                  <input
                    type="number"
                    step="0.01"
                    value={amountInput}
                    onChange={(e) => setAmountInput(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold tabular-nums focus:outline-hidden"
                  />
                </div>
                <NumericKeypad
                  value={amountInput}
                  onChange={setAmountInput}
                  currencySymbol={currency.symbol}
                />
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Due Date</label>
                  <input
                    type="date"
                    value={dueDate}
                    onChange={(e) => setDueDate(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                  />
                </div>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Linked Wallet</label>
                <select
                  value={walletName}
                  onChange={(e) => setWalletName(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                >
                  {wallets.map((w) => (
                    <option key={w.id} value={w.name}>
                      {w.icon} {w.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Notes</label>
                <input
                  type="text"
                  placeholder="Optional details"
                  value={notes}
                  onChange={(e) => setNotes(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 focus:outline-hidden"
                />
              </div>

              <button
                type="submit"
                className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
              >
                {editingDebt ? 'Update Record' : 'Save Debt Record'}
              </button>
            </form>
          </div>
        </div>
      )}

      {/* Repayment Modal */}
      {repayingDebt && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-sm rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                Record Payment · {repayingDebt.personName}
              </h3>
              <button
                type="button"
                onClick={() => setRepayingDebt(null)}
                className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleRecordRepayment} className="p-5 space-y-4 text-xs sm:text-sm">
              {repayError && (
                <div className="p-2.5 rounded-xl bg-rose-50 dark:bg-rose-950/40 text-rose-600 dark:text-rose-300 text-xs font-semibold">
                  {repayError}
                </div>
              )}

              <div className="text-xs text-slate-500">
                Remaining Balance:{' '}
                <strong className="text-slate-900 dark:text-slate-100 tabular-nums">
                  {formatMinor(repayingDebt.remainingMinor, currency)}
                </strong>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">
                  Payment Amount ({currency.symbol})
                </label>
                <input
                  type="number"
                  step="0.01"
                  value={repayInput}
                  onChange={(e) => setRepayInput(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-bold tabular-nums focus:outline-hidden"
                />
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Note</label>
                <input
                  type="text"
                  placeholder="Optional payment note"
                  value={repayNote}
                  onChange={(e) => setRepayNote(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 focus:outline-hidden"
                />
              </div>

              <button
                type="submit"
                className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md"
              >
                Confirm Payment
              </button>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
