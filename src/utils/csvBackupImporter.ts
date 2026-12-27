import { Category, Transaction, Wallet } from '../types';

export type CsvBackupKind = 'transactions' | 'categories' | 'wallets' | 'unknown';

export interface ParsedCsvCategory {
  name: string;
  type: 'Expense' | 'Income';
}

export interface ParsedCsvWallet {
  name: string;
  currencyCode: string;
}

export interface CsvImportPreview {
  isValid: boolean;
  message: string;
  transactions: Transaction[];
  detectedWallets: string[];
  detectedCategories: string[];
  categoryDefinitions: ParsedCsvCategory[];
  walletDefinitions: ParsedCsvWallet[];
  skippedRows: number;
}

function normalizeHeader(raw: string): string {
  return raw.trim().toLowerCase().replace(/[^a-z0-9]/g, '');
}

function detectDelimiter(text: string): string {
  const candidates = [',', ';', '\t', '|'];
  let firstRecord = '';
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (c === '"') {
      if (quoted && i + 1 < text.length && text[i + 1] === '"') {
        i++;
      } else {
        quoted = !quoted;
      }
    }
    if ((c === '\n' || c === '\r') && !quoted) break;
    firstRecord += c;
  }

  let bestDelim = ',';
  let bestCount = 0;
  for (const d of candidates) {
    let inQuotes = false;
    let count = 0;
    for (let i = 0; i < firstRecord.length; i++) {
      const ch = firstRecord[i];
      if (ch === '"') {
        if (inQuotes && i + 1 < firstRecord.length && firstRecord[i + 1] === '"') {
          i++;
        } else {
          inQuotes = !inQuotes;
        }
      } else if (ch === d && !inQuotes) {
        count++;
      }
    }
    if (count > bestCount) {
      bestCount = count;
      bestDelim = d;
    }
  }
  return bestDelim;
}

function parseCsvRows(content: string, delimiter: string): string[][] {
  const rows: string[][] = [];
  let currentRow: string[] = [];
  let field = '';
  let inQuotes = false;
  let quoteClosed = false;

  const finishField = () => {
    currentRow.push(field);
    field = '';
    quoteClosed = false;
  };

  const finishRow = () => {
    finishField();
    rows.push(currentRow);
    currentRow = [];
  };

  for (let i = 0; i < content.length; i++) {
    const c = content[i];
    if (inQuotes) {
      if (c === '"') {
        if (i + 1 < content.length && content[i + 1] === '"') {
          field += '"';
          i++;
        } else {
          inQuotes = false;
          quoteClosed = true;
        }
      } else {
        field += c;
      }
    } else if (quoteClosed && c === delimiter) {
      finishField();
    } else if (quoteClosed && c === '\n') {
      finishRow();
    } else if (quoteClosed && /\s/.test(c)) {
      // ignore trailing whitespace after closing quote
    } else if (quoteClosed) {
      throw new Error(`Unexpected character '${c}' after a closing quote at position ${i + 1}.`);
    } else if (c === '"' && field.length === 0) {
      inQuotes = true;
    } else if (c === '"') {
      throw new Error(`Unexpected quote inside an unquoted field at position ${i + 1}.`);
    } else if (c === delimiter) {
      finishField();
    } else if (c === '\n') {
      finishRow();
    } else {
      field += c;
    }
  }

  if (inQuotes) {
    throw new Error('A quoted field in the CSV was never closed.');
  }
  if (field.length > 0 || currentRow.length > 0 || quoteClosed) {
    finishRow();
  }
  return rows;
}

function stripLeadingBannerRows(rows: string[][]): string[][] {
  let start = 0;
  while (
    rows.length - start >= 3 &&
    rows[start].filter((cell) => cell.trim().length > 0).length === 1 &&
    rows[start + 1].length >= 3
  ) {
    start++;
  }
  return start > 0 ? rows.slice(start) : rows;
}

function cleanCsvText(raw: string): string {
  return raw.replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n').trim();
}

export function isJsonLikeFile(fileName: string, rawContent: string): boolean {
  const lower = fileName.toLowerCase();
  if (lower.endsWith('.rmm') || lower.endsWith('.json')) return true;
  const trimmed = rawContent.replace(/^\uFEFF/, '').trimStart();
  return trimmed.startsWith('{') || trimmed.startsWith('[');
}

