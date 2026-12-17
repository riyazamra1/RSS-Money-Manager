# RSS Money Manager — Continuation / Handoff State

Last checked: 2026-12-02 (Asia/Colombo)
Repository: https://github.com/riyazamra1/RSS-Money-Manager
Default branch: main
Application ID: com.riyaz.rssmoneymanager

This is the operational handoff for continuing work after a ChatGPT conversation closes. Read this file, REQUIREMENTS.md, AGENTS.md and CODEX_MASTER_TASK.md before changing code. This status record is not proof that pending work is complete.

## Non-negotiable rules
- Continue the existing Kotlin Android application. Do not restart, redesign or remove working features.
- Preserve user data, RSS branding, the existing gold/black Money Manager email template and application ID.
- Keep requirements and status in this repository. Update this file when branches, PRs, builds, artifacts, deployments or acceptance status change.
- Never commit credentials, API keys, tokens, signing material, user financial data or backups.
- Do not claim source changes are built, CI builds are device-tested, or APIs are live without evidence.
- Do not create external services, accounts, domains, API keys or infrastructure without explicit approval.
- User instruction: inspect and fix pending work, run tests, then build a fresh APK and verify its artifact before sharing it.

## Authentication architecture
RSS Core is the only authority for Money Manager OTP. Android uses:
- POST /api/v1/money-manager/otp/send
- POST /api/v1/money-manager/otp/verify
Purpose values: register, login, reset_password.

OTP policy:
- Six-digit cryptographically generated code; ten-minute expiry; one-time consumption.
- 45-second resend cooldown; maximum five sends per email per hour; maximum five verification attempts per challenge.
- Store only a server-keyed HMAC-SHA256 digest in D1. Never store plaintext OTP values.
- Never generate, store, compare or verify OTPs in Android.
- Never call Resend directly from Android or offer a manual email-app send path.
- Show OTP entry only after RSS Core confirms successful email submission.
- Registration requires explicit Terms & Privacy Policy consent. Include terms_accepted: true only after explicit acceptance; preserve consent on resend.
- Existing accounts must use login. Do not silently turn login into registration.
- Forgot password uses the reset_password purpose.

Mail configuration:
- From: Razeen Secure Solution - Verification <verify@rssapps.net>
- Reply-to: support@rssapps.net
- Money Manager OTP delivery and HMAC digest signing use Cloudflare Worker secret RESEND_API_KEY_RSSAPPS_NET only.
- Generic RESEND_API_KEY remains reserved for existing RSSAPPS.CV mail flows. Do not replace it or use it as a Money Manager fallback.
- Preserve the existing gold/black HTML template. No redesign.
- Never expose or request secret values in chat or commit them.

## GitHub work checked 2026-12-02

### Money Manager PR #8
- URL: https://github.com/riyazamra1/RSS-Money-Manager/pull/8
- Title: Use RSS Core as the only Money Manager OTP authority.
- State at last check: open, not merged.
- Head branch: feat/rss-core-only-otp
- Head SHA: ad3bf6900940f35c22409e65358b5d829cca5d96
- Connector reported mergeable=false at last check. Re-check before any merge action.
- Do not assume this PR is included in main.

### Money Manager PR #9
- URL: https://github.com/riyazamra1/RSS-Money-Manager/pull/9
- Title: Fix RSS Core registration OTP terms consent.
- State at last check: open, not merged.
- Head branch: fix/server-otp-terms-and-auth-flow
- Head SHA: 27b0c4af61d0192aea231824bf7f16f651feb0d0
- Base: main. Last reported mergeable=true.
- Diff adds terms-consent enforcement/request payload, a client test and test stability adjustments.
- Codex code review comment reported completed with no findings for commit 7c6c86bb441a28e5a073f2d935094da805e044cb. This is not a security review.

### Android CI and APK artifact
- Workflow run: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/46807094828
- Run number: 297; event: pull_request; conclusion: success.
- Branch/SHA: fix/server-otp-terms-and-auth-flow / 27b0c4af61d0192aea231824bf7f16f651feb0d0.
- Artifact: RSS-Money-Manager-debug-APK; artifact ID: 15569795899.
- Size: 10,444,512 bytes.
- GitHub artifact SHA-256: d912f8d24bcb4adaaa257d3219b09b9161edc426b71bee430701bfd08d3d9a02.
- Expiry at last check: 2026-12-16 04:07 UTC.
- This artifact belongs to PR #9 head. It is not evidence of a main-branch release or live OTP delivery.
- Earlier run #296 was cancelled; run #293 failed. Run #297 is the latest verified successful Android CI evidence at this checkpoint.

### Separate Google Drive backup workflow failure
- Run #153 failed on the same branch push: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/46807087495
- Diagnose this separately. Do not confuse it with the successful Android APK workflow.
- The run-level API reports total_count=0 and no jobs, so there is no failed job log to inspect at this checkpoint. Investigate the workflow validation/event/check-suite failure from GitHub Actions run details before changing backup code or secrets.

### RSS Core dependency
- RSS Core PR #30: https://github.com/riyazamra1/RSS-Core/pull/30
- Title: Add secure server-authoritative Money Manager OTP endpoints.
- State at last check: open, not merged.
- Head SHA: 8b7eb099583ec1d80f665fd1b5e19eae7881b042.
- Adds Money Manager OTP endpoints and dedicated RESEND_API_KEY_RSSAPPS_NET handling while preserving the generic .cv mail key path.
- Cloudflare TypeScript validation and security review were pending at last check.
- No production Worker deployment was confirmed.
- Therefore live OTP delivery, login and password reset are NOT verified end-to-end, even though Android CI run #297 passed.

## Immediate next work
1. Re-check PR #8, PR #9 and RSS Core PR #30 status and branch heads. Inspect diffs/conflicts; do not merge blindly.
2. Inspect Android PR #9 run #297 jobs, test reports and APK artifact. Confirm the unit-test task ran and retain the artifact digest above.
3. Diagnose failed Google Drive backup workflow run #153 from its job logs. Fix only the evidenced cause without weakening backup integrity/security.
4. Complete RSS Core PR #30 validation and security review. Confirm the dedicated key is used only for Money Manager OTP delivery/digest signing and generic .cv mail remains intact.
5. Do not claim live OTP is fixed until the RSS Core Worker is deployed through the approved process and real delivery from verify@rssapps.net is tested.
6. Test registration, existing-account login and forgot-password independently on a real device. Verify wrong/expired/reused OTP, cooldown, terms consent and delivery errors.
7. Build a fresh APK from the intended integration branch after fixes. Verify tests, CI, artifact name/digest, installation and runtime flows before sharing it.
8. Update this file and REQUIREMENTS.md with actual evidence after each milestone.

## User-reported errors requiring independent regression coverage
- Registration: Could not send verification email. Please try again.
- Login: Login failed. Please verify your email and password.
- Forgot password: Could not send password reset code.
Test these three paths separately. A successful Android build or one successful OTP path does not prove all authentication flows work.

## Continuation prompt
Continue RSS Money Manager from the latest repository state. First read docs/HANDOFF_STATE.md, REQUIREMENTS.md, AGENTS.md and CODEX_MASTER_TASK.md; re-check all linked PRs and workflow evidence before changing code. Continue the immediate next work in this handoff. Preserve existing functionality and email design. Do not claim live OTP success until RSS Core deployment and real inbox/device tests pass.

## Latest continuation checkpoint — 2026-12-02 15:06 UTC

### RSS Core PR #30 — delivery failure fix
- URL: https://github.com/riyazamra1/RSS-Core/pull/30
- Latest head: `62804d1596227603b5bd25cb0ad8c83c83380ee2` on `feat/money-manager-server-otp-rebased`.
- Added explicit non-success response when Resend transport/API delivery fails; the server invalidates the active eligible OTP challenge first. Android already parses HTTP error JSON and displays the `error` field.
- Cloudflare Worker preview build check for this head completed successfully; this is a PR preview build, NOT production deployment.
- RSS Core typecheck and admin/portal validation workflows were queued/pending at last check.
- Codex code review was running; security review had been requested. Do not merge or deploy until review and CI finish.
- Production Worker deployment and real inbox tests remain unconfirmed.

