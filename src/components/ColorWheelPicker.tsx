import React, { useRef, useEffect, useState, useCallback } from 'react';
import { isValidHex } from '../services/themeService';

interface ColorWheelPickerProps {
  label: string;
  value: string;
  onChange: (hex: string) => void;
}

interface HSV {
  h: number; // 0..360
  s: number; // 0..1
  v: number; // 0..1
}

function hexToRgb(hex: string): { r: number; g: number; b: number } {
  const clean = hex.replace('#', '');
  const normalized = clean.length === 6 ? clean : 'F59E0B';
  return {
    r: parseInt(normalized.slice(0, 2), 16),
    g: parseInt(normalized.slice(2, 4), 16),
    b: parseInt(normalized.slice(4, 6), 16),
  };
}

function rgbToHex(r: number, g: number, b: number): string {
  const clamp = (n: number) => Math.max(0, Math.min(255, Math.round(n)));
  return (
    '#' +
    [clamp(r), clamp(g), clamp(b)]
      .map((x) => x.toString(16).padStart(2, '0'))
      .join('')
      .toUpperCase()
  );
}

function rgbToHsv(r: number, g: number, b: number): HSV {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;
  let h = 0;
  const s = max === 0 ? 0 : d / max;
  const v = max;

  if (d !== 0) {
    if (max === rn) h = ((gn - bn) / d + (gn < bn ? 6 : 0)) * 60;
    else if (max === gn) h = ((bn - rn) / d + 2) * 60;
    else h = ((rn - gn) / d + 4) * 60;
  }
  return { h, s, v };
}

function hsvToRgb(h: number, s: number, v: number): { r: number; g: number; b: number } {
  const c = v * s;
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = v - c;
  let rn = 0;
  let gn = 0;
  let bn = 0;

  if (h < 60) [rn, gn, bn] = [c, x, 0];
  else if (h < 120) [rn, gn, bn] = [x, c, 0];
  else if (h < 180) [rn, gn, bn] = [0, c, x];
  else if (h < 240) [rn, gn, bn] = [0, x, c];
  else if (h < 300) [rn, gn, bn] = [x, 0, c];
  else [rn, gn, bn] = [c, 0, x];

  return {
    r: (rn + m) * 255,
    g: (gn + m) * 255,
    b: (bn + m) * 255,
  };
}

function hexToHsv(hex: string): HSV {
  const { r, g, b } = hexToRgb(hex);
  return rgbToHsv(r, g, b);
}

function hsvToHex(hsv: HSV): string {
  const { r, g, b } = hsvToRgb(hsv.h, hsv.s, hsv.v);
  return rgbToHex(r, g, b);
}

const WHEEL_SIZE = 180;
const RADIUS = WHEEL_SIZE / 2;

