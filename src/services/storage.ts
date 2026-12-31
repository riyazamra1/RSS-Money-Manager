import {
  Transaction,
  Wallet,
  Category,
  BudgetRecord,
  SavingsGoal,
  Debt,
  RecurringSchedule,
  CurrencyInfo,
  SettingsState,
} from '../types';
import {
  DEFAULT_CATEGORIES,
  DEFAULT_WALLETS,
  INITIAL_TRANSACTIONS,
  SUPPORTED_CURRENCIES,
} from '../data/initialData';
import { parseExplicitSplitsCached, parseTransferCurrencyDetails } from '../utils/money';

// Storage keys
const KEYS = {
  TRANSACTIONS: 'rss_mm_transactions_v1',
  WALLETS: 'rss_mm_wallets_v1',
  CATEGORIES: 'rss_mm_categories_v1',
  BUDGETS: 'rss_mm_budgets_v1',
  SAVINGS: 'rss_mm_savings_v1',
  DEBTS: 'rss_mm_debts_v1',
  RECURRING: 'rss_mm_recurring_v1',
  SETTINGS: 'rss_mm_settings_v1',
  CURRENCY: 'rss_mm_currency_code_v1',
};

export interface AutoSyncIntervalOption {
  minutes: number;
  label: string;
  shortLabel: string;
}

export const AUTO_SYNC_INTERVAL_OPTIONS: AutoSyncIntervalOption[] = [
  { minutes: 0, label: 'Instant (Every transaction)', shortLabel: 'Instant' },
  { minutes: 5, label: 'Every 5 minutes', shortLabel: '5 min' },
  { minutes: 10, label: 'Every 10 minutes', shortLabel: '10 min' },
  { minutes: 15, label: 'Every 15 minutes', shortLabel: '15 min' },
  { minutes: 30, label: 'Every 30 minutes', shortLabel: '30 min' },
  { minutes: 60, label: 'Every 1 hour', shortLabel: '1 hour' },
  { minutes: 180, label: 'Every 3 hours', shortLabel: '3 hours' },
  { minutes: 360, label: 'Every 6 hours', shortLabel: '6 hours' },
  { minutes: 720, label: 'Every 12 hours', shortLabel: '12 hours' },
  { minutes: 1440, label: 'Daily (24 hours)', shortLabel: 'Daily' },
];

const DEFAULT_SETTINGS: SettingsState = {
  theme: 'light',
  firstDayOfWeek: 'Monday',
  firstDayOfMonth: 1,
  startupScreen: 'Dashboard',
  carryOverEnabled: true,
  autoSyncEnabled: false,
  autoSyncIntervalMinutes: 0,
  pinLockEnabled: false,
  pinHash: null,
  pinLength: 4,
  biometricEnabled: false,
  lockIntervalMillis: 0,
  autoUpdateWalletEnabled: true,
  sectionViewModes: {
    management: 'grid',
    configuration: 'list',
    backup: 'list',
    autosync: 'list',
    updates: 'list',
    security: 'list',
    about: 'list',
    privacy: 'list',
    contact: 'list',
  },
};

export class AppStorage {
  // TRANSACTIONS
  public static getTransactions(): Transaction[] {
    try {
      const raw = localStorage.getItem(KEYS.TRANSACTIONS);
      if (!raw) {
        localStorage.setItem(KEYS.TRANSACTIONS, JSON.stringify(INITIAL_TRANSACTIONS));
        return INITIAL_TRANSACTIONS;
      }
      return JSON.parse(raw);
    } catch {
      return INITIAL_TRANSACTIONS;
    }
  }

  public static saveTransactions(transactions: Transaction[]): void {
    localStorage.setItem(KEYS.TRANSACTIONS, JSON.stringify(transactions));
  }

  // WALLETS
  public static getWallets(): Wallet[] {
    try {
      const raw = localStorage.getItem(KEYS.WALLETS);
      if (!raw) {
        localStorage.setItem(KEYS.WALLETS, JSON.stringify(DEFAULT_WALLETS));
        return DEFAULT_WALLETS;
      }
      return JSON.parse(raw);
    } catch {
      return DEFAULT_WALLETS;
    }
  }

  public static saveWallets(wallets: Wallet[]): void {
    localStorage.setItem(KEYS.WALLETS, JSON.stringify(wallets));
  }

  // CATEGORIES
  public static getCategories(): Category[] {
    try {
      const raw = localStorage.getItem(KEYS.CATEGORIES);
      if (!raw) {
        localStorage.setItem(KEYS.CATEGORIES, JSON.stringify(DEFAULT_CATEGORIES));
        return DEFAULT_CATEGORIES;
      }
      return JSON.parse(raw);
    } catch {
      return DEFAULT_CATEGORIES;
    }
  }