export function classifyCsvKind(rawContent: string): CsvBackupKind {
  const cleaned = cleanCsvText(rawContent);
  if (!cleaned) return 'unknown';

  const delimiter = detectDelimiter(cleaned);
  let headerRow: string[] = [];
  try {
    const rows = stripLeadingBannerRows(
      parseCsvRows(cleaned, delimiter).filter((r) => r.some((cell) => cell.trim().length > 0))
    );
    headerRow = rows[0] || [];
  } catch {
    const firstLine = cleaned.split('\n').find((line) => line.trim().length > 0) || '';
    headerRow = firstLine.replace(/"/g, '').split(/[,;\t|]/);
  }

  const normalized = new Set(headerRow.map(normalizeHeader).filter(Boolean));
  const dateAliases = [
    'date', 'datetime', 'timestamp', 'createdat', 'created',
    'transactiondate', 'txdate', 'entrydate', 'recorddate',
    'createddate', 'bookingdate', 'valuedate', 'day',
  ];
  const typeAliases = ['type', 'transactiontype', 'txtype', 'incomeexpense', 'kind', 'mode', 'categorytype'];
  const amountAliases = [
    'amount', 'total', 'totalamount', 'totalminor', 'unitamount',
    'unitprice', 'value', 'price', 'sum', 'money', 'cost', 'debit', 'credit',
  ];
  const categoryAliases = ['category', 'categoryname', 'cat', 'group'];
  const walletAliases = ['wallet', 'walletname', 'account', 'accountname'];
  const currencyAliases = ['currency', 'currencycode'];
  const balanceAliases = ['balance', 'openingbalance', 'initialbalance', 'total', 'income', 'expense'];

  const hasDate = dateAliases.some((a) => normalized.has(a));
  const hasType = typeAliases.some((a) => normalized.has(a));
  const hasAmount = amountAliases.some((a) => normalized.has(a));
  const hasCategory = categoryAliases.some((a) => normalized.has(a));
  const hasWallet = walletAliases.some((a) => normalized.has(a));
  const hasCurrency = currencyAliases.some((a) => normalized.has(a));
  const hasBalance = balanceAliases.some((a) => normalized.has(a));

  if (hasDate && (hasAmount || (hasType && hasCategory))) return 'transactions';
  if (!hasDate && hasCategory && (hasType || hasBalance)) return 'categories';
  if (!hasDate && hasWallet && (hasCurrency || hasBalance)) return 'wallets';
  return 'unknown';
}

function parseSignedMinor(raw: string): number {
  const trimmed = raw.trim();
  if (!trimmed) return 0;
  const negative = trimmed.startsWith('-') || (trimmed.startsWith('(') && trimmed.endsWith(')'));
  const cleaned = trimmed.replace(/[^0-9.]/g, '');
  if (!cleaned) return 0;
  const parts = cleaned.split('.');
  const intPart = parts[0] || '0';
  const fracRaw = (parts[1] || '').padEnd(3, '0');
  const centsBase = parseInt(intPart, 10) * 100 + parseInt(fracRaw.slice(0, 2), 10);
  const thirdDigit = parseInt(fracRaw[2] || '0', 10);
  const absMinor = Number.isFinite(centsBase) ? centsBase + (thirdDigit >= 5 ? 1 : 0) : 0;
  return negative ? -absMinor : absMinor;
}

function parseFlexibleDate(raw: string): number | null {
  const clean = raw.trim();
  if (!clean) return null;

  if (/^\d{10,13}$/.test(clean)) {
    const num = Number(clean);
    return num < 10_000_000_000 ? num * 1000 : num;
  }

  // yyyy-MM-dd[ T]HH:mm[:ss]
  const isoMatch = clean.match(/^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$/);
  if (isoMatch) {
    const [, y, m, d, hh = '0', mm = '0', ss = '0'] = isoMatch;
    const dt = new Date(Number(y), Number(m) - 1, Number(d), Number(hh), Number(mm), Number(ss));
    if (!Number.isNaN(dt.getTime())) return dt.getTime();
  }

  // M/d/yyyy[, ]h:mm[:ss] AM/PM
  const usAmPm = clean.match(/^(\d{1,2})[/-](\d{1,2})[/-](\d{4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(AM|PM)$/i);
  if (usAmPm) {
    const [, p1, p2, y, hhRaw, mm, ss = '0', ampm] = usAmPm;
    let month = Number(p1);
    let day = Number(p2);
    if (month > 12 && day <= 12) {
      [month, day] = [day, month];
    }
    let hh = Number(hhRaw) % 12;
    if (ampm.toUpperCase() === 'PM') hh += 12;
    const dt = new Date(Number(y), month - 1, day, hh, Number(mm), Number(ss));
    if (!Number.isNaN(dt.getTime())) return dt.getTime();
  }

  // dd/MM/yyyy or MM/dd/yyyy [HH:mm[:ss]]
  const slashMatch = clean.match(/^(\d{1,2})[/-](\d{1,2})[/-](\d{4})(?:[ T]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?$/);
  if (slashMatch) {
    const [, p1, p2, y, hh = '0', mm = '0', ss = '0'] = slashMatch;
    let a = Number(p1);
    let b = Number(p2);
    // Prefer dd/MM/yyyy if first part > 12, otherwise MM/dd/yyyy if second > 12
    const month = a > 12 ? b : b > 12 ? a : b;
    const day = a > 12 ? a : b > 12 ? b : a;
    const dt = new Date(Number(y), month - 1, day, Number(hh), Number(mm), Number(ss));
    if (!Number.isNaN(dt.getTime())) return dt.getTime();
  }

  const parsed = Date.parse(clean);
  return Number.isNaN(parsed) ? null : parsed;
}

function findHeaderIndex(headers: string[], aliases: string[]): number {
  const normalized = headers.map((h) => h.trim().toLowerCase().replace(/[_/-]/g, ' ').replace(/\s+/g, ' '));
  for (const alias of aliases) {
    const idx = normalized.indexOf(alias);
    if (idx >= 0) return idx;
  }
  return -1;
}

function findHeaderIndexCompact(headers: string[], aliases: string[]): number {
  const normalized = headers.map(normalizeHeader);
  for (const alias of aliases) {
    const idx = normalized.indexOf(normalizeHeader(alias));
    if (idx >= 0) return idx;
  }
  return -1;
}

export function parseTransactionCsv(rawContent: string, defaultCurrencyCode = 'LKR'): CsvImportPreview {
  const cleaned = cleanCsvText(rawContent);
  if (!cleaned) {
    return {
      isValid: false,
      message: 'Selected CSV file is empty.',
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const delimiter = detectDelimiter(cleaned);
  let rawRows: string[][];
  try {
    rawRows = parseCsvRows(cleaned, delimiter).filter((r) => r.some((cell) => cell.trim().length > 0));
  } catch (err: any) {
    return {
      isValid: false,
      message: `CSV format error: ${err?.message || 'invalid quoting'}. Nothing was restored.`,
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const rows = stripLeadingBannerRows(rawRows);
  if (rows.length < 2) {
    return {
      isValid: false,
      message: 'CSV file must contain a header row and at least one transaction row.',
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const headerRow = rows[0];
  const expectedCols = headerRow.length;
  const badRowIdx = rows.slice(1).findIndex((r) => r.length !== expectedCols);
  if (badRowIdx >= 0) {
    return {
      isValid: false,
      message: `CSV row ${badRowIdx + 2} has ${rows[badRowIdx + 1].length} columns, expected ${expectedCols}. Nothing was restored.`,
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const dateIdx = findHeaderIndex(headerRow, [
    'date', 'date time', 'datetime', 'timestamp', 'time stamp', 'created at', 'created',
    'transaction date', 'tx date', 'entry date', 'record date', 'created date',
    'booking date', 'value date', 'day',
  ]);
  if (dateIdx < 0) {
    const kind = classifyCsvKind(cleaned);
    if (kind === 'categories') {
      return {
        isValid: false,
        message: 'This is a Categories CSV (no Date column). Select it together with your Transactions and Wallets CSV files.',
        transactions: [],
        detectedWallets: [],
        detectedCategories: [],
        categoryDefinitions: [],
        walletDefinitions: [],
        skippedRows: 0,
      };
    }
    if (kind === 'wallets') {
      return {
        isValid: false,
        message: 'This is a Wallets CSV (no Date column). Select it together with your Transactions and Categories CSV files.',
        transactions: [],
        detectedWallets: [],
        detectedCategories: [],
        categoryDefinitions: [],
        walletDefinitions: [],
        skippedRows: 0,
      };
    }
    return {
      isValid: false,
      message: 'CSV backup must contain a Date column. No data was restored.',
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const timeIdx = findHeaderIndex(headerRow, ['time']);
  const typeIdx = findHeaderIndex(headerRow, ['type', 'transaction type', 'tx type', 'income expense', 'kind', 'mode']);
  const totalAmountIdx = findHeaderIndex(headerRow, ['total amount', 'total', 'total minor']);
  const unitAmountIdx = findHeaderIndex(headerRow, ['unit amount', 'unit price', 'unit']);
  const amountIdx = findHeaderIndex(headerRow, ['amount', 'value', 'price', 'sum', 'money', 'cost']);
  const countIdx = findHeaderIndex(headerRow, ['count', 'qty', 'quantity']);
  const descIdx = findHeaderIndex(headerRow, ['description', 'title', 'payee', 'merchant', 'name', 'particulars', 'item', 'details']);
  const subCatIdx = findHeaderIndex(headerRow, ['subcategory', 'sub category', 'child category']);
  const catIdx = findHeaderIndex(headerRow, ['category', 'category name', 'cat', 'group', 'tag']);
  const toWalletIdx = findHeaderIndex(headerRow, ['to wallet', 'to account', 'target wallet', 'target account', 'destination']);
  const walletIdx = findHeaderIndex(headerRow, ['wallet', 'wallet name', 'account', 'account name', 'from wallet', 'from account', 'payment method', 'source']);
  const memoIdx = findHeaderIndex(headerRow, ['memo', 'note', 'notes', 'remark', 'remarks', 'comment', 'comments']);
  const recurringIdx = findHeaderIndex(headerRow, ['recurring', 'repeat']);
  const currencyIdx = findHeaderIndex(headerRow, ['currency', 'currency code', 'currencycode']);

  const now = Date.now();
  const transactions: Transaction[] = [];
  const walletsSet = new Set<string>();
  const categoriesSet = new Set<string>();
  let skippedRows = 0;

  for (let i = 1; i < rows.length; i++) {
    const row = rows[i];
    const cell = (idx: number) => (idx >= 0 && idx < row.length ? row[idx].trim() : '');

    const rawTotal = cell(totalAmountIdx) || cell(amountIdx) || cell(unitAmountIdx);
    const signedTotalMinor = parseSignedMinor(rawTotal);
    const countVal = Math.max(1, parseInt(cell(countIdx), 10) || 1);
    const unitVal = cell(unitAmountIdx) ? Math.abs(parseSignedMinor(cell(unitAmountIdx))) : Math.abs(signedTotalMinor);
    const absTotal = Math.abs(signedTotalMinor) > 0 ? Math.abs(signedTotalMinor) : unitVal * countVal;
    if (absTotal <= 0) {
      skippedRows++;
      continue;
    }

    const rawType = cell(typeIdx).toLowerCase();
    let txType: 'Expense' | 'Income' | 'Transfer' = 'Expense';
    if (rawType.includes('transfer') || rawType === 'trans') {
      txType = 'Transfer';
    } else if (rawType.includes('income') || rawType === 'inc' || rawType === 'credit' || rawType === '+') {
      txType = 'Income';
    } else if (rawType.includes('expense') || rawType === 'exp' || rawType === 'debit' || rawType === '-') {
      txType = 'Expense';
    } else if (signedTotalMinor > 0 && !rawType && typeIdx < 0) {
      txType = 'Income';
    }

    const parentCat = cell(catIdx);
    const subCat = cell(subCatIdx);
    const effectiveCat = subCat || parentCat || 'Other';

    let fromWallet = cell(walletIdx) || 'Cash';
    let toWallet = cell(toWalletIdx);
    if (txType === 'Transfer' && !toWallet) {
      const sep = fromWallet.includes('→') ? '→' : fromWallet.includes('->') ? '->' : null;
      if (sep) {
        const parts = fromWallet.split(sep);
        if (parts.length >= 2) {
          fromWallet = parts[0].trim();
          toWallet = parts[1].trim();
        }
      }
    }

    const csvDesc = cell(descIdx);
    const csvMemo = cell(memoIdx);
    const hasSeparateDesc = descIdx >= 0;
    const description =
      txType === 'Transfer'
        ? 'Transfer'
        : hasSeparateDesc
        ? csvDesc || effectiveCat
        : memoIdx >= 0
        ? csvMemo
        : effectiveCat;
    const memo = hasSeparateDesc ? csvMemo : '';
    const recRaw = cell(recurringIdx).toLowerCase();
    const recurring = recRaw === 'yes' || recRaw === 'true' || recRaw === '1';

    const dateRaw = cell(dateIdx);
    const timeRaw = cell(timeIdx);
    const combinedDate = timeRaw && !dateRaw.includes(':') ? `${dateRaw} ${timeRaw}` : dateRaw;
    const timestamp = parseFlexibleDate(combinedDate);
    if (timestamp === null) {
      skippedRows++;
      continue;
    }

    const storedWallet = txType === 'Transfer' && toWallet ? `${fromWallet} → ${toWallet}` : fromWallet;
    if (txType === 'Transfer') {
      if (fromWallet) walletsSet.add(fromWallet);
      if (toWallet) walletsSet.add(toWallet);
    } else {
      if (fromWallet) walletsSet.add(fromWallet);
      if (effectiveCat) categoriesSet.add(effectiveCat);
      if (parentCat) categoriesSet.add(parentCat);
    }

    transactions.push({
      id: `csv_${now}_${i}_${Math.random().toString(36).slice(2, 7)}`,
      amount: absTotal,
      description,
      category: txType === 'Transfer' ? 'Transfer' : effectiveCat,
      date: timestamp,
      type: txType,
      count: countVal,
      unitMinor: unitVal > 0 ? unitVal : Math.round(absTotal / countVal),
      wallet: storedWallet,
      memo,
      recurring,
      itemsJson: '[]',
      walletSplitsJson: '',
      photoPath: '',
      currencyCode: (cell(currencyIdx) || defaultCurrencyCode).toUpperCase(),
      lkrAmountMinor: absTotal,
      exchangeRateToLkrScaled: 1_000_000,
    });
  }

  if (transactions.length === 0) {
    return {
      isValid: false,
      message: `No valid transactions found (${skippedRows} skipped rows).`,
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows,
    };
  }

  const expCount = transactions.filter((t) => t.type === 'Expense').length;
  const incCount = transactions.filter((t) => t.type === 'Income').length;
  const trCount = transactions.filter((t) => t.type === 'Transfer').length;

  return {
    isValid: true,
    message: `Ready to restore ${transactions.length} transactions (${expCount} expense, ${incCount} income, ${trCount} transfer) across ${walletsSet.size} wallets and ${categoriesSet.size} categories.`,
    transactions,
    detectedWallets: Array.from(walletsSet),
    detectedCategories: Array.from(categoriesSet),
    categoryDefinitions: [],
    walletDefinitions: [],
    skippedRows,
  };
}

export function combineRecoveryCsvFiles(
  transactionCsv: string,
  categoryCsv: string,
  walletCsv: string,
  defaultCurrencyCode = 'LKR'
): CsvImportPreview {
  const txPreview = parseTransactionCsv(transactionCsv, defaultCurrencyCode);
  if (!txPreview.isValid) return txPreview;

  try {
    const readRows = (raw: string, label: string): string[][] => {
      const cleaned = cleanCsvText(raw);
      if (!cleaned) throw new Error(`${label} CSV is empty.`);
      const delim = detectDelimiter(cleaned);
      const rows = stripLeadingBannerRows(
        parseCsvRows(cleaned, delim).filter((r) => r.some((cell) => cell.trim().length > 0))
      );
      if (rows.length < 2) throw new Error(`${label} CSV must contain a header and at least one data row.`);
      return rows;
    };

    const catRows = readRows(categoryCsv, 'Category');
    const ch = catRows[0];
    const catNameIdx = findHeaderIndexCompact(ch, ['Category', 'Category Name', 'Name']);
    const catTypeIdx = findHeaderIndexCompact(ch, ['Type', 'Category Type']);
    if (catNameIdx < 0) throw new Error('Category CSV must contain a Category column.');

    const categoryDefsMap = new Map<string, ParsedCsvCategory>();
    for (let i = 1; i < catRows.length; i++) {
      const row = catRows[i];
      const name = (row[catNameIdx] || '').trim();
      if (!name) continue;
      const rawType = catTypeIdx >= 0 ? (row[catTypeIdx] || '').trim().toLowerCase() : 'expense';
      const type: 'Expense' | 'Income' = rawType === 'income' || rawType === 'inc' ? 'Income' : 'Expense';
      categoryDefsMap.set(`${type.toLowerCase()}::${name.toLowerCase()}`, { name, type });
    }

    const walletRows = readRows(walletCsv, 'Wallet');
    const wh = walletRows[0];
    const walletNameIdx = findHeaderIndexCompact(wh, ['Wallet', 'Wallet Name', 'Account', 'Account Name', 'Name']);
    const currencyIdx = findHeaderIndexCompact(wh, ['Currency', 'Currency Code']);
    if (walletNameIdx < 0) throw new Error('Wallet CSV must contain a Wallet or Account column.');

    const walletDefsMap = new Map<string, ParsedCsvWallet>();
    for (let i = 1; i < walletRows.length; i++) {
      const row = walletRows[i];
      const name = (row[walletNameIdx] || '').trim();
      if (!name) continue;
      const currency = currencyIdx >= 0 ? (row[currencyIdx] || '').trim().toUpperCase() || defaultCurrencyCode : defaultCurrencyCode;
      walletDefsMap.set(name.toLowerCase(), { name, currencyCode: currency });
    }

    const categoryDefinitions = Array.from(categoryDefsMap.values());
    const walletDefinitions = Array.from(walletDefsMap.values());
    const allWallets = Array.from(new Set([...walletDefinitions.map((w) => w.name), ...txPreview.detectedWallets]));
    const allCategories = Array.from(new Set([...categoryDefinitions.map((c) => c.name), ...txPreview.detectedCategories]));

    const expCount = txPreview.transactions.filter((t) => t.type === 'Expense').length;
    const incCount = txPreview.transactions.filter((t) => t.type === 'Income').length;
    const trCount = txPreview.transactions.filter((t) => t.type === 'Transfer').length;

    return {
      ...txPreview,
      message: `Validated all 3 files: ${txPreview.transactions.length} transactions (${expCount} expense, ${incCount} income, ${trCount} transfer), ${categoryDefinitions.length} category entries, and ${allWallets.length} wallets.`,
      detectedWallets: allWallets,
      detectedCategories: allCategories,
      categoryDefinitions,
      walletDefinitions,
    };
  } catch (err: any) {
    return {
      isValid: false,
      message: `Could not combine the three CSV files: ${err?.message || 'invalid format'}. Nothing was restored.`,
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }
}

export interface StagedCsvFileEntry {
  id: string;
  name: string;
  kind: CsvBackupKind;
  content: string;
}

/**
 * Combines 1 or unlimited CSV files of any kind (transactions, categories, wallets).
 * Never requires all 3 types or imposes a file count cap.
 */
export function combineMultipleCsvFiles(
  files: StagedCsvFileEntry[],
  defaultCurrencyCode = 'LKR'
): CsvImportPreview {
  if (files.length === 0) {
    return {
      isValid: false,
      message: 'Select at least one valid CSV file to restore.',
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const readRowsFlexible = (raw: string, label: string): string[][] => {
    const cleaned = cleanCsvText(raw);
    if (!cleaned) throw new Error(`${label} CSV is empty.`);
    const delim = detectDelimiter(cleaned);
    const rows = stripLeadingBannerRows(
      parseCsvRows(cleaned, delim).filter((r) => r.some((cell) => cell.trim().length > 0))
    );
    if (rows.length < 2) throw new Error(`${label} CSV must contain a header and at least one data row.`);
    return rows;
  };

  const allTransactions: Transaction[] = [];
  const walletsSet = new Set<string>();
  const categoriesSet = new Set<string>();
  const categoryDefsMap = new Map<string, ParsedCsvCategory>();
  const walletDefsMap = new Map<string, ParsedCsvWallet>();
  let totalSkipped = 0;

  try {
    for (const file of files) {
      if (file.kind === 'transactions') {
        const txPreview = parseTransactionCsv(file.content, defaultCurrencyCode);
        if (!txPreview.isValid) {
          return {
            ...txPreview,
            message: `${file.name}: ${txPreview.message}`,
          };
        }
        allTransactions.push(...txPreview.transactions);
        txPreview.detectedWallets.forEach((w) => walletsSet.add(w));
        txPreview.detectedCategories.forEach((c) => categoriesSet.add(c));
        totalSkipped += txPreview.skippedRows;
      } else if (file.kind === 'categories') {
        const catRows = readRowsFlexible(file.content, file.name);
        const ch = catRows[0];
        const catNameIdx = findHeaderIndexCompact(ch, ['Category', 'Category Name', 'Name', 'Cat', 'Group']);
        const catTypeIdx = findHeaderIndexCompact(ch, ['Type', 'Category Type']);
        if (catNameIdx < 0) throw new Error(`${file.name} must contain a Category column.`);
        for (let i = 1; i < catRows.length; i++) {
          const row = catRows[i];
          const name = (row[catNameIdx] || '').trim();
          if (!name) continue;
          const rawType = catTypeIdx >= 0 ? (row[catTypeIdx] || '').trim().toLowerCase() : 'expense';
          const type: 'Expense' | 'Income' = rawType === 'income' || rawType === 'inc' ? 'Income' : 'Expense';
          categoryDefsMap.set(`${type.toLowerCase()}::${name.toLowerCase()}`, { name, type });
          categoriesSet.add(name);
        }
      } else if (file.kind === 'wallets') {
        const walletRows = readRowsFlexible(file.content, file.name);
        const wh = walletRows[0];
        const walletNameIdx = findHeaderIndexCompact(wh, ['Wallet', 'Wallet Name', 'Account', 'Account Name', 'Name']);
        const currencyIdx = findHeaderIndexCompact(wh, ['Currency', 'Currency Code']);
        if (walletNameIdx < 0) throw new Error(`${file.name} must contain a Wallet or Account column.`);
        for (let i = 1; i < walletRows.length; i++) {
          const row = walletRows[i];
          const name = (row[walletNameIdx] || '').trim();
          if (!name) continue;
          const currency = currencyIdx >= 0 ? (row[currencyIdx] || '').trim().toUpperCase() || defaultCurrencyCode : defaultCurrencyCode;
          walletDefsMap.set(name.toLowerCase(), { name, currencyCode: currency });
          walletsSet.add(name);
        }
      }
    }
  } catch (err: any) {
    return {
      isValid: false,
      message: `Could not parse selected CSV files: ${err?.message || 'invalid format'}. Nothing was restored.`,
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: 0,
    };
  }

  const categoryDefinitions = Array.from(categoryDefsMap.values());
  const walletDefinitions = Array.from(walletDefsMap.values());

  if (allTransactions.length === 0 && categoryDefinitions.length === 0 && walletDefinitions.length === 0) {
    return {
      isValid: false,
      message: 'No valid transactions, categories, or wallets found in the selected CSV file(s).',
      transactions: [],
      detectedWallets: [],
      detectedCategories: [],
      categoryDefinitions: [],
      walletDefinitions: [],
      skippedRows: totalSkipped,
    };
  }

  const parts: string[] = [];
  if (allTransactions.length > 0) {
    const expCount = allTransactions.filter((t) => t.type === 'Expense').length;
    const incCount = allTransactions.filter((t) => t.type === 'Income').length;
    const trCount = allTransactions.filter((t) => t.type === 'Transfer').length;
    parts.push(`${allTransactions.length} transactions (${expCount} expense, ${incCount} income, ${trCount} transfer)`);
  }
  if (categoryDefinitions.length > 0) {
    parts.push(`${categoryDefinitions.length} category entries`);
  }
  if (walletDefinitions.length > 0) {
    parts.push(`${walletDefinitions.length} wallets`);
  } else if (walletsSet.size > 0) {
    parts.push(`${walletsSet.size} detected wallets`);
  }

  return {
    isValid: true,
    message: `Ready from ${files.length} file${files.length === 1 ? '' : 's'}: ${parts.join(', ')}.`,
    transactions: allTransactions,
    detectedWallets: Array.from(walletsSet),
    detectedCategories: Array.from(categoriesSet),
    categoryDefinitions,
    walletDefinitions,
    skippedRows: totalSkipped,
  };
}

export function buildWalletEntities(
  preview: CsvImportPreview,
  existingWallets: Wallet[],
  replaceExisting: boolean,
  defaultCurrencyCode: string
): { wallets: Wallet[]; addedCount: number } {
  const out: Wallet[] = replaceExisting ? [] : existingWallets.map((w) => ({ ...w }));
  const palette = ['#0D8BFF', '#10B981', '#8B5CF6', '#F59E0B', '#EC4899', '#14B8A6'];
  const currencyByName = new Map(preview.walletDefinitions.map((w) => [w.name.toLowerCase(), w.currencyCode]));
  let addedCount = 0;

  for (const rawName of preview.detectedWallets) {
    const clean = rawName.trim();
    if (!clean) continue;
    const existing = out.find((w) => w.name.toLowerCase() === clean.toLowerCase());
    if (existing) {
      const importedCurr = currencyByName.get(clean.toLowerCase());
      if (importedCurr) existing.currencyCode = importedCurr;
      continue;
    }
    const lower = clean.toLowerCase();
    const type = lower.includes('cash')
      ? 'Cash'
      : lower.includes('saving')
      ? 'Savings'
      : lower.includes('credit')
      ? 'Credit'
      : lower.includes('card')
      ? 'Card'
      : lower.includes('bank')
      ? 'Bank'
      : 'General';
    const icon = type === 'Cash' ? '💵' : type === 'Savings' ? '🏦' : type === 'Credit' || type === 'Card' ? '💳' : type === 'Bank' ? '🏛️' : '💼';
    out.push({
      id: `w_csv_${Date.now()}_${addedCount}_${Math.random().toString(36).slice(2, 6)}`,
      name: clean,
      type,
      openingMinor: 0,
      icon,
      color: palette[out.length % palette.length],
      currencyCode: currencyByName.get(clean.toLowerCase()) || defaultCurrencyCode,
    });
    addedCount++;
  }

  return { wallets: out, addedCount };
}

export function buildCategoryEntities(
  preview: CsvImportPreview,
  existingCategories: Category[],
  replaceExisting: boolean
): { categories: Category[]; addedCount: number } {
  const out: Category[] = replaceExisting ? [] : existingCategories.map((c) => ({ ...c }));
  const incomePalette = ['#10B981', '#059669', '#14B8A6', '#22C55E'];
  const expensePalette = ['#3B82F6', '#8B5CF6', '#F43F5E', '#F59E0B', '#EC4899', '#06B6D4'];
  let addedCount = 0;

  const ensureCategory = (name: string, type: 'Expense' | 'Income') => {
    const clean = name.trim();
    if (!clean) return;
    if (out.some((c) => c.type === type && c.name.toLowerCase() === clean.toLowerCase())) return;
    const accent = type === 'Income' ? incomePalette[out.length % incomePalette.length] : expensePalette[out.length % expensePalette.length];
    out.push({
      id: `c_csv_${Date.now()}_${addedCount}_${Math.random().toString(36).slice(2, 6)}`,
      name: clean,
      type,
      emoji: type === 'Income' ? '💰' : '🏷️',
      accentColor: accent,
      softBgColor: `${accent}20`,
    });
    addedCount++;
  };

  for (const def of preview.categoryDefinitions) {
    ensureCategory(def.name, def.type);
  }
  for (const tx of preview.transactions) {
    if (tx.type !== 'Transfer') {
      ensureCategory(tx.category, tx.type === 'Income' ? 'Income' : 'Expense');
    }
  }

  return { categories: out, addedCount };
}
