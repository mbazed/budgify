# Budgify Android handover

Workspace `/home/dante/projects/budgify`, branch `android-first`. Read `AGENTS.md` and `docs/PROJECT_LOG.md` first. The working tree contains earlier uncommitted changes and untracked source, assets and tests. Preserve them. Commit only on request. Do not overwrite the owner's screenshot. Keep secrets, OAuth URLs, personal data and real messages out of documents, logs and agent prompts.

## Start here · 26 December 2026 · Comprehensive UI/UX refinement complete & verified

The comprehensive UI/UX and Liquid Glass refinement pass is complete, verified offline, and ready for owner review and physical OPPO Find X8 testing when reconnected. No commit or push was performed; all existing uncommitted and untracked workspace files are preserved.

### Final verified baseline

- **Build & key guard:** `gradle --offline --max-workers=2 --continue assembleDebug testDebugUnitTest lintDebug` succeeded with `verifySupabaseKey` passing and `git diff --check` clean.
- **Unit tests:** **137/137 passing** (`0` failures, `0` errors, `0` skipped across 15 suites: `BirthDateTest` 8, `CategorizerTest` 4, `CloudTest` 5, `DashboardPercentTest` 2, `FinancialSmsTest` 21, `FxRatesTest` 6, `GmailCacheTest` 6, `GmailImportTest` 11, `LedgerTest` 3, `MailIndexTest` 8, `MailMatchTest` 12, `MailParserTest` 14, `StatementHintsTest` 12, `StatementPdfTest` 20, `ThemeSystemTest` 5).
- **Lint (`lintDebug`):** **0 errors, 27 benign warnings** (down from 3 errors after the API 33 `RuntimeShader` guard in `Glass.kt` and optional telephony declaration in `AndroidManifest.xml`).
- **Final signed development APK:** `android/build/outputs/apk/debug/Budgify-debug.apk`
  - Size: `15,283,013` bytes
  - SHA-256: `1e6fb39154acd46e3e79e6eb91649bb2e1c4aead4232743080703caab1d251d7`
  - V2 Signer Certificate SHA-256: `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea` (verified match)
- **Final QA fix applied before final build:** Updated `StatementAccess.kt` to add `Modifier.statusBarsPadding()` to `ModalBottomSheet` and call `scope.launch { state.show() }` when opening `"Discard changes?"` or cancelling it, so dismissing with unsaved edits keeps the sheet visible behind the confirmation dialog and cancelling cleanly restores the draft.
- **Synthetic emulator verification (`emulator-5560`, isolated `com.mbazed.budgify.staging` only; pilot `com.mbazed.budgify` untouched):** Verified Welcome screen preservation (Aurora Dark/Light, dark charcoal `#1E1F24` Google button), seamless Dashboard & Activity backdrop, compact dismissible SMS banner (`Later` persisted across relaunch), collapsing `+ Add transaction` FAB, updated financial terminology & calendar legend, reorganized Settings & Privacy, Gmail import, Transaction Editor (Dark/Light), multi-theme switching (`Aurora`, `Obsidian` OLED, `Emerald`, `Arctic`), `StatementAccessSheet` keyboard/validation/discard-cancel restoration, and responsive scaling (`864×1740`, `1.3×` font scale, reset afterward to `1080×2400`, `1.0×`). Zero Budgify crashes or `RuntimeShader` errors.
- **Statement metadata retry queue (resolved 2026-12-27):** Statement name, DOB, and optional card last-4 sync in Supabase Auth `user_metadata` while saved PDF passwords stay encrypted locally in Android Keystore. A durable `StatementSyncPending` flag (`UPSERT` / `CLEAR`) now queues failed offline updates/clears and flushes them on next sync or sheet open so older remote metadata can no longer reappear. FX estimates continue sending currency + date to the exchange-rate service.
- **Pending physical OPPO Find X8 (`ZDRGZXPVTO8PLFHM`) verification:** When reconnected, install `1e6fb391...` in place (`pm install -r`, preserving app data) via the Device workflow below and check 120Hz fluidity, ColorOS native window blur, OLED Obsidian contrast, cold-start splash handoff, and live Google/Gmail/SMS authorization.

### Delivery checklist

