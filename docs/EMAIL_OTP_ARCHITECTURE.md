# RSS Money Manager — Server-Authoritative Email OTP

Status: Required architecture. RSS Core is the only authority for OTP generation, storage, delivery, expiry, attempt limits, and verification.

## Required user flow

1. User enters their email address and submits registration.
2. RSS Money Manager Android app calls RSS Core:
   `POST /api/v1/money-manager/otp/send`
3. RSS Core validates the project and email, generates a cryptographically secure six-digit OTP, and stores only a server-keyed HMAC-SHA256 digest in D1.
4. RSS Core sends the OTP through Resend using the verified sender:
   `Razeen Secure Solution - Verification <verify@rssapps.net>`
5. The app displays the OTP-entry screen only after RSS Core confirms successful email submission.
6. User enters the six-digit OTP.
7. Android app calls:
   `POST /api/v1/money-manager/otp/verify`
8. RSS Core checks the email, purpose, hash, expiry, and attempt limit; consumes the OTP once; and only then marks registration verified and provisions the RSS Core licence.
9. The app creates its RSS Core session and opens the existing onboarding/dashboard flow.

## Security rules

- RSS Core generates, stores, expires, rate-limits, sends, and verifies every OTP.
- Android must never generate, persist, compare, or reveal an OTP.
- Resend API keys and sender credentials must exist only as Cloudflare Worker secrets in RSS Core.
- No direct Resend HTTP calls from the Android app.
- No manual Gmail/email-app send path, local OTP fallback, fake success message, or offline verification.
- OTP purpose is bound to the challenge: `register`, `login`, or `reset_password`.
- OTP lifetime: 10 minutes.
- Resend cooldown: 45 seconds.
- Maximum send rate: 5 messages per email per hour.
- Maximum verification attempts: 5 per challenge.
- OTP records store server-keyed HMAC-SHA256 digests, not plaintext codes.
- Successful verification consumes the OTP.
- Registration must not mark the customer verified or provision an active licence until successful server verification.
- If RSS Core or Resend is unavailable, the app must show an error and must not proceed.
- Email visual design remains the existing RSS Money Manager gold/black branded template from `AuthEmailService.buildOtpEmailHtml`; only the delivery responsibility moves to RSS Core. The notification-bar promise was removed because the app no longer receives the OTP.

## Production sender

- From: `Razeen Secure Solution - Verification <verify@rssapps.net>`
- Reply-to: `support@rssapps.net`
- Resend API key: existing RSS Core Cloudflare Worker secret `RESEND_API_KEY_RSSAPPS_NET`; never configure it in Google AI Studio or Android build secrets.

## Acceptance tests

- [ ] Registration request reaches RSS Core, not Resend directly.
- [ ] RSS Core sends from `verify@rssapps.net`.
- [ ] Correct code verifies on RSS Core and wrong code is rejected.
- [ ] Expired code is rejected.
- [ ] Sixth incorrect attempt is blocked.
- [ ] Resend cooldown and hourly send limit are enforced server-side.
- [ ] OTP cannot be reused after successful verification.
- [ ] No customer is marked verified before server verification.
- [ ] APK contains no Resend API key or sender secret.
- [ ] No local OTP generator/verifier or manual email-app action remains.
- [ ] Real-device inbox delivery test passes.


## Current key separation and registration consent (2026-12-02)

- Use RESEND_API_KEY_RSSAPPS_NET for Money Manager OTP delivery and server-keyed HMAC-SHA256 digest signing.
- Keep generic RESEND_API_KEY for existing RSSAPPS.CV mail flows. Do not replace it, alias it, or fall back to it for Money Manager.
- Registration OTP send requests must carry terms_accepted: true only after the user explicitly accepts Terms & Privacy Policy. RSS Core must validate consent server-side.
- Registration resend must preserve accepted consent.
- Login and forgot-password remain separate purpose-bound flows; test their send and verify paths independently.
- Preserve the existing gold/black HTML email template and verify@rssapps.net sender.
- Current deployment/CI status is recorded in HANDOFF_STATE.md. The documented architecture does not mean the Worker is deployed or inbox delivery has been verified.


## Account-enumeration and active-challenge protections (2026-12-02)

- For syntactically valid login/reset requests, RSS Core performs the same outbound Resend attempt for eligible and ineligible addresses. Ineligible recipients receive a random decoy code that is not eligible for verification; the public response does not disclose account eligibility.
- The OTP challenge upsert for an ineligible purpose must not replace an existing active challenge for another purpose.
- Verification always performs the atomic claim and follow-up challenge lookup, then computes the purpose-bound HMAC and uses a constant-time comparison before returning the generic invalid/expired/exhausted response. A missing or exhausted challenge must not skip the HMAC work.
- A failed Resend request or transport exception returns an error to Android, and only the newly issued eligible challenge is invalidated. Android must not show OTP entry after a delivery failure.
- Account lookup errors are not authoritative not-found results. A stale local account can enter registration only after RSS Core successfully confirms that the address is not registered and the user accepts the terms.