### Money Manager PR #9 — login routing hardening
- URL: https://github.com/riyazamra1/RSS-Money-Manager/pull/9
- Latest head: `8e768e666df541f9f3500305dd3e7d35322b05c9` on `fix/server-otp-terms-and-auth-flow`.
- Synced `docs/EMAIL_OTP_ARCHITECTURE.md` with current main documentation so PR #9 is mergeable again.
- Fixed remote account routing: existing remote entitlements use `login` OTP even when a legacy verification marker is not migrated; unregistered addresses are returned to registration UI for explicit consent; network lookup failures stop rather than being treated as unregistered.
- New Android CI run #305: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/46910218838 — queued at last check. Run #304 for the preceding documentation-only head was cancelled when the next commit arrived.
- Codex code review for this head was running at last check.
- PR #9 was open and mergeable at last check; do not merge until run #305 and review complete.

### Older PR and backup workflow state
- Money Manager PR #8 remains open and diverged from current main (35 commits ahead / 8 behind at last compare); do not merge blindly. PR #9 is the current integration candidate for consent/login routing.
- Google Drive backup runs #153, #160 and #161 ended in failure with zero jobs returned by GitHub's jobs endpoint. The workflow file at both main and PR #9 branch is configured for `workflow_dispatch` only. No failed step/log exists to diagnose from these push-triggered empty runs; do not change backup logic or secrets based on these records.
- Latest successful Android artifact remains from run #297 at SHA `27b0c4af61d0192aea231824bf7f16f651febd0`. It does not include the new login-routing changes and must not be shared as the latest build.


## Latest continuation checkpoint — 2026-12-02 15:35 UTC

### Money Manager PR #9 — login routing review fixes
- URL: https://github.com/riyazamra1/RSS-Money-Manager/pull/9
- Latest head: `9b6bea57f972a52ecc6b8322325b1c07c99d2497` on `fix/server-otp-terms-and-auth-flow`; PR remains open and mergeable.
- Fixed the two Codex P2 findings from the prior head:
  - If a locally verified account is confirmed absent by RSS Core, the registration redirect now bypasses the local verified-account login shortcut and allows remote registration.
  - A non-2xx RSS Core account lookup response containing an error is no longer treated as authoritative "not registered"; it stops registration routing.
- Fresh Codex review requested on the new head. The previous review threads remain visible against the earlier commit until a new review confirms the fixes.
- Android workflow run #305 completed successfully on the PREVIOUS head `8e768e666df541f9f3500305dd3e7d35322b05c9`: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/46910218838
  - Unit tests, debug APK build, APK verification and artifact upload all succeeded.
  - Artifact `RSS-Money-Manager-debug-APK`, ID `15620947359`, size 10,444,801 bytes, SHA-256 `4a2518d390aed270d96ec863ab2e8047bd06257e457bee3375e7c54457f0eb03`, expires 2026-12-16 15:08 UTC.
  - This artifact does NOT include the latest fixes on head `9b6bea57`; do not distribute it as the latest build.
- No Android workflow run or APK artifact was found for current head `9b6bea57` at this checkpoint. A fresh build/test is still required.

### RSS Core PR #30 — OTP challenge isolation and verification timing
- URL: https://github.com/riyazamra1/RSS-Core/pull/30
- Latest head: `b3eca7fa67ed70af74be96b7b86ccbd78a654fb8` on `feat/money-manager-server-otp-rebased`; PR remains open and mergeable.
- Ineligible requests no longer overwrite an existing active OTP challenge for a different purpose. If no challenge exists, the ineligible request may create a non-verifiable placeholder; an existing usable challenge is preserved.
- OTP verification now performs an atomic claim, a follow-up challenge lookup, HMAC computation and constant-time comparison before returning the generic failure for absent, expired, exhausted or purpose-mismatched challenges.
- Fresh Codex code and security reviews were requested on this head. Do not merge until they complete and findings are resolved.
- RSS Core Worker Typecheck run #55 (ID `46915764700`) was queued at this checkpoint. Its typecheck job had not started; no pass is claimed.
- Cloudflare's PR discussion previously reported a successful production deployment for the OLDER commit `ae3c9db9`. That is not the current PR head. The current head `b3eca7fa` is not confirmed deployed to production.
- No real inbox/device verification has been completed for the current source.