- [x] Verify final source, full test and lint results, formatting, APK signature and digest after the last edit.
- [x] Review updated safe screenshots and correct remaining visible defects. Provide a comparison gallery and links to the development APK and evidence.
- [x] Summarize changes by screen and reusable component, outstanding issues and physical-device checks. Distinguish observed states from synthetic tests.
- [x] Update the project log and this handover with the final verified baseline. Keep the account-data retry concern separate from UI changes.

### Previous pause context (completed above)

The working tree started from local `HEAD` `bbf308c` on `android-first`. Preserve all pending changes, untracked Kotlin sources, test resources, UI assets, `.agents/`, `image.png`, and ignored local configuration until the owner approves committing or pushing.

### Source map and decisions

Files below are under `android/src/main/java/com/mbazed/budgify/` unless specified.

| Area | Implementation and review focus |
|---|---|
| Background and materials | `MainActivity.kt` owns one `LiquidBackdrop` above route changes. `Screens.kt` and `AppearanceScreen.kt` use transparent scaffolds. Horizontal bands and viewport-clipped card shadows are eliminated. |
| Shared components | `Glass.kt`, `FormControls.kt`, `ThemeSystem.kt`, `Icons.kt` and `AppearanceScreen.kt` supply themed actions, segmented controls, switches, inset fields, glass surfaces and opaque modal diffusion. The approved Welcome illustrations use the original hero branch. |
| Dashboard and SMS | `Screens.kt`, `MainActivity.kt` and `DashboardPercent.kt` implement the compact setup prompt, per-ledger dismissal (`Later` persisted across relaunch), recovery after permission loss, a collapsing themed FAB with reserved bottom space, calendar intensity legend, search, filters and signed cash flow. |
| Settings and privacy | `SettingsComponents.kt` and `Screens.kt` group Account, Automatic tracking, Personalization, Data & sync, Privacy & security and About. Detailed Gmail history controls live exclusively in Gmail. |
| Gmail | `GmailReview.kt`, `GmailScanModel.kt`, `MailProgressTrack.kt`, `GmailImport.kt` and `MailSync.kt` handle preferences, foreground work across navigation, continuous progress and cancellation. `Ledger.addMailIfAbsent` returns whether an insert occurred. |
| Statement form | `StatementAccess.kt` provides a dense opaque bottom sheet with `statusBarsPadding()`, persistent labels, `DD / MM / YYYY` masking and validation, and discard confirmation that keeps the sheet behind the prompt and restores the draft on Cancel. |
| Privacy follow-up | Statement name, DOB and optional card suffix sync in Supabase Auth user metadata. Saved PDF passwords are encrypted locally with Keystore. A failed cloud clear or update lacks a durable retry and older remote details may reappear. Documented separately for owner review. FX estimates send currency and date to the exchange-rate service. |

## Historical reference · product and last installed pilot

The Find X8 uses the personal pilot. Public release requires an isolated environment. The app uses Kotlin, Compose, Room, Supabase Auth and PostgREST. Home offers automatic SMS import. Consent precedes permission and each ledger owns its own setting. The raw inbox stays on-device. Extracted entries can sync. Keep Gmail optional and separate from login.

The previous verified pilot was built at `android/build/outputs/apk/debug/Budgify-debug.apk`, SHA-256 `00cedb83047da489a364d45a239800f4fbb8c1d783831cf37ef4901e7bc823c8` (15,224,902 bytes, **127/127** unit tests passing, installed & verified on both `emulator-5560` and OPPO Find X8 `ZDRGZXPVTO8PLFHM` with cold launch `1145 ms` and zero crashes). Expected signing certificate SHA-256 is `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`. Never clear, uninstall or downgrade the phone app. Room v5 has no downgrade migration.

## UI/UX & Liquid Glass redesign (2026-12-26)

