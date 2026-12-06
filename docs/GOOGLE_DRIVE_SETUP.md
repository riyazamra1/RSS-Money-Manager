# Google Drive OAuth setup

RSS Money Manager uses Google Sign-In with the Google Drive `drive.file` scope. It does not use Firebase, so adding `google-services.json` alone will not fix Drive authorization.

## Required Android OAuth identity

The current Android application ID is:

`com.riyaz.rssmoneymanager`

The Google Cloud Android OAuth client must use that exact package name and the SHA-1 fingerprint of the certificate that signs the APK installed on the device.

A Google Sign-In error code 10 is a developer configuration problem. Common causes are a package-name mismatch or a signing-certificate SHA-1 mismatch. The app now displays the actual Google status code and the installed APK's SHA-1 so the Android OAuth client can be corrected without guessing. It also treats a Google account as connected only after the drive.file permission is granted.

## Stable CI signing

GitHub-hosted runners generate a temporary debug keystore. Its SHA-1 changes between clean runners, so an OAuth client registered against a developer laptop's debug certificate will not reliably authorize APKs published by CI.

Use one stable keystore for every APK distributed to users. Do not commit the keystore or its passwords to Git.

In the repository, open **Settings → Secrets and variables → Actions** and add these four repository secrets:

- `RSS_ANDROID_KEYSTORE_BASE64` — Base64-encoded JKS/PKCS12 keystore file
- `RSS_ANDROID_KEYSTORE_PASSWORD` — keystore password
- `RSS_ANDROID_KEY_ALIAS` — signing key alias
- `RSS_ANDROID_KEY_PASSWORD` — signing key password

The Android workflow detects all four secrets, signs the debug APK with that stable certificate, and writes the certificate SHA-1 to the workflow run summary. If all four secrets are absent, the workflow continues with a temporary runner debug key and explicitly warns that Google Drive OAuth will not be stable. If only some secrets are present, the workflow fails rather than silently producing a mismatched APK.

## Google Cloud Console

1. Select the Google Cloud project used by RSS Money Manager.
2. Enable **Google Drive API**.
3. Configure the OAuth consent screen and add the account used for testing if the app remains in Testing mode.
4. Create an **OAuth client ID → Android**.
5. Set the package name to `com.riyaz.rssmoneymanager`.
6. Set the SHA-1 fingerprint to the value shown in the GitHub Actions summary for the stable signing certificate.
7. Save the OAuth client, rebuild the APK, and install that build.

Do not register a different RSS app package name. The application ID in this repository is the authoritative value.

## Verify the connection

1. Open RSS Money Manager → Backup & Restore → Google Drive.
2. Tap **LOGIN** and complete Google authorization.
3. Confirm the connected Google email appears.
4. Run a manual backup and confirm the result explicitly says the encrypted backup was uploaded to Google Drive.
5. Test restore from Google Drive.

A local `.rmm` mirror is still saved on the device if cloud upload fails, but the app must report that as a failed cloud upload—not as a successful Google Drive sync. Use the separate Local Backup/Restore screen for local files.

Never paste OAuth client secrets, keystore passwords, or private keystore files into source code, issues, or pull-request comments.