### Integration guardrails
- Both PRs remain open; neither has been merged by this continuation.
- Do not share the earlier run #305 APK as a current build. Build and verify a new artifact from the latest approved integration state.
- Keep Money Manager OTP delivery on `RESEND_API_KEY_RSSAPPS_NET`; never alter generic `RESEND_API_KEY` used by RSSAPPS.CV.
- Test registration, login and reset-password independently, including delivery failure, wrong/expired/reused OTP, cooldown/rate limits, Terms consent, and legacy-account preservation.


## Latest continuation checkpoint — 2026-12-06 08:55 UTC

### PR cleanup and integration status
- PR #8 (Use RSS Core as the only Money Manager OTP authority) was closed as superseded. Its server-authoritative OTP changes are already in current main through later merged work. Do not merge or revive its historical branch.
- PR #9 (Fix RSS Core registration OTP terms consent) was closed as superseded. Current main already requires explicit Terms & Privacy consent, passes `terms_accepted: true` only after acceptance, preserves consent on registration resend, uses OTP-only authentication, and rejects RSS Core account-lookup/network errors as registration evidence. PR #9's historical branch contains obsolete local-password code and must not be merged.
- PR #27 Release 1.2 remains merged and is the current integration baseline.
- No Neon database has been added or configured for RSS Money Manager. Room remains local/offline persistence; Google Drive backup and RSS Core account/auth services remain separate.

### Latest main-branch Android validation
- Main commit: `3f83bb1ed0ad2c8756425393119495dcce9cc966`.
- Workflow run #366: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/47629803877 — completed successfully.
- Android unit tests passed on retry after one initial transient/failing test attempt; the workflow then built and verified the APK.
- Stable Android signing secrets were detected; the signing configuration validation and APK publication steps succeeded.
- Release: https://github.com/riyazamra1/RSS-Money-Manager/releases/tag/debug-366
- APK artifact: `RSS-Money-Manager-debug-APK-3f83bb1ed0ad2c8756425393119495dcce9cc966`, SHA-256 `830b57459f306e210811385f4e7d283329e2786ad76310701cbf58aced3b4251`.
- Unit-test report artifact: `rss-money-manager-unit-test-reports`, SHA-256 `eb5a45cce4ed32279b015e51c87e6a633ec8cb58f03a73869d7f44daa3ceef72`.
- This is CI/build evidence, not a real-device acceptance test. Google Drive OAuth sign-in and real RSS Core OTP email delivery still require device/inbox verification.

### Remaining product backlog (not represented by PR #8 or #9)
- Requirements sections 3.7–3.9 and 5 still identify savings-goal contribution workflow, complete reports/statistics, debt tracking, full More-screen search/settings behavior, structured Room migration, and verified cloud synchronization/account data isolation as incomplete or not fully verified.
- Do not start Neon or another external database. Before remote transaction sync, define the data contract, account isolation, conflict resolution, encryption, retry/offline behavior and deletion propagation.
- Prioritize one bounded feature at a time, add tests, and update REQUIREMENTS.md and this handoff only after source/CI evidence exists.


## Latest continuation checkpoint — 2026-12-06 16:00 Asia/Colombo

### Consolidated Release 1.4 history/category fix
- Source changes: history category filter now includes Income and Expense categories; wallet filtering uses exact parsed wallet-split matches; editing an existing category cannot silently change its Income/Expense type.
- Version: 1.4; fallback versionCode 374; CI run number remains the monotonic versionCode source.
- The equivalent source change passed Android CI on PR #30, run #384, SHA `86fa6254c7de058296023b144ce34a867ecc7c45`.
- The changes are being consolidated from the open PR into one commit based directly on current main. The consolidated commit requires its own CI run before merge/release.
- PR #30 is superseded by the consolidated single-commit integration and should be closed after the new PR is validated.
- Do not claim real-device acceptance, Google Drive OAuth success or real RSS Core OTP inbox delivery based on Android CI alone.

