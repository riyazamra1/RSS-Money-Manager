import React, { useState } from 'react';
import { Debt, CurrencyInfo, Wallet } from '../types';
import { formatMinor, parseMinor } from '../utils/money';
import {
  HandCoins,
  Plus,
  CheckCircle,
  Clock,
  ArrowDownLeft,
  ArrowUpRight,
  X,
  History,
  Trash2,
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
  const [filter, setFilter] = useState<'All' | 'Lent' | 'Borrowed' | 'Settled'>('All');
  const [isAddModalOpen, setIsAddModalOpen] = useState<boolean>(false);
  const [repaymentDebt, setRepaymentDebt] = useState<Debt | null>(null);
  const [repaymentAmountInput, setRepaymentAmountInput] = useState<string>('0.00');
  const [repaymentNote, setRepaymentNote] = useState<string>('');

  // Add Debt Form
  const [personName, setPersonName] = useState<string>('');
  const [type, setType] = useState<'Lent' | 'Borrowed'>('Lent');
  const [amountInput, setAmountInput] = useState<string>('0.00');
  const [dueDate, setDueDate] = useState<string>('');
  const [notes, setNotes] = useState<string>('');

  const totalLentMinor = debts
    .filter((d) => d.type === 'Lent' && !d.isSettled)
    .reduce((acc, d) => acc + d.remainingMinor, 0);

  const totalBorrowedMinor = debts
    .filter((d) => d.type === 'Borrowed' && !d.isSettled)
    .reduce((acc, d) => acc + d.remainingMinor, 0);

  const filteredDebts = debts.filter((d) => {
    if (filter === 'Lent') return d.type === 'Lent' && !d.isSettled;
    if (filter === 'Borrowed') return d.type === 'Borrowed' && !d.isSettled;
    if (filter === 'Settled') return d.isSettled;
    return true;
  });

  const handleCreateDebt = (e: React.FormEvent) => {
    e.preventDefault();
    const minor = parseMinor(amountInput);
    if (!personName.trim()) {
      alert('Please enter a person or entity name.');
      return;
    }
    if (minor <= 0) {
      alert('Amount must be greater than zero.');
      return;
    }

    const newDebt: Debt = {
      id: 'debt_' + Date.now(),
      personName: personName.trim(),
      type,
      initialMinor: minor,
      remainingMinor: minor,
      dueDate,
      notes: notes.trim(),
      isSettled: false,
      timestampMillis: Date.now(),
      icon: type === 'Lent' ? '🤝' : '💸',
      color: type === 'Lent' ? '#10B981' : '#EF4444',
      walletName: 'Cash',
      dontUseWallet: true,
      repayments: [],
    };

    onSaveDebt(newDebt);
    setIsAddModalOpen(false);
    setPersonName('');
    setAmountInput('0.00');
    setDueDate('');
    setNotes('');
  };

  const handleRecordRepayment = (e: React.FormEvent) => {
    e.preventDefault();
    if (!repaymentDebt) return;
    const repayMinor = parseMinor(repaymentAmountInput);
    if (repayMinor <= 0) {
      alert('Repayment amount must be positive.');
      return;
    }
    if (repayMinor > repaymentDebt.remainingMinor) {
      alert('Repayment amount cannot exceed remaining balance.');
      return;
    }

    const updatedRemaining = repaymentDebt.remainingMinor - repayMinor;
    const updatedDebt: Debt = {
      ...repaymentDebt,
      remainingMinor: updatedRemaining,
      isSettled: updatedRemaining === 0,
      repayments: [
        {
          id: 'rep_' + Date.now(),
          amountMinor: repayMinor,
          timestampMillis: Date.now(),
          note: repaymentNote.trim(),
        },
        ...repaymentDebt.repayments,
      ],
    };

    onSaveDebt(updatedDebt);
    setRepaymentDebt(null);
    setRepaymentAmountInput('0.00');
    setRepaymentNote('');
  };

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <HandCoins className="w-5 h-5 text-amber-500" />
            <span>Debt & Loan Tracker</span>
          </h1>
          <p className="text-xs text-slate-500">
            Track money you lent to others and loans you borrowed.
          </p>
        </div>

        <button
          onClick={() => setIsAddModalOpen(true)}
          className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs"
        >
          <Plus className="w-4 h-4" />
          <span>New Record</span>
        </button>
      </div>

      {/* Summary KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
        {/* Lent Summary */}
        <div className="bg-emerald-500/10 dark:bg-emerald-950/30 border border-emerald-500/30 rounded-2xl p-4.5">
          <div className="flex items-center justify-between text-xs font-semibold text-emerald-800 dark:text-emerald-300 mb-1">
            <span className="flex items-center gap-1.5">
              <ArrowUpRight className="w-4 h-4 text-emerald-600" />
              <span>Owed to Me (Lent)</span>
            </span>
            <span className="text-[11px] bg-emerald-500/20 px-2 py-0.5 rounded-full">Receivable</span>
          </div>
          <div className="text-2xl font-extrabold text-emerald-700 dark:text-emerald-400 tabular-nums">
            {formatMinor(totalLentMinor, currency)}
          </div>
        </div>

        {/* Borrowed Summary */}
        <div className="bg-rose-500/10 dark:bg-rose-950/30 border border-rose-500/30 rounded-2xl p-4.5">
          <div className="flex items-center justify-between text-xs font-semibold text-rose-800 dark:text-rose-300 mb-1">
            <span className="flex items-center gap-1.5">
              <ArrowDownLeft className="w-4 h-4 text-rose-600" />
              <span>I Owe (Borrowed)</span>
            </span>
            <span className="text-[11px] bg-rose-500/20 px-2 py-0.5 rounded-full">Payable</span>
          </div>
          <div className="text-2xl font-extrabold text-rose-700 dark:text-rose-400 tabular-nums">
            {formatMinor(totalBorrowedMinor, currency)}
          </div>
        </div>
      </div>

      {/* Filter Tabs */}
      <div className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl w-fit text-xs">
        {(['All', 'Lent', 'Borrowed', 'Settled'] as const).map((tab) => (
          <button
            key={tab}
            onClick={() => setFilter(tab)}
            className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
              filter === tab
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-100'
            }`}
          >
            {tab}
          </button>
        ))}
      </div>

      {/* Debts List */}
      {filteredDebts.length === 0 ? (
        <div className="bg-white dark:bg-slate-900 p-10 rounded-2xl border border-slate-200 dark:border-slate-800 text-center">
          <HandCoins className="w-10 h-10 text-slate-300 dark:text-slate-600 mx-auto mb-2" />
          <h3 className="font-bold text-sm text-slate-800 dark:text-slate-200">No debt records found</h3>
          <p className="text-xs text-slate-500 mt-1 mb-4">
            Record money lent to friends or borrowed loans to track repayment history.
          </p>
          <button
            onClick={() => setIsAddModalOpen(true)}
            className="px-4 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors"
          >
            Create First Record
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3.5">
          {filteredDebts.map((debt) => {
            const isLent = debt.type === 'Lent';
            const paid = debt.initialMinor - debt.remainingMinor;
            const pct = Math.round((paid / debt.initialMinor) * 100);

            return (
              <div
                key={debt.id}
                className="bg-white dark:bg-slate-900 rounded-2xl p-4.5 border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/50 transition-all flex flex-col justify-between"
              >
                <div>
                  <div className="flex items-start justify-between gap-2 mb-3">
                    <div className="flex items-center gap-2.5">
                      <span
                        className="w-10 h-10 rounded-xl flex items-center justify-center text-xl shrink-0"
                        style={{ backgroundColor: debt.color + '20' }}
                      >
                        {debt.icon}
                      </span>
                      <div>
                        <h4 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                          {debt.personName}
                        </h4>
                        <span
                          className={`text-[11px] font-semibold ${
                            isLent ? 'text-emerald-600 dark:text-emerald-400' : 'text-rose-600 dark:text-rose-400'
                          }`}
                        >
                          {debt.type === 'Lent' ? 'Lent (They owe you)' : 'Borrowed (You owe)'}
                        </span>
                      </div>
                    </div>

                    {debt.isSettled && (
                      <span className="text-[10px] font-bold bg-emerald-100 dark:bg-emerald-950 text-emerald-800 dark:text-emerald-300 px-2 py-0.5 rounded-full flex items-center gap-1 shrink-0">
                        <CheckCircle className="w-3 h-3" />
                        <span>Settled</span>
                      </span>
                    )}
                  </div>

                  {/* Remaining Amount */}
                  <div className="my-2 space-y-0.5">
                    <div className="text-[11px] text-slate-400 font-semibold uppercase">Remaining Balance</div>
                    <div
                      className={`text-xl font-extrabold tabular-nums ${
                        debt.isSettled
                          ? 'text-slate-400 line-through'
                          : isLent
                          ? 'text-emerald-600 dark:text-emerald-400'
                          : 'text-rose-600 dark:text-rose-400'
                      }`}
                    >
                      {formatMinor(debt.remainingMinor, currency)}
                    </div>
                  </div>

                  {/* Progress & Details */}
                  <div className="space-y-1.5 my-3">
                    <div className="w-full bg-slate-100 dark:bg-slate-800 rounded-full h-1.5 overflow-hidden">
                      <div
                        className="bg-amber-400 h-full rounded-full transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                    <div className="flex justify-between text-[11px] text-slate-400 tabular-nums">
                      <span>Repaid: {formatMinor(paid, currency)}</span>
                      <span>Total: {formatMinor(debt.initialMinor, currency)}</span>
                    </div>
                  </div>

                  {debt.dueDate && (
                    <div className="flex items-center gap-1.5 text-xs text-slate-400 mb-2">
                      <Clock className="w-3.5 h-3.5" />
                      <span>Due: {debt.dueDate}</span>
                    </div>
                  )}

                  {debt.notes && (
                    <div className="text-xs text-slate-500 italic bg-slate-50 dark:bg-slate-800/40 p-2 rounded-lg mb-2">
                      "{debt.notes}"
                    </div>
                  )}
                </div>

                {/* Card Actions */}
                <div className="flex items-center justify-between pt-3 border-t border-slate-100 dark:border-slate-800">
                  <button
                    onClick={() => {
                      if (confirm(`Delete debt record for "${debt.personName}"?`)) onDeleteDebt(debt.id);
                    }}
                    className="p-1 text-slate-400 hover:text-rose-500 transition-colors"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>

                  {!debt.isSettled && (
                    <button
                      onClick={() => {
                        setRepaymentDebt(debt);
                        setRepaymentAmountInput((debt.remainingMinor / 100).toFixed(2));
                      }}
                      className="px-3 py-1 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-lg text-xs transition-colors shadow-xs"
                    >
                      Record Repayment
                    </button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Add Debt Modal */}
      {isAddModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                New Debt / Loan Entry
              </h3>
              <button
                onClick={() => setIsAddModalOpen(false)}
                className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleCreateDebt} className="p-5 space-y-4 text-xs sm:text-sm">
              <div className="flex gap-2 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl">
                <button
                  type="button"
                  onClick={() => setType('Lent')}
                  className={`flex-1 py-1.5 rounded-lg font-bold text-xs transition-all ${
                    type === 'Lent'
                      ? 'bg-emerald-500 text-white shadow-xs'
                      : 'text-slate-600 dark:text-slate-400'
                  }`}
                >
                  Lent (I gave money)
                </button>
                <button
                  type="button"
                  onClick={() => setType('Borrowed')}
                  className={`flex-1 py-1.5 rounded-lg font-bold text-xs transition-all ${
                    type === 'Borrowed'
                      ? 'bg-rose-500 text-white shadow-xs'
                      : 'text-slate-600 dark:text-slate-400'
                  }`}
                >
                  Borrowed (I took loan)
                </button>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Person / Entity Name</label>
                <input
                  type="text"
                  placeholder="e.g. John Doe, City Bank, Kasun..."
                  value={personName}
                  onChange={(e) => setPersonName(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Amount ({currency.symbol})</label>
                  <input
                    type="number"
                    step="0.01"
                    placeholder="0.00"
                    value={amountInput}
                    onChange={(e) => setAmountInput(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold tabular-nums focus:outline-hidden"
                  />
                </div>

                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Due Date (Optional)</label>
                  <input
                    type="date"
                    value={dueDate}
                    onChange={(e) => setDueDate(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                  />
                </div>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Notes / Remarks</label>
                <textarea
                  rows={2}
                  placeholder="Purpose, interest terms, collateral notes..."
                  value={notes}
                  onChange={(e) => setNotes(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 focus:outline-hidden"
                />
              </div>

              <div className="pt-2">
                <button
                  type="submit"
                  className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
                >
                  Save Debt Record
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Record Repayment Modal */}
      {repaymentDebt && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-sm rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                Record Repayment
              </h3>
              <button
                onClick={() => setRepaymentDebt(null)}
                className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleRecordRepayment} className="p-5 space-y-4 text-xs sm:text-sm">
              <div className="text-xs text-slate-500">
                Recording payment for <b className="text-slate-900 dark:text-slate-100">{repaymentDebt.personName}</b>
                <div className="text-xs mt-1">
                  Remaining balance: <b className="text-amber-600">{formatMinor(repaymentDebt.remainingMinor, currency)}</b>
                </div>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Repayment Amount</label>
                <input
                  type="number"
                  step="0.01"
                  value={repaymentAmountInput}
                  onChange={(e) => setRepaymentAmountInput(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-bold tabular-nums focus:outline-hidden"
                />
              </div>

              <div className="space-y-1">
                <label className="text-xs font-semibold text-slate-500">Repayment Note</label>
                <input
                  type="text"
                  placeholder="e.g. Paid via cash, bank transfer receipt #..."
                  value={repaymentNote}
                  onChange={(e) => setRepaymentNote(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 focus:outline-hidden"
                />
              </div>

              <div className="pt-2">
                <button
                  type="submit"
                  className="w-full py-2.5 bg-emerald-500 hover:bg-emerald-400 text-white font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
                >
                  Confirm Repayment
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
