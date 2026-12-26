# RSS Money Manager — Changelog

## [Unreleased]

# Changelog

## [1.35] - 2026-12-26
- Add a separate normal Balance Card (with Transactions/Calendar tabs, centered balance, eye toggle, Income/Expenses, and RSS barcode) and a compact Scroll Sticky Header Card with live scrolled date, income, and expense totals.
- Add smooth animated cross-fade and slide transitions between the normal and sticky balance cards with zero sudden jumping.
- Fix live sticky date, income, and expense tracking when scrolling both small (<=100) and large (>100) transaction histories using accurate base-currency totals.
- Fix transaction history bottom clipping and restore silky-smooth native scrolling and fling momentum across all list sizes.
- Add the new RSS Budget Summary home-screen widget (5 home-screen widgets total).
- Run APK update downloads in the background even when the app is closed, showing the "Update Download Completed" notification with the RSS app logo when ready.
- Add a fixed modern two-row summary to the full-screen Search page with live counts and category totals.
- Make the numeric keypad Done action move focus to Description and open the Android text keyboard, and add a Search Clear control beside Wallet.
- Polish Theme Studio controls and shorten returning-user splash transitions while reducing hidden-tab refresh work.

## [1.34] - 2026-12-16
- Replace the main Wallet full-screen picker with an inline selector matching Category Grid/Tree layout, sizing, selected-state styling, and expand/collapse behavior.
- Preserve each wallet’s configured icon and account colour in the inline wallet selector.
- Match the Split Wallet action text colour to the blue used by **+ Add line item**.
- Add a visible **Cancel Split** action that exits split mode and clears temporary split rows without changing the transaction description or amount.

## [1.33] - 2026-12-16
- Show the successful remote-sync notification only once after the first successful sync on a device; background synchronization continues normally.
- Open saved transactions in the same full-page editor layout used for editing, keeping transaction viewing and editing consistent.
- Replace the edit-screen duplicate action with a clearly labeled Copy control.
- Place the Split control beside the wallet selector for quicker access to split-wallet allocation.
- Refine the amount, operator, quantity, and total row into a compact single-row layout while retaining the existing transaction details.
- Move **+ Add line item** into the short-description field on the same row.
- Remove the duplicate top Save action; retain the bottom **Save Transaction** button.
- Match the wallet picker to the category picker with Grid and Tree views, using each wallet's configured icon and color.
- Keep restore behavior unchanged in this update.

## [1.31] - 2026-12-15
- After CSV, local, and Google Drive restores, reset the transaction history filter to All so the full restored history is visible instead of a stale daily filter.
- Reload restored transactions from Room without parsing the 10k+ row SharedPreferences JSON snapshot on the UI thread, preventing the post-restore app freeze.
- Increment Android version to 1.31.

## [1.30] - 2026-12-15
- Correct external CSV import field mapping: Category maps to app Category, Description maps to app Description, and Memo maps to app Note.
- Avoid loading the large legacy SharedPreferences transaction JSON snapshot during normal startup, reducing the risk of splash-screen startup crashes after restoring extensive transaction history.
- Add regression tests for CSV Description and Memo mapping.
- Increment Android version to 1.30.

## [1.28] - 2026-12-15
- Enable SQLite write-ahead logging and serialize Room write transactions to reduce database lock contention during startup and imports.
- Increment Android version to 1.28 (fallback version code 431).

## [1.27] - 2026-12-15
- Make CSV restore exclusive with RSS Core sync so a cloud pull cannot overwrite newly imported history.
- Verify the full transaction count after CSV import and persist the restored snapshot before refreshing the UI.
- Map external CSV Description text into RSS Memo, preferring an explicit Memo/Notes column when available.
- Reject blank or invalid transaction dates instead of silently moving historical entries to today.
- Reload restored transaction history directly from Room to avoid parsing large JSON snapshots on the UI thread.
- Increment Android version to 1.27 (fallback version code 430).

## [1.26] - 2026-12-15
- Add RSS Core email/username + password sign-in alongside the existing email OTP option.
- Verify passwords only on RSS Core; never store password hashes or plaintext passwords on Android.
- Complete Set/Forgot Password through the server-side OTP-authorized password reset flow.
- Prevent a previously synced empty workspace caused by deleting data from restoring the stale cloud snapshot; sync the deletion to RSS Core.
- Add regression coverage for delete-all cloud synchronization.

## [1.25] - 2026-12-15
- Restore the complete transaction history across all dates and verify the restored row count in one atomic database transaction.
- Prevent backup creation from selecting a shorter transaction list when a fuller Room or preference snapshot is available.
- Record transfer fees as **Bank Commission** under **Bank**, charged against the transfer's source wallet.
- Automatically create the Bank parent and Bank Commission expense category when they are missing.
- Add drag-and-drop reordering for wallets and categories.
- Update the wallet balance card footer to RSS Money Manager branding with a colorful barcode.