### Remaining acceptance
- Install and test the consolidated APK on a real Android device.
- Verify Google Drive OAuth sign-in, upload and restore on-device.
- Verify registration, existing-account login and forgot-password OTP delivery with real inbox access and the deployed RSS Core Worker.


## Latest continuation checkpoint — 2026-12-06 17:55 Asia/Colombo

### In-app update and What's New feature
- The GitHub Releases updater now compares installed/latest version names and build numbers, shows release notes in the update prompt, and presents a one-time What's New dialog when the installed build matches the latest published release.
- Manual Check for Updates remains available in Settings. APK download opens the GitHub asset and Android handles installation confirmation; silent installation is not claimed.
- Release publishing reads the matching CHANGELOG.md section and embeds Version, Build and What's New metadata in the GitHub release body.
- The implementation is consolidated into one commit based directly on main; Android CI must pass before merge.


## CI failure audit and consolidated repair — 2026-12-06

### Last eight main-branch commits / associated Android CI
- The last eight commits are not eight independent failed builds.
- Latest failures were run #390 (PR head) and run #391 (main push after PR #31 merge). Both failed during Kotlin compilation in AppUpdateController.kt because update status referenced the removed/nonexistent `versionLabel` property.
- Run #390 also showed an earlier `substringBefore(Regex)` compile error from an intermediate branch revision. The current main source already uses a valid Regex.find/range-based section boundary.
- Older run #372 reported 3 failing tests: ReportAggregationTest.walletBreakdownAllocatesSplitAmountsAndExcludesTransfers, ThemeManagerTest.settingsSystemAppearanceSelectionPersistsWithoutLeavingSettingsFlow, and ThemeManagerTest.colorThemesPersistAndUpdateMainActivitySwatches. Later main/PR runs #381, #382 and #383 passed, confirming those historical regressions were addressed in subsequent commits.
- Runs #378 and #379 were cancelled by Actions concurrency; cancellation is not a test failure.
- Current repair: use ApkRelease.versionName in the update-available status string. Keep installed/latest version and build comparison unchanged.
- Do not merge the repair until the new Android CI run passes unit tests, APK build, output verification and artifact upload.


## Automatic in-app update implementation — 2026-12-06

- PR #34 replaces the GitHub browser-download action with an in-app APK download to app-private cache, optional GitHub SHA-256 digest verification, and Android Package Installer handoff.
- The package ID remains `com.riyaz.rssmoneymanager`; successful signed package updates replace the installed version in place and preserve app data.
- GitHub and Play are separate product flavors. The GitHub flavor declares `REQUEST_INSTALL_PACKAGES`; the Play flavor removes that restricted permission.
- Play Store installs are detected by installer source and use Play Core IMMEDIATE in-app updates. GitHub-installed copies use the GitHub Releases APK path.
- CI builds both debug flavors, runs GitHub-flavor unit tests, and creates a signed Play App Bundle artifact when the stable Android signing secrets are configured.
- Direct APK updates still require Android's system install confirmation, and may require the user to allow RSS Money Manager as an install source once. No silent install or bypass of Android security is claimed.
- Both channels must use the same application ID and compatible signing certificate for in-place updates. The Play App Signing certificate must match the GitHub APK signing certificate if users are expected to switch between channels.
- Real-device testing is required for GitHub APK installation, Play Store in-app update availability, data preservation, and signing compatibility.


## Latest continuation checkpoint — 2026-12-06 (transaction history performance)