  public static saveCategories(categories: Category[]): void {
    localStorage.setItem(KEYS.CATEGORIES, JSON.stringify(categories));
  }

  // BUDGETS
  public static getBudgets(): BudgetRecord[] {
    try {
      const raw = localStorage.getItem(KEYS.BUDGETS);
      if (!raw) {
        const initialBudgets: BudgetRecord[] = [
          {
            id: 'b_overall',
            name: 'Monthly Overall',
            category: 'Overall',
            limitMinor: 10000000, // 100,000.00 Rs
            icon: '📊',
            color: '#F59E0B',
            period: 'Monthly',
            dayOfMonth: 1,
          },
          {
            id: 'b_dining',
            name: 'Dining & Out',
            category: 'Dining',
            limitMinor: 2500000, // 25,000.00 Rs
            icon: '🍽️',
            color: '#F59E0B',
            period: 'Monthly',
            dayOfMonth: 1,
          },
          {
            id: 'b_groceries',
            name: 'Groceries & Market',
            category: 'Groceries',
            limitMinor: 3500000, // 35,000.00 Rs
            icon: '🥦',
            color: '#16A34A',
            period: 'Monthly',
            dayOfMonth: 1,
          },
        ];
        localStorage.setItem(KEYS.BUDGETS, JSON.stringify(initialBudgets));
        return initialBudgets;
      }
      return JSON.parse(raw);
    } catch {
      return [];
    }
  }

  public static saveBudgets(budgets: BudgetRecord[]): void {
    localStorage.setItem(KEYS.BUDGETS, JSON.stringify(budgets));
  }

  // SAVINGS GOALS
  public static getSavings(): SavingsGoal[] {
    try {
      const raw = localStorage.getItem(KEYS.SAVINGS);
      if (!raw) {
        const initialSavings: SavingsGoal[] = [
          {
            id: 'sg_emergency',
            name: 'Emergency Fund',
            targetMinor: 50000000, // 500,000.00 Rs
            savedMinor: 18000000, // 180,000.00 Rs
            targetDate: '2027-12-31',
            icon: '🛡️',
            color: '#10B981',
            deposits: [
              { id: 'dep_1', amountMinor: 10000000, timestampMillis: Date.now() - 86400000 * 20, note: 'Initial deposit' },
              { id: 'dep_2', amountMinor: 8000000, timestampMillis: Date.now() - 86400000 * 5, note: 'December allocation' },
            ],
          },
          {
            id: 'sg_car',
            name: 'Car Maintenance & Tires',
            targetMinor: 12000000, // 120,000.00 Rs
            savedMinor: 4500000, // 45,000.00 Rs
            targetDate: '2027-06-30',
            icon: '🚗',
            color: '#3B82F6',
            deposits: [
              { id: 'dep_3', amountMinor: 4500000, timestampMillis: Date.now() - 86400000 * 12, note: 'Monthly saving' },
            ],
          },
        ];
        localStorage.setItem(KEYS.SAVINGS, JSON.stringify(initialSavings));
        return initialSavings;
      }
      return JSON.parse(raw);
    } catch {
      return [];
    }
  }

  public static saveSavings(savings: SavingsGoal[]): void {
    localStorage.setItem(KEYS.SAVINGS, JSON.stringify(savings));
  }

  // DEBTS
  public static getDebts(): Debt[] {
    try {
      const raw = localStorage.getItem(KEYS.DEBTS);
      if (!raw) {
        const initialDebts: Debt[] = [
          {
            id: 'd_1',
            personName: 'Ahmed Malik',
            type: 'Lent',
            initialMinor: 2500000, // 25,000.00 Rs
            remainingMinor: 1000000, // 10,000.00 Rs
            dueDate: '2027-01-15',
            notes: 'Friendly loan for laptop repair',
            isSettled: false,
            timestampMillis: Date.now() - 86400000 * 15,
            icon: '🤝',
            color: '#10B981',
            walletName: 'Cash',
            dontUseWallet: true,
            repayments: [
              { id: 'rep_1', amountMinor: 1500000, timestampMillis: Date.now() - 86400000 * 3, note: 'First installment via Cash' },
            ],
          },
          {
            id: 'd_2',
            personName: 'City Hardware Mart',
            type: 'Borrowed',
            initialMinor: 1800000, // 18,000.00 Rs
            remainingMinor: 1800000,
            dueDate: '2027-01-10',
            notes: 'Materials for bathroom plumbing',
            isSettled: false,
            timestampMillis: Date.now() - 86400000 * 7,
            icon: '🛠️',
            color: '#EF4444',
            walletName: 'Commercial Bank',
            dontUseWallet: true,
            repayments: [],
          },
        ];
        localStorage.setItem(KEYS.DEBTS, JSON.stringify(initialDebts));
        return initialDebts;
      }
      return JSON.parse(raw);
    } catch {
      return [];
    }
  }