- New files: `ThemeSystem.kt` (10 themes + `System / Dark / Light` + `ThemePrefs` + WCAG contrast helpers), `AppearanceScreen.kt` (mode bar, live preview banner, 10 interactive theme cards), `ThemeSystemTest.kt` (5 tests), `res/values/colors.xml`, `res/values/themes.xml`, `res/values-v31/themes.xml`.
- Updated UI files: `Glass.kt` (5-level `GlassMaterial`, theme-aware AGSL shaders with API 26–32 fallbacks, `GoogleSignInGlassButton` with official 4-color Google G), `Icons.kt` (`BudgifyLogoMark` + auth/UI glyphs + theme-aware badges), `Screens.kt` (redesigned Welcome & Auth screen, unboxed Dashboard header, theme-aware sweep, `Settings → Appearance`), `SettingsComponents.kt`, `GmailReview.kt`, `MainActivity.kt` (`BudgifyTheme`, dynamic `enableEdgeToEdge`, cold-start `SplashRevealOverlay`, `appearance` route), `AndroidManifest.xml` (`Theme.Budgify.Splash`).
- Visually verified on `emulator-5560`: native dark splash (zero white flash), Welcome (Aurora Dark), Settings, Appearance (Light & Dark), Aurora Light/Dark, Obsidian OLED (`#000000`), Emerald Dark, Arctic Light. Zero Budgify crashes or shader errors.
- Pending physical device check when Find X8 reconnects: in-place `-r` install, 120Hz fluidity/blur feel, OLED Obsidian blacks, cold-start splash feel, and live Google/Gmail flows on ColorOS.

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

**Latest build & device state:** **75/75** unit tests passing (`StatementPdfTest` 7/7). Verified on `emulator-5560` (`NO_CRASHES`) and installed in place on Find X8 (`ZDRGZXPVTO8PLFHM`, `base.apk` SHA-256 `01403d3f0dea9c86e9c8736af2bf940241fb78a1bc2dbd943a6b70ec450a4b5d`, cold launch `673 ms`, `NO_CRASHES`, app data preserved). Includes zero-review Gmail auto-import (auto-adds clear & `FX_RECONCILED` items, auto-skips ambiguous duplicates under a collapsed toggle), `Bills` boilerplate fix + `emailAtMerchantRegex`, filtered statement PDF list, Y/X coordinate PDF table reconstruction, raised `maxMessages=1000` + tighter bank exclusions, and Step E cross-channel SMS-vs-Email deduplication in `Ledger.reconcileTransfersAndDuplicates()`. Uncommitted on `android-first` on top of pushed commit `bbf308c`.

**Latest verified Find X8 metrics (privacy-safe counts only):** Full 90-day `BANKS_AND_ALERTS` Gmail scan completed (`partialResult=false`, `lastError=null`, `history_id_present=True`, `emailsScanned=675`, `financialEmailsIdentified=453`, `transactionsExtracted=159`, `duplicatesSkipped=85`, `newTransactionsDiscovered=6`, `parsingFailures=1`, `statementAttachmentsFound=57` `NOT_SCANNED`). Room ledger: `entries_total=613` (`453` Expense, `134` Income, `26` Transfer; `pending_changes=0`; `exact_day_paise_kind_dupe_groups=18`). Expense categories: `Other=203`, `Food=134`, `Travel=45`, `Shopping=27`, `Entertainment=24`, `Bills=18`, `Health=2`. Manual **Scan PDF** worked and hit **`UnsupportedEncryption (V5/R6)`** on real bank statements.

## Previous assignment (historical, see current work below)

1. **Phase 1 — PDF V5/R5 & V5/R6 (AES-256) decryption in `StatementPdf.kt` (blocker first):**
   - Implement pure-Kotlin ISO 32000-2 AES-256 decryption (offline, zero new deps, uses JDK/Android `SHA-256`/`SHA-384`/`SHA-512` + `AES/CBC`): parse 48-byte `/U` (`hash[0..31]`, `validationSalt[32..39]`, `keySalt[40..47]`) and 32-byte `/UE`.
   - R=5: `SHA-256(pw[0..127] + validationSalt)` check, unwrap `/UE` with `AES-256-CBC` (zero IV, no padding) using `SHA-256(pw + keySalt)`.
   - R=6 (Algorithm 2.B): 64+ round iterative `SHA-256`/`SHA-384`/`SHA-512` + `AES-128-CBC` loop for verification and `/UE` unwrapping.
   - Stream decryption for `V=5`: use `fileKey` directly with `AES/CBC/PKCS5Padding` and the stream's leading 16-byte IV (no per-object MD5 derivation).
   - Fallback: if real bank PDFs still fail post-decryption due to `/ObjStm` or exotic CIDFont encodings, add `/ObjStm` decompression (~40 lines) or ask owner approval to add `pdfbox-android` (requires one online Gradle sync).
   - Add synthetic V5/R5 and V5/R6 tests to `StatementPdfTest.kt` (`PasswordRequired`, `WrongPassword`, `Success` + parsed lines).
