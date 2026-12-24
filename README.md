# RSS Money Manager (React Edition)

A personal finance and money manager web application ported from the native Android app, featuring offline-first local persistence, multi-currency support, smart budgets, debt tracking, split-wallet payments, and a responsive design.

## Features

- **Full-Width Sticky Balance Header**: Pinned compact sticky header on Transaction History and Account screens that shows net balance, period income, and period expenses in tabular numbers.
- **Auto-Targeting Numeric Keyboard & Calculator**: Custom calculator keypad with arithmetic operators (`+`, `-`, `×`, `÷`, `=`), backspace, and a **Tab key (`Amount ⇄ Qty`)** to instantly jump between Amount and Quantity fields.
- **Mandatory 1–10 Transaction Entry Sequence**:
  1. Date / Time / Recurring schedule
  2. Count (default 1)
  3. Amount (unit price)
  4. Calculated Total (read-only $\text{Count} \times \text{Amount}$ or sum of line items)
  5. Description with real-time **Smart Memory** auto-fill suggestions
  6. Optional Detailed Line Items (hidden when empty)
  7. Category selection with auto-detected emoji badges
  8. Wallet selection with split payments and transfer fees
  9. Hairline separator
  10. Memo and receipt/product photo attachments
- **Accounts & Wallets**: Cash, bank, cards, and savings accounts with derived balances and Sri Lankan bank catalog logos.
- **Smart Budgets**: Overall and category spending targets with circular budget rings, safe daily spending averages, and monthly bar charts.
- **Debt & Loan Tracking**: Lent (receivables) and Borrowed (payables) records with repayment tracking and settlement states.
- **Savings Goals**: Target amounts, current savings progress bars, and deposit history.
- **Analytics & Reports**: Visual breakdowns by category, wallet outflow, and daily spending pace.
- **9-Section Settings**: Management, Configuration, Backup & Restore, Auto Sync, Updates, Security, About, Privacy, and Contact with independent List / Grid / Icon view modes.
- **Security & PIN Lock**: 4-digit PIN with SHA-256 hashing, configurable auto-lock intervals (Immediately, 30s, 1m, 5m, 15m), biometric prompt, and email OTP recovery.
- **Universal CSV & JSON Backup**: Import and export standard CSV spreadsheets and encrypted `.rmm` JSON backups with SHA-256 integrity verification.

## Technology Stack

- **Framework**: React 19 + TypeScript + Vite
- **Styling**: Tailwind CSS v4 with Light, Dark, and System theme support
- **Icons**: Lucide React
- **Persistence**: `localStorage` with decimal-safe integer minor units arithmetic

## Development

```bash
npm install
npm run dev
```

Server runs on `http://0.0.0.0:3000`.
