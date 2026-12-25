# Budgify Android handover

Workspace `/home/dante/projects/budgify`, branch `android-first`. Read `AGENTS.md` and `docs/PROJECT_LOG.md` first. The working tree contains earlier uncommitted changes and untracked source, assets and tests. Preserve them. Commit only on request. Do not overwrite the owner's screenshot. Keep secrets, OAuth URLs, personal data and real messages out of documents, logs and agent prompts.

## Product and current build

The Find X8 uses the personal pilot. Public release requires an isolated environment. The app uses Kotlin, Compose, Room, Supabase Auth and PostgREST. Home offers automatic SMS import. Consent precedes permission and each ledger owns its own setting. The raw inbox stays on-device. Extracted entries can sync. Keep Gmail optional and separate from login.

The signed debug artifact is `android/build/outputs/apk/debug/Budgify-debug.apk`, SHA-256 `33dc2803c41fc3113630c9827a7b4794620b54375b3e7db9ecb1916f32513828` (13,052,572 bytes). Expected signing certificate SHA-256 is `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`. Never clear, uninstall or downgrade the phone app. Room v5 has no downgrade migration.

## Code map

- `AccountScope.kt` keeps the original database and import preferences with the original owner or guest. The first successful binding stores the original scope in legacyOwner. Each other UUID has separate files. Switching requires signing out. Guest entries remain local. An originally guest installation can return to guest mode from the lock screen.
- `Cloud.kt` binds encrypted credentials and owner together. Supabase Auth metadata holds the optional display name. The profile table migration remains unused. Email link login is for existing accounts. Browser Google PKCE remains available alongside native sign-in. Local sign-out preserves the ledger. A stored session flag is an offline access gate, not live server validation.
- `Ledger.kt` migrates v4 to v5, assumes revision 1 on previous rows, and records revisions alongside queued edits. Cloud updates include a revision predicate and exclude deleted rows. Inserts ignore duplicates and read back existing state. Conflicting changes stay queued. There is no conflict resolution UI yet. Older clients can still bypass revision increments. Keep the pilot separate until write protection is enforced server-side and tested.
- `MainActivity.kt` keys the composition by store and lock state. `SmsImport.kt` tags jobs with their store, serializes scans against account changes and checks ledger identity. `Screens.kt` provides the account UI under Settings → Manage account and sync.
- `GmailReview.kt` is the Liquid Glass optional Gmail import UI behind Google client configuration (`30d`/`90d`/`180d` window pills, `Check Gmail`/`Sync new`/`Full Nd`/`Cancel`, progress bar, privacy-safe `GmailStatsGrid`, empty-state diagnostics, PDF statement unlock dialog using in-memory-only passwords, candidate badges, batch `Add N new`, and `Disconnect Gmail sync`).
- `GmailImport.kt` implements `GmailTransport`, broad 30/90/180-day query (including statements & FX), pagination (`maxResults=100`, `maxMessages=600`, `partialResult`), `historyId` incremental sync with HTTP `404` full-sync fallback, retry/backoff + `Retry-After`, coroutine cancellation, account-scoped `gmailPrefs` cursor/stats, and real UPI ref extraction from `sms_receipts`.
- `MailParser.kt` (pure Kotlin) handles Base64URL, quoted-printable, charsets, HTML-to-text, recursive MIME walking, structured table/KV + prose extraction, paired FX+INR, pure FX, repayments→`TRANSFER`, refunds→`REFUND`, statement-total exclusion, and explicit skip reasons. Zero raw email bodies are stored.
- `StatementPdf.kt` (pure Kotlin) handles bounded PDF text extraction (`FlateDecode`, `BT`/`ET`, `ToUnicode` CMap), R2/R3 RC4 and R4 AES-128-CBC decryption with in-memory passwords, typed failures (incl. R5/R6 AES-256 & image-only), and Indian credit card statement line-item parsing with deterministic UUID dedup.
- `MailMatch.kt` classifies cross-source matches (`SMS`, `EMAIL`, `STATEMENT_PDF`, `MANUAL`) with `FX_RECONCILED`, `FX_REVIEW`, `REFUND`/`TRANSFER` handling, normalized merchant matching, card-suffix checks, and date windows (`±1d` alert, `±2d` transfer, `±3d` statement).
- See `docs/GMAIL_RESEARCH.md` for official API references, policy/compliance analysis, and architectural decisions.

## Verification and next actions

1. Rebuild with `source ~/.local/opt/budgify-env.sh`, then `cd android` and `gradle --offline testDebugUnitTest assembleDebug`. The pilot key comes from the environment or ignored local.properties. Keep keys out of output. Final build passed 38 tests. All migrations passed a synthetic disposable PostgreSQL 16 exercise covering owner isolation, stale updates, request permissions and cascade removal. No hosted migrations were applied.
2. Test with two real staging accounts. Edit offline, switch, reconnect, verify queued uploads, stale edits, stale jobs, deleted rows and session renewal. Verify profile persistence from a second device. Check upgrades from both linked and guest v4 fixtures. Never use real phone data for synthetic switching.
3. Only one hosted Supabase project was visible. Provision separate staging with approval for any costs. Set BUDGIFY_STAGING_REF and BUDGIFY_STAGING_KEY, apply migrations to staging only, allow the staging callback and run Gradle with -Pbudgify.staging=true. The package has a .staging suffix. Preserve the pilot APK separately because build output paths overlap.
4. Register Android OAuth clients for the appropriate packages and signing fingerprints, configure the web client and Supabase provider, then use BUDGIFY_STAGING_GOOGLE_CLIENT or BUDGIFY_GOOGLE_CLIENT. Validate Credential Manager and separate Gmail authorization with test accounts. Add explicit disconnect, review restricted-scope requirements and prepare the SMS permission declaration, disclosure, privacy policy and Data safety form before publication.
5. Configure production SMTP and verify recovery. The staging deletion request UI and web/deletion.html enqueue requests only. Configure the web template with staging public settings and an OTP email template, serve over HTTPS and test. Implement authenticated fulfillment, retention rules, session revocation and on-device cleanup before public launch. Never ship an admin key.
6. Next finance work includes credit card statement line items, billed INR matching for foreign charges, payment and refund reconciliation, and remembered categories. Keep statement totals out of spending.

