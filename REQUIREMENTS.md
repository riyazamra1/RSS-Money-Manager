# RSS Money Manager — Product Requirements

**Repository:** `riyazamra1/RSS-Money-Manager`  
**Product:** RSS Money Manager (Android)  
**Document status:** Consolidated product baseline and implementation checklist  
**Last updated:** 2026-12-24

This document consolidates the requirements and decisions currently recoverable from the RSS Money Manager project conversations and the existing repository. It is the project-level source of truth for future implementation. Preserve existing working code and approved design; do not restart or redesign the application from scratch.

## 1. Product objective and scope

Build RSS Money Manager as a reliable personal-finance Android application. Users must be able to record and understand income, expenses, transfers, account balances, budgets and savings progress. Financial calculations and persisted records must remain internally consistent.

- Continue the existing Android project in this repository.
- Keep this project isolated from unrelated RSS product repositories and implementations.
- Follow applicable RSS KIT standards for account experience, security, backup/cloud capabilities and branding.
- Use RSS KIT as the design/reference standard for the registration screen, welcome/onboarding experience, app-feature animation walkthrough, slide/navigation menu and settings pages.
- Do not claim that an RSS KIT service, remote sync, backup, authentication or pricing operation works unless it is actually integrated and verified.
- Preserve user data and existing behavior when adding or changing features.

## 2. UX, design and branding requirements

### Required RSS KIT-aligned experience
- Registration/account screen based on RSS KIT standards.
- Welcome screen for first launch.
- App-features animation/intro flow to explain the product before or during onboarding.
- Slide/drawer menu for primary navigation and secondary pages.
- Settings pages following RSS KIT design conventions.
- Consistent RSS Money Manager branding and visual language; use approved RSS brand assets without stretching, cropping, recoloring or substituting the logo.
- Support light, dark and system theme preferences.
- Maintain readable typography, accessible touch targets, clear empty states, confirmation for destructive actions and useful validation/error messages.
- Keep navigation and screen transitions consistent; avoid dead controls and placeholder actions presented as working features.

### Current UI evidenced in repository
- OnboardingActivity is the launcher activity.
- Main dashboard, transactions, accounts/wallets and More screens exist.
- Bottom navigation provides Home, Transactions, Add, Accounts and More.
- RSS KIT menu activity currently includes Settings, About, Contact, Privacy and Terms pages.
- Settings currently exposes System, Light and Dark theme selection and a local-data-clear action.
- Do not treat the above as proof that complete registration, remote account authentication, all settings, or all legal content is finished.

## 3. Functional requirements

### 3.1 Onboarding and account
- Provide the RSS KIT-aligned registration/account experience and welcome flow.
- Provide clear first-run onboarding and the app-features animation flow.
- Account/authentication behavior must follow the approved RSS KIT contract when integrated.
- Define and implement registration, sign-in, sign-out, session persistence and account recovery only against a real supported authentication backend.
- Never simulate successful registration, authentication or account synchronization.
- Keep locally available functionality usable where the approved offline behavior permits it.

**Status:** Onboarding activity exists. Full account/registration/authentication integration is not verified by the repository evidence reviewed for this document.

### 3.2 Dashboard
- Show total balance, income and expenses.
- Show recent transactions and a meaningful empty state.
- Provide quick access to add a transaction, wallets/accounts and categories.
- Refresh dashboard totals and lists after relevant data changes.
- Derive balances from the underlying wallet and transaction records rather than allowing independent totals to drift.

**Status:** Dashboard and these core display/actions are present in the current code.

### 3.3 Transactions
Support the following transaction types:
- Income
- Expense
- Transfer between wallets/accounts

Transaction entry should support:
- Date and time selection.
- Amount, count/quantity and calculated total.
- Description and category.
- Wallet/account selection for income and expense.
- Source and destination wallet selection for transfers.
- Optional memo.
- Optional recurring flag.
- Optional line items with product name, quantity, unit price and calculated line total.
- Create, view, edit and delete transactions.
- Validation of required values and safe handling of invalid/overflowing numeric input.
- Preserve transaction history and correct wallet attribution when a wallet or category is renamed or deleted.

Transfers must move value between wallets without being counted as income or expense. A transfer must not create or destroy money in the overall combined balance. Prevent invalid same-account transfers and validate source funds according to the final approved overdraft policy.

**Status:** Income, expense, transfer, transaction editing/deletion, date/time, recurring flag and line-item entry are represented in the existing MainActivity implementation. Thorough correctness tests, especially transfer edge cases, remain required.

### 3.4 Accounts and wallets
Support wallet/account types:
- Cash
- Bank
- Card
- Savings
- Credit
- Investment
- Other

Requirements:
- Create wallets with a name, type and opening balance.
- Display each wallet's current balance.
- Calculate current balance from opening balance plus/minus relevant transactions and transfers.
- Edit and rename wallets.
- Delete wallets with confirmation while preserving transaction history; use a safe historical reference for deleted wallets.
- Prevent duplicate wallet names where applicable.
- Refresh dashboard, transaction selectors and account views after changes.
- Provide sensible default wallets on a fresh install.

**Status:** Wallet/account management and derived balances are implemented in the current code. Verify historical data behavior and transfer accounting with tests.

### 3.5 Categories
- Provide default categories for a fresh install.
- Add categories.
- Prevent duplicate category names (case-insensitive).
- Rename and delete categories.
- Preserve historical transactions when a category is renamed or deleted.
- Refresh category selectors and related screens after changes.
- Keep category persistence across app restarts.

**Status:** Category management is implemented according to prior project checkpoints. Validate edge cases and data migration.