## [1.24] - 2026-12-14
- Fixed parsing of external CSV date/time values such as `12/14/2026, 8:14 PM`.
- Batch-imported large CSV transaction sets inside one Room database transaction.
- Optimized wallet balance recalculation to a single pass over imported transactions.
- Added visible restore progress and error reporting; restore stops if the emergency pre-restore backup cannot be created.
- Automatically creates wallets and categories present in the imported CSV. Subcategories, recurring schedules, goals, budgets and debts are only restored when the source file contains records for them; this CSV does not.

## [1.23] - 2026-12-14
- Update the swipe-to-delete regression test to inspect and interact with the custom branded Android Dialog used by the app, rather than expecting an AlertDialog.
- Bump Android version to 1.23 (fallback version code 426).

## [1.22] - 2026-12-14
- Add View, Edit, Duplicate, and Delete actions for savings goals, recurring schedules, and payable/receivable debt records.
- Goal duplication starts a fresh savings-progress history; debt duplication starts with the original amount outstanding; recurring schedule duplication creates an independent active schedule.
- Add custom branded confirmation popups with rounded surfaces, colorful icon badges, and prominent action buttons for transaction and feature-record actions.
- Require confirmation before deleting goals, debts, and recurring schedules from their list and editor actions.

## [1.21] - 2026-12-14
- Expand transaction history day cards to the full screen width while keeping transaction content aligned with the existing page inset.

## [1.20] - 2026-12-14
- Remove the redundant Show action from the compact transaction details screen.
- After confirming Duplicate, create the copy with today's date and open that new transaction directly in the editor for review and changes.

## [1.19] - 2026-12-14
- Require an explicit confirmation before postponing an available in-app update.
- Prevent the update details page from being dismissed accidentally with Back or an outside tap.
- Keep the APK download inactive until the user chooses Update Now.

## [1.18] - 2026-12-14
- Rebuild appearance settings around an Appearance ON/OFF switch and Light, Dark, or System modes.
- Show the main-screen appearance toggle only while Appearance is enabled.
- When disabled, follow the device system theme while preserving the selected mode for re-enabling.
- Centralize theme application and avoid repeated AppCompat night-mode changes.
- Add regression tests for enable/disable and quick-toggle visibility.

## [1.17] - 2026-12-14
- Configure transaction detail sheet geometry before display to prevent the center-to-bottom jump.
- Show Show, Edit, Delete, Duplicate, and Template actions directly on the normal transaction view.

## [1.16] - 2026-12-14
- Keep transaction details in a large bottom-anchored sheet, leaving the upper part of the current screen visible.
- Preserve the scrollable transaction details, receipt controls, and existing Edit, Duplicate, Template, and Delete actions.

## [1.15] - 2026-12-14
- Open a transaction in a near-full-height mini detail screen with structured form-style fields and complete transaction information.
- Keep receipt viewing and the existing edit, duplicate, template, and delete actions available from transaction details.

## [1.14] - 2026-12-14
- Expand transaction detail sheets to a half-screen view with key transaction metadata and receipt-image deletion.
- Allow receipt images to be removed while editing a transaction without deleting the transaction itself.
- Enable horizontal swipe navigation between category and savings-goal tabs; keep category management aligned to Grid and Tree view modes.
- Smooth screen and tab transition animations.

## [1.13] - 2026-12-13
- Separate transaction tap-to-view from long-press actions; swipe left confirms edit and swipe right confirms delete, with row-position recovery on every dialog dismissal.
- Keep upcoming recurring entries readable in transaction history while preventing edits and deletion of virtual preview rows.
- Add a date and execution-time picker to recurring schedules, defaulting new schedules to the current date and time.
- Save and restore recurring schedule memo text and use that memo when a scheduled transaction is created.
- Replace recurring schedule category and wallet popups with full-screen selection pages.
- Add the future recurring transaction display preference and its explanatory text.
- Keep the lock-screen date and clock at the top and the Razeen Smart Solution logo anchored at the bottom.
- Center only the PIN indicators, prompt, keypad, and Forgot PIN action in the flexible middle area; keep the header branding full-size and fixed.
- Improve PIN indicator and keypad alignment, slightly enlarge the digits, and use regular-weight numbers.
- Publish the signed debug APK as a public stable GitHub Release so the in-app updater can discover and download it.

## [1.12] - 2026-12-13
- Vertically center the complete PIN lock-screen content group within the available viewport, while keeping the Razeen Smart Solution logo fixed at the bottom.
- Center the PIN indicator circles and numeric keypad on the lock screen.
- Enlarge the PIN circles and keypad digits, with keypad digits rendered in regular (non-bold) weight.
- Show new transaction dates in day-month-year format.
- Keep transaction history cards full-width and remove the Grid view option.
- Keep APK updates downloading through a persistent foreground WorkManager task, even after the app is dismissed or its Activity is closed.
- Show download progress in the app and Android notification, with a Cancel Download action available from both places.
- Verify the downloaded APK before saving it and notify the user when it is ready; tapping Install opens Android's package installer for approval.