  public static saveDebts(debts: Debt[]): void {
    localStorage.setItem(KEYS.DEBTS, JSON.stringify(debts));
  }

  // RECURRING SCHEDULES
  public static getRecurring(): RecurringSchedule[] {
    try {
      const raw = localStorage.getItem(KEYS.RECURRING);
      if (!raw) {
        const initialRecurring: RecurringSchedule[] = [
          {
            id: 'rec_salary',
            description: 'Monthly Salary',
            type: 'Income',
            count: 1,
            unitMinor: 15000000,
            totalMinor: 15000000,
            category: 'Salary',
            wallet: 'Commercial Bank',
            frequency: 'Monthly',
            nextDueDateMillis: Date.now() + 86400000 * 25,
            isActive: true,
            icon: '💰',
            color: '#10B981',
            interval: 1,
            weeklyDaysCsv: '',
            memo: 'Direct payroll',
          },
          {
            id: 'rec_fiber',
            description: 'Fiber Home Internet Bill',
            type: 'Expense',
            count: 1,
            unitMinor: 485000,
            totalMinor: 485000,
            category: 'Bills',
            wallet: 'Commercial Bank',
            frequency: 'Monthly',
            nextDueDateMillis: Date.now() + 86400000 * 10,
            isActive: true,
            icon: '📶',
            color: '#3B82F6',
            interval: 1,
            weeklyDaysCsv: '',
            memo: 'Unlimited package',
          },
        ];
        localStorage.setItem(KEYS.RECURRING, JSON.stringify(initialRecurring));
        return initialRecurring;
      }
      return JSON.parse(raw);
    } catch {
      return [];
    }
  }

  public static saveRecurring(schedules: RecurringSchedule[]): void {
    localStorage.setItem(KEYS.RECURRING, JSON.stringify(schedules));
  }

  // SETTINGS
  public static getSettings(): SettingsState {
    try {
      const raw = localStorage.getItem(KEYS.SETTINGS);
      if (!raw) return DEFAULT_SETTINGS;
      const parsed = JSON.parse(raw);
      return { ...DEFAULT_SETTINGS, ...parsed };
    } catch {
      return DEFAULT_SETTINGS;
    }
  }

  public static saveSettings(settings: SettingsState): void {
    localStorage.setItem(KEYS.SETTINGS, JSON.stringify(settings));
  }

  // CURRENCY
  public static getCurrency(): CurrencyInfo {
    try {
      const code = localStorage.getItem(KEYS.CURRENCY) || 'LKR';
      const found = SUPPORTED_CURRENCIES.find((c) => c.code === code);
      return found || SUPPORTED_CURRENCIES[0];
    } catch {
      return SUPPORTED_CURRENCIES[0];
    }
  }

  public static saveCurrency(code: string): void {
    localStorage.setItem(KEYS.CURRENCY, code);
  }

