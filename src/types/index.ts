export interface LineItemDraft {
  id: string;
  name: string;
  quantity: number;
  unitMinor: number;
  lineTotalMinor: number;
}

export interface WalletSplit {
  wallet: string;
  amountMinor: number;
}

export interface TransferCurrencyDetails {
  kind: 'rss_transfer_currency_v1';
  targetAmountMinor: number;
  targetCurrencyCode: string;
  targetExchangeRateToLkrScaled: number;
}

export interface Transaction {
  id: string;
  amount: number; // in minor units (e.g. cents/cents/cents, integer)
  description: string;
  category: string;
  date: number; // timestamp in millis
  type: 'Expense' | 'Income' | 'Transfer';
  count: number;
  unitMinor: number;
  wallet: string;
  memo: string;
  recurring: boolean;
  itemsJson: string; // JSON of LineItemDraft[]
  walletSplitsJson: string; // JSON of WalletSplit[] or TransferCurrencyDetails
  photoPath: string; // data URL or relative image path
  currencyCode: string;
  lkrAmountMinor: number;
  exchangeRateToLkrScaled: number;
}

export interface Wallet {
  id: string;
  name: string;
  type: 'Cash' | 'Bank' | 'Card' | 'Savings' | 'Credit' | 'Investment' | 'General' | string;
  openingMinor: number;
  currentBalanceMinor?: number;
  icon: string;
  color: string;
  currencyCode: string;
  bankLogoId?: string;
  excluded?: boolean;
}

export interface BankLogoEntry {
  id: string;
  name: string;
  imageUrl: string | null;
  sourceNote?: string;
}

export interface CategoryBadge {
  emoji: string;
  accentColor: string;
  softBgColor: string;
}

export interface Category {
  id: string;
  name: string;
  type: 'Expense' | 'Income';
  emoji: string;
  accentColor: string;
  softBgColor: string;
  parentName?: string;
}

export interface SmartMemoryEntry {
  normalizedKey: string;
  sampleDescription: string;
  category: string;
  usageCount: number;
  lastUsedMillis: number;
  lastUnitAmountMinor: number;
  lastTotalAmountMinor: number;
  transactionType: string;
  lastCount: number;
  wallet: string;
  memo: string;
  recurring: boolean;
  itemsJson: string;
  walletSplitsJson: string;
  currencyCode: string;
  exchangeRateToLkrScaled: number;
  parentCategory?: string;
}

export interface BudgetRecord {
  id: string;
  name: string;
  category: string;
  limitMinor: number;
  icon: string;
  color: string;
  period: 'Daily' | 'Weekly' | 'Monthly' | 'Quarterly' | 'Yearly';
  dayOfMonth: number;
}

export interface SavingsDeposit {
  id: string;
  amountMinor: number;
  timestampMillis: number;
  note: string;
  isWithdrawal?: boolean;
}

export interface SavingsGoal {
  id: string;
  name: string;
  targetMinor: number;
  savedMinor: number;
  targetDate: string;
  icon: string;
  color: string;
  deposits: SavingsDeposit[];
}

export interface DebtRepayment {
  id: string;
  amountMinor: number;
  timestampMillis: number;
  note: string;
}

export interface Debt {
  id: string;
  personName: string;
  type: 'Lent' | 'Borrowed';
  initialMinor: number;
  remainingMinor: number;
  dueDate: string;
  notes: string;
  isSettled: boolean;
  timestampMillis: number;
  icon: string;
  color: string;
  walletName: string;
  dontUseWallet: boolean;
  repayments: DebtRepayment[];
}

export interface RecurringSchedule {
  id: string;
  description: string;
  type: 'Expense' | 'Income';
  count: number;
  unitMinor: number;
  totalMinor: number;
  category: string;
  wallet: string;
  frequency: 'Daily' | 'Weekly' | 'Monthly' | 'Yearly';
  nextDueDateMillis: number;
  isActive: boolean;
  icon: string;
  color: string;
  interval: number;
  weeklyDaysCsv: string;
  memo: string;
  untilMillis?: number;
}

export interface CurrencyInfo {
  code: string;
  symbol: string;
  name: string;
}

export type SettingsSectionKey =
  | 'management'
  | 'configuration'
  | 'backup'
  | 'autosync'
  | 'updates'
  | 'security'
  | 'about'
  | 'privacy'
  | 'contact';

export interface CustomThemeColors {
  primaryAccent: string; // e.g. #F59E0B
  headerBg: string; // e.g. #FFFFFF
  surfaceBg: string; // e.g. #F8FAFC
  cardBg: string; // e.g. #FFFFFF
  incomeColor: string; // e.g. #10B981
  expenseColor: string; // e.g. #F43F5E
}

export interface CustomTheme {
  id: string;
  name: string;
  baseMode: 'light' | 'dark';
  colors: CustomThemeColors;
  createdAt: number;
  updatedAt: number;
}

export interface DriveAccountSession {
  connected: boolean;
  email: string | null;
  name: string | null;
  pictureUrl?: string | null;
  connectedAt?: number | null;
  lastSyncedAt?: number | null;
}

export interface SettingsState {
  theme: 'light' | 'dark' | 'system';
  activeCustomThemeId?: string | null;
  firstDayOfWeek: string;
  firstDayOfMonth: number;
  startupScreen: string;
  carryOverEnabled: boolean;
  autoSyncEnabled: boolean;
  autoSyncIntervalMinutes: number;
  pinLockEnabled: boolean;
  pinHash: string | null;
  pinLength: number;
  biometricEnabled: boolean;
  lockIntervalMillis: number;
  autoUpdateWalletEnabled?: boolean;
  sectionViewModes: Record<SettingsSectionKey, 'grid' | 'list' | 'icon'>;
}
