# Budgify

Personal INR ledger for Android. Select a month, add an expense, income or transfer, and tap a transaction to edit or delete it. A transfer moves money between your accounts and has no effect on spending or net flow.

## Run locally

Use JDK 17 and Android SDK 35 with build tools 35.0.0. From this checkout run

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
adb install -r build/outputs/apk/debug/Budgify-debug.apk
```

For this WSL setup with the phone connected to Windows, replace the last command with

```sh
adb-win install -r "$(wslpath -w "$PWD/build/outputs/apk/debug/Budgify-debug.apk")"
```

## Data and privacy

The ledger is stored in the phone's private Room database. Signing in enables synchronization of structured ledger entries to Supabase. Android schedules background sync for queued changes. Android backup is disabled. Uninstalling or clearing storage can lose entries that haven’t synced. Keep the same application ID and signing key when upgrading. Gmail import is pending.

See [design notes](docs/design.md) before connecting Supabase.

## Supabase sync

Build with the project's public client key in `BUDGIFY_SUPABASE_KEY`. Use only the project's anon client key. In the app, open **Sync**, send a link to the existing Supabase account, and open the newest link on the same phone. Android retries queued changes when networking becomes available. **Sync now** remains available. See the [project log](docs/PROJECT_LOG.md) for decisions and verification.

## SMS capture

Open **SMS**, enable import, and grant the Android permissions. The initial scan looks back 90 days. Clear referenced UPI alerts are added automatically. Check the local review list for alerts that need manual confirmation. Use **Pause import** to stop scanning.
