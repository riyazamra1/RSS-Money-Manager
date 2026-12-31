import React from 'react';
import { ArrowRightLeft } from 'lucide-react';

interface NumericKeypadProps {
  value: string;
  onChange: (val: string) => void;
  currencySymbol: string;
  showCountTab?: boolean;
  countValue?: string;
  onCountChange?: (val: string) => void;
}

export const NumericKeypad: React.FC<NumericKeypadProps> = ({
  value,
  onChange,
  currencySymbol,
  showCountTab = false,
  countValue = '1',
  onCountChange,
}) => {
  const [target, setTarget] = React.useState<'amount' | 'count'>('amount');
  const [expr, setExpr] = React.useState<string>('');

  const activeVal = target === 'amount' ? value : countValue;
  const setActiveVal = target === 'amount' ? onChange : (onCountChange || (() => {}));

  const handleDigit = (digit: string) => {
    if (activeVal === '0' || activeVal === '0.00') {
      setActiveVal(digit);
    } else {
      setActiveVal(activeVal + digit);
    }
  };

  const handleDot = () => {
    if (target === 'count') return;
    if (!activeVal.includes('.')) {
      setActiveVal(activeVal + '.');
    }
  };

  const handleBackspace = () => {
    if (expr) {
      setExpr((prev) => prev.slice(0, -1));
      return;
    }
    if (activeVal.length <= 1) {
      setActiveVal(target === 'count' ? '1' : '0.00');
    } else {
      setActiveVal(activeVal.slice(0, -1));
    }
  };

  return (
    <div className="p-3 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 space-y-2">
      <div className="flex items-center justify-between text-xs">
        <span className="font-bold text-slate-600 dark:text-slate-300">
          {target === 'amount' ? `Amount (${currencySymbol})` : 'Count / Qty'}
          {expr ? ` · ${expr}` : ''}
        </span>
        {showCountTab && (
          <button
            type="button"
            onClick={() => setTarget((prev) => (prev === 'amount' ? 'count' : 'amount'))}
            className="inline-flex items-center gap-1 px-2.5 py-1 bg-amber-400 text-slate-950 rounded-lg font-bold"
          >
            <ArrowRightLeft className="w-3 h-3" />
            <span>Tab: {target === 'amount' ? 'Qty' : 'Amount'}</span>
          </button>
        )}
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
                  ? setExpr((prev) => (prev || activeVal || '0') + ` ${k} `)
                  : handleDigit(k)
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
            setExpr('');
            setActiveVal(target === 'count' ? '1' : '0.00');
          }}
          className="h-9 rounded-xl bg-rose-500/15 text-rose-600 dark:text-rose-400"
        >
          C
        </button>
        <button
          type="button"
          onClick={() => handleDigit('0')}
          className="h-9 rounded-xl bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 border border-slate-200 dark:border-slate-700"
        >
          0
        </button>
        <button
          type="button"
          disabled={target === 'count'}
          onClick={handleDot}
          className="h-9 rounded-xl bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 border border-slate-200 dark:border-slate-700 disabled:opacity-40"
        >
          .
        </button>
        <button
          type="button"
          onClick={() => setExpr((prev) => (prev || activeVal || '0') + ' + ')}
          className="h-9 rounded-xl bg-amber-500/15 text-amber-700 dark:text-amber-300"
        >
          +
        </button>
        <button
          type="button"
          onClick={handleBackspace}
          className="h-9 rounded-xl bg-slate-200 dark:bg-slate-700 flex items-center justify-center col-span-4 text-slate-800 dark:text-slate-200"
        >
          ⌫ Backspace
        </button>
      </div>
    </div>
  );
};
