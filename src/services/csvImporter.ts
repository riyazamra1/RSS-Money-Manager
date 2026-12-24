import { Transaction, Wallet, Category } from '../types';
import { parseMinor } from '../utils/money';
import { AppStorage } from './storage';

export interface ParsedCsvTx {
  type: 'Expense' | 'Income' | 'Transfer';
  totalMinor: number;
  unitMinor: number;
  count: number;
  description: string;
  category: string;
  parentCategory: string;
  wallet: string;
  toWallet: string;
  memo: string;
  recurring: boolean;
  timestampMillis: number;
  currencyCode: string;
}

export interface CsvPreviewResult {
  isValid: boolean;
  message: string;
  transactions: ParsedCsvTx[];
  detectedWallets: Set<string>;
  detectedCategories: Set<string>;
  skippedRows: number;
  delimiter: string;
}

export function detectDelimiter(text: string): string {
  const candidates = [',', ';', '\t', '|'];
  const firstLine = text.split('\n')[0] || '';
  let best = ',';
  let maxCount = -1;
  for (const c of candidates) {
    const count = firstLine.split(c).length;
    if (count > maxCount) {
      maxCount = count;
      best = c;
    }
  }
  return best;
}

function parseCsvRows(content: string, delimiter: string): string[][] {
  const rows: string[][] = [];
  let currentRow: string[] = [];
  let field = '';
  let inQuotes = false;
  let i = 0;

  while (i < content.length) {
    const c = content[i];
    if (inQuotes) {
      if (c === '"') {
        if (i + 1 < content.length && content[i + 1] === '"') {
          field += '"';
          i++;
        } else {
          inQuotes = false;
        }
      } else {
        field += c;
      }
    } else {
      if (c === '"') {
        inQuotes = true;
      } else if (c === delimiter) {
        currentRow.push(field.trim());
        field = '';
      } else if (c === '\n' || c === '\r') {
        if (c === '\r' && i + 1 < content.length && content[i + 1] === '\n') {
          i++;
        }
        currentRow.push(field.trim());
        field = '';
        if (currentRow.some((f) => f.length > 0)) {
          rows.push(currentRow);
        }
        currentRow = [];
      } else {
        field += c;
      }
    }
    i++;
  }

  if (field.length > 0 || currentRow.length > 0) {
    currentRow.push(field.trim());
    if (currentRow.some((f) => f.length > 0)) {
      rows.push(currentRow);
    }
  }

  return rows;
}

function parseDate(raw: string): number | null {
  const clean = raw.trim();
  if (!clean) return null;
  const num = Number(clean);
  if (!isNaN(num) && num > 1000000) {
    return num < 10000000000 ? num * 1000 : num;
  }
  const d = new Date(clean);
  if (!isNaN(d.getTime())) {
    return d.getTime();
  }
  // Try YYYY-MM-DD
  const parts = clean.split(/[-/]/);
  if (parts.length === 3) {
    const y = parseInt(parts[0], 10);
    const m = parseInt(parts[1], 10) - 1;
    const day = parseInt(parts[2], 10);
    if (!isNaN(y) && !isNaN(m) && !isNaN(day)) {
      return new Date(y, m, day).getTime();
    }
  }
  return null;
}