export const ColorWheelPicker: React.FC<ColorWheelPickerProps> = React.memo(({
  label,
  value,
  onChange,
}) => {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const draggingRef = useRef(false);
  const [hsv, setHsv] = useState<HSV>(() => hexToHsv(value));
  const hsvRef = useRef<HSV>(hsv);
  hsvRef.current = hsv;
  const [hexDraft, setHexDraft] = useState<string>(value.toUpperCase());
  const [hexError, setHexError] = useState<string>('');

  // Keep synced when external value changes (e.g., switching color target or preset)
  useEffect(() => {
    const upper = value.toUpperCase();
    if (isValidHex(upper) && upper !== hsvToHex(hsv)) {
      const next = hexToHsv(upper);
      setHsv(next);
      hsvRef.current = next;
    }
    setHexDraft(upper);
    setHexError('');
  }, [value]); // eslint-disable-line react-hooks/exhaustive-deps

  // Draw HSV color wheel whenever brightness/value changes
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const imageData = ctx.createImageData(WHEEL_SIZE, WHEEL_SIZE);
    const data = imageData.data;

    for (let y = 0; y < WHEEL_SIZE; y++) {
      for (let x = 0; x < WHEEL_SIZE; x++) {
        const dx = x - RADIUS;
        const dy = y - RADIUS;
        const dist = Math.sqrt(dx * dx + dy * dy);
        const idx = (y * WHEEL_SIZE + x) * 4;

        if (dist <= RADIUS) {
          let angle = (Math.atan2(dy, dx) * 180) / Math.PI;
          if (angle < 0) angle += 360;
          const sat = Math.min(1, dist / RADIUS);
          const { r, g, b } = hsvToRgb(angle, sat, hsv.v);
          data[idx] = Math.round(r);
          data[idx + 1] = Math.round(g);
          data[idx + 2] = Math.round(b);
          data[idx + 3] = 255;
        } else {
          data[idx + 3] = 0;
        }
      }
    }

    ctx.putImageData(imageData, 0, 0);
  }, [hsv.v]);

  const updateFromPointer = useCallback(
    (clientX: number, clientY: number) => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const rect = canvas.getBoundingClientRect();
      const scaleX = WHEEL_SIZE / rect.width;
      const scaleY = WHEEL_SIZE / rect.height;
      const x = (clientX - rect.left) * scaleX - RADIUS;
      const y = (clientY - rect.top) * scaleY - RADIUS;
      const dist = Math.min(RADIUS, Math.sqrt(x * x + y * y));
      let angle = (Math.atan2(y, x) * 180) / Math.PI;
      if (angle < 0) angle += 360;
      const sat = dist / RADIUS;

      const next = { h: angle, s: sat, v: hsvRef.current.v };
      const hex = hsvToHex(next);
      hsvRef.current = next;
      setHsv(next);
      setHexDraft(hex);
      setHexError('');
      onChange(hex);
    },
    [onChange]
  );

  const handlePointerDown = (e: React.PointerEvent<HTMLCanvasElement>) => {
    draggingRef.current = true;
    e.currentTarget.setPointerCapture(e.pointerId);
    updateFromPointer(e.clientX, e.clientY);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!draggingRef.current) return;
    updateFromPointer(e.clientX, e.clientY);
  };

  const handlePointerUp = (e: React.PointerEvent<HTMLCanvasElement>) => {
    draggingRef.current = false;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
  };

  const handleBrightnessChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const newV = Number(e.target.value) / 100;
    const next = { ...hsvRef.current, v: newV };
    const hex = hsvToHex(next);
    hsvRef.current = next;
    setHsv(next);
    setHexDraft(hex);
    setHexError('');
    onChange(hex);
  };

  const handleHexInputChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const raw = e.target.value;
    setHexDraft(raw);
    const normalized = raw.trim().startsWith('#') ? raw.trim() : `#${raw.trim()}`;
    if (isValidHex(normalized)) {
      const upper = normalized.toUpperCase();
      setHexError('');
      setHsv(hexToHsv(upper));
      onChange(upper);
    } else {
      setHexError('Use 6-digit HEX (e.g. #F59E0B)');
    }
  };

  // Indicator marker position
  const rad = (hsv.h * Math.PI) / 180;
  const markerX = RADIUS + Math.cos(rad) * hsv.s * RADIUS;
  const markerY = RADIUS + Math.sin(rad) * hsv.s * RADIUS;
  const markerLeftPct = (markerX / WHEEL_SIZE) * 100;
  const markerTopPct = (markerY / WHEEL_SIZE) * 100;

  return (
    <div
      data-no-swipe="true"
      className="flex flex-col sm:flex-row items-center gap-4 bg-slate-50 dark:bg-slate-800/50 p-3.5 rounded-xl border border-slate-200 dark:border-slate-700/70"
    >
      {/* Interactive Touch-Friendly Circular Wheel */}
      <div className="relative w-[164px] h-[164px] shrink-0 select-none">
        <canvas
          ref={canvasRef}
          width={WHEEL_SIZE}
          height={WHEEL_SIZE}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
          onPointerCancel={handlePointerUp}
          className="w-full h-full rounded-full cursor-crosshair touch-none shadow-inner ring-1 ring-slate-300/60 dark:ring-slate-600/60"
        />
        {/* Active Marker Dot */}
        <div
          className="pointer-events-none absolute w-4 h-4 rounded-full border-2 border-white shadow-md -translate-x-1/2 -translate-y-1/2"
          style={{
            left: `${markerLeftPct}%`,
            top: `${markerTopPct}%`,
            backgroundColor: hsvToHex(hsv),
          }}
        />
      </div>

      {/* Controls: Swatch, Brightness Slider, Manual HEX Input */}
      <div className="flex-1 w-full space-y-3 text-xs">
        <div className="flex items-center justify-between gap-2">
          <div>
            <div className="font-bold text-slate-800 dark:text-slate-100">{label}</div>
            <div className="text-[11px] text-slate-400">
              Drag wheel for hue &amp; saturation
            </div>
          </div>
          <div
            className="w-9 h-9 rounded-xl border border-slate-300 dark:border-slate-600 shadow-xs shrink-0"
            style={{ backgroundColor: value }}
            title={value}
          />
        </div>

        {/* Brightness / Value Slider */}
        <div className="space-y-1">
          <div className="flex items-center justify-between text-[11px] font-semibold text-slate-600 dark:text-slate-300">
            <span>Brightness</span>
            <span className="tabular-nums">{Math.round(hsv.v * 100)}%</span>
          </div>
          <input
            type="range"
            role="slider"
            min={5}
            max={100}
            value={Math.round(hsv.v * 100)}
            onChange={handleBrightnessChange}
            className="w-full h-2 bg-slate-200 dark:bg-slate-700 rounded-lg appearance-none cursor-pointer accent-amber-500 touch-none"
          />
        </div>

        {/* Manual HEX Entry */}
        <div className="space-y-1">
          <label className="block text-[11px] font-semibold text-slate-600 dark:text-slate-300">
            HEX Color Code
          </label>
          <div className="flex items-center gap-2">
            <input
              type="text"
              value={hexDraft}
              onChange={handleHexInputChange}
              maxLength={7}
              placeholder="#F59E0B"
              className={`w-28 px-2.5 py-1.5 rounded-lg border bg-white dark:bg-slate-900 font-mono text-xs font-bold text-slate-900 dark:text-slate-100 focus:outline-hidden focus:ring-2 focus:ring-amber-400 ${
                hexError
                  ? 'border-rose-400'
                  : 'border-slate-200 dark:border-slate-700'
              }`}
            />
            <span className="text-[11px] text-slate-400">
              {Math.round(hsv.h)}° · {Math.round(hsv.s * 100)}% sat
            </span>
          </div>
          {hexError && (
            <div className="text-[10px] font-medium text-rose-500">{hexError}</div>
          )}
        </div>
      </div>
    </div>
  );
});

ColorWheelPicker.displayName = 'ColorWheelPicker';