  // DERIVED BALANCES — O(N + W) single-pass calculation for large transaction histories
  public static calculateDerivedBalances(
    wallets: Wallet[],
    transactions: Transaction[],
    autoUpdateWallets: boolean = true
  ): {
    walletBalances: Map<string, number>;
    totalBalanceMinor: number;
    totalIncomeMinor: number;
    totalExpenseMinor: number;
  } {
    const balances = new Map<string, number>();

    // Initial balances keyed by normalized wallet name
    for (let i = 0; i < wallets.length; i++) {
      const w = wallets[i];
      balances.set(w.name.trim().toLowerCase(), w.openingMinor);
    }

    let totalIncome = 0;
    let totalExpense = 0;

    for (let i = 0; i < transactions.length; i++) {
      const tx = transactions[i];
      const txType = tx.type;
      const amount = tx.amount;

      if (txType === 'Income') {
        totalIncome += amount;
      } else if (txType === 'Expense') {
        totalExpense += amount;
      }

      if (!autoUpdateWallets) continue;

      if (txType === 'Transfer') {
        const arrowIdx = tx.wallet.indexOf('→');
        if (arrowIdx !== -1) {
          const fromKey = tx.wallet.slice(0, arrowIdx).trim().toLowerCase();
          const toKey = tx.wallet.slice(arrowIdx + 1).trim().toLowerCase();
          if (balances.has(fromKey)) {
            balances.set(fromKey, (balances.get(fromKey) || 0) - amount);
          }
          if (balances.has(toKey)) {
            const details = tx.walletSplitsJson
              ? parseTransferCurrencyDetails(tx.walletSplitsJson)
              : null;
            const targetAmt = details ? details.targetAmountMinor : amount;
            balances.set(toKey, (balances.get(toKey) || 0) + targetAmt);
          }
        }
        continue;
      }

      const sign = txType === 'Income' ? 1 : txType === 'Expense' ? -1 : 0;
      if (sign === 0) continue;

      const splits = tx.walletSplitsJson
        ? parseExplicitSplitsCached(tx.walletSplitsJson)
        : [];
      if (splits.length > 0) {
        for (let s = 0; s < splits.length; s++) {
          const sp = splits[s];
          const key = sp.wallet.toLowerCase();
          if (balances.has(key)) {
            balances.set(key, (balances.get(key) || 0) + sign * sp.amountMinor);
          }
        }
      } else {
        const key = tx.wallet.trim().toLowerCase();
        if (balances.has(key)) {
          balances.set(key, (balances.get(key) || 0) + sign * amount);
        }
      }
    }

    let totalBalance = 0;
    for (let i = 0; i < wallets.length; i++) {
      const w = wallets[i];
      if (!w.excluded) {
        totalBalance += balances.get(w.name.trim().toLowerCase()) || 0;
      }
    }

    return {
      walletBalances: balances,
      totalBalanceMinor: totalBalance,
      totalIncomeMinor: totalIncome,
      totalExpenseMinor: totalExpense,
    };
  }

  // BACKUP & RESTORE JSON/GZIP WITH SHA-256 CHECKSUM
  public static async createBackupJsonString(): Promise<string> {
    const backupData = {
      version: '1.35',
      app: 'com.riyaz.rssmoneymanager',
      exportTimestamp: Date.now(),
      transactions: this.getTransactions(),
      wallets: this.getWallets(),
      categories: this.getCategories(),
      budgets: this.getBudgets(),
      savings: this.getSavings(),
      debts: this.getDebts(),
      recurring: this.getRecurring(),
      settings: this.getSettings(),
      selectedCurrency: this.getCurrency().code,
    };

    const contentStr = JSON.stringify(backupData);
    // Generate SHA-256 hash using web crypto
    const encoder = new TextEncoder();
    const data = encoder.encode(contentStr);
    const hashBuffer = await crypto.subtle.digest('SHA-256', data);
    const hashArray = Array.from(new Uint8Array(hashBuffer));
    const checksum = hashArray.map((b) => b.toString(16).padStart(2, '0')).join('');

    return JSON.stringify({
      header: 'RSS_MONEY_MANAGER_BACKUP_V1',
      checksum,
      data: backupData,
    });
  }

  public static async createBackupFileBytes(): Promise<Uint8Array> {
    const jsonStr = await this.createBackupJsonString();
    const rawBytes = new TextEncoder().encode(jsonStr);
    if (typeof CompressionStream === 'undefined') {
      return rawBytes;
    }
    try {
      const stream = new Blob([rawBytes]).stream().pipeThrough(new CompressionStream('gzip'));
      const compressed = new Uint8Array(await new Response(stream).arrayBuffer());
      return compressed.byteLength < rawBytes.byteLength ? compressed : rawBytes;
    } catch {
      return rawBytes;
    }
  }

  public static async restoreBackupFile(
    file: File
  ): Promise<{ success: boolean; message: string; count?: number }> {
    try {
      const bytes = new Uint8Array(await file.arrayBuffer());
      let rawText: string;
      if (bytes.length >= 2 && bytes[0] === 0x1f && bytes[1] === 0x8b) {
        if (typeof DecompressionStream === 'undefined') {
          return {
            success: false,
            message: 'This browser cannot decompress gzipped .rmm backups.',
          };
        }
        const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'));
        rawText = await new Response(stream).text();
      } else {
        rawText = new TextDecoder().decode(bytes);
      }
      if (rawText.trimStart().startsWith('RMMENC1:')) {
        return {
          success: false,
          message:
            'This is an encrypted Android .rmm backup (AES-256-GCM). Restore it in the RSS Money Manager Android app or export CSV/Web backup.',
        };
      }
      return this.restoreBackupJsonString(rawText);
    } catch (e: any) {
      return { success: false, message: e?.message || 'Failed to read .rmm backup file.' };
    }
  }

