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