export function parseCsvContent(rawContent: string): CsvPreviewResult {
  const cleaned = rawContent.replace(/^\uFEFF/, '').trim();
  if (!cleaned) {
    return {
      isValid: false,
      message: 'Selected file is empty.',
      transactions: [],
      detectedWallets: new Set(),
      detectedCategories: new Set(),
      skippedRows: 0,
      delimiter: ',',
    };
  }

  const delimiter = detectDelimiter(cleaned);
  let rows: string[][];
  try {
    rows = parseCsvRows(cleaned, delimiter);
  } catch (err: any) {
    return {
      isValid: false,
      message: `CSV parsing error: ${err.message || 'invalid format'}.`,
      transactions: [],
      detectedWallets: new Set(),
      detectedCategories: new Set(),
      skippedRows: 0,
      delimiter,
    };
  }

  if (rows.length < 2) {
    return {
      isValid: false,
      message: 'CSV file must contain a header row and at least one transaction row.',
      transactions: [],
      detectedWallets: new Set(),
      detectedCategories: new Set(),
      skippedRows: 0,
      delimiter,
    };
  }

  const headerRow = rows[0].map((h) => h.toLowerCase().replace(/[^a-z0-9]/g, ''));
  const dateIdx = headerRow.findIndex((h) => h.includes('date') || h.includes('time') || h === 'created');
  const typeIdx = headerRow.findIndex((h) => h.includes('type') || h === 'kind');
  const amountIdx = headerRow.findIndex(
    (h) => h.includes('total') || h.includes('amount') || h.includes('price') || h.includes('unit')
  );
  const descIdx = headerRow.findIndex(
    (h) => h.includes('desc') || h.includes('title') || h.includes('name') || h.includes('payee')
  );
  const catIdx = headerRow.findIndex((h) => h.includes('cat') || h.includes('group'));
  const subCatIdx = headerRow.findIndex((h) => h.includes('subcat') || h.includes('child'));
  const walletIdx = headerRow.findIndex((h) => h.includes('wallet') || h.includes('account'));
  const toWalletIdx = headerRow.findIndex((h) => h.includes('towallet') || h.includes('toaccount'));
  const memoIdx = headerRow.findIndex((h) => h.includes('memo') || h.includes('note') || h.includes('remark'));
  const countIdx = headerRow.findIndex((h) => h.includes('count') || h.includes('qty'));
  const currencyIdx = headerRow.findIndex((h) => h.includes('curr'));

  if (dateIdx < 0 || amountIdx < 0) {
    return {
      isValid: false,
      message: 'Could not find recognizable Date and Amount columns in the CSV header.',
      transactions: [],
      detectedWallets: new Set(),
      detectedCategories: new Set(),
      skippedRows: 0,
      delimiter,
    };
  }

  const transactions: ParsedCsvTx[] = [];
  const detectedWallets = new Set<string>();
  const detectedCategories = new Set<string>();
  let skippedRows = 0;

  for (let i = 1; i < rows.length; i++) {
    const row = rows[i];
    const rawDate = row[dateIdx] || '';
    const rawAmount = row[amountIdx] || '';
    const dateTs = parseDate(rawDate);
    const amountMinor = parseMinor(rawAmount);

    if (!dateTs || amountMinor <= 0) {
      skippedRows++;
      continue;
    }

    const rawType = (typeIdx >= 0 ? row[typeIdx] : '').toLowerCase();
    let type: 'Expense' | 'Income' | 'Transfer' = 'Expense';
    if (rawType.includes('transfer') || rawType.includes('trans')) {
      type = 'Transfer';
    } else if (rawType.includes('income') || rawType.includes('inc') || rawType.includes('credit') || rawType === '+') {
      type = 'Income';
    }

    const parentCat = (catIdx >= 0 ? row[catIdx] : '').trim();
    const subCat = (subCatIdx >= 0 ? row[subCatIdx] : '').trim();
    const category = subCat || parentCat || (type === 'Transfer' ? 'Transfer' : 'Other');

    let wallet = (walletIdx >= 0 ? row[walletIdx] : '').trim() || 'Cash';
    let toWallet = (toWalletIdx >= 0 ? row[toWalletIdx] : '').trim();

    if (type === 'Transfer' && !toWallet && wallet.includes('→')) {
      const parts = wallet.split('→').map((p) => p.trim());
      wallet = parts[0];
      toWallet = parts[1];
    }

    const desc = (descIdx >= 0 ? row[descIdx] : '').trim() || category;
    const memo = (memoIdx >= 0 ? row[memoIdx] : '').trim();
    const count = (countIdx >= 0 ? parseInt(row[countIdx], 10) : 1) || 1;
    const curr = (currencyIdx >= 0 ? row[currencyIdx] : '').trim().toUpperCase() || 'LKR';

    transactions.push({
      type,
      totalMinor: amountMinor,
      unitMinor: Math.round(amountMinor / count),
      count,
      description: desc,
      category,
      parentCategory: subCat ? parentCat : '',
      wallet,
      toWallet,
      memo,
      recurring: false,
      timestampMillis: dateTs,
      currencyCode: curr,
    });

    if (wallet) detectedWallets.add(wallet);
    if (toWallet) detectedWallets.add(toWallet);
    if (category && type !== 'Transfer') detectedCategories.add(category);
  }

  const expCount = transactions.filter((t) => t.type === 'Expense').length;
  const incCount = transactions.filter((t) => t.type === 'Income').length;
  const trCount = transactions.filter((t) => t.type === 'Transfer').length;

  return {
    isValid: transactions.length > 0,
    message: `Ready to restore ${transactions.length} transactions (${expCount} expense, ${incCount} income, ${trCount} transfer) across ${detectedWallets.size} wallets and ${detectedCategories.size} categories.`,
    transactions,
    detectedWallets,
    detectedCategories,
    skippedRows,
    delimiter,
  };
}

