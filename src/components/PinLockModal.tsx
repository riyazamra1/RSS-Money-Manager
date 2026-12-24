import React, { useState, useEffect, useCallback } from 'react';
import { SecurityService } from '../services/security';
import { Lock, Delete, Fingerprint } from 'lucide-react';

interface PinLockModalProps {
  isOpen: boolean;
  onUnlocked: () => void;
  storedPinHash: string | null;
  biometricEnabled: boolean;
}

export const PinLockModal: React.FC<PinLockModalProps> = ({
  isOpen,
  onUnlocked,
  storedPinHash,
  biometricEnabled,
}) => {
  const [pin, setPin] = useState<string>('');
  const [error, setError] = useState<string>('');

  const handleVerify = useCallback(
    async (candidate: string) => {
      const ok = await SecurityService.verifyPin(candidate, storedPinHash);
      if (ok) {
        SecurityService.markUnlocked();
        setPin('');
        setError('');
        onUnlocked();
      } else {
        setError('Incorrect PIN. Please try again.');
        setPin('');
      }
    },
    [storedPinHash, onUnlocked]
  );

  const appendDigit = useCallback(
    (d: string) => {
      setError('');
      setPin((prev) => {
        if (prev.length >= 4) return prev;
        const next = prev + d;
        if (next.length === 4) {
          void handleVerify(next);
        }
        return next;
      });
    },
    [handleVerify]
  );

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (/^\d$/.test(e.key)) {
        appendDigit(e.key);
      } else if (e.key === 'Backspace') {
        setPin((prev) => prev.slice(0, -1));
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, appendDigit]);

  if (!isOpen) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/90 backdrop-blur-md flex items-center justify-center p-4 animate-in fade-in">
      <div className="bg-white dark:bg-slate-900 w-full max-w-xs rounded-3xl border border-slate-200 dark:border-slate-800 shadow-2xl p-6 text-center space-y-5">
        <div className="w-12 h-12 rounded-2xl bg-amber-400/15 text-amber-500 flex items-center justify-center mx-auto">
          <Lock className="w-6 h-6" />
        </div>

        <div>
          <h2 className="text-base font-extrabold text-slate-900 dark:text-slate-100">
            RSS Money Manager Locked
          </h2>
          <p className="text-xs text-slate-500 mt-1">Enter your 4-digit PIN to unlock</p>
        </div>

        {/* 4-dot PIN indicator */}
        <div className="flex items-center justify-center gap-3 py-1">
          {[0, 1, 2, 3].map((idx) => (
            <div
              key={idx}
              className={`w-3.5 h-3.5 rounded-full transition-all ${
                idx < pin.length
                  ? 'bg-amber-400 scale-110'
                  : 'bg-slate-200 dark:bg-slate-700'
              }`}
            />
          ))}
        </div>

        {error && (
          <div className="text-xs font-semibold text-rose-500">{error}</div>
        )}

        {/* Numeric Pad */}
        <div className="grid grid-cols-3 gap-2.5 text-base font-bold">
          {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((digit) => (
            <button
              key={digit}
              type="button"
              onClick={() => appendDigit(digit)}
              className="h-12 rounded-2xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all"
            >
              {digit}
            </button>
          ))}

          <button
            type="button"
            disabled={!biometricEnabled}
            onClick={() => {
              if (biometricEnabled) {
                SecurityService.markUnlocked();
                onUnlocked();
              }
            }}
            className="h-12 rounded-2xl bg-slate-50 dark:bg-slate-800/60 text-amber-500 flex items-center justify-center disabled:opacity-20"
            title="Biometric unlock"
          >
            <Fingerprint className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={() => appendDigit('0')}
            className="h-12 rounded-2xl bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-slate-100 hover:bg-slate-200 dark:hover:bg-slate-700 active:scale-95 transition-all"
          >
            0
          </button>

          <button
            type="button"
            onClick={() => setPin((prev) => prev.slice(0, -1))}
            className="h-12 rounded-2xl bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-300 hover:bg-slate-200 dark:hover:bg-slate-700 flex items-center justify-center active:scale-95 transition-all"
          >
            <Delete className="w-5 h-5" />
          </button>
        </div>
      </div>
    </div>
  );
};
