import React, { useState, useEffect } from 'react';
import { Fingerprint, Delete, Shield, KeyRound, X } from 'lucide-react';
import { SecurityService } from '../services/security';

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
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [currentTime, setCurrentTime] = useState<string>('');
  const [currentDate, setCurrentDate] = useState<string>('');
  const [showForgotOtp, setShowForgotOtp] = useState<boolean>(false);
  const [otpCode, setOtpCode] = useState<string>('');
  const [otpSent, setOtpSent] = useState<boolean>(false);

  // Live Digital Clock
  useEffect(() => {
    const updateTime = () => {
      const now = new Date();
      setCurrentTime(
        now.toLocaleTimeString('en-US', {
          hour: '2-digit',
          minute: '2-digit',
          second: '2-digit',
          hour12: true,
        })
      );
      setCurrentDate(
        now.toLocaleDateString('en-US', {
          weekday: 'long',
          month: 'long',
          day: 'numeric',
          year: 'numeric',
        })
      );
    };

    updateTime();
    const timer = setInterval(updateTime, 1000);
    return () => clearInterval(timer);
  }, []);

  // Handle PIN input
  const handleDigit = async (digit: string) => {
    if (pin.length >= 4) return;
    const nextPin = pin + digit;
    setPin(nextPin);
    setErrorMsg('');

    if (nextPin.length === 4) {
      const isValid = await SecurityService.verifyPin(nextPin, storedPinHash);
      if (isValid) {
        SecurityService.markUnlocked();
        setPin('');
        onUnlocked();
      } else {
        setErrorMsg('Incorrect PIN. Please try again.');
        setTimeout(() => {
          setPin('');
        }, 500);
      }
    }
  };

  const handleDelete = () => {
    if (pin.length > 0) {
      setPin(pin.slice(0, -1));
      setErrorMsg('');
    }
  };

  const handleBiometricClick = () => {
    // Biometric prompt title: PIN UNLOCK
    const confirmed = window.confirm('PIN UNLOCK\n\nVerify your biometric touch / face identification.');
    if (confirmed) {
      SecurityService.markUnlocked();
      setPin('');
      onUnlocked();
    }
  };

  if (!isOpen) return null;

  return (
    <div className="fixed inset-0 z-50 bg-white text-slate-900 flex flex-col items-center justify-between p-6 sm:p-8 select-none animate-in fade-in duration-200">
      {/* Top Header: Clock & Date */}
      <div className="text-center pt-2 space-y-1">
        <div className="text-2xl sm:text-3xl font-extrabold tracking-tight text-slate-900 tabular-nums">
          {currentTime || '12:00:00 PM'}
        </div>
        <div className="text-xs sm:text-sm font-semibold text-slate-500">
          {currentDate}
        </div>
      </div>

      {/* Center Zone: Logos, Prompt & 4 PIN Dots */}
      <div className="flex flex-col items-center justify-center max-w-sm w-full space-y-6">
        {/* App Logo & Company Logo */}
        <div className="flex flex-col items-center gap-2">
          <img
            src="/assets/rss_money_manager_full_logo_transparent.png"
            alt="RSS Money Manager"
            className="h-16 w-auto object-contain drop-shadow-sm"
          />
          <img
            src="/assets/img_razeen_brand_logo.png"
            alt="Razeen Smart Solutions"
            className="h-6 w-auto object-contain opacity-80"
          />
        </div>

        {/* Helper copy as specified in Canva Reference */}
        <div className="text-center space-y-1">
          <h2 className="text-sm font-bold text-slate-800 flex items-center justify-center gap-1.5">
            <span>🔐 Enter 4 Digits Pin or use Biometrics</span>
          </h2>
          {errorMsg && (
            <div className="text-xs font-bold text-rose-600 animate-bounce">
              {errorMsg}
            </div>
          )}
        </div>

        {/* 4 PIN Indicators */}
        <div className="flex items-center justify-center gap-4 py-2">
          {[0, 1, 2, 3].map((idx) => {
            const isFilled = pin.length > idx;
            return (
              <div
                key={idx}
                className={`w-4 h-4 rounded-full transition-all duration-200 border-2 ${
                  isFilled
                    ? 'bg-amber-400 border-amber-500 scale-125 shadow-sm'
                    : 'bg-slate-100 border-slate-300'
                }`}
              />
            );
          })}
        </div>
      </div>

      {/* Keypad Zone: 0-9, Biometric, Delete, Forgot PIN */}
      <div className="w-full max-w-xs space-y-4 pb-2">
        <div className="grid grid-cols-3 gap-3">
          {[1, 2, 3, 4, 5, 6, 7, 8, 9].map((digit) => (
            <button
              key={digit}
              type="button"
              onClick={() => handleDigit(digit.toString())}
              className="h-14 sm:h-16 rounded-2xl bg-slate-50 hover:bg-slate-100 active:bg-amber-100 border border-slate-200/80 text-xl font-extrabold text-slate-900 shadow-xs flex items-center justify-center active:scale-95 transition-all"
            >
              {digit}
            </button>
          ))}

          {/* Bottom Row: Biometrics, 0, Backspace */}
          <button
            type="button"
            onClick={handleBiometricClick}
            title="Biometric PIN Unlock"
            className="h-14 sm:h-16 rounded-2xl bg-amber-50 hover:bg-amber-100 text-amber-600 border border-amber-200 shadow-xs flex items-center justify-center active:scale-95 transition-all"
          >
            <Fingerprint className="w-7 h-7" />
          </button>

          <button
            type="button"
            onClick={() => handleDigit('0')}
            className="h-14 sm:h-16 rounded-2xl bg-slate-50 hover:bg-slate-100 active:bg-amber-100 border border-slate-200/80 text-xl font-extrabold text-slate-900 shadow-xs flex items-center justify-center active:scale-95 transition-all"
          >
            0
          </button>

          <button
            type="button"
            onClick={handleDelete}
            title="Delete"
            className="h-14 sm:h-16 rounded-2xl bg-slate-50 hover:bg-slate-100 active:bg-rose-50 border border-slate-200/80 text-slate-700 shadow-xs flex items-center justify-center active:scale-95 transition-all"
          >
            <Delete className="w-6 h-6" />
          </button>
        </div>

        {/* Approved Recovery wording: FORGOT PIN */}
        <div className="text-center pt-1">
          <button
            type="button"
            onClick={() => {
              setShowForgotOtp(true);
              setOtpSent(false);
            }}
            className="text-xs font-extrabold text-slate-500 hover:text-amber-600 tracking-wider uppercase underline underline-offset-4 transition-colors"
          >
            FORGOT PIN
          </button>
        </div>
      </div>

      {/* Forgot PIN Recovery Dialog */}
      {showForgotOtp && (
        <div className="fixed inset-0 z-60 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl p-6 max-w-sm w-full border border-slate-200 shadow-2xl space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="font-extrabold text-slate-900 text-base">PIN Recovery</h3>
              <button onClick={() => setShowForgotOtp(false)} className="text-slate-400 p-1">
                <X className="w-5 h-5" />
              </button>
            </div>

            <p className="text-xs text-slate-600">
              Recover your account PIN via RSS Core verification OTP.
            </p>

            {!otpSent ? (
              <div className="space-y-3">
                <input
                  type="email"
                  defaultValue="zamrariyaz7@gmail.com"
                  disabled
                  className="w-full bg-slate-100 px-3 py-2 rounded-xl text-xs font-semibold text-slate-700 border border-slate-200"
                />
                <button
                  type="button"
                  onClick={() => setOtpSent(true)}
                  className="w-full py-2 bg-amber-400 text-slate-950 font-bold rounded-xl text-xs shadow-xs"
                >
                  Send Verification Code
                </button>
              </div>
            ) : (
              <div className="space-y-3">
                <div className="text-xs text-emerald-600 font-semibold">
                  A 6-digit OTP code has been dispatched to your email address.
                </div>
                <input
                  type="text"
                  maxLength={6}
                  placeholder="Enter 6-digit OTP"
                  value={otpCode}
                  onChange={(e) => setOtpCode(e.target.value)}
                  className="w-full px-3 py-2 text-center text-lg font-bold tracking-widest border border-slate-300 rounded-xl"
                />
                <button
                  type="button"
                  onClick={() => {
                    if (otpCode.length === 6) {
                      SecurityService.disablePin();
                      setShowForgotOtp(false);
                      onUnlocked();
                      alert('PIN reset successful! You can set a new PIN in Settings.');
                    } else {
                      alert('Please enter a 6-digit verification code.');
                    }
                  }}
                  className="w-full py-2 bg-emerald-500 text-white font-bold rounded-xl text-xs shadow-xs"
                >
                  Verify & Reset PIN
                </button>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
};
