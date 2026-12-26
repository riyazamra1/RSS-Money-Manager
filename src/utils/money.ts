import { CurrencyInfo, WalletSplit, TransferCurrencyDetails } from '../types';

/**
 * Decimal-safe money arithmetic utilities using integer minor units (cents / cents).
 * Never uses floating point for persisted values or arithmetic calculations.
 */

export function formatMinorWithSymbol(minor: number, symbol: string): string {
  const sign = minor < 0 ? '-' : '';
  const abs = Math.abs(Math.round(minor));
  const major = Math.floor(abs / 100);
  const cents = abs % 100;
  const majorStr = major.toLocaleString('en-US');
  const centsStr = cents.toString().padStart(2, '0');
  return `${sign}${symbol} ${majorStr}.${centsStr}`;
}

export function formatMinor(minor: number, currency: CurrencyInfo): string {
  return formatMinorWithSymbol(minor, currency.symbol);
}

export function formatMajorOnly(minor: number, currency: CurrencyInfo): string {
  const sign = minor < 0 ? '-' : '';
  const abs = Math.abs(Math.round(minor));
  const major = Math.floor(abs / 100);
  return `${sign}${currency.symbol} ${major.toLocaleString('en-US')}`;
}

export function parseMinor(raw: string): number {
  if (!raw) return 0;
  const cleaned = raw.trim().replace(/,/g, '').replace(/[^0-9.-]/g, '');
  if (!cleaned) return 0;
  const num = parseFloat(cleaned);
  if (isNaN(num)) return 0;
  return Math.round(num * 100);
}

export function minorToDecimalString(minor: number): string {
  if (!minor) return '0.00';
  const major = minor / 100;
  return major.toFixed(2);
}

// Split Wallet Parsing & Calculation
export function parseExplicitSplits(walletSplitsJson: string): WalletSplit[] {
  if (!walletSplitsJson || walletSplitsJson.trim() === '' || walletSplitsJson === '[]') {
    return [];
  }
  try {
    const parsed = JSON.parse(walletSplitsJson);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .map((item: any) => ({
        wallet: String(item.wallet || '').trim(),
        amountMinor: Math.round(Number(item.amountMinor || 0)),
      }))
      .filter((s) => s.wallet.length > 0 && s.amountMinor > 0);
  } catch {
    return [];
  }
}

export function encodeSplits(splits: WalletSplit[]): string {
  const valid = splits.filter((s) => s.wallet.trim() && s.amountMinor > 0);
  if (valid.length <= 1) return '';
  return JSON.stringify(valid);
}

export function parseTransferCurrencyDetails(walletSplitsJson: string): TransferCurrencyDetails | null {
  if (!walletSplitsJson) return null;
  try {
    const obj = JSON.parse(walletSplitsJson);
    if (obj.kind === 'rss_transfer_currency_v1') {
      return obj as TransferCurrencyDetails;
    }
  } catch {}
  return null;
}

export function signedDeltaForWallet(
  type: string,
  targetWallet: string,
  totalMinor: number,
  walletField: string,
  walletSplitsJson: string
): number {
  const normTarget = targetWallet.trim().toLowerCase();

  if (type === 'Transfer') {
    const parts = walletField.split('→').map((p) => p.trim());
    if (parts.length === 2) {
      if (parts[0].toLowerCase() === normTarget) return -totalMinor;
      if (parts[1].toLowerCase() === normTarget) {
        const details = parseTransferCurrencyDetails(walletSplitsJson);
        return details ? details.targetAmountMinor : totalMinor;
      }
    }
    return 0;
  }

  const explicit = parseExplicitSplits(walletSplitsJson);
  let matchedAmt = 0;
  if (explicit.length > 0) {
    matchedAmt = explicit
      .filter((s) => s.wallet.toLowerCase() === normTarget)
      .reduce((acc, s) => acc + s.amountMinor, 0);
  } else if (walletField.trim().toLowerCase() === normTarget) {
    matchedAmt = totalMinor;
  }

  if (matchedAmt === 0) return 0;
  if (type === 'Income') return matchedAmt;
  if (type === 'Expense') return -matchedAmt;
  return 0;
}

export function amountShareForWallet(
  type: string,
  targetWallet: string,
  totalMinor: number,
  walletField: string,
  walletSplitsJson: string
): number {
  const normTarget = targetWallet.trim().toLowerCase();

  if (type === 'Transfer') {
    const parts = walletField.split('→').map((p) => p.trim());
    if (parts.length !== 2) return 0;
    if (parts[0].toLowerCase() === normTarget) return totalMinor;
    if (parts[1].toLowerCase() === normTarget) {
      const details = parseTransferCurrencyDetails(walletSplitsJson);
      return details ? details.targetAmountMinor : totalMinor;
    }
    return 0;
  }

  const explicit = parseExplicitSplits(walletSplitsJson);
  if (explicit.length > 0) {
    return explicit
      .filter((s) => s.wallet.toLowerCase() === normTarget)
      .reduce((acc, s) => acc + s.amountMinor, 0);
  }
  if (walletField.trim().toLowerCase() === normTarget) {
    return totalMinor;
  }
  return 0;
}