## Device workflow

Use Windows ADB via WSL. Always select the serial. Check the certificate and compare the staged APK hash before installing. Use the commands below from the repo root with the device unlocked. Never stream install over WSL.

```sh
source ~/.local/opt/budgify-env.sh
serial=ZDRGZXPVTO8PLFHM
apk=android/build/outputs/apk/debug/Budgify-debug.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$apk"
sha256sum "$apk"
adb-win -s "$serial" push "$(wslpath -w "$apk")" /data/local/tmp/Budgify-debug.apk </dev/null
adb-win -s "$serial" shell sha256sum /data/local/tmp/Budgify-debug.apk </dev/null
```

After verifying the hashes and signature, use `adb-win -s "$serial" shell pm install -r /data/local/tmp/Budgify-debug.apk </dev/null`. Launch with `adb-win -s "$serial" shell am start -W -n com.mbazed.budgify/.MainActivity </dev/null`. Confirm foreground state and crash logs. Use emulator-5560 for synthetic tests.

## Latest device verification

The final APK installed and launched on the API 35 emulator. Synthetic offline preference fixtures showed the locked screen for each signed-out owner, distinct A and B stores, fresh SMS opt-in for B and restored A dashboard on return. Original guest preferences were restored and Home reopened. This simulated stored-session presence only. It did not test OAuth, server sync or an actual offline edit across users.

The Find X8 update succeeded in place after unlock. The installed APK SHA-256 matched the tested artifact above. Cold launch on the previous build took 874 ms. A subsequent check confirmed the same process and MainActivity in the foreground with no matching recent crash records. No reinstall is needed. A subsequent Find X8 check used the existing session and Settings → Manage account and sync → Sync now. The app reported “Ledger synced.” Fresh login, cross-device writes and Gmail remain unverified.

## Google-enabled pilot update

The pilot now defaults to the public web client matched to the Google Cloud project. The signed build passed all 38 tests. Both devices updated in place. The emulator displayed native Google sign-in. The Find X8 installed hash matched the APK, cold launch took 910 ms and the existing signed-in account displayed Check Gmail. No account selection or Gmail consent was performed. Next verify user-driven Google authorization, Gmail candidate review and cross-device sync. Staging remains separate.

## Overnight Gmail overhaul update

Built and verified `Budgify-debug.apk` (SHA-256 `256ed070625041ebb992cce11a3194828672a65054a58ea9a0db0c6aea2cf4a4`, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`, non-empty `BuildConfig.SUPABASE_KEY`). Unit tests: **70/70** passing (`CategorizerTest` 3, `CloudTest` 4, `FinancialSmsTest` 21, `GmailImportTest` 8, `LedgerTest` 3, `MailMatchTest` 12, `MailParserTest` 13, `StatementPdfTest` 6) using offline test-only `src/test/java/org/json/OrgJsonTestImpl.kt`. Installed in place on `emulator-5560` (guest data preserved) with zero crashes across Dashboard, Activity, Settings, and Sign-in screenshots. Find X8 was untouched overnight.

**Latest build & device state:** **73/73** unit tests passing (`GmailImportTest` 11/11). Verified on `emulator-5560` (`NO_CRASHES`, Google & Email/Password Sign-In views inspected) and installed in place on Find X8 (`ZDRGZXPVTO8PLFHM`, `base.apk` SHA-256 `33dc2803c41fc3113630c9827a7b4794620b54375b3e7db9ecb1916f32513828`, cold launch `718 ms`, `NO_CRASHES`, app data preserved). Includes `BANKS_AND_ALERTS` Gmail query mode, lazy `NOT_SCANNED` PDF attachments with **Scan PDF** / **Unlock**, `statementStates` counts, scan wake-lock (`keepScreenOn`), first-launch **Welcome** login screen (preserves existing guest ledgers), and Supabase email/password sign-in/sign-up.

**Owner checks:**
1. Open Settings → Manage account and sync → **Check Gmail** (90d default), approve consent, and review stats grid, empty-state explanation or candidates, and any encrypted PDF statement prompts (note: AES-256 R5/R6 and scanned image-only PDFs are not yet supported offline).
2. Verify FX billed-INR reconciliation against the 3 held Find X8 USD card alerts if present in Gmail/statements.
3. Inspect the new `GmailReview` card layout visually now that it is on a signed-in account.
4. Approve commit/push separately once satisfied — all changes remain uncommitted on `android-first`.
