import { Category, CurrencyInfo, Transaction, Wallet } from '../types';

export const SUPPORTED_CURRENCIES: CurrencyInfo[] = [
  { code: 'LKR', symbol: 'Rs', name: 'Sri Lankan Rupee' },
  { code: 'USD', symbol: '$', name: 'US Dollar' },
  { code: 'EUR', symbol: '€', name: 'Euro' },
  { code: 'GBP', symbol: '£', name: 'British Pound' },
  { code: 'INR', symbol: '₹', name: 'Indian Rupee' },
  { code: 'AED', symbol: 'AED', name: 'UAE Dirham' },
  { code: 'SGD', symbol: 'S$', name: 'Singapore Dollar' },
  { code: 'AUD', symbol: 'A$', name: 'Australian Dollar' },
  { code: 'CAD', symbol: 'C$', name: 'Canadian Dollar' },
  { code: 'JPY', symbol: '¥', name: 'Japanese Yen' },
];

export const DEFAULT_CATEGORIES: Category[] = [
  {
    id: 'cat_house',
    name: 'House Expenses',
    type: 'Expense',
    emoji: '🏠',
    accentColor: '#2563EB',
    softBgColor: '#DBEAFE',
  },
  {
    id: 'cat_groceries',
    name: 'Groceries',
    type: 'Expense',
    emoji: '🥦',
    accentColor: '#16A34A',
    softBgColor: '#DCFCE7',
  },
  {
    id: 'cat_dining',
    name: 'Dining',
    type: 'Expense',
    emoji: '🍽️',
    accentColor: '#D97706',
    softBgColor: '#FEF3C7',
  },
  {
    id: 'cat_transport',
    name: 'Transportation',
    type: 'Expense',
    emoji: '🚌',
    accentColor: '#DB2777',
    softBgColor: '#FCE7F3',
  },
  {
    id: 'cat_bills',
    name: 'Bills',
    type: 'Expense',
    emoji: '🧾',
    accentColor: '#0284C7',
    softBgColor: '#E0F2FE',
  },
  {
    id: 'cat_shopping',
    name: 'Shopping',
    type: 'Expense',
    emoji: '🛍️',
    accentColor: '#7C3AED',
    softBgColor: '#EDE9FE',
  },
  {
    id: 'cat_health',
    name: 'Health',
    type: 'Expense',
    emoji: '🩺',
    accentColor: '#DC2626',
    softBgColor: '#FEE2E2',
  },
  {
    id: 'cat_personal',
    name: 'Personal',
    type: 'Expense',
    emoji: '⭐',
    accentColor: '#EA580C',
    softBgColor: '#FFEDD5',
  },
  {
    id: 'cat_salary',
    name: 'Salary',
    type: 'Income',
    emoji: '💰',
    accentColor: '#059669',
    softBgColor: '#D1FAE5',
  },
  {
    id: 'cat_business',
    name: 'Business',
    type: 'Income',
    emoji: '💼',
    accentColor: '#0D9488',
    softBgColor: '#CCFBF1',
  },
  {
    id: 'cat_return',
    name: 'Credit Return',
    type: 'Income',
    emoji: '💳',
    accentColor: '#0284C7',
    softBgColor: '#E0F2FE',
  },
  {
    id: 'cat_gift',
    name: 'Gift',
    type: 'Income',
    emoji: '🎁',
    accentColor: '#9333EA',
    softBgColor: '#F3E8FF',
  },
];

export const DEFAULT_WALLETS: Wallet[] = [
  {
    id: 'w_cash',
    name: 'Cash',
    type: 'Cash',
    openingMinor: 4500000, // Rs 45,000.00
    icon: '💵',
    color: '#10B981',
    currencyCode: 'LKR',
  },
  {
    id: 'w_combank',
    name: 'Commercial Bank',
    type: 'Bank',
    openingMinor: 12500000, // Rs 125,000.00
    icon: '🏦',
    color: '#2563EB',
    currencyCode: 'LKR',
  },
  {
    id: 'w_savings',
    name: 'Savings',
    type: 'Savings',
    openingMinor: 25000000, // Rs 250,000.00
    icon: '🐷',
    color: '#EC4899',
    currencyCode: 'LKR',
  },
];

const now = Date.now();
const DAY_MS = 86400000;

export const INITIAL_TRANSACTIONS: Transaction[] = [];
