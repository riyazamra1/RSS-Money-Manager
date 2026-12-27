import React, { useEffect, useState } from 'react';

const SPLASH_STORAGE_KEY = 'rss_mm_has_seen_splash';
const RETURNING_DURATION_MS = 120;
const NEW_USER_DURATION_MS = 450;

interface SplashScreenProps {
  onFinish: () => void;
}

export const SplashScreen: React.FC<SplashScreenProps> = ({ onFinish }) => {
  const [isNewUser] = useState<boolean>(() => {
    try {
      return localStorage.getItem(SPLASH_STORAGE_KEY) !== 'true';
    } catch {
      return false;
    }
  });
  const [progress, setProgress] = useState<number>(() => (isNewUser ? 0 : 100));
  const [fading, setFading] = useState<boolean>(false);

  useEffect(() => {
    const duration = isNewUser ? NEW_USER_DURATION_MS : RETURNING_DURATION_MS;
    const start = performance.now();
    let rafId = 0;
    let doneTimeout = 0;

    if (!isNewUser) {
      doneTimeout = window.setTimeout(() => {
        setFading(true);
        doneTimeout = window.setTimeout(onFinish, 100);
      }, duration);
      return () => {
        window.clearTimeout(doneTimeout);
      };
    }

    const tick = (now: number) => {
      const t = Math.min(1, (now - start) / duration);
      // Smooth ease-out curve for the progress bar
      const eased = 1 - Math.pow(1 - t, 1.8);
      setProgress(Math.round(eased * 100));
      if (t < 1) {
        rafId = requestAnimationFrame(tick);
      } else {
        try {
          localStorage.setItem(SPLASH_STORAGE_KEY, 'true');
        } catch {}
        setFading(true);
        doneTimeout = window.setTimeout(onFinish, 100);
      }
    };

    rafId = requestAnimationFrame(tick);
    return () => {
      cancelAnimationFrame(rafId);
      window.clearTimeout(doneTimeout);
    };
  }, [isNewUser, onFinish]);

  return (
    <div
      className={`fixed inset-0 z-[100] flex items-center justify-center bg-[#F1EDD9] transition-opacity duration-250 ${
        fading ? 'opacity-0 pointer-events-none' : 'opacity-100'
      }`}
      role="status"
      aria-label="Loading RSS Money Manager"
    >
      <div className="relative h-full w-full flex items-center justify-center">
        <img
          src="/assets/aistudio/26_Dec_2026_d04d83f6.png"
          alt="RSS Money Manager"
          className="h-full w-auto max-w-full object-contain select-none"
          draggable={false}
        />

        {/* Determinate progress bar positioned cleanly below the logo and tagline */}
        <div className="absolute left-0 right-0 top-[65%] flex flex-col items-center px-8">
          <div className="w-48 sm:w-56 h-1.5 rounded-full bg-[#DCD5B9] overflow-hidden">
            <div
              className="h-full rounded-full transition-[width] duration-75 ease-out"
              style={{
                width: `${progress}%`,
                background: 'linear-gradient(90deg, #0D5132 0%, #7B7B2B 55%, #D4A22A 100%)',
              }}
            />
          </div>
          {isNewUser && (
            <p className="mt-2.5 text-xs font-medium text-[#5D5947] tracking-wide">
              Preparing your workspace…
            </p>
          )}
        </div>

        <span className="absolute bottom-2.5 left-0 right-0 text-center text-[10px] tracking-wide text-[#6C6854]">
          Version 1.35 (Build 435)
        </span>
      </div>
    </div>
  );
};
