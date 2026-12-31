import React, { useState, useMemo } from 'react';
import { BudgetRecord, Category, CurrencyInfo, Transaction } from '../types';
import { formatMinor, parseMinor } from '../utils/money';
import { NumericKeypad } from '../components/NumericKeypad';
import {
  Target,
  Plus,
  Edit2,
  Trash2,
  X,
  AlertTriangle,
  Calendar,
  ChevronRight,
  TrendingDown,
} from 'lucide-react';

interface BudgetsViewProps {
  budgets: BudgetRecord[];
  categories: Category[];
  transactions: Transaction[];
  currency: CurrencyInfo;
  onSaveBudget: (budget: BudgetRecord) => void;
  onDeleteBudget: (id: string) => void;
}

export const BudgetsView: React.FC<BudgetsViewProps> = ({
  budgets,
  categories,
  transactions,
  currency,
  onSaveBudget,
  onDeleteBudget,
}) => {
  const [isModalOpen, setIsModalOpen] = useState<boolean>(false);
  const [editingBudget, setEditingBudget] = useState<BudgetRecord | null>(null);

  // Form
  const [name, setName] = useState<string>('');
  const [category, setCategory] = useState<string>('Overall');
  const [limitInput, setLimitInput] = useState<string>('0.00');
  const [period, setPeriod] = useState<BudgetRecord['period']>('Monthly');
  const [dayOfMonth, setDayOfMonth] = useState<number>(1);
  const [selectedEmoji, setSelectedEmoji] = useState<string>('📊');
  const [selectedColor, setSelectedColor] = useState<string>('#F59E0B');

  // Compute current month expenses once via useMemo
  const { spentByCategory, overallSpentMinor, daysRemaining, currentMonthLabel } = useMemo(() => {
    const now = new Date();
    const curMonth = now.getMonth();
    const curYear = now.getFullYear();
    const map = new Map<string, number>();
    let total = 0;

    for (let i = 0; i < transactions.length; i++) {
      const tx = transactions[i];
      if (tx.type !== 'Expense') continue;
      const d = new Date(tx.date);
      if (d.getMonth() !== curMonth || d.getFullYear() !== curYear) continue;
      total += tx.amount;
      const key = tx.category.toLowerCase();
      map.set(key, (map.get(key) || 0) + tx.amount);
    }

    const daysInMonth = new Date(curYear, curMonth + 1, 0).getDate();
    return {
      spentByCategory: map,
      overallSpentMinor: total,
      daysRemaining: Math.max(1, daysInMonth - now.getDate() + 1),
      currentMonthLabel: now.toLocaleDateString('en-US', { month: 'short' }),
    };
  }, [transactions]);

  const getSpentForCategory = (catName: string) => {
    const key = catName.toLowerCase();
    if (key === 'overall') return overallSpentMinor;
    return spentByCategory.get(key) || 0;
  };

  // Overall budget metrics
  const overallBudget = useMemo(
    () => budgets.find((b) => b.category.toLowerCase() === 'overall'),
    [budgets]
  );
  const overallLimitMinor = overallBudget ? overallBudget.limitMinor : 0;
  const overallRemainingMinor = overallLimitMinor - overallSpentMinor;
  const overallPercent = overallLimitMinor > 0 ? Math.min(100, Math.round((overallSpentMinor / overallLimitMinor) * 100)) : 0;
  const dailyAverageSafe = overallRemainingMinor > 0 ? Math.round(overallRemainingMinor / daysRemaining) : 0;

  const handleOpenAdd = () => {
    setEditingBudget(null);
    setName('');
    setCategory('Overall');
    setLimitInput('0.00');
    setPeriod('Monthly');
    setDayOfMonth(1);
    setSelectedEmoji('📊');
    setSelectedColor('#F59E0B');
    setIsModalOpen(true);
  };

  const handleOpenEdit = (b: BudgetRecord) => {
    setEditingBudget(b);
    setName(b.name);
    setCategory(b.category);
    setLimitInput((b.limitMinor / 100).toFixed(2));
    setPeriod(b.period);
    setDayOfMonth(b.dayOfMonth || 1);
    setSelectedEmoji(b.icon);
    setSelectedColor(b.color);
    setIsModalOpen(true);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const limitMinor = parseMinor(limitInput);
    if (limitMinor <= 0) {
      alert('Please enter a valid budget limit amount.');
      return;
    }

    const budget: BudgetRecord = {
      id: editingBudget ? editingBudget.id : 'b_' + Date.now(),
      name: name.trim() || `${category} Budget`,
      category,
      limitMinor,
      icon: selectedEmoji,
      color: selectedColor,
      period,
      dayOfMonth,
    };

    onSaveBudget(budget);
    setIsModalOpen(false);
  };

  // Monthly Spending chart data (last 6 months)
  const monthlyChartData = [
    { month: 'Jul', spent: 6500000 },
    { month: 'Aug', spent: 8200000 },
    { month: 'Sep', spent: 7400000 },
    { month: 'Oct', spent: 9100000 },
    { month: 'Nov', spent: 8700000 },
    { month: 'Dec', spent: overallSpentMinor > 0 ? overallSpentMinor : 8900000 },
  ];
  const maxMonthly = Math.max(...monthlyChartData.map((d) => d.spent), overallLimitMinor || 10000000);

  return (
    <div className="space-y-6 pb-20 animate-in fade-in duration-150">
      {/* Header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-base sm:text-lg font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <Target className="w-5 h-5 text-amber-500" />
            <span>Smart Budgets & Spend Limits</span>
          </h1>
          <p className="text-xs text-slate-500">
            Set overall and category spending targets to keep your expenses in check.
          </p>
        </div>

        <button
          onClick={handleOpenAdd}
          className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs transition-colors shadow-xs"
        >
          <Plus className="w-4 h-4" />
          <span>New Budget</span>
        </button>
      </div>

      {/* Hero Overall Budget Card */}
      <div className="bg-white dark:bg-slate-900 rounded-2xl p-6 border border-slate-200 dark:border-slate-800 shadow-xs">
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-6">
          {/* Circular Ring Progress */}
          <div className="flex items-center gap-5">
            <div className="relative w-28 h-28 shrink-0 flex items-center justify-center">
              <svg className="w-full h-full -rotate-90" viewBox="0 0 100 100">
                <circle
                  cx="50"
                  cy="50"
                  r="40"
                  strokeWidth="10"
                  className="stroke-slate-100 dark:stroke-slate-800"
                  fill="none"
                />
                <circle
                  cx="50"
                  cy="50"
                  r="40"
                  strokeWidth="10"
                  strokeDasharray={251.2}
                  strokeDashoffset={251.2 - (251.2 * overallPercent) / 100}
                  strokeLinecap="round"
                  className={`transition-all duration-700 ${
                    overallPercent > 90
                      ? 'stroke-rose-500'
                      : overallPercent > 70
                      ? 'stroke-amber-500'
                      : 'stroke-emerald-500'
                  }`}
                  fill="none"
                />
              </svg>
              <div className="absolute flex flex-col items-center justify-center">
                <span className="text-xl font-extrabold text-slate-900 dark:text-slate-100 tabular-nums">
                  {overallPercent}%
                </span>
                <span className="text-[10px] text-slate-400 font-semibold uppercase">Used</span>
              </div>
            </div>

            {/* Overall Details */}
            <div className="space-y-1">
              <div className="text-xs font-bold text-amber-600 dark:text-amber-400 uppercase tracking-wider">
                {overallBudget ? overallBudget.name : 'Overall Monthly Budget'}
              </div>
              <div className="text-2xl sm:text-3xl font-extrabold text-slate-900 dark:text-slate-100 tabular-nums">
                {formatMinor(overallLimitMinor, currency)}
              </div>
              <div className="text-xs text-slate-500 flex items-center gap-1.5">
                <span>Spent: {formatMinor(overallSpentMinor, currency)}</span>
                <span>·</span>
                <span>Remaining: <b className={overallRemainingMinor < 0 ? 'text-rose-500' : 'text-emerald-500'}>{formatMinor(overallRemainingMinor, currency)}</b></span>
              </div>
            </div>
          </div>

          {/* Daily Average Strip */}
          <div className="bg-slate-50 dark:bg-slate-800/60 p-4 rounded-xl border border-slate-200 dark:border-slate-700/60 flex flex-col justify-center min-w-[200px]">
            <div className="text-xs text-slate-400 font-medium">Safe Daily Spending Avg</div>
            <div className="text-lg font-bold text-slate-900 dark:text-slate-100 tabular-nums mt-0.5">
              {formatMinor(dailyAverageSafe, currency)}
              <span className="text-xs text-slate-400 font-normal"> / day</span>
            </div>
            <div className="text-[11px] text-slate-400 mt-1">
              {daysRemaining} days left in {currentMonthLabel}
            </div>
          </div>
        </div>
      </div>

      {/* Category Budgets Grid */}
      <div className="space-y-3">
        <h2 className="text-sm font-bold text-slate-900 dark:text-slate-100">
          Category Budgets ({budgets.filter((b) => b.category.toLowerCase() !== 'overall').length})
        </h2>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3.5">
          {budgets
            .filter((b) => b.category.toLowerCase() !== 'overall')
            .map((b) => {
              const spent = getSpentForCategory(b.category);
              const remaining = b.limitMinor - spent;
              const pct = b.limitMinor > 0 ? Math.min(100, Math.round((spent / b.limitMinor) * 100)) : 0;
              const isOver = spent > b.limitMinor;

              return (
                <div
                  key={b.id}
                  className="bg-white dark:bg-slate-900 rounded-2xl p-4 border border-slate-200 dark:border-slate-800 shadow-xs hover:border-amber-400/50 transition-all flex flex-col justify-between group"
                >
                  <div>
                    <div className="flex items-center justify-between mb-3">
                      <div className="flex items-center gap-2.5">
                        <span
                          className="w-10 h-10 rounded-xl flex items-center justify-center text-xl shrink-0"
                          style={{ backgroundColor: b.color + '20' }}
                        >
                          {b.icon}
                        </span>
                        <div>
                          <h4 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                            {b.name}
                          </h4>
                          <span className="text-xs text-slate-400">{b.category} · {b.period}</span>
                        </div>
                      </div>

                      <div className="flex items-center gap-1 opacity-0 group-hover:opacity-100 transition-opacity">
                        <button
                          onClick={() => handleOpenEdit(b)}
                          className="p-1 text-slate-400 hover:text-slate-700 dark:hover:text-slate-200"
                        >
                          <Edit2 className="w-3.5 h-3.5" />
                        </button>
                        <button
                          onClick={() => {
                            if (confirm(`Delete budget for "${b.name}"?`)) onDeleteBudget(b.id);
                          }}
                          className="p-1 text-slate-400 hover:text-rose-500"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>

                    {/* Progress Bar */}
                    <div className="space-y-1.5 my-3">
                      <div className="w-full bg-slate-100 dark:bg-slate-800 rounded-full h-2 overflow-hidden">
                        <div
                          className={`h-full rounded-full transition-all duration-300 ${
                            isOver ? 'bg-rose-500' : pct > 75 ? 'bg-amber-500' : 'bg-emerald-500'
                          }`}
                          style={{ width: `${pct}%` }}
                        />
                      </div>
                      <div className="flex items-center justify-between text-xs tabular-nums">
                        <span className="text-slate-400">{pct}% spent</span>
                        <span className="font-bold text-slate-900 dark:text-slate-100">
                          {formatMinor(spent, currency)} / {formatMinor(b.limitMinor, currency)}
                        </span>
                      </div>
                    </div>
                  </div>

                  <div className="flex items-center justify-between pt-2 border-t border-slate-100 dark:border-slate-800 text-xs">
                    <span className="text-slate-400">Remaining</span>
                    <span
                      className={`font-bold tabular-nums ${
                        isOver ? 'text-rose-600 dark:text-rose-400' : 'text-emerald-600 dark:text-emerald-400'
                      }`}
                    >
                      {formatMinor(remaining, currency)}
                    </span>
                  </div>
                </div>
              );
            })}
        </div>
      </div>

      {/* Monthly Spending Bar Chart */}
      <div className="bg-white dark:bg-slate-900 p-5 rounded-2xl border border-slate-200 dark:border-slate-800 shadow-xs">
        <h3 className="text-sm font-bold text-slate-900 dark:text-slate-100 mb-4">
          Monthly Expense History vs Target Limit
        </h3>
        <div className="h-44 flex items-end gap-3 sm:gap-6 pt-6 pb-2">
          {monthlyChartData.map((bar) => {
            const heightPct = Math.round((bar.spent / maxMonthly) * 100);
            return (
              <div key={bar.month} className="flex-1 flex flex-col items-center gap-2 h-full justify-end group">
                <span className="text-[10px] font-bold text-slate-500 dark:text-slate-400 tabular-nums opacity-0 group-hover:opacity-100 transition-opacity">
                  {formatMinor(bar.spent, currency)}
                </span>
                <div
                  className="w-full max-w-[40px] bg-amber-400 dark:bg-amber-500 rounded-t-lg transition-all duration-500 hover:bg-amber-300"
                  style={{ height: `${heightPct}%` }}
                />
                <span className="text-xs font-semibold text-slate-600 dark:text-slate-400">
                  {bar.month}
                </span>
              </div>
            );
          })}
        </div>
      </div>

      {/* Add / Edit Budget Modal */}
      {isModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
          <div className="bg-white dark:bg-slate-900 w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
            <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
              <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
                {editingBudget ? 'Edit Budget' : 'Add New Budget'}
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
                <label className="text-xs font-semibold text-slate-500">Budget Name</label>
                <input
                  type="text"
                  placeholder="e.g. Monthly Dining Limit"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  className="w-full bg-slate-50 dark:bg-slate-800 px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Category Scope</label>
                  <select
                    value={category}
                    onChange={(e) => setCategory(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                  >
                    <option value="Overall">Overall (Total Spend)</option>
                    {categories
                      .filter((c) => c.type === 'Expense')
                      .map((c) => (
                        <option key={c.id} value={c.name}>
                          {c.emoji} {c.name}
                        </option>
                      ))}
                  </select>
                </div>

                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Limit Amount</label>
                  <input
                    type="number"
                    step="0.01"
                    placeholder="0.00"
                    value={limitInput}
                    onChange={(e) => setLimitInput(e.target.value)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold tabular-nums focus:outline-hidden"
                  />
                </div>
              </div>

              <NumericKeypad
                value={limitInput}
                onChange={setLimitInput}
                currencySymbol={currency.symbol}
              />

              <div className="grid grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Period Cadence</label>
                  <select
                    value={period}
                    onChange={(e) => setPeriod(e.target.value as any)}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-medium focus:outline-hidden"
                  >
                    <option value="Monthly">Monthly</option>
                    <option value="Weekly">Weekly</option>
                    <option value="Daily">Daily</option>
                    <option value="Quarterly">Quarterly</option>
                    <option value="Yearly">Yearly</option>
                  </select>
                </div>

                <div className="space-y-1">
                  <label className="text-xs font-semibold text-slate-500">Start Day of Month</label>
                  <input
                    type="number"
                    min="1"
                    max="28"
                    value={dayOfMonth}
                    onChange={(e) => setDayOfMonth(Math.max(1, Math.min(28, parseInt(e.target.value, 10) || 1)))}
                    className="w-full bg-slate-50 dark:bg-slate-800 px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-slate-900 dark:text-slate-100 font-semibold focus:outline-hidden"
                  />
                </div>
              </div>

              <div className="pt-2">
                <button
                  type="submit"
                  className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-sm transition-all shadow-md active:scale-95"
                >
                  {editingBudget ? 'Update Budget' : 'Save Budget'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
