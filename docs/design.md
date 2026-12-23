# Design notes

The dashboard opens on the current month. Its highest priority is total spending, followed by income, net flow and a category breakdown. A persistent add button opens a manual entry form. No sample entries are inserted.

Amounts are positive integer paise. The transaction kind determines the direction. Dates are local calendar dates so changing time zones does not move an entry between reporting months. Net flow is income less expenses, independent of transfers. Record a credit card purchase as an expense and its repayment as a transfer. Refund matching and balances are pending.

## Planned synchronization

After inspecting the existing Supabase schema, review the draft migration against that project. Limit authentication to the owner's Google identity. Supabase will be authoritative, with Room holding offline data. Before syncing, add a durable local outbox, version checks, deletion markers and a one-time import for existing local UUIDs. Handle conflicting revisions explicitly and test disconnected edits before enabling automatic sync. Never bundle service-role credentials.

## Planned imports

Ask separately for SMS and Gmail access. Parse locally, discard OTPs and unrelated content, and keep full messages out of logs and cloud storage. Record source identifiers separately from entries. Match on transaction reference, account, direction and amount. Queue ambiguous matches for review. Never merge solely on amount. Link refunds and reversals to the original expense before including them in reports.
