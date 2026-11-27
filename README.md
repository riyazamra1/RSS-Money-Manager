# RSS Money Manager

RSS Money Manager is an Android personal-finance application in active development.

## Project source of truth
- **GitHub:** [riyazamra1/RSS-Money-Manager](https://github.com/riyazamra1/RSS-Money-Manager)
- **Full requirements and acceptance criteria:** [REQUIREMENTS.md](REQUIREMENTS.md)
- **Android application ID:** `com.riyaz.rssmoneymanager`)

The requirements document consolidates the project brief, RSS KIT design/account expectations, finance features, data integrity rules, offline/backup/cloud boundaries, security, CI/release process and a source-inspected implementation status snapshot.

## Current feature areas
- Dashboard and recent transactions
- Income, expenses and transfers
- Accounts and wallets
- Categories
- Budgets and savings goals
- Reports/statistics entry point
- RSS KIT-style navigation menu and settings pages

Feature presence in source does not automatically mean the feature is fully tested or production-ready. Consult [REQUIREMENTS.md](REQUIREMENTS.md) for implementation status and acceptance criteria.

## Build
The repository includes a GitHub Actions workflow named **Android Debug APK**. To start a manual build, open **Actions → Android Debug APK → Run workflow** on the `main` branch. The workflow builds the debug APK and uploads it as an artifact. A workflow configuration or source commit is not evidence that a build succeeded; verify the run and artifact before distributing.

## Development rule
Continue the existing application. Preserve working behavior and user data. Update [REQUIREMENTS.md](REQUIREMENTS.md) whenever a requirement or implementation status changes. Never report an unverified build, test, sync, backup or release as successful.
