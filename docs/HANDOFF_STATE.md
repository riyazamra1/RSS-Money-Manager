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