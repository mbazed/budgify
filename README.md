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

This first build stores data only in the phone's private Room database. Android backup is disabled. Uninstalling or clearing storage can lose all entries. Keep the same application ID and signing key when upgrading. There is no bank access, message import, cloud sync or in-app authentication yet.

See [design notes](docs/design.md) before connecting Supabase.
