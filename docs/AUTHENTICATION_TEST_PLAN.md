# Kaporvia — UI and authentication milestone

## Scope

Native Kotlin / Android Views, existing AGP and Gradle versions. Uses OkHttp to call the Supabase Auth REST endpoints and PostgREST profile resource. No Google, OTP, SMTP, password-reset emails, mock accounts or service-role credentials. Registration sends `data.full_name`, which the deployed `kaporvia_private.create_profile` trigger maps to `profiles.display_name`. Profile edits use a revision filter. Account email is read-only.

The entry artwork is an original vector illustration, not a photograph. The authenticated home is an account/navigation foundation, not the completed wardrobe dashboard. Room, sync and the ten core features are outside this milestone.

## Build and verification

Configure `secrets.properties` locally via `tools/Configure-Backend.ps1`. The URL and publishable key are client configuration, **not secrets that can be protected inside an APK**. Do not put any privileged key in the app. The configuration file is excluded from Git. Runtime checks reject non-hosted URLs and non-publishable keys. TLS verification is not disabled; redirects and automatic connection retries are disabled. The app keeps access and refresh tokens in an AES-GCM encrypted AtomicFile under `noBackupFilesDir`; the key is held by Android Keystore. It does not save passwords. Session restore requires internet in this milestone; transient failures permit retry. Logout clears local encrypted state and attempts server-side revocation for the local session; if remote revocation cannot be confirmed, the UI reports that limitation. Already-issued JWTs may remain valid until expiration.

Run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`. The included unit tests cover pure validation, expiry-window and client-configuration rules; they are not a substitute for live Android testing.

## Manual acceptance tests (not yet executed)

| ID | Action | Expected outcome |
|---|---|---|
| A01 | Install and launch with the correct publishable key | Welcome screen and brand artwork, without a pre-created account |
| A02 | Choose Light, Dark and System appearance | All screens remain readable; preference persists after restart |
| A03 | Register using invalid email, short password, mismatched confirmation, blank name | Inline status message; no registration request |
| A04 | Register with a fresh disposable email and a strong password | Real authenticated home; Supabase Auth user and profile with supplied display name |
| A05 | Reopen the app after force-stop | Session refresh and own profile retrieved from server |
| A06 | Edit display name and save | Server profile updates; revision increases; home reflects new value |
| A07 | Sign out online | Home closes; fresh launch remains signed out |
| A08 | Sign in using correct email/password | Own profile retrieved; no data from other user |
| A09 | Sign in with incorrect password | Error message; stays signed out |
| A10 | Try a duplicate registration | No duplicate account; appropriate error (server response may vary) |
| A11 | Turn off networking before a cold start with saved session | Reconnect screen, no unauthorized dashboard; reconnect then retry |
| A12 | Sign out while offline | Local session cleared; remote revocation limitation reported |
| A13 | Rotate or change theme; resize keyboard; use tablet | No crashes; scrollable content; no password saved into instance state |
| A14 | Use another disposable account | Only that account's profile is shown |
| A15 | Inspect Git status and tracked files | No local config, tokens, keystore or build output tracked |

Use only your own disposable accounts. Delete test accounts from Authentication after testing (there should be no wardrobe objects in this milestone). Do not delete real users or alter deployed policies. The existing backend smoke tests are separate evidence for database and storage.

## Development-only limitations

Email confirmation is disabled, so an address is not verified. Re-enable verification and configure delivery, recovery, abuse prevention and appropriate rate limits before public production use. Registration/login require internet; offline wardrobe support will be implemented with Room later. Logout from a device without connectivity cannot guarantee remote revocation. The screen state is retained by ViewModel on configuration changes; form entries may reset on rotation or theme changes. No claim of complete security or functional Android verification is made until device tests pass.

References: https://github.com/supabase/auth (REST API), https://supabase.com/docs/guides/auth/sessions, https://supabase.com/docs/guides/auth/signout, https://supabase.com/docs/guides/getting-started/api-keys, https://developer.android.com/privacy-and-security/cryptography.
