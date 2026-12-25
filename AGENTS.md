# Budgify workspace instructions

Update docs/PROJECT_LOG.md whenever you change Budgify or make a project decision. Record what changed, what was verified, and what remains open. Keep secrets and personal financial data out of the log.

## Implementation delegation

Use the local Antigravity CLI for scoped implementation tasks where possible. Run it in a sandboxed scratch workspace with `agy --no-server --sandbox --mode auto --print`. Give it only the files and context it needs. Review its diff, integrate approved changes, and run the relevant tests before deployment.

## Find X8 deployment from WSL

Verify the APK uses the existing debug signing certificate. Use `adb-win -s <phone-serial> push` to stage the APK and `adb-win -s <phone-serial> shell pm install -r` to update in place. Redirect stdin from `/dev/null` on Windows ADB commands. Preserve the installed app and its data.