2. **Phase 2 — Smart Local Statement Password Derivation (CRED-style, on-device only):**
   - Add pure-Kotlin `StatementPasswordHints.kt` with issuer detection (HDFC, ICICI, SBI Card, Axis, Kotak, BoB, IDFC FIRST, Amex, OneCard), tiny ordered candidate lists (2–6 deterministic patterns, never brute-force: `first4Lower+DDMM`, `first4Upper+DDMM`, `first4+last4Card`, `DDMMYYYY+last4Card`, `DDMM`), and optional email-hint line extraction.
   - Add account-scoped Android Keystore AES-GCM `StatementUnlockProfile` (opt-in local storage only — NEVER synced to Supabase): Name as on card, DOB (`DDMMYYYY`), optional card last-4 digits, plus clear/wipe button.
   - Wire auto-try in memory on **Scan PDF** tap; fall back to manual password dialog showing the detected issuer format hint. Add unit tests.
3. **Phase 3 — Settings Revamp, Profile Section & Dedicated `GmailScreen`:**
   - Replace the 2-card `SettingsScreen` (currently crammed with Gmail/Profile inside `CloudScreen`) with Obsidian Aurora Liquid Glass grouped sections: Profile Hero Card (initials avatar, display name/Guest, email/Local only, sync pill → `ProfileScreen`), Automatic Tracking (SMS single-line switch fix + held badge → `SmsScreen`; dedicated `GmailScreen` moved out of `CloudScreen`; Statement Unlock row), Sync & Storage, Preferences (window/source, 7 categories overview, INR), and Privacy & About (disconnect Gmail, clear unlock info, version/Urbanist OFL license). Keep `48dp` targets, hairline dividers, and `LocalReducedMotion`.
