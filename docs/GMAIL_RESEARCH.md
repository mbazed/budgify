# Gmail Import, Statement PDF & Reconciliation — Research & Architecture

Date: 2026-12-24  
Branch: `android-first`

## 1. Existing Implementation Audit (Why Pilot Preview Returned Zero Candidates)

Inspection of `android/src/main/java/com/mbazed/budgify/GmailReview.kt` (124 lines) and `MailMatch.kt` revealed concrete structural defects that explain why a valid Gmail authorization can silently finish with `Found 0 candidates` and no errors:

1. **Over-restrictive 30-day query excluding statements:**
   `newer_than:30d {debited credited transaction refund} -subject:statement` misses older history (31–90+ days), excludes all credit card e-statements, and omits common phrasing (`spent`, `paid`, `purchase`, `charged`, `payment`, `INR`, `Rs`, `USD`, `UPI`, `IMPS`, `NEFT`, `order`, `bill`, `invoice`, `receipt`, `reversal`, `cashback`).
2. **Hard 15-message cap with no pagination:**
   `messages?maxResults=15` ignores `nextPageToken`, so high-volume mailboxes silently drop older alerts.
3. **Snippet-only parsing despite requesting `format=full`:**
   `messages/$id?format=full&fields=snippet,internalDate` pays the `format=full` API cost while discarding `payload` (MIME parts, full plain-text/HTML bodies, and PDF attachments). Snippets frequently truncate the amount, merchant, or 12-digit UPI reference, or only contain promotional header copy.
4. **No incremental sync, retry/backoff, or cancellation UX:**
   No `historyId` cursor (`users.history.list`), no HTTP `429`/`5xx` exponential backoff, no `Retry-After` handling, no progress counter, and `failed()` collapses all exceptions (auth, quota, network, malformed JSON) into one generic message.
5. **Silent `TRANSFER` drop and broken reference matching:**
   - `previewMail()` skips `SmsDirection.TRANSFER`, discarding credit card bill payments and self-transfers.
   - `Entry.asMailTx()` always sets `reference = null`, so `MailMatchPlanner` can **never** perform exact UPI/bank reference matching against existing SMS imports even though `sms_receipts` already stores `upi:<ref>:<paise>:<direction>` locally.
6. **Zero per-stage diagnostics:**
   The UI shows only `Found ${it.size} candidates`, making it impossible to distinguish "0 emails matched the query", "15 emails skipped by subject/snippet filter", "15 emails failed parsing", or "15 exact duplicates already in ledger".

## 2. Official Documentation Research & References

### Gmail API (Queries, Pagination, Quotas, Incremental Sync, MIME)
- **Listing & Pagination (`users.messages.list`):** Default `maxResults` is `100`, max `500`. `q` supports standard Gmail search syntax (requires `gmail.readonly` or broader; prohibited on `gmail.metadata`). Paginate by looping with `pageToken = nextPageToken` until absent. Use `fields=messages(id,threadId),nextPageToken` to shrink responses.  
  Source: Google Workspace Gmail API `users.messages.list` reference (`https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/list`).
- **Incremental Sync (`users.history.list`):** Store the mailbox `historyId` from `users.getProfile` or latest message. On subsequent syncs call `users.history.list(startHistoryId=..., historyTypes=messageAdded)`. **HTTP `404` means the `historyId` expired** (guaranteed at least ~1 week in normal operation, sometimes shorter); clients **must** fall back to a bounded full sync and reset the stored `historyId`.  
  Source: Google Workspace Gmail API Synchronization guide (`https://developers.google.com/workspace/gmail/api/guides/sync`).
- **Quotas & Rate Limits:** Shared project limit `1,200,000` quota units/min and per-user limit `6,000` quota units/min. Exceeding limits returns HTTP `429` or `403` (`rateLimitExceeded`/`userRateLimitExceeded`), requiring exponential backoff with jitter and honoring `Retry-After`.  
  Source: Google Workspace Gmail API Usage Limits (`https://developers.google.com/workspace/gmail/api/reference/quota`).
- **Message Format, MIME & Base64URL:** `format=full` returns a parsed recursive `payload` (`MessagePart` tree: `multipart/mixed`, `multipart/alternative`, `multipart/related`, `message/rfc822`). Inline text/HTML resides in `body.data` encoded in **RFC 4648 §5 base64url** (`-` and `_`, optional omitted padding). Large parts and attachments omit `body.data` and carry `body.attachmentId`, fetched via `users.messages.attachments.get`.  
  Sources: Gmail API `users.messages.get` & `users.messages.attachments.get` references (`https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/get`).