- Current main includes the transaction date-header summary decoration. Its draw callback previously iterated the entire transaction list once for each visible day header and allocated date formatters repeatedly.
- A focused performance change is prepared on branch `perf/cache-transaction-day-summaries`: cache local-day keys and Income/Expense totals against the immutable `TransactionAdapter.currentList` snapshot; rebuild only when a new snapshot is published; reuse date formatters. Transfers remain excluded from daily totals.
- Release version is incremented to 1.5; local fallback versionCode is 420 and CI continues to use the monotonically increasing Actions run number.
- PR/CI/device status must be recorded after the new branch's Android workflow completes. No device test is claimed.
- PR #35 is an older one-commit-ahead/4-commit-behind branch with review findings. Its fixed-width chip/toggle finding is obsolete after PR #38 removed the history filter row; its daily-header performance finding is addressed by this cache change. Close PR #35 as superseded after confirming the new PR contains the current-main fix.


## Latest continuation checkpoint — 2026-12-07 14:25 Asia/Colombo

### Main branch / Android CI evidence
- Current main commit: `c483664c2a04288c0dfa77f54cc20df9a6a5143e` (merge of PR #42, splash-routing regression-test update).
- Android workflow run #434: https://github.com/riyazamra1/RSS-Money-Manager/actions/runs/47787916673 — completed successfully on main.
- Job #146522657152 completed with success. The unit-test step, debug APK builds (GitHub and Play variants), APK artifact upload, signed Play App Bundle build/upload, and GitHub Release publication all completed successfully.
- GitHub Release: https://github.com/riyazamra1/RSS-Money-Manager/releases/tag/debug-434 — RSS Money Manager Build 434, version 1.5.
- Release APK asset: `app-debug.apk`, size 11,732,532 bytes, SHA-256 `aabc21a4be356acb3267f00ebc3f8d0fe9af6a8d2e24e5811d4c496bf5cd5ca0`.
- Actions APK artifact: `RSS-Money-Manager-debug-APK-c483664c2a04288c0dfa77f54cc20df9a6a5143e`, artifact ID 16045982757, size 10,492,876 bytes, SHA-256 digest `8257734c2ea69d2027d04fecc88385e87800850e384e9daa73db7d63bdd4842a`; expires 2026-12-21.
- Play AAB artifact: `RSS-Money-Manager-Google-Play-AAB-c483664c2a04288c0dfa77f54cc20df9a6a5143e`, artifact ID 16045038784, size 7,410,889 bytes, SHA-256 digest `8c8a1292b69415e6ab9cef7a6ba44175f89de336677b5d82cb8e46e5c5d8c0f8`; expires 2026-12-21.
- Unit-test report artifact ID 16045623499, size 91,192 bytes, digest `720ce220328ad9f040aa6a2a05f6829f7a410eb1c6c7084bd28fcc3a16a91dc5`; expires 2026-12-14.
- PR #42 is merged and contains test expectations/setup only; it does not change production code. No open PRs were found in the current repository query.

### Acceptance still outstanding
- CI success does not establish physical-device installation/runtime acceptance.
- Real-device registration, existing-account login and forgot-password OTP delivery through the deployed RSS Core Worker remain unverified in this checkpoint.
- Google Drive OAuth, backup upload and restore still require real-device/network acceptance.
- Continue with a bounded, testable feature from REQUIREMENTS.md; do not mark these external/device acceptance items complete without direct evidence.


## 2026-12-17 — Historical multi-currency implementation (PR #130, in progress)

- Added transaction snapshot columns: `currencyCode`, `lkrAmountMinor`, and `exchangeRateToLkrScaled`.
- Added Room migration 4→5. Existing rows retain their previous amount as their LKR snapshot; no ledger rows are deleted.
- Added exact BigDecimal conversion primitives and arithmetic tests.
- New transactions read the selected wallet's currency. For non-LKR entries, the form requests the LKR-per-unit rate for the transaction date, saves it date-specifically, and stores the immutable converted LKR amount and rate on the transaction.
- History shows the original wallet-currency amount and stored LKR equivalent.
- Cross-currency transfers and split transactions spanning multiple currencies are explicitly blocked pending a complete exchange/allocation workflow.
- Not yet complete: dashboard/wallet native balances plus LKR equivalents, reports/budgets/goals/recurring/export conversion, rate-management screen, sync/backup compatibility and migration/device acceptance. Do not merge or release until these pass.