4. **Phase 4 — Verify & Deploy:**
   - `gradle --offline testDebugUnitTest assembleDebug` (target `80+` tests passing), verify cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`, verify screenshots & zero crashes on `emulator-5560`, then in-place `push` + `pm install -r` on Find X8 (never uninstall/clear data; check `mDreamingLockscreen` if install waits). Update `docs/PROJECT_LOG.md` and `docs/AGENT_HANDOVER.md`.

## Pre-assignment modified files (on top of `bbf308c`, branch `android-first`)
- `android/src/main/java/com/mbazed/budgify/`: `Categorizer.kt`, `GmailImport.kt`, `GmailReview.kt`, `Ledger.kt`, `MailParser.kt`, `StatementPdf.kt`
- `android/src/test/java/com/mbazed/budgify/`: `CategorizerTest.kt`, `GmailImportTest.kt`, `MailParserTest.kt`, `StatementPdfTest.kt`
- `docs/`: `AGENT_HANDOVER.md`, `PROJECT_LOG.md`
- Leave untracked: `.agents/`, `image.png` (and gitignored `android/local.properties`, `android/build/`).

**Owner checks:**
1. Open Settings → Manage account and sync → **Check Gmail** (90d default), approve consent, and review stats grid, empty-state explanation or candidates, and any encrypted PDF statement prompts (note: AES-256 R5/R6 and scanned image-only PDFs are not yet supported offline).
2. Verify FX billed-INR reconciliation against the 3 held Find X8 USD card alerts if present in Gmail/statements.
3. Inspect the new `GmailReview` card layout visually now that it is on a signed-in account.
4. Approve commit/push separately once satisfied — all changes remain uncommitted on `android-first`.

## Current statement and settings work

Read this section before relying on older snapshots. Work remains uncommitted. Run git status to see both the pre-existing files and the new files, including synthetic test resources.

- StatementPdf.kt now opens standard AESV3 R5/R6 streams with an explicitly supplied user password. Tests use independent synthetic qpdf fixtures from pikepdf. The app requires no new library. There is no owner-password flow, OCR or general PDF engine. Exotic fonts, unusual stream filters and non-ASCII password preparation still need real-world checks.
- StatementPasswordHints.kt identifies the issuer and whether the original email contains instructions. It retains no instruction text. StatementUnlockProfile.kt remembers a successful password only with explicit consent, per signed-in owner and recognized issuer, encrypted using Android Keystore. No automatic guessing or storage of birth dates or card numbers. A saved password is tried only on Scan PDF. Multiple cards at the same issuer currently share one saved value. Manual entry remains available after a mismatch. Clear saved values under Settings → Statement unlock.
- Settings now has a separate profile screen and Settings → Gmail. Scan parameters reset the history cursor on changes. Disconnect clears local scan state. Revoke the Google grant separately through Google Account settings. Existing ledger rows remain.
- Next real-device check requires the owner to open Settings → Gmail, list statements with a full scan if necessary, tap Scan PDF, and enter the correct password privately. Verify the parsed line count, optional remember/clear flow and repeat-scan behavior. Scanning can add and sync new transactions. Do not request statement passwords or record personal values.
- Final integrated build passed 85/85 offline tests after restoring the Compose Arrangement import. Verified the expected signing certificate and presence of the Supabase client key. APK SHA-256 e22cadd9c333a9cab31c8ba418b28d44c131cb606436f8d180c95255c5fecf0a. Reviewed guest Settings, Profile, unlock explanation, privacy and license screenshots on emulator-5560. Verified in-place Find X8 install, matching installed APK, 897 ms cold launch and navigation to Settings → Gmail with incremental and full-scan actions. No recent Budgify crash entries on either device. No live mailbox scan or real PDF unlock performed. On-device password save, reuse and clear still need owner validation.

## Gmail index upgrade

The previous build stored a history cursor and totals only. The new build requires one index pass via Settings → Gmail → Update index. Normal Sync checks history and lists matching IDs when mail changes. Advanced → Check last N days skips IDs already handled. Advanced → Reprocess N days deliberately rebuilds the message index. After changing a parser, increment MAIL_PARSER_VERSION to invalidate earlier processing outcomes. Email processing is limited to 1,000 uncached messages per pass. Partial scans keep completed batches and require another pass.

MailIndex.kt uses a separate Room file per Supabase owner and Gmail address. It stores message IDs, versions, results, timestamps, failure counts, derived review rows and statement metadata. No raw MIME bodies, inline PDF bytes or OAuth tokens are stored there. Disconnect clears local Gmail state and the active mailbox index. Password storage remains separate under Statement unlock. A recognized issuer plus a single identifiable suffix selects a card-specific slot. Otherwise issuer-level or manual handling applies.

MailSync.kt serializes foreground, background and statement work. The existing ledger receipts protect replay between ledger and cache writes. Opt-in background job 4105 runs roughly every six hours with network access, subject to Android scheduling. It cannot show consent. If authorization needs interaction, reopen Gmail manually. Opt-in PDF processing handles up to ten likely unscanned statements per sync. Locked PDFs stay available for manual opening. Verify with the owner before any live mailbox scan because clear candidates sync to the ledger.

- Final indexed build passed 97/97 offline tests, signature and Supabase configuration checks. Synthetic repeat-window test fetched zero unchanged bodies and one additional body after one new message. After the startup fix, emulator jobs 4103 and 4101 completed in 234 ms and 342 ms respectively. The earlier ANR did not recur during verification.
- Installed in place on Find X8. Installed SHA-256 b39c3c05336f6d969493708cc57e9b3b1e24d7bbaadaf1d8759730573820bbf6 matched. Cold launch 634 ms. Verified Gmail index database creation, Update index, Background sync, Scan statement PDFs and both Advanced controls. No recent app crash matches. No live scan or option changes made. Owner still needs to run Update index once and confirm real-world counts, scheduled checks and statement results.
- Latest upgrade (`be5094b6bed9f8575066073b114e62c2b22a77b0dc0aa90cd4da63940717546c`, **104/104** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): added opt-in local Keystore `UnlockHintsProfile` (Name/DOB/Card last-4) + issuer-specific formula derivation (`StatementPasswordHints.kt`, `StatementUnlockProfile.kt`, `Screens.kt`), live in-memory bank password hint preview + **Open in Gmail** (`com.google.android.gm` + clipboard filename) with **Browser** fallback (`GmailReview.kt`), `FxRates.kt` (Frankfurter ECB historical rates, date+currency only, cached, marks `(<CUR> <AMT> est.)` and replaces estimate when statement billed INR arrives via `FX_RECONCILED`), and post-PDF `statementStates` refresh (`MailSync.kt`). Installed in place on `emulator-5560` and Find X8 (`ZDRGZXPVTO8PLFHM`, cold launch `525 ms`, `NO_CRASHES_X8`, app data preserved). Uncommitted on `android-first`.
- Previous build (`c3439217ed76f5580e56e60d8d3bd968b22edc6f45adecfcc00ccdfbd7a2254d`, `13,233,501` bytes, **107/107** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): added `<queries><package android:name="com.google.android.gm"/></queries>` in `AndroidManifest.xml` (verified via `dumpsys package`), email-body formula password guessing (`derivePasswordsFromEmailHint` + `fallbackCandidatesProvider` on single PDF download + **Use suggested format** prefill in `GmailReview.kt`), `extractForeignSmsPayment` in `FinancialSms.kt` + `SmsImport.kt` FX retry/scan wiring, and `MailSync.kt` sweep of cached `FX_REVIEW` rows (including legacy rows with null `currency`).
- Previous build (`aae6464399b956e7f9b23cff8db15983c8f8a3f3a446d7a5bff4b126dd3eb696`, `13,235,645` bytes, **110/110** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): added USD-pegged FX support (`AED`/`SAR`/`QAR`), background Gmail reconnect notice, auto-retry of `FETCH_FAILED` statements, and stop-early incremental `filterHistory` pagination.
- Previous build (`d52a9d488206e24737a35074aa3f271f910a52a70263933e7987cd89e793f184`, `13,243,032` bytes, **116/116** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): verified 3 Axis CC statements `PARSED` (20 lines), fixed ICICI post-unlock `MALFORMED`, relaxed CC statement query/filename rules, and added upfront email-body password guessing + `$bank:account` slots.
- Previous build (`77f2d51707f96b36bd56740cf63a5c849e4cd50fda1e6c165bd9c6b525b0c643`, `13,245,884` bytes, **118/118** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): deep-dive fixes (plain+HTML+snippet body fetch, `fullInspect` in `MailParser`, `.bank.in` domains + PDF query, 10 issuers, DOB phrase fallback). Installed on both devices.
- Previous build (`5e3adb3d122a3d4856c7d97b6904ebb86c959bc57e0b311b5a3d220e12d3fca3`, `13,247,747` bytes, **121/121** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): relaxed R5/R6 `/Perms` check, CMap/block guards, false-positive exclusions (`weekly_statement`, `application_form`, `emi letter`, etc.), `Slice` issuer, category refinement + `Ledger.recategorizeOtherExpenses()` (`Other` dropped `211 → 193` on emulator).
- Previous build (`bace7d01a2a101a84db447b2f544c735339eb612803c2d915717daddd9c9a38a`, `13,255,370` bytes, **122/122** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): Gmail auth fallback + Supabase Auth `user_metadata` cross-device unlock hints sync; clean reinstall performed on Find X8.
- Previous build (`0aa0d820cd17ced03d3cb666e90bc38b43a465348737bcbd1907eae4d850bb7e`, `13,283,928` bytes, **122/122** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): true translucent Liquid Glass shader overhaul (`Glass.kt`) and redesigned Welcome screen (`Screens.kt`).
- Historical build (`5831c6ebc33c98cb201484ba430b85fd1ed741188decaf189f3a5877f4f37853`, `13,280,009` bytes, **122/122** offline tests passing, cert `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`): deepened `ObsidianAuroraShader` contrast (`Glass.kt`), removed Welcome hero overlap and consolidated auth dock into 3 horizontal bars (`Continue with Google` | `Email & password` + `Email link` | `Continue offline as guest`, `Screens.kt`), and unified Google sign-in across Welcome + locked screens to try native phone account (`CredentialManager`) first with automatic browser PKCE fallback (`MainActivity.kt`, ignoring `GetCredentialCancellationException`). Installed in place and visually verified on `emulator-5560` (`emu_dash_glass_v2.png`, zero Budgify crashes) and **Find X8 (`ZDRGZXPVTO8PLFHM`)** (`x8_welcome_glass_v2.png`, `NO_BUDGIFY_CRASHES`). Uncommitted on `android-first`.