export function applyCsvImport(
  preview: CsvPreviewResult,
  replaceExisting: boolean,
  existingWallets: Wallet[],
  existingCategories: Category[],
  existingTransactions: Transaction[]
): {
  newTransactions: Transaction[];
  newWallets: Wallet[];
  newCategories: Category[];
  addedWalletsCount: number;
  addedCategoriesCount: number;
} {
  // Ensure wallets exist
  const wallets = replaceExisting ? [] : [...existingWallets];
  let addedWalletsCount = 0;

  preview.detectedWallets.forEach((wName) => {
    const clean = wName.trim();
    if (!clean) return;
    const exists = wallets.some((w) => w.name.toLowerCase() === clean.toLowerCase());
    if (!exists) {
      wallets.push({
        id: 'w_' + Math.random().toString(36).substring(2, 9),
        name: clean,
        type: clean.toLowerCase().includes('bank') ? 'Bank' : 'Cash',
        openingMinor: 0,
        icon: clean.toLowerCase().includes('bank') ? '🏦' : '💵',
        color: clean.toLowerCase().includes('bank') ? '#03A9F4' : '#FF5722',
        currencyCode: 'LKR',
      });
      addedWalletsCount++;
    }
  });

  // Ensure categories exist
  const categories = replaceExisting ? [] : [...existingCategories];
  let addedCategoriesCount = 0;

  preview.transactions.forEach((tx) => {
    if (tx.type === 'Transfer') return;
    const clean = tx.category.trim();
    if (!clean) return;
    const exists = categories.some((c) => c.name.toLowerCase() === clean.toLowerCase());
    if (!exists) {
      categories.push({
        id: 'c_' + Math.random().toString(36).substring(2, 9),
        name: clean,
        type: tx.type === 'Income' ? 'Income' : 'Expense',
        emoji: '🏷️',
        accentColor: '#3B82F6',
        softBgColor: '#DBEAFE',
        parentName: tx.parentCategory || undefined,
      });
      addedCategoriesCount++;
    }
  });

  // Map to Transaction objects
  const importedTxs: Transaction[] = preview.transactions.map((p, idx) => ({
    id: 'tx_csv_' + Date.now() + '_' + idx,
    amount: p.totalMinor,
    description: p.description,
    category: p.type === 'Transfer' ? 'Transfer' : p.category,
    date: p.timestampMillis,
    type: p.type,
    count: p.count,
    unitMinor: p.unitMinor,
    wallet: p.type === 'Transfer' && p.toWallet ? `${p.wallet} → ${p.toWallet}` : p.wallet,
    memo: p.memo,
    recurring: p.recurring,
    itemsJson: '[]',
    walletSplitsJson: '',
    photoPath: '',
    currencyCode: p.currencyCode,
    lkrAmountMinor: p.totalMinor,
    exchangeRateToLkrScaled: 100000000,
  }));

  const newTransactions = replaceExisting ? importedTxs : [...importedTxs, ...existingTransactions];

  // Save to AppStorage
  AppStorage.saveTransactions(newTransactions);
  AppStorage.saveWallets(wallets);
  AppStorage.saveCategories(categories);

  return {
    newTransactions,
    newWallets: wallets,
    newCategories: categories,
    addedWalletsCount,
    addedCategoriesCount,
  };
}