  public static async restoreBackupJsonString(
    rawJson: string
  ): Promise<{ success: boolean; message: string; count?: number }> {
    try {
      const cleaned = rawJson.replace(/^\uFEFF/, '').trim();
      if (!cleaned.startsWith('{') && !cleaned.startsWith('[')) {
        return {
          success: false,
          message: 'This file is not a JSON/.rmm backup. For CSV files, use the CSV restore picker.',
        };
      }
      const parsed = JSON.parse(cleaned);
      if (!parsed || !parsed.data) {
        return { success: false, message: 'Invalid backup file structure.' };
      }

      // Verify checksum
      const contentStr = JSON.stringify(parsed.data);
      const encoder = new TextEncoder();
      const data = encoder.encode(contentStr);
      const hashBuffer = await crypto.subtle.digest('SHA-256', data);
      const hashArray = Array.from(new Uint8Array(hashBuffer));
      const computedHash = hashArray.map((b) => b.toString(16).padStart(2, '0')).join('');

      if (parsed.checksum && parsed.checksum !== computedHash) {
        return { success: false, message: 'Integrity check failed: checksum mismatch.' };
      }

      const d = parsed.data;
      if (Array.isArray(d.transactions)) this.saveTransactions(d.transactions);
      if (Array.isArray(d.wallets)) this.saveWallets(d.wallets);
      if (Array.isArray(d.categories)) this.saveCategories(d.categories);
      if (Array.isArray(d.budgets)) this.saveBudgets(d.budgets);
      if (Array.isArray(d.savings)) this.saveSavings(d.savings);
      if (Array.isArray(d.debts)) this.saveDebts(d.debts);
      if (Array.isArray(d.recurring)) this.saveRecurring(d.recurring);
      if (d.settings) this.saveSettings(d.settings);
      if (d.selectedCurrency) this.saveCurrency(d.selectedCurrency);

      return {
        success: true,
        message: `Successfully restored ${d.transactions?.length || 0} transactions!`,
        count: d.transactions?.length || 0,
      };
    } catch (e: any) {
      return { success: false, message: e.message || 'Failed to parse backup JSON.' };
    }
  }

  // CSV EXPORT
  public static exportTransactionsCsv(transactions: Transaction[], currency: CurrencyInfo): string {
    const headers = [
      'Date',
      'Time',
      'Type',
      'Amount',
      'Total Amount',
      'Count',
      'Unit Price',
      'Description',
      'Category',
      'Wallet',
      'Memo',
      'Recurring',
      'Currency',
    ];

    const escapeCsv = (val: string) => {
      const str = String(val || '').replace(/"/g, '""');
      if (str.includes(',') || str.includes('\n') || str.includes('"')) {
        return `"${str}"`;
      }
      return str;
    };

    const rows = transactions.map((tx) => {
      const d = new Date(tx.date);
      const dateStr = d.toISOString().split('T')[0];
      const timeStr = d.toTimeString().split(' ')[0].substring(0, 5);
      const totalDec = (tx.amount / 100).toFixed(2);
      const unitDec = (tx.unitMinor / 100).toFixed(2);

      return [
        escapeCsv(dateStr),
        escapeCsv(timeStr),
        escapeCsv(tx.type),
        escapeCsv(totalDec),
        escapeCsv(totalDec),
        escapeCsv(String(tx.count)),
        escapeCsv(unitDec),
        escapeCsv(tx.description),
        escapeCsv(tx.category),
        escapeCsv(tx.wallet),
        escapeCsv(tx.memo),
        escapeCsv(tx.recurring ? 'Yes' : 'No'),
        escapeCsv(tx.currencyCode || currency.code),
      ].join(',');
    });

    return [headers.join(','), ...rows].join('\n');
  }

  // CLEAR ALL LOCAL DATA
  public static clearAllData(): void {
    localStorage.removeItem(KEYS.TRANSACTIONS);
    localStorage.removeItem(KEYS.WALLETS);
    localStorage.removeItem(KEYS.CATEGORIES);
    localStorage.removeItem(KEYS.BUDGETS);
    localStorage.removeItem(KEYS.SAVINGS);
    localStorage.removeItem(KEYS.DEBTS);
    localStorage.removeItem(KEYS.RECURRING);
    localStorage.removeItem(KEYS.SETTINGS);
    localStorage.removeItem(KEYS.CURRENCY);
  }
}
