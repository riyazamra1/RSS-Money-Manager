# RSS Money Manager

RSS Money Manager is an Android personal-finance application in active development.

## Project source of truth
- **GitHub:** [riyazamra1/RSS-Money-Manager](https://github.com/riyazamra1/RSS-Money-Manager)
- **Full requirements and acceptance criteria:** [REQUIREMENTS.md](REQUIREMENTS.md)
- **Android application ID:** `com.riyaz.rssmoneymanager`

The requirements document consolidates the project brief, RSS KIT design/account expectations, finance features, data integrity rules, offline/backup/cloud boundaries, security, CI/release process and a source-inspected implementation status snapshot.

## Implemented and verified feature areas
- Dashboard with live balance, income, expenses and recent activity
- Income, expenses, transfers with strict Count × Amount = Total locked calculation
- Full transaction editor with mandatory 1-10 sequence and optional line items
- Wallets and accounts (Cash, Bank, Card, Savings, Credit, Investment, Other)
- Category management with live updates
- Budgets with real-time expense progress and overbudget notifications
- Savings goals with target dates and progress tracking
- Reports and statistics by period, category, and wallet breakdown
- Multi-currency support (LKR, USD, EUR, GBP, INR, AED, CAD, AUD, JPY, SGD)
- Smart Memory local description-to-category learning with emoji/case normalization
- Debt tracking (Lent/Borrowed, repayment logging, settlement status)
- Recurring transaction manager with daily/weekly/monthly schedules
- Transaction search and type filters (All, Income, Expense, Transfer)
- Local backup and restore with SHA-256 integrity checksum verification
- CSV transaction export compatible with Excel and Google Sheets
- Security & PIN Lock with salted SHA-256 password protection
- RSS KIT-style sliding menu, settings, themes (System, Light, Dark), and information pages
- Automated unit test suite verifying arithmetic, transfers, Smart Memory, and backup integrity

## Build
The repository includes a GitHub Actions workflow named **Android Debug APK**. To start a manual build, open **Actions → Android Debug APK → Run workflow** on the `main` branch. The workflow builds the debug APK and uploads it as an artifact. A workflow configuration or source commit is not evidence that a build succeeded; verify the run and artifact before distributing.

## Development rule
Continue the existing application. Preserve working behavior and user data. Update [REQUIREMENTS.md](REQUIREMENTS.md) whenever a requirement or implementation status changes. Never report an unverified build, test, sync, backup or release as successful.


## Continuation after an interrupted conversation

Read docs/HANDOFF_STATE.md first. It records the latest checked branches, pull requests, CI run, APK artifact, RSS Core dependency and exact remaining work so development can resume in a new conversation without relying on chat history.