export function matchesWallet(
  type: string,
  targetWallet: string,
  walletField: string,
  walletSplitsJson: string
): boolean {
  const normTarget = targetWallet.trim().toLowerCase();
  if (type === 'Transfer') {
    const parts = walletField.split('→').map((p) => p.trim().toLowerCase());
    return parts.includes(normTarget);
  }
  const explicit = parseExplicitSplits(walletSplitsJson);
  if (explicit.length > 0) {
    return explicit.some((s) => s.wallet.toLowerCase() === normTarget);
  }
  return walletField.trim().toLowerCase() === normTarget;
}

// --- Performance caches to eliminate repeated JSON.parse & Intl allocations ---

const MAX_JSON_CACHE = 4000;
const splitsCache = new Map<string, WalletSplit[]>();
const itemsCountCache = new Map<string, number>();
const itemNamesCache = new Map<string, string[]>();

function trimCache<V>(cache: Map<string, V>): void {
  if (cache.size > MAX_JSON_CACHE) {
    cache.clear();
  }
}

export function parseExplicitSplitsCached(walletSplitsJson: string): WalletSplit[] {
  if (!walletSplitsJson || walletSplitsJson === '[]') return [];
  const cached = splitsCache.get(walletSplitsJson);
  if (cached) return cached;
  const parsed = parseExplicitSplits(walletSplitsJson);
  trimCache(splitsCache);
  splitsCache.set(walletSplitsJson, parsed);
  return parsed;
}

export function parseItemsCountCached(itemsJson: string): number {
  if (!itemsJson || itemsJson === '[]') return 0;
  const cached = itemsCountCache.get(itemsJson);
  if (cached !== undefined) return cached;
  let count = 0;
  try {
    const parsed = JSON.parse(itemsJson);
    count = Array.isArray(parsed) ? parsed.length : 0;
  } catch {
    count = 0;
  }
  trimCache(itemsCountCache);
  itemsCountCache.set(itemsJson, count);
  return count;
}

export function parseItemNamesLowerCached(itemsJson: string): string[] {
  if (!itemsJson || itemsJson === '[]') return [];
  const cached = itemNamesCache.get(itemsJson);
  if (cached) return cached;
  let names: string[] = [];
  try {
    const parsed = JSON.parse(itemsJson);
    if (Array.isArray(parsed)) {
      names = parsed
        .filter((item: any) => item && typeof item.name === 'string')
        .map((item: any) => item.name.toLowerCase());
    }
  } catch {
    names = [];
  }
  trimCache(itemNamesCache);
  itemNamesCache.set(itemsJson, names);
  return names;
}

const shortDateFormatter = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
});

const fullDateFormatter = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
});

const groupDateCurrentYearFormatter = new Intl.DateTimeFormat('en-US', {
  weekday: 'short',
  month: 'short',
  day: 'numeric',
});

const groupDateOtherYearFormatter = new Intl.DateTimeFormat('en-US', {
  weekday: 'short',
  month: 'short',
  day: 'numeric',
  year: 'numeric',
});

export function formatShortDate(timestamp: number): string {
  return shortDateFormatter.format(timestamp);
}

export function formatFullDate(timestamp: number): string {
  return fullDateFormatter.format(timestamp);
}

export function formatGroupDate(timestamp: number, currentYear: number): string {
  const d = new Date(timestamp);
  return d.getFullYear() !== currentYear
    ? groupDateOtherYearFormatter.format(d)
    : groupDateCurrentYearFormatter.format(d);
}

/** Formats minor units with comma grouping and 2 decimals without currency symbol (e.g., 9,560.00). */
export function formatMinorPlain(minor: number): string {
  const abs = Math.abs(Math.round(minor));
  const major = Math.floor(abs / 100);
  const cents = abs % 100;
  return `${major.toLocaleString('en-US')}.${cents.toString().padStart(2, '0')}`;
}

/** Formats a timestamp as uppercase DD MMM YYYY (e.g., 24 DEC 2026). */
export function formatUpperDate(timestamp: number): string {
  const d = new Date(timestamp);
  const day = d.getDate().toString().padStart(2, '0');
  const month = d.toLocaleString('en-US', { month: 'short' }).toUpperCase();
  const year = d.getFullYear();
  return `${day} ${month} ${year}`;
}