## [1.11] - 2026-12-13
- Position the date and clock at the top of the lock screen, with RSS Money Manager logo directly below.
- Anchor the Razeen Smart Solution logo at the bottom edge of the full-screen lock overlay.
- Remove the fingerprint and delete-key card backgrounds, borders, and elevation while preserving their icons and actions.
- Add regression coverage for lock-screen logo order, footer anchoring, and transparent utility controls.
- Make the PIN lock screen full-screen with system bars hidden and no outer card margins.
- Launch Android's native biometric prompt automatically when fingerprint unlock is available, with a simple PIN fallback and no intermediate fingerprint redirect screen.
- Add regression coverage for direct biometric prompting and PIN fallback.
- Refine the PIN lock screen with a rounded, elevated card, balanced keypad spacing, and improved compact-screen layout.
- Replace the full-screen biometric stage with a bottom-anchored biometric popup containing the app logo, fingerprint action, PIN UNLOCK fallback, and Razeen Smart Solution branding.
- Keep the home balance summary pinned above transaction history during scrolling, including initial layout and subsequent scroll changes.
- Add regression coverage for the biometric popup, PIN fallback, and sticky balance behavior at multiple scroll positions.
- Ensure automated APK releases are published as public stable releases so the in-app updater can discover them.

## [1.10] - 2026-12-12
- Rework the fingerprint unlock screen into a dedicated full-screen stage.
- Keep date and live clock at the top, RSS Money Manager logo and fingerprint action centered, and Razeen Smart Solution logo anchored at the footer.
- Preserve the native biometric authentication flow and blue PIN UNLOCK fallback action.
- Add a regression test for biometric screen structure and branded elements.

## [1.9] - 2026-12-12
- Refine PIN screen vertical positioning: move date and clock higher and balance keypad row spacing consistently.
- Keep Razeen Smart Solution logo anchored in the screen footer, separate from PIN-entry content.
- Improve the full-screen biometric unlock layout with a clearly visible PIN UNLOCK fallback action.
- Preserve screenshot-enabled behavior and original RSS Money Manager/Razeen branding.

## [1.8] - 2026-12-11
- Recreate the PIN lock screen and biometric panel to closely match the provided visual reference.
- Refine date/time scale, RSS Money Manager logo placement, four PIN indicators, black numeric keypad, orange/white fingerprint key, and red delete control.
- Add branded biometric unlock panel with PIN UNLOCK action and Razeen Smart Solution logo.
- Enable screenshot capture while the PIN lock screen is displayed.

## [1.7] - 2026-12-10
- Redesign PIN lock-screen surfaces in native Android UI with a cool-neutral card palette, blue PIN indicators and improved keypad styling.
- Fix fingerprint button contrast so the biometric affordance remains visible after the initial prompt.
- Keep the lock screen composed from the repository's original logo resources; no reference screenshot is embedded.

## [1.6] - 2026-12-09
- Adapt the PIN lock card, clock, logo, PIN indicators and keypad sizing for compact-height devices.
- Added the explicit ENTER PASSWORD title, accessible keypad digit labels, and a visible fallback message when biometric setup is unavailable.
- Recreated the PIN unlock screen using the repository's original RSS Money Manager and Razeen Smart Solution logo assets.
- Added the bottom-centered company logo to the PIN card and refreshed the clock, PIN dots, keypad, fingerprint, delete, and Forgot PIN presentation.
- Kept PIN entry, biometric authentication, and RSS Core Forgot PIN recovery callbacks connected.

## [1.5] - 2026-12-08
- Browse transaction history grouped by date, with daily income and expense totals.
- Swipe smoothly between Income, Expense and Transfer when adding a transaction.
- Switch the From and To wallets quickly on the transfer screen.
- Enjoy a steadier home summary and smoother transaction history scrolling.
- Keep the Net Cash Balance, Income and Expenses visible in the compact sticky balance card while scrolling.
- Improved dark-mode stability and reduced unnecessary screen refreshes.
- Update prompts now display the actual features and fixes published for each build.
- Recreated the PIN lock screen layout from the supplied reference, including the bottom-centered Razeen Smart Solution logo and fingerprint/delete keypad controls.

# RSS Money Manager — What's New

Release notes are published with each signed APK and displayed in the app's update screen.

## [1.4] - 2026-12-06
- Improved transaction history category filtering across Income and Expense categories.
- Fixed exact wallet filtering for transactions with split wallet allocations.
- Prevented changing an existing category between Income and Expense while editing.
- Added installed/latest version and build comparison to the update screen.
- Added in-app What's New release notes after an update.