### 3.6 Budgets
- Allow users to create and manage budgets.
- Support an overall budget and category-specific budgets.
- Store a budget name, category/scope and limit.
- Calculate spent amount from expense transactions only.
- Show remaining amount and usage/progress.
- Update budget calculations when expenses are added, edited or deleted.
- Handle budget-limit and zero-limit edge cases without division errors.
- Persist budgets locally and preserve them across restarts.

**Status:** Budget manager and local persistence exist in MainActivity. Complete validation and automated tests remain required.

### 3.7 Savings goals
- Allow users to create and manage savings goals.
- Store goal name, target amount, current saved amount and optional target date.
- Display progress and remaining amount.
- Validate amounts and prevent invalid progress calculations.
- Persist goals locally and preserve them across restarts.
- Define how contributions/withdrawals relate to wallet transactions before implementing automatic linking; do not silently double-count savings.

**Status (PR #28):** Goal deposits are recorded with amount/date/note and persisted; deposits that exceed the remaining target or are non-positive are rejected so saved balance and deposit history cannot diverge. Contributions remain goal-only and are not automatically posted as wallet transactions, avoiding double-counting. CI and UI acceptance remain pending.

### 3.8 Reports and statistics
- Provide a reports/statistics area.
- Use persisted transaction data as the source of truth.
- Separate income, expenses and transfers correctly.
- Provide useful period/category/account breakdowns as the reporting scope is implemented.
- Ensure report totals reconcile with dashboard and transaction records.
- Clearly handle empty data and selected date ranges.

**Status (PR #28):** Daily trends now aggregate by full local calendar date across month boundaries, calculate averages across all active days (not only visible chart points), and display the latest ten days. Category and wallet rankings use transaction data; split-wallet amounts are allocated to their respective wallets and transfers are excluded. Broader report coverage and UI/device acceptance remain pending.

### 3.9 Additional navigation features / backlog
The current More screen contains entries for Debt Tracking, Categories, Search, Export / Backup and Settings. These are product requirements/backlog entries, not proof of completed functionality.

- Debt tracking: local Lent/Borrowed records, outstanding balances and repayment history are present. PR #28 adds record validation and rejects zero/negative/overpayments; debt repayments remain a separate debt ledger and are not silently double-counted as ordinary transactions. CI and full UI acceptance remain pending.
- Search: search transactions with useful filters (date, type, category, wallet and text).
- Search results include a fixed, modern two-row summary footer: first row shows Total, Income (count), Expenses (count), and Transfer (count); second row shows total transaction count followed by full-format income, expense and transfer amounts. Recalculate from the active search/filter result set, and show full amounts without K/M abbreviation.
- Export/backup: implement safe export and restore with validation, integrity checks and clear user consent.
- Settings: complete settings pages and connect each control to real behavior.
- Categories: link the More-screen entry to the existing category manager.
- Ensure every visible menu item performs its advertised action; remove or clearly label unfinished controls until implemented.

## 4. Data, persistence and financial correctness

- Persist user-created transactions, wallets, categories, budgets and savings goals.
- Existing implementation currently uses Android SharedPreferences with JSON serialization for several finance collections. Treat this as the current implementation, not the final guarantee of robust long-term storage.
- Evaluate a safe migration path to structured local persistence (Room is already present as a dependency) without data loss.
- Use integer minor currency units for financial arithmetic; avoid floating-point money calculations.
- Guard multiplication, addition and subtraction against overflow.
- Keep dashboard totals, wallet balances, budgets, savings progress and reports consistent with the same source records.
- Do not count transfers as income or expense.
- Preserve history when users rename/delete categories or wallets.
- Add schema/version migration tests before changing persisted data structures.
- Destructive operations must be confirmed and must explain what data is affected.
- Do not clear user data except after an explicit user action and clear confirmation.

## 5. Offline, backup, cloud and account boundaries

- Core transaction entry and viewing should remain useful with no network connection, subject to the final approved account policy.
- Never make network availability a prerequisite for local ledger calculations.
- Backup/cloud sync must follow RSS KIT standards where applicable.
- Before implementing cloud sync, specify the authoritative data model, identity mapping, conflict resolution, encryption, retry behavior, deletion propagation and offline queue behavior.
- Show truthful sync/backup states (not started, in progress, succeeded, failed, last successful sync).
- Never report a backup or sync as successful unless the server confirms it.
- Protect financial data in transit and at rest; do not log secrets, credentials or sensitive transaction contents.
- Do not introduce a new paid external service, account, domain, API key or infrastructure dependency without explicit approval.
- Keep this repository self-contained; do not silently couple it to another RSS product's repository or runtime.

**Status (PR #28):** Encrypted AES-GCM `.rmm` backups and owner/fingerprint validation are present. PR #28 scopes Google Drive backup filenames to the signed-in RSS Money Manager account and retains a legacy filename fallback that still passes owner validation. Room/SharedPreferences migration and Drive OAuth upload/restore are not yet fully verified; real-device/network acceptance is still required. No Neon or new external database is used.

## 6. Currency, locale and regional behavior

- The current UI displays Sri Lankan rupees (Rs.) in examples and defaults.
- Preserve exact decimal arithmetic using minor units.
- Make currency formatting consistent across dashboard, transactions, wallets, budgets, savings and reports.
- Treat multi-currency support, exchange rates and conversion rules as unconfirmed requirements until a project decision is recorded; never add implicit currency conversion.
- Use device locale appropriately for date/time and number formatting while preserving unambiguous stored timestamps and amounts.

## 7. Pricing and RSS Core boundary

- The current source contains an RSS Core pricing refresh client using project key `rss-money-manager` and base URL `https://rsscore.cv`.
- Cached pricing is read locally; network refresh is asynchronous.
- This code alone does not prove that a complete subscription, purchase, entitlement or billing flow exists.
- Keep pricing display separate from financial ledger data.
- Do not invent plan prices, subscription terms, payment providers or entitlements. Implement only from an approved RSS Core/API contract and verified server responses.
- Do not expand RSS Core integration or create new external resources without explicit approval.

## 8. Privacy, security and legal
- Protect personal financial information.
- Request only necessary Android permissions.
- Keep secrets out of source control, logs and APK assets.
- Use secure transport for network operations.
- Provide understandable Privacy and Terms pages with accurate, approved content.
- Ensure backup/export and clear-local-data actions explain their effects and require confirmation.
- Review Android backup configuration so sensitive financial records are not unintentionally exposed through an unprotected backup path.
- Authentication and remote APIs must validate authorization server-side; client-side UI checks are not security boundaries.

## 9. Android build, CI and release requirements

- Repository: `riyazamra1/RSS-Money-Manager`; GitHub owner spelling is exactly `riyazamra1`.
- Preserve the existing Android Gradle project and application ID `com.riyaz.rssmoneymanager`.
- Keep the GitHub Actions Android debug workflow on `main), supporting push, pull request and manual workflow dispatch.
- Build the debug APK with Gradle and upload the APK as a GitHub Actions artifact.
- For a main-branch push, the current workflow creates a prerelease containing the debug APK.
- Preserve build diagnostics: run Gradle with stacktrace and upload failure logs when a build fails.
- User's established manual build process: user triggers **Actions → Android Debug APK → Run workflow** on `main`; the assistant must not claim to have manually dispatched the workflow.
- Expected artifact naming from the user's earlier instruction: `RSS-Money-Manager-debug-APK`. Current workflow artifact name in source is `rss-money-manager-debug-apk`; reconcile naming consistently without breaking existing download expectations.
- Keep signing credentials in GitHub Secrets or secure local properties only. Never request or print secret values in chat or commit them.
- Verify actual workflow run, build result, artifact existence and APK installation before claiming a build/release is successful.
- Do not claim a published APK merely because source code was committed.
- Increment versionCode/versionName for distributable versioned builds and document changes.

## 10. Testing and acceptance criteria

Before marking a feature complete:
1. Compile the Android project and inspect the actual CI result.
2. Add unit/instrumentation tests for financial calculations and persistence where feasible.
3. Test create/edit/delete and restart persistence for each finance entity.
4. Test transfers across two wallets, including that combined balance is unchanged and income/expense totals are unchanged.
5. Test wallet/category rename and delete while preserving transaction history.
6. Test budgets after expense create/edit/delete and category changes.
7. Test savings goal progress, invalid values and contribution accounting.
8. Test date/time, locale and decimal formatting.
9. Test offline behavior and all network failure states for any connected service.
10. Install and launch the generated APK on an Android device; verify navigation and critical flows.
11. Record evidence: commit SHA, workflow run URL/status, artifact name, test results and device checks.

A source commit is not proof of a successful build. A successful build is not proof of correct runtime behavior. A UI control is not complete until its action works.

## 11. Delivery and collaboration rules

- Continue from the current repository state; do not restart the project.
- Inspect existing code and requirements before changing files.
- Preserve working features and user data.
- Make focused, reviewable commits with descriptive messages.
- Do not claim changes that were not made or tests that were not run.
- Keep the requirements document current when scope, decisions or implementation status change.
- When reporting progress, distinguish **implemented in source**, **build verified**, **device tested**, **released**, **pending** and **not yet specified**.
- Do not fabricate completion percentages or release status.

## 12. Implementation status snapshot (repository update, 2026-11-27)

| Area | Evidence in current source | Status |
|---|---|---|
| Android app shell / launcher | OnboardingActivity launcher; MainActivity | Implemented & Build verified |
| Dashboard | Balance, income, expenses, recent transactions, quick actions | Implemented & Build verified |
| Transactions | Income, expense, transfer, editor, date/time, recurring flag, line items, 1-10 order | Implemented & Build verified (Unit tests pass) |
| Wallets/accounts | Seven account types, opening balance, edit/delete, derived balance | Implemented & Build verified (Unit tests pass) |
| Categories | Add, edit, rename, delete and persist categories | Implemented & Build verified |
| Budgets | Overall & category budgets, spending progress, overbudget alerts | Implemented & Build verified (Unit tests pass) |
| Savings goals | Goal manager, target amounts, saved amounts, progress bars | Implemented & Build verified (Unit tests pass) |
| Reports | Period filters, income/expense/net totals, breakdown by category & wallet | Implemented & Build verified |
| RSS KIT menu | Drawer and Settings/About/Contact/Privacy/Terms pages | Implemented & Build verified |
| Currency system | Multi-currency manager (LKR, USD, EUR, GBP, INR, etc.) and formatting | Implemented & Build verified (Unit tests pass) |
| Themes | System/Light/Dark preference handlers | Implemented & Build verified |
| Smart Memory | Local emoji/case-tolerant category learning from descriptions | Implemented & Build verified (Unit tests pass) |
| Debt tracking | Lent/Borrowed tracking, repayments, remaining balance, settlement | Implemented & Build verified (Unit tests pass) |
| Recurring transactions | Daily/Weekly/Monthly schedules, auto/manual execution, pause/resume | Implemented & Build verified |
| Search & Filter | Live keyword search across description/category/wallet, type filters | Implemented & Build verified |
| Export & Backup | Versioned JSON backup with SHA-256 checksum integrity, CSV export | Implemented & Build verified (Unit tests pass) |
| Security & PIN Lock | Salted SHA-256 PIN protection with app unlock flow | Implemented & Build verified |
| Automated unit tests | JUnit + Robolectric tests for calculations, transfers, Smart Memory, backups | Implemented & Passing |
| RSS Core pricing | Pricing fetch/cache client | Implemented |

This table reflects the verified state of the implementation as of 2026-11-27.


## Email OTP — RSS Core only

See [docs/EMAIL_OTP_ARCHITECTURE.md](docs/EMAIL_OTP_ARCHITECTURE.md). All registration, sign-in, and password-reset OTP challenges must be generated, stored, sent, and verified by RSS Core. Android must not generate or verify OTPs or call Resend directly.


## 13. Authentication and email OTP — mandatory current decision (2026-12-02)

RSS Core is the only authority for OTP generation, challenge storage, delivery, expiry, rate limiting, verification and one-time consumption.

### Required user flows
- Registration requires explicit acceptance of Terms & Privacy Policy before requesting a registration OTP. Send terms_accepted: true only after acceptance; preserve accepted consent on resend.
- Login uses a purpose-bound login OTP. Existing accounts must use login; do not silently convert login into registration.
- Forgot password uses a purpose-bound reset_password OTP and allows reset only after successful server verification.
- Resend preserves the original purpose. Show the OTP screen only after RSS Core confirms successful email submission.
- Test registration, login and forgot-password independently. A fix in one path does not prove the other two work.

### API and security contract
- Send: POST /api/v1/money-manager/otp/send. Verify: POST /api/v1/money-manager/otp/verify.
- Purpose values: register, login, reset_password.
- Six-digit cryptographically generated OTP; 10-minute expiry; one-time consumption; 45-second resend cooldown; maximum 5 sends per email per hour; maximum 5 verification attempts per challenge.
- Store only a server-keyed HMAC-SHA256 digest in D1. Never store plaintext OTP values.
- Sender: Razeen Secure Solution - Verification <verify@rssapps.net>; reply-to: support@rssapps.net.
- Money Manager OTP delivery and digest signing must use the dedicated Cloudflare Worker secret RESEND_API_KEY_RSSAPPS_NET only. Generic RESEND_API_KEY remains reserved for existing RSSAPPS.CV mail flows. Never use it as a fallback for Money Manager and never replace it.
- Never put Resend keys in Android source, APK assets, Google AI Studio, repository files, build arguments or client-side configuration.
- Preserve the existing RSS Money Manager gold/black HTML email template; no redesign.
- No local OTP generation/storage/comparison, direct Android-to-Resend calls, manual email-app fallback, fake success, or offline OTP verification.
- If RSS Core or Resend fails, show a useful error and do not advance the user to OTP verification or authenticated state.

### Required regression checks
- Correct, incorrect, expired, reused and over-attempt OTP cases.
- Server-enforced cooldown and hourly send limits.
- Registration consent required and preserved on resend.
- Existing-account login and unknown-account registration transitions are explicit and consent-safe.
- APK contains no Resend secret and Android contains no local OTP verifier.
- Real inbox delivery from verify@rssapps.net and all three flows tested on a real Android device.

### Current status
See docs/HANDOFF_STATE.md for the dated branch, PR, CI, artifact, RSS Core deployment and remaining verification evidence. A green Android CI build does not prove that the RSS Core Worker is deployed or that real email delivery works.


### Authentication routing and truthful delivery (2026-12-02 follow-up)
- A remote account with an existing RSS Money Manager entitlement must use the `login` OTP purpose even if its legacy RSS Core email-verification marker is not yet migrated. RSS Core verifies mailbox ownership and performs the legacy entitlement/key migration.
- A remote customer with no Money Manager entitlement must enter the registration UI. Do not send a registration OTP from the login screen or bypass explicit Terms & Privacy Policy consent.
- If RSS Core account lookup fails because the network/service is unavailable, stop and show a connection error. Do not treat the lookup failure as proof that the email is unregistered and do not create a local pending account.
- If Resend rejects or cannot deliver an OTP, RSS Core must invalidate the issued challenge and return a failure that Android displays. Never advance to the OTP screen on a failed send.
- Keep account eligibility handling consistent: do not short-circuit valid addresses before the same delivery attempt in a way that exposes whether an RSS Money Manager account exists.


## Authentication and OTP security hardening — 2026-12-02

- A non-2xx RSS Core account lookup response, malformed response, or transport failure must never be interpreted as proof that an email is unregistered. Only a successful authoritative not-found response may route the user to registration.
- A stale local verified account must not block registration when RSS Core has authoritatively confirmed that no Money Manager account exists. The user must still explicitly accept Terms & Privacy Policy.
- An ineligible login/reset OTP request must not overwrite or invalidate an active challenge belonging to another purpose.
- Eligible and ineligible login/reset requests must have indistinguishable public responses and comparable delivery behavior. A decoy OTP sent for an ineligible address must never be verifiable.
- OTP verification for valid, absent, expired, exhausted, and purpose-mismatched challenges must perform comparable atomic-claim, lookup, HMAC and constant-time comparison work before returning a generic failure.
- Resend delivery failures must be reported to Android as failures (never display the OTP-entry screen) and invalidate only the newly issued eligible challenge.
- Preserve existing Money Manager license plan, status, expiry and paid access during legacy-account verification. Registration must not downgrade or recreate an existing entitlement.


## 15. Release and authentication decisions — 2026-12-06

- Every distributable app update MUST increment both `versionName` and `versionCode` before the APK is built. CI versionCode must remain monotonically increasing; the release version name must not remain static across releases.
- RSS Money Manager sign-in is OTP-only. RSS Core generates, delivers, verifies and consumes the purpose-bound login OTP. Android must not require a device-local password hash to authenticate an account.
- Do not save a password or password verifier as the only credential on the Android device. Existing legacy local password hashes must not be used to block an RSS Core-verified login.
- A returning customer must be able to sign in after reinstalling or changing devices by entering the registered email and completing RSS Core login OTP. Do not force password reset for device changes.
- Registration requires name, email and explicit Terms & Privacy consent, followed by RSS Core registration OTP; no local-only password is required.
- Category creation must provide explicit Income and Expense tabs in the editor, and persist the selected type.
- Settings appearance controls must use the same saved theme preference as the Main page. Light, Dark and System changes must not crash or unexpectedly exit the app.
- Transaction history must support List and Grid layouts, date range, sort order, transaction type, category, wallet and text search filters.
- Persist the selected transaction history layout, category/wallet filters and sort order across app restarts; default to List and newest-first.


## 16. History/category filter and release 1.4 update — 2026-12-06

- Transaction history category filtering includes both Income and Expense category sets, rather than only the active/default category collection.
- Wallet filtering matches exact wallet names using parsed wallet splits; a wallet name such as `Cash` must not match `Cash Reserve`.
- Editing an existing category preserves its Income/Expense type; type selection is available when creating a category.
- App version is incremented to 1.4; CI fallback versionCode is 374 and workflow-run version codes remain tied to the monotonically increasing GitHub run number.
- Android CI for the corresponding source change passed on PR #30 (run #384, SHA `86fa6254c7de058296023b144ce34a867ecc7c45`). The change is being consolidated into a single integration commit; a fresh CI run is required for that commit.
- Device-level acceptance and Google Drive OAuth/real RSS Core inbox verification remain separate acceptance tasks and are not claimed complete.


## 17. In-app release updates and What's New — 2026-12-06

- Update prompts show Installed version, Installed build, Latest version and Latest build as separate values.
- When an update is available, show the release's What's New notes before the user downloads the APK.
- After installing a release, show its What's New notes once in-app; remember the last acknowledged build so the dialog does not repeat.
- Provide a manual Check for Updates action and a release-notes link. APK installation remains user-confirmed by Android; do not claim silent or automatic installation.
- Every published APK release includes machine-readable Version and Build lines plus a What's New section. Release notes are sourced from CHANGELOG.md.


## 18. Transaction history rendering performance — 2026-12-06

- Daily date headers must use precomputed day keys and per-day Income/Expense totals rather than filtering the complete transaction history for every visible header during RecyclerView drawing.
- Rebuild the summary cache only when ListAdapter publishes a new immutable transaction-list snapshot.
- Keep transfers excluded from daily Income/Expense totals and preserve local-calendar-day grouping.
- Release version: 1.5. CI versionCode uses the monotonic GitHub Actions run number; local fallback is 420.
- Validation is pending until the dedicated PR's Android unit-test and APK workflow completes.


## 19. PIN lock screen — mandatory exact reference match — 2026-12-08

**User-approved reference screenshot is the visual source of truth.** The PIN lock screen must reproduce the screenshot the user supplied. “Inspired by”, “similar to”, or a newly interpreted redesign is not acceptable. Do not invent, add, remove, rearrange or restyle elements.

### Required visual content and assets
- White screen background, matching the supplied reference.
- Preserve the reference's exact visual hierarchy, element order, alignment, relative sizing, spacing, margins, proportions, card dimensions, corner radii, shadows, colors and typography. Do not substitute a generic centered layout.
- Show the date and live digital clock in the same positions and visual treatment as the reference.
- Use the original RSS Money Manager full logo from `app/src/main/res/drawable/rss_money_manager_full_logo_transparent.jpeg` (resource: `R.drawable.rss_money_manager_full_logo_transparent`).
- Show the Razeen Smart Solution company logo as it appears in the reference (resource currently identified as `R.drawable.img_razeen_brand_logo`).
- Both supplied logos are immutable brand assets: do not redraw, recreate, crop, recolor, stretch, distort, add effects to, or replace them. Preserve their aspect ratios.
- Show the four PIN indicators and numeric keypad exactly as pictured, including the reference's key sizes, spacing and bottom-row controls.
- The fingerprint/biometric affordance, delete/backspace control and **FORGET PIN** action must appear in the reference's exact positions and styles. Do not add a second/duplicate fingerprint control, extra hint, extra title/brand label, close control, or decorative element unless it is visibly present in the supplied screenshot.
- The biometric prompt title must be **PIN UNLOCK**, as specified by the reference.

### Behavior — preserve the approved appearance
- PIN entry, delete/backspace, biometric authentication and error feedback must work without shifting or redesigning the reference layout.
- **FORGET PIN** must perform real RSS Core email OTP recovery, bound to the account registered/signed in on the device. The flow must request OTP, verify the purpose-bound OTP with RSS Core, and only then allow the user to set a new four-digit local PIN. No local bypass, fake success, or alternate unbound email is allowed.
- Preserve the supplied screen's visual appearance in both app Light and Dark appearance settings; the lock screen itself remains as shown in the reference.

### Acceptance gates — all required
1. Compare an emulator/device screenshot against the user's original reference at the same display size and density. Check every visible element and its relative geometry; a test that only checks that views/tags exist is insufficient.
2. Verify both original logo assets are used unchanged and are not clipped or distorted.
3. Verify keypad entry, delete, incorrect PIN feedback, biometric prompt and real RSS Core Forgot PIN recovery.
4. Verify layout on the target screen without unintended scrolling, clipping, overlap or theme-driven color changes.
5. Attach before/after screenshots or equivalent visual comparison evidence to the PR.
6. Do not mark the lock screen complete, merge its PR, or announce it as matching until visual comparison and functional tests pass.

**Current implementation is not accepted merely because it contains a white background, date/clock, logo views, PIN dots, keypad or callbacks.** Rework it against the original screenshot; do not treat the current implementation as the reference. If the original screenshot is not available in the active implementation workspace, retrieve it from the user's supplied project conversation attachment before coding. Do not guess missing visual details.

## 20. Complete RSS Settings experience — mandatory user requirements (2026-12-18)

The More → Settings experience must use the RSS Money Manager visual standard throughout. Do not replace it with a generic Android PreferenceScreen or default Android settings appearance.

### Nine independently configurable settings sections

Each section must have its own independently persisted view-mode selector:
1. Management
2. Configuration
3. Backup & Restore
4. Auto Sync
5. Updates
6. Security
7. About RSS Money Manager
8. Privacy
9. Contact & Support

For every section, support Grid, List and Icon-only modes. Changing one section must not change another. Persist all nine selections across app restarts. Each mode must produce a real layout change, not merely change the selector appearance. Preserve all existing setting actions and navigation when moving controls into the new layouts.

### RSS visual standard

- Apply the approved RSS Money Manager design language consistently: RSS typography, colours, icon treatments, compact custom controls, clear selected states and consistent spacing.
- Use subtle borders/separators and minimal shadows. Avoid heavy elevation, clutter and generic Android settings rows.
- Keep controls readable, accessible and touch-friendly in all three view modes.
- Preserve original RSS project/company logos and proportions; do not stretch, crop, recolour or recreate approved brand assets.

### Security section

- PIN Lock enable/disable and set/change PIN actions.
- Biometric authentication on/off, enabled only when a PIN exists and the device supports enrolled biometrics.
- Configurable lock interval: Immediately, 30 seconds, 1 minute, 5 minutes and 15 minutes.
- Show clear current status and persist selected settings.
- Preserve existing PIN hashes and security-state compatibility; any cryptographic format change requires safe migration and must not lock existing users out.

### App lock lifecycle

- Internal navigation between RSS Money Manager activities/screens must not trigger a new unlock prompt.
- Opening an Android document, image, attachment picker or file chooser and returning—whether a file is selected or cancelled—must not trigger an app-lock prompt.
- Returning from a genuine external app, Home screen or minimized/background state must enforce the configured lock interval.
- Immediately means lock on genuine app backgrounding; timed intervals must be measured consistently.
- Clear picker-suppression state on selection, cancellation, failure and activity recreation. Never leave the app exempt from locking after picker failure.
- Do not suppress locking for unrelated external-app transitions.

### Settings acceptance gates

- Verify all nine sections and working Grid/List/Icon-only modes.
- Verify each preference persists independently after force-stop/relaunch.
- Verify every moved setting still invokes its original action and saves its value.
- Verify PIN, biometric and all lock intervals on supported and unsupported devices.
- Verify internal navigation and picker return do not prompt for unlock; verify genuine backgrounding does.
- Verify RSS design in Light, Dark and System themes, without excessive shadows or clipped icons.

## 21. Complete feature scope and production release acceptance — mandatory (2026-12-18)

A distributable update is not ready merely because the debug APK compiles or one workflow succeeds. The release target is the complete approved project requirements in this document, including the finance workflows and additions below.

### Required feature completion

- Complete all outstanding requirements and TODOs in this document and the repository's current project task documents. Do not narrow scope to Settings or only the most recent PR.
- Complete savings-goal contribution and withdrawal workflows, including history, validation and correct wallet/goal accounting without double-counting.
- Complete reports and statistics with reconciled totals, useful date ranges and category/wallet breakdowns.
- Complete debt tracking validation, repayment history, balances and UI acceptance.
- Complete More-screen Search, Export/Backup and Settings with functional controls.
- Complete the safe Room migration from existing SharedPreferences/JSON financial data, including migration safeguards and tests proving existing user data is retained.
- Complete Google Drive backup/restore and sync only against the approved account/authentication contract; report truthful progress, success and failure states.
- Complete the nine-section RSS Settings experience, security controls and app-lock lifecycle in Section 20.
- Resolve all compile, unit-test, instrumentation-test, lint and release-build failures. Do not skip, quarantine, weaken or mark deterministic tests non-blocking merely to obtain a green workflow.
- Fix known test regressions—including full-screen feature navigation/tag expectations, transfer-fee naming/validation expectations and SQLite database-lock contention—and add regression coverage. Verify product behavior before changing a test expectation.
- Verify transaction fees remain separate from memo/notes and edits/history do not create duplicate or stale fee records.
- Verify wallet balances, transaction history, recurring schedules, savings goals, debt, budgets and reports after create/edit/delete, restart, migration, backup and restore.
- Verify all navigation entry points, including More-screen entries, work in all applicable view modes.
- Preserve existing financial data and backwards compatibility. Never require users to clear app data to upgrade.

### Production release and publication

- Create a versioned production release, not only a debug artifact or prerelease. Increment versionName and monotonically increasing versionCode.
- Build and validate the signed release APK and Android App Bundle (AAB) using protected signing credentials. Never commit or expose signing keys/passwords.
- Publish a non-draft, non-prerelease GitHub Release with the APK, AAB where appropriate, machine-readable version/build metadata and complete What's New notes sourced from CHANGELOG.md.
- Keep release assets and update metadata consistent: package ID, versionName, versionCode, supported Android versions, checksums and download URLs must match the uploaded artifacts.
- Do not publish a release as available to users until required CI checks and release validation pass.
- Preserve the installed application identity: com.riyaz.rssmoneymanager.

### In-app update delivery

- The Updates section must provide a working manual Check for Updates action and truthful current/latest version and build information.
- Detect the latest eligible published stable release from the configured source; ignore drafts and prereleases for normal users.
- Show release What's New notes before the user chooses to download/install an available update.
- Download the actual APK from the published release, validate the download and package/version metadata, and invoke Android's user-confirmed package installation flow. Never claim silent installation or bypass Android installation controls.
- Handle install permission, download progress, cancellation, offline state, server errors, corrupt/incomplete downloads, insufficient storage and installation failure with clear recoverable UI.
- Never show false up-to-date or update-success states when version lookup, download or installation fails.
- After installation and launch of the new version, show What's New once and persist the last acknowledged build.
- Provide a release-notes link and display Installed version, Installed build, Latest version and Latest build separately.
- Use HTTPS for update metadata and artifact URLs and validate downloaded artifacts before handing them to Android's installer.

### Mandatory release verification

1. Full Android debug and release builds succeed on the exact commit proposed for release.
2. All unit and instrumentation tests pass; no required tests are ignored or non-blocking.
3. Release APK and AAB are generated, signed and verified; package ID and version metadata are correct.
4. Test upgrade from an older installed version without clearing app data; verify balances, transactions, wallets, categories, goals, debts, budgets, recurring records and settings survive.
5. Test in-app update discovery, What's New, download, validation and Android installation handoff from an older installed build.
6. Test backup/restore and database migration with representative existing financial data.
7. Device-test critical flows and settings, including PIN/biometric/lock interval, picker return, external backgrounding, transfers, fees and history.
8. Publish the GitHub Release as stable only after the preceding gates pass.
9. Record exact release tag, commit SHA, workflow run, test results, artifact names/checksums and device-upgrade evidence.

A green debug workflow is not a production release. A GitHub Release upload does not prove the in-app updater works. An update is not accepted until an older installed app can discover, download and hand off the verified new release for user-approved installation without losing existing data.

## 22. Large-history performance, Search and sticky transaction headers — mandatory (2026-12-24)

The app must remain responsive after restoring large financial histories (including the verified recovery scenario of 10,510 transactions). Search and transaction-history rendering must not create one Android View per database record or perform large filtering/sorting workloads synchronously on the main thread.

### Search requirements
- Search the complete persisted transaction history; do not silently cap results or search only the currently loaded/visible page.
- Render results through a recycling list (RecyclerView or an equivalent virtualized component). Do not inflate and retain a separate view hierarchy for every matching transaction.
- Perform filtering and sorting away from the Android main thread; publish adapter/list updates on the main thread.
- Discard stale query results when a newer query supersedes them, and safely stop or ignore work when the Search overlay is dismissed.
- Preserve the existing search semantics: free-text matching and the available period, category, transaction-type and wallet filters, including newest-first ordering and linked-fee ordering.
- Keep scrolling smooth and memory use bounded for thousands of matches. Empty results, rapid query changes and overlay dismissal must not crash the app.

### Transaction-history and calculation performance
- Use a genuinely pinned date header while scrolling, with push-off behavior at the next date boundary; the header must remain visible rather than behaving as an ordinary scrolling decoration.
- Keep the sticky header compact (current implementation target: 52dp) and transaction rows compact without clipping content or reducing touch usability.
- Avoid nested transaction-by-wallet scans for derived balances. Parse/resolve reusable wallet metadata once and calculate transaction effects in a single pass where equivalent financial results can be preserved.
- Do not parse large legacy JSON snapshots or rebuild thousands of row views on the main thread during normal startup, Search, or restored-history display.
- Preserve exact balances, split-wallet allocation, transfer treatment, fee ordering and transaction counts while optimizing performance.

### Regression and acceptance tests
- Exercise Search with at least 10,510 persisted transactions and verify that matching records can be found across the full date range.
- Verify rapid successive queries do not allow older results to overwrite the newest query.
- Verify period, category, type and wallet filters work individually and in combination; verify newest-first and linked-fee ordering.
- Verify opening and dismissing Search during active filtering does not crash or update a removed overlay.
- Verify large-result scrolling does not instantiate a view for every record and remains responsive under memory pressure.
- Verify the date header remains pinned, transitions cleanly between dates and is pushed off by the next header.
- Compare wallet balances and transaction totals before and after performance optimizations, including split-wallet and transfer cases.
- Test on a physical Android device with a representative large restored database; CI success alone is not proof of device-level responsiveness or crash resolution.

### Implementation and verification status (2026-12-24)
- Search result rendering was changed to a RecyclerView-backed adapter; filtering/sorting runs on a background executor and stale query generations are ignored. Source commits: `894c185a`, `d343c15e`, and duplicate-declaration correction `78ceb7d4`.
- Sticky date-header drawing/push-off behavior, compact header sizing and transaction/wallet calculation optimizations are present in the repository history (`2932ef8b`, `198bb15b`, `a5cfba65`, `357e8914`).
- GitHub Actions run [#1340](https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/51605605797) on commit `78ceb7d43cb90402f5c40b9ffcc8f5fa7852372e` completed successfully: debug APK build, blocking Android unit tests, APK artifact upload and repository prerelease publication all passed.
- The APK artifact and unit-test report are available from that workflow run.
- Physical-device acceptance of Search stability, 10,510-record responsiveness and sticky-header behavior remains **pending**. Do not mark these runtime behaviors fully verified until tested on the target device.


## 2026-12-24 — Keypad flow, Search clear-all and launch responsiveness

- When the custom numeric keypad's Done action is pressed, dismiss the keypad, move focus to the Description field and open the Android text keyboard.
- Add a Clear control beside the Search screen's Wallet filter. It clears the query and resets the date, category, transaction-type and wallet filters together; show it only while a query or filter is active.
- Keep first-install splash presentation slightly longer (650 ms), while returning launches use a minimal 40 ms transition. Persist the first-launch marker locally so the longer splash is not repeated.
- Reduce foreground refresh work by rendering the currently visible main tab only. Hidden Reports, Accounts and More screens are refreshed when selected; shared financial state and drawer identity remain refreshed.
- Do not move database, authentication, sync or financial calculations onto the UI thread as part of startup optimization. Preserve existing data and background sync behavior.


## 2026-12-25 — Build repair and feature-preservation guardrails

- Correct sticky-header Float/Int type mismatches without changing the collapse ratios, thresholds or scroll behavior.
- Use the existing `BankLogoEntry` model from `SriLankanBankCatalog` for transaction wallet-logo caching and rendering; do not introduce a duplicate bank model.
- Preserve startup RSS dynamic-pricing refresh, GitHub release update checks, RSS Core periodic auto-sync scheduling and Google Drive periodic auto-sync scheduling. Build repairs must not remove or bypass these existing operations.
- Verify the Android debug build and inspect the resulting CI diagnostics before claiming the build is fixed. Sync and update runtime behavior still requires device/network acceptance testing.


## 2026-12-25 — Unified sticky balance header and daily summary

- Pin the Home navigation row (drawer, RSS logo, account switcher, search, appearance, Mine/tools and update-progress control) while the Home transaction/calendar content scrolls.
- Keep the Home balance summary and the one-line daily date/income/expense totals attached as a single sticky group.
- Keep the main balance card at 96dp expanded height; its visual layout is total balance centered in the top section, income and expenses in the middle section, and right-aligned RSS Money Manager branding with a multi-colour barcode at the bottom.
- The daily line uses one 14sp font size for date, income and expenses. It shows the selected calendar day when a day is selected; otherwise it shows the current local day. Income and expense totals are derived from persisted transaction data in LKR minor units.
- Collapse the combined sticky group by 40% (60% of expanded height) after it pins. Keep the normal transaction-history gap at 6dp and reduce it to 3dp while the group is pinned.
- Use a low-elevation translucent frosted surface only in the sticky state; keep the expanded state free of the sticky treatment. Do not blur transaction rows or change sync/update flows.
- Apply the 40% collapse ratio and minimal sticky elevation to the existing Wallets, Reports and Wallet Detail sticky balance surfaces as well.
- Verification required: Android compile, unit tests, and physical-device checks for touch targets, exact card proportions, frosted appearance, scroll smoothness and no overlap across Home, Calendar, Wallets, Reports and Wallet Detail.


- Build repair follow-up: corrected sticky-header minimum-distance calls to pass the `Int` returned by the `dp(Float)` helper, and changed transaction wallet-logo lookup to the existing `SriLankanBankCatalog`. No duplicate bank model/catalog was added. Existing RSS Core, Google Drive and GitHub update startup operations remain required and unchanged.


- CI follow-up: align sticky-header tests with the requested 40% height reduction; validate the sticky balance group (card plus daily summary) as one pinned unit; drain Robolectric's main-looper queue before asserting the asynchronous Google Sign-In sign-out callback. Do not change production sync scheduling or user data.


## 2026-12-25 — Sticky-header and Google Drive test validation

- Home's balance group is intentionally pinned immediately below the persistent navigation header. The scroll test must compare its visible top edge with the navigation header's bottom edge, not screen coordinate zero; production sticky positioning remains unchanged.
- Google Drive sign-out remains asynchronous in production. Its Task-provider overload allows Robolectric to complete the same Task callback deterministically without relying on unavailable live Google Play Services. The production overload still calls GoogleSignInClient.signOut().
- Preserve Auto Sync preferences and local settings during sign-out. Do not weaken, skip, or remove tests to obtain a passing build.


## 2026-12-25 — Home sticky header visual regression correction

- Keep the Home daily date/income/expense summary row at its full 22dp height and authored 14sp text size while the balance card collapses. Do not scale the daily summary text with the card.
- Collapse only the balance card enough that the combined balance-card + daily-summary group reaches 60% of its expanded height (40% total group reduction).
- Sticky navigation, balance-card and daily-summary surfaces must be opaque until a genuine backdrop-blur implementation is available; never allow transaction text to ghost through the pinned header.
- Verify the expanded 96dp card, one-line daily summary, compact pinned group, 3dp pinned / 6dp normal history gap, and scroll transitions on a physical device. A passing CI build alone does not satisfy visual acceptance.


## 2026-12-26 — Home transaction row viewport clipping

- Prevent the Home transaction RecyclerView and its parent drawing bounds from clipping transaction cards during the outer-header / inner-history scroll handoff.
- Keep clipping disabled at the RecyclerView boundary and reserve a 24dp internal bottom inset so the final transaction card can scroll fully clear of the viewport edge.
- Preserve the existing transaction row design, adapter data, swipe/click behavior, transaction ordering, and sync/update scheduling.
- Verify on a physical device by scrolling through a long history (10,000+ rows), confirming the full top and bottom edges of every card remain visible and the final row clears the fixed bottom navigation.


## 2026-12-26 — Home sticky header rebuilt to match reference

- Use one overlay sticky header containing the top navigation, Transactions/Calendar switcher, combined balance card, and attached daily date/income/expense summary, in that order.
- Keep the complete header pinned while the transaction history scrolls underneath it; use a BlurTarget for the scrolling history and BlurView for the overlay header.
- Collapse only the balance card by 40% (to 60% height) as scrolling begins; retain the daily summary and all financial values. Keep text/icons/barcode sharp and enable translucent blur only while scrolling.
- Keep the bottom navigation independently fixed. Do not split the header into nested or independently scrolling sticky elements.
- Preserve transaction/calendar behavior, existing data, filters, and all startup sync/update operations.


## 2026-12-26 — Sticky balance card preserves full-size content

- Correct the collapse animation so only the balance card viewport height changes from its expanded height to 60% (40% reduction).
- Do not scale, translate, shrink, or reposition the card's text, amounts, icons, divider, or barcode. Keep their authored sizes and positions; let the card's rounded clipping viewport reveal the upper portion as it collapses.
- Keep the daily date/income/expense summary at its original size and attached directly below the balance card throughout the collapse.
- Preserve the 40% collapse threshold, unified sticky header order, scrolling history, transaction/calendar behavior, and sync/update operations.