### Android PDF Text Extraction & Password-Protected Statements
- **`android.graphics.pdf.PdfRenderer`:** Built-in, zero APK size, but **only rasterizes pages to bitmaps** — no programmatic text extraction and **throws `SecurityException` on password-protected PDFs**.
- **`com.tom-roush:pdfbox-android`:** Apache 2.0, full text extraction (`PDFTextStripper`) and decryption, but adds ~10–15 MB to the APK and is **not cached in the local offline Gradle cache** for tonight's build.
- **Selected Decision (Pure-Kotlin Zero-Dependency Extractor, `StatementPdf.kt`):**
  - Enforces strict untrusted-input bounds: **10 MB max raw PDF**, **15 MB max decompressed stream**, **30 MB total decompressed**, **120 max pages**.
  - Decompresses `FlateDecode` streams via `java.util.zip.Inflater`, extracts text operators (`Tj`, `TJ`, `'`, `"`) inside `BT`/`ET` blocks, parses literal escapes and hex strings, and applies `ToUnicode` CMap (`beginbfchar`/`beginbfrange`) mappings.
  - Detects `/Encrypt` dictionaries cleanly: returns `PasswordRequired` when no password is supplied, decrypts standard **PDF R2/R3 (RC4-40/128)** and **R4 (AES-128-CBC)** using JDK `javax.crypto` with an **in-memory-only** user password (never persisted or logged), and returns honest typed statuses (`WrongPassword`, `UnsupportedEncryption` for R5/R6 AES-256, `ScannedOrImageOnly`, `Malformed`, `TooLarge`).
  - **Trade-off:** Zero APK bloat, API 26+ compatible, works offline without adding uncached dependencies. Complex modern bank PDFs using AES-256 (V5/R6) or image-only scans are explicitly reported instead of failing silently; `pdfbox-android` (or server-free ML Kit OCR for scanned PDFs) remains a documented upgrade path if field telemetry shows significant R6/scanned PDF volume.

### Privacy, Security, Restricted Scopes & Google Play Policies
- **Gmail Restricted Scope (`gmail.readonly`) & CASA:** Requesting `gmail.readonly` triggers Google OAuth Restricted Scope Verification (privacy policy, demo video, justification). Apps that process Gmail data **strictly on-device** without transmitting raw email content/tokens to developer servers avoid annual Tier 2 CASA server audits; server-side processing mandates annual CASA reassessment.  
  Source: Google Workspace / OAuth API Verification policies (`https://support.google.com/cloud/answer/9110914`).
- **Google Play SMS Permissions:** `READ_SMS` / `RECEIVE_SMS` require the Permissions Declaration Form, prominent in-app disclosure before runtime prompt, video demonstration, and strict adherence to core-functionality policy (no ads/sale/unrelated use).  
  Source: Google Play Policy on SMS and Call Log permissions (`https://support.google.com/googleplay/android-developer/answer/10208820`).
- **LLM Evaluation (Privacy & Cost):** Using an external LLM API would violate the strict zero-paid-API and zero-external-transmission requirements and trigger CASA/privacy risks for raw email bodies. Deterministic, rule-based MIME/HTML/table/PDF extraction runs 100% on-device with zero cost, predictable regression tests, and zero data egress. On-device tiny models (e.g., future AICore/Gemini Nano) could later assist *only* merchant cleanup/category suggestions behind opt-in, never deduplication or accounting math.

## 3. Architectural Decisions (Phases B–E)

1. **Zero Room Schema Migration Risk (Keep Store v5):**
   - Existing `sms_receipts` already stores `upi:<ref>:<paise>:<direction>` locally. Add read-only `@Query` helpers on `Ledger` to feed real SMS references into `MailMatchPlanner`.
   - Add `AccountScope.gmailPrefs` (`gmail_import$suffix`) to store `historyId`, `lastFullScanMs`, `lookbackDays`, `connectedEmail`, and last privacy-safe `GmailImportStats` summary — strictly isolated per account, wiped on Gmail disconnect, **never storing email bodies or PDF passwords**.
2. **Modular Pure-Kotlin Architecture (100% Unit-Testable Offline):**
   - `MailParser.kt`: Recursive MIME tree walker, Base64URL + Quoted-Printable + charset decoder, structured HTML → text converter, PDF attachment detector, cross-bank email extractor (table rows + prose + FX pairs + explicit `EmailParseSkipReason`).
   - `StatementPdf.kt`: Bounded pure-Kotlin PDF text extractor (R2–R4 decryption + FlateDecode + ToUnicode CMap) and credit card statement line-item parser (separates `STATEMENT_TOTAL` / `MIN_DUE` from line items, classifies repayments as `TRANSFER`, credits as `REFUND`, and foreign charges with billed INR).
   - `MailMatch.kt`: Extended matcher covering `DEBIT`, `CREDIT`, `REFUND`, `TRANSFER`, `STATEMENT_TOTAL`, normalized UPI/bank refs, card/account suffixes, `cleanMerchantDisplayName`, `±1d` alert tolerance / `±3d` statement posting tolerance, and `FX_RECONCILED` vs `FX_REVIEW`.
   - `GmailImport.kt`: Paginated 30/90/180-day scan + `historyId` incremental sync (with HTTP `404` fallback to full sync), exponential backoff on `429`/`5xx`, cancellation & live progress, explicit typed errors, PDF unlock flow, disconnect support, and privacy-safe `GmailImportStats`.
   - `GmailReview.kt` + `Screens.kt`: CreativeJuice smoked-obsidian Liquid Glass UI displaying stats, understandable empty state, lookback pills, progress/cancel, disconnect, in-memory PDF password dialog (`LiquidGlassDialog`), and explicit user review before any ledger write (no silent unreviewed auto-imports from email).
