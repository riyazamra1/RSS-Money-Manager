import React, { useState } from 'react';
import { Delete, Check, ArrowRightLeft, X, Calculator } from 'lucide-react';

interface NumericKeypadProps {
  isOpen: boolean;
  onClose: () => void;
  targetField: 'amount' | 'count';
  onSwitchTarget: (newTarget: 'amount' | 'count') => void;
  currentValue: string;
  onChangeValue: (val: string) => void;
  currencySymbol: string;
}

export const NumericKeypad: React.FC<NumericKeypadProps> = ({
  isOpen,
  onClose,
  targetField,
  onSwitchTarget,
  currentValue,
  onChangeValue,
  currencySymbol,
}) => {
  const [expression, setExpression] = useState<string>('');

  if (!isOpen) return null;

  // Handle number click
  const handleDigit = (digit: string) => {
    if (expression) {
      setExpression((prev) => prev + digit);
    } else {
      if (
        currentValue === '0' ||
        currentValue === '0.00' ||
        currentValue === '' ||
        (targetField === 'count' && currentValue === '1')
      ) {
        onChangeValue(digit);
      } else {
        onChangeValue(currentValue + digit);
      }
    }
  };

  // Handle dot
  const handleDot = () => {
    if (targetField === 'count') return; // Quantity is whole integer
    if (expression) {
      if (!expression.endsWith('.')) setExpression((prev) => prev + '.');
    } else {
      if (currentValue === '0.00' || currentValue === '0' || !currentValue) {
        onChangeValue('0.');
      } else if (!currentValue.includes('.')) {
        onChangeValue(currentValue + '.');
      }
    }
  };

  // Handle Backspace
  const handleBackspace = () => {
    if (expression) {
      setExpression((prev) => prev.slice(0, -1));
    } else {
      if (currentValue.length <= 1) {
        onChangeValue(targetField === 'count' ? '1' : '0.00');
      } else {
        onChangeValue(currentValue.slice(0, -1));
      }
    }
  };

  // Handle Clear
  const handleClear = () => {
    setExpression('');
    onChangeValue(targetField === 'count' ? '1' : '0.00');
  };

  // Handle operator (+, -, *, /)
  const handleOperator = (op: string) => {
    if (expression) {
      // Evaluate previous if needed or append
      setExpression((prev) => prev + ' ' + op + ' ');
    } else {
      setExpression((currentValue || '0') + ' ' + op + ' ');
    }
  };

  // Handle equals (=)
  const handleEquals = () => {
    if (!expression) return;
    try {
      const sanitized = expression.replace(/×/g, '*').replace(/÷/g, '/');
      // Safe arithmetic evaluator
      const result = Function(`"use strict"; return (${sanitized})`)();
      if (typeof result === 'number' && !isNaN(result) && isFinite(result)) {
        const formatted = targetField === 'count' ? Math.max(1, Math.round(result)).toString() : result.toFixed(2);
        onChangeValue(formatted);
        setExpression('');
      }
    } catch {
      // ignore eval error
    }
  };

  const handleDone = () => {
    if (expression) {
      handleEquals();
    }
    onClose();
  };

  return (
    <div className="fixed inset-x-0 bottom-0 z-50 bg-white dark:bg-slate-900 border-t border-slate-200 dark:border-slate-800 shadow-2xl p-3 sm:p-4 max-w-md mx-auto rounded-t-3xl animate-in slide-in-from-bottom duration-200">
      {/* Top Bar with Target Indicator & Tab Button */}
      <div className="flex items-center justify-between pb-3 mb-2 border-b border-slate-100 dark:border-slate-800">
        <div className="flex items-center gap-2">
          <div className="w-7 h-7 rounded-lg bg-amber-500/10 text-amber-600 dark:text-amber-400 flex items-center justify-center">
            <Calculator className="w-4 h-4" />
          </div>
          <div>
            <div className="text-[10px] text-slate-400 uppercase font-bold tracking-wider">
              Editing Target
            </div>
            <div className="text-xs font-extrabold text-slate-900 dark:text-slate-100">
              {targetField === 'amount' ? `Unit Amount (${currencySymbol})` : 'Quantity / Count'}
            </div>
          </div>
        </div>

        {/* Tab Button: Amount ⇄ Qty */}
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={() => onSwitchTarget(targetField === 'amount' ? 'count' : 'amount')}
            className="flex items-center gap-1.5 px-3 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 rounded-xl text-xs font-bold transition-all active:scale-95 shadow-xs"
            title="Press to jump between Amount and Quantity fields"
          >
            <ArrowRightLeft className="w-3.5 h-3.5" />
            <span>Tab: {targetField === 'amount' ? 'Qty' : 'Amount'}</span>
          </button>

          <button
            type="button"
            onClick={onClose}
            className="p-1.5 text-slate-400 hover:text-slate-600 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Value Display */}
      <div className="bg-slate-50 dark:bg-slate-800/60 p-2.5 rounded-xl border border-slate-200 dark:border-slate-700/60 mb-3 flex items-center justify-between">
        <div className="text-xs text-slate-400 truncate">
          {expression ? expression : targetField === 'amount' ? currencySymbol : 'Qty'}
        </div>
        <div className="text-lg font-bold tabular-nums text-slate-900 dark:text-slate-100">
          {currentValue || '0'}
        </div>
      </div>

      {/* Numeric Calculator Keypad Grid */}
      <div className="grid grid-cols-4 gap-2 text-base font-semibold">
        {/* Row 1 */}
        <button
          type="button"
          onClick={() => handleDigit('7')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          7
        </button>
        <button
          type="button"
          onClick={() => handleDigit('8')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          8
        </button>
        <button
          type="button"
          onClick={() => handleDigit('9')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          9
        </button>
        <button
          type="button"
          onClick={() => handleOperator('÷')}
          className="h-11 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 hover:bg-amber-500/20 active:scale-95 transition-all font-bold"
        >
          ÷
        </button>

        {/* Row 2 */}
        <button
          type="button"
          onClick={() => handleDigit('4')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          4
        </button>
        <button
          type="button"
          onClick={() => handleDigit('5')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          5
        </button>
        <button
          type="button"
          onClick={() => handleDigit('6')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          6
        </button>
        <button
          type="button"
          onClick={() => handleOperator('×')}
          className="h-11 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 hover:bg-amber-500/20 active:scale-95 transition-all font-bold"
        >
          ×
        </button>

        {/* Row 3 */}
        <button
          type="button"
          onClick={() => handleDigit('1')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          1
        </button>
        <button
          type="button"
          onClick={() => handleDigit('2')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          2
        </button>
        <button
          type="button"
          onClick={() => handleDigit('3')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          3
        </button>
        <button
          type="button"
          onClick={() => handleOperator('-')}
          className="h-11 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 hover:bg-amber-500/20 active:scale-95 transition-all font-bold"
        >
          -
        </button>

        {/* Row 4 */}
        <button
          type="button"
          onClick={handleClear}
          className="h-11 rounded-xl bg-rose-500/10 text-rose-600 dark:text-rose-400 hover:bg-rose-500/20 active:scale-95 transition-all font-bold text-xs"
        >
          C
        </button>
        <button
          type="button"
          onClick={() => handleDigit('0')}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs"
        >
          0
        </button>
        <button
          type="button"
          onClick={handleDot}
          disabled={targetField === 'count'}
          className="h-11 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all shadow-2xs disabled:opacity-40"
        >
          .
        </button>
        <button
          type="button"
          onClick={() => handleOperator('+')}
          className="h-11 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 hover:bg-amber-500/20 active:scale-95 transition-all font-bold"
        >
          +
        </button>

        {/* Row 5 */}
        <button
          type="button"
          onClick={handleBackspace}
          className="h-11 rounded-xl bg-slate-200/80 dark:bg-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-300 dark:hover:bg-slate-600 flex items-center justify-center active:scale-95 transition-all"
        >
          <Delete className="w-5 h-5" />
        </button>
        <button
          type="button"
          onClick={handleEquals}
          className="h-11 rounded-xl bg-slate-200/80 dark:bg-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-300 dark:hover:bg-slate-600 flex items-center justify-center active:scale-95 transition-all font-bold"
        >
          =
        </button>
        <button
          type="button"
          onClick={handleDone}
          className="col-span-2 h-11 rounded-xl bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold flex items-center justify-center gap-1.5 active:scale-95 transition-all shadow-xs"
        >
          <Check className="w-4 h-4 stroke-[2.5]" />
          <span>Done</span>
        </button>
      </div>
    </div>
  );
};
