# Budgify handoff for Antigravity

Start with a read-only review of Gmail indexing and statement import. The immediate question is whether repeat scans on the Find X8 skip previously processed messages. Separate device observations from synthetic test results. Do not initiate a live scan.

## Workspace

```sh
source ~/.local/opt/budgify-env.sh
cd /home/dante/projects/budgify
git status -sb
git log -1 --oneline
```

Stay on `android-first`. Read `AGENTS.md`, the latest sections of `docs/AGENT_HANDOVER.md` and `docs/PROJECT_LOG.md`, and `docs/GMAIL_RESEARCH.md`. Later verification supersedes older plans. Preserve all pending edits and untracked Kotlin sources, tests and fixtures. Leave `.agents/`, `image.png`, credentials and signing keys alone. No reset, staging, commit or push without owner approval.

## Last verified baseline

- 97/97 offline tests passed. With 676 synthetic messages, repeating the same window fetched zero bodies. Adding one message fetched exactly one body.
- The indexed APK was installed on guest emulator-5560 and Find X8 ZDRGZXPVTO8PLFHM. The phone's installed hash matched. Index creation and Gmail controls were visible. No live scan or toggle changes were performed during deployment.
- An earlier emulator ANR involved SMS job 4103. After moving startup work to IO and delaying SMS scheduling, jobs 4103 and 4101 completed without recurrence during verification.
- APK SHA-256 `b39c3c05336f6d969493708cc57e9b3b1e24d7bbaadaf1d8759730573820bbf6`
- Required signing certificate SHA-256 `07bf433eeeb0cd3b56cf9f5062b97fc3fac70aad59d28a958d3b23d41b07dfea`

## Verify in order

1. Check `adb-win devices </dev/null`. If the phone is unavailable, continue with synthetic tests and guest emulator checks. Leave live verification open.
2. Establish whether the owner completed **Settings → Gmail → Update index** on this build. Older scans saved totals and a history cursor only. The first indexed pass needs to populate message IDs once. Check the last sync time against deployment and confirm index population before suggesting another pass.
3. On the phone, use `run-as com.mbazed.budgify` with a local filtering script that emits only aggregate counters and flags. Inspect the active account's `shared_prefs/gmail_import*.xml`. From `last_stats_json` report sync mode, window, emailsScanned, cachedMessages, duplicatesSkipped, newTransactionsDiscovered, parsingFailures, statementAttachmentsFound and partialResult. Report only presence of errors and history cursor. Never print raw preferences, account identifiers, mail, financial records, passwords, tokens or raw logs.
4. An idle history sync can legitimately show zero downloads and zero cache hits. For a direct comparison, have the owner choose **Advanced → Check last 90 days** once after indexing if they agree. Expect known IDs to skip body downloads. Allow for new mail and eligible retries. **Reprocess** invalidates cached work. Leave all live taps to the owner because scans can write ledger entries and sync to Supabase.
5. Background sync and Scan statement PDFs default off. If enabled, verify job 4105 scheduling and eventual execution separately. It requests network access about every six hours and uses silent authorization. Check persistent statement inventory for actual results. Saved statementStates may reflect discovery only. Automatic processing is capped at ten eligible PDFs per sync. Live scheduled execution and password reuse remain unverified.

## Review targets

- `MailIndex.kt` and `MailSync.kt` own the account and mailbox scoped Room cache, serialization and checkpoints. Check cancellation, account switching, disconnect, and interruption between ledger writes and checkpointing. Replays must preserve receipt deduplication.
- `GmailImport.kt` handles history, expired cursor fallback, search filtering and paging. Check the 1,000 uncached message cap, three automatic failure attempts, manual retries and parser version changes. Partial passes must preserve the previous cursor.
- `GmailReview.kt`, `SmsImport.kt` and `MainActivity.kt` cover controls and job lifecycle. Check disablement and expired authorization without interactive background prompts.
- `StatementPdf.kt` supports known passwords for R5/R6. `StatementUnlockProfile.kt` provides opt-in local encrypted reuse of verified passwords. Keep manual entry and source email access. Do not guess passwords or collect personal details for guesses.

Reproduce suspected issues with synthetic fixtures before proposing fixes. Keep unrelated UI and ledger work intact. For authorized implementation follow AGENTS.md, review diffs and verify serially.

```sh
cd /home/dante/projects/budgify/android
gradle --offline testDebugUnitTest assembleDebug
apk="$PWD/build/outputs/apk/debug/Budgify-debug.apk"
sha256sum "$apk"
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$apk"
```

Keep the Supabase key guard enabled. No redeployment is needed for the baseline. For an authorized update, verify the certificate, stage with Windows ADB push using a Windows path, compare remote and local APK hashes, then use shell pm install -r. Redirect every adb-win command from /dev/null. Never uninstall, clear data, downgrade or stream an install.

Update `docs/PROJECT_LOG.md` for changes, decisions and verification. Return a short report covering observed results, unresolved risks and the single next owner action, if any.
