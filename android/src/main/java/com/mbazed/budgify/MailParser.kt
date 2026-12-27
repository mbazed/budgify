package com.mbazed.budgify

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Base64
import java.util.Locale
import java.util.UUID

internal data class MimeHeader(val name: String, val value: String)

internal data class MimePart(
    val mimeType: String,
    val filename: String? = null,
    val headers: List<MimeHeader> = emptyList(),
    val bodyData: String? = null,
    val attachmentId: String? = null,
    val size: Int = 0,
    val parts: List<MimePart> = emptyList(),
)

internal data class RawEmail(
    val messageId: String,
    val internalDateMs: Long,
    val snippet: String,
    val root: MimePart?,
)

internal data class EmailAttachmentRef(
    val messageId: String,
    val attachmentId: String?,
    val inlineData: String?,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Int,
    val issuer: String? = null,
    val instructions: Boolean = false,
    val statementSuffix: String? = null,
)

internal enum class EmailParseSkipReason {
    NON_FINANCIAL,
    PROMOTIONAL,
    STATEMENT_NOTICE,
    FUTURE_REMINDER,
    FAILED_OR_DECLINED,
    ZERO_AMOUNT,
    NO_AMOUNT,
    AMBIGUOUS_AMOUNT,
    STATEMENT_ATTACHMENT,
    UNSUPPORTED_FORMAT,
}

internal data class ExtractedEmailTx(
    val tx: MailTx,
    val category: String,
    val displayName: String,
    val isRefund: Boolean = false,
)

internal data class EmailExtractionResult(
    val isFinancial: Boolean,
    val transactions: List<ExtractedEmailTx> = emptyList(),
    val statementAttachments: List<EmailAttachmentRef> = emptyList(),
    val skipReason: EmailParseSkipReason? = null,
    val parseError: String? = null,
    val statementTotalExcluded: Int = 0,
)

private const val MAX_PART_TEXT_BYTES = 512 * 1024

private val scriptStyleHeadCommentRegex = Regex(
    """<!--[\s\S]*?-->|<script\b[\s\S]*?</script>|<style\b[\s\S]*?</style>|<head\b[\s\S]*?</head>""",
    RegexOption.IGNORE_CASE
)
private val blockBreakRegex = Regex(
    """<(?:br\s*/?|/(?:p|div|tr|li|h[1-6]|table|section|article|blockquote)|p\b[^>]*|tr\b[^>]*|li\b[^>]*)>""",
    RegexOption.IGNORE_CASE
)
private val tableCellEndRegex = Regex("""</(?:td|th)>""", RegexOption.IGNORE_CASE)
private val anyTagRegex = Regex("""<[^>]+>""")
private val numericEntityRegex = Regex("""&#(x?[0-9a-fA-F]+);""")
private val charsetParamRegex = Regex("""charset\s*=\s*["']?([A-Za-z0-9._-]+)["']?""", RegexOption.IGNORE_CASE)

private val namedEntities = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
    "ndash" to "–",
    "mdash" to "—",
    "rsquo" to "’",
    "lsquo" to "‘",
    "rdquo" to "”",
    "ldquo" to "“",
    "rupee" to "₹",
)

internal fun decodeBase64Url(encoded: String): ByteArray {
    val clean = encoded
        .replace(Regex("""\s+"""), "")
        .replace('-', '+')
        .replace('_', '/')
    if (clean.isEmpty()) return ByteArray(0)
    val padNeeded = (4 - clean.length % 4) % 4
    val padded = clean + "=".repeat(padNeeded)
    return Base64.getDecoder().decode(padded)
}

internal fun decodeQuotedPrintable(input: String, charset: Charset = StandardCharsets.UTF_8): String {
    val normalized = input.replace("=\r\n", "").replace("=\n", "")
    val out = java.io.ByteArrayOutputStream(normalized.length)
    var i = 0
    while (i < normalized.length) {
        val ch = normalized[i]
        if (ch == '=' && i + 2 < normalized.length) {
            val h1 = normalized[i + 1].digitToIntOrNull(16)
            val h2 = normalized[i + 2].digitToIntOrNull(16)
            if (h1 != null && h2 != null) {
                out.write((h1 shl 4) or h2)
                i += 3
                continue
            }
        }
        out.write(ch.code)
        i++
    }
    return String(out.toByteArray(), charset)
}

internal fun charsetFromContentType(contentType: String?): Charset {
    val name = contentType?.let { charsetParamRegex.find(it)?.groupValues?.get(1) } ?: return StandardCharsets.UTF_8
    return runCatching { Charset.forName(name) }.getOrDefault(StandardCharsets.UTF_8)
}

internal fun htmlToText(html: String): String {
    if (html.isBlank()) return ""
    var s = scriptStyleHeadCommentRegex.replace(html, " ")
    s = tableCellEndRegex.replace(s, " | ")
    s = blockBreakRegex.replace(s, "\n")
    s = anyTagRegex.replace(s, "")
    s = numericEntityRegex.replace(s) { match ->
        val token = match.groupValues[1]
        val codePoint = if (token.startsWith("x", ignoreCase = true)) {
            token.substring(1).toIntOrNull(16)
        } else {
            token.toIntOrNull(10)
        }
        if (codePoint != null && codePoint in 1..0x10FFFF) {
            String(Character.toChars(codePoint))
        } else {
            match.value
        }
    }
    for ((entity, replacement) in namedEntities) {
        s = s.replace("&$entity;", replacement, ignoreCase = true)
    }
    return s.lines()
        .map { line ->
            line.replace(Regex("""[ \t\u00A0]+"""), " ")
                .replace(Regex("""\s*\|\s*(\|\s*)+"""), " | ")
                .trim()
                .trim('|')
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

private fun MimePart.header(name: String): String? =
    headers.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value

private fun decodePartText(part: MimePart): String {
    val raw = part.bodyData ?: return ""
    val charset = charsetFromContentType(part.header("Content-Type"))
    val encoding = part.header("Content-Transfer-Encoding")?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val bytes = decodeBase64Url(raw)
    val capped = if (bytes.size > MAX_PART_TEXT_BYTES) bytes.copyOf(MAX_PART_TEXT_BYTES) else bytes
    val text = String(capped, charset)
    return if (encoding == "quoted-printable") decodeQuotedPrintable(text, charset) else text
}

internal fun extractBodyText(root: MimePart?): Pair<String, String> {
    if (root == null) return "" to ""
    val plainParts = mutableListOf<String>()
    val htmlParts = mutableListOf<String>()
    var decodeFailure: Exception? = null

    fun walk(part: MimePart, depth: Int) {
        if (depth > 10) return
        val mime = part.mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
        val isAttachment = !part.filename.isNullOrBlank() && part.attachmentId != null
        if (!isAttachment && !part.bodyData.isNullOrBlank()) {
            try {
                when (mime) {
                    "text/plain" -> plainParts += decodePartText(part)
                    "text/html" -> htmlParts += htmlToText(decodePartText(part))
                }
            } catch (e: Exception) {
                if (decodeFailure == null) decodeFailure = e
            }
        }
        for (child in part.parts) {
            walk(child, depth + 1)
        }
    }
    walk(root, 0)
    if (plainParts.isEmpty() && htmlParts.isEmpty() && decodeFailure != null) {
        throw decodeFailure!!
    }
    return plainParts.joinToString("\n").trim() to htmlParts.joinToString("\n").trim()
}

internal fun findPdfAttachments(messageId: String, root: MimePart?): List<EmailAttachmentRef> {
    if (root == null) return emptyList()
    val found = mutableListOf<EmailAttachmentRef>()

    fun walk(part: MimePart, depth: Int) {
        if (depth > 10) return
        val mime = part.mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
        val filename = part.filename?.trim().orEmpty()
        val isPdf = mime == "application/pdf" ||
            mime == "application/x-pdf" ||
            filename.lowercase(Locale.ROOT).endsWith(".pdf")
        if (isPdf && (!part.attachmentId.isNullOrBlank() || !part.bodyData.isNullOrBlank())) {
            found += EmailAttachmentRef(
                messageId = messageId,
                attachmentId = part.attachmentId,
                inlineData = part.bodyData,
                filename = filename.ifBlank { "statement.pdf" },
                mimeType = mime.ifBlank { "application/pdf" },
                sizeBytes = part.size,
            )
        }
        for (child in part.parts) walk(child, depth + 1)
    }
    walk(root, 0)
    return found
}

private val emailPromoRegex = Regex(
    """\b(?:unsubscribe|special\s+offer|instant\s+discount|flat\s+\d+%\s*off|apply\s+now|limited\s+time\s+offer|pre-?approved|zero\s+joining\s+fee|festive\s+offer|exclusive\s+deals?)\b""",
    RegexOption.IGNORE_CASE
)
private val emailSettledAlertRegex = Regex(
    """\b(?:debited|credited|spent|paid|charged|withdrawn|deducted|deposited|refund(?:ed)?|reversal|payment\s+received|payment\s+of[^\n]{0,60}processed|thank\s+you\s+for\s+your\s+payment|transaction\s+(?:alert|confirmation|successful))\b""",
    RegexOption.IGNORE_CASE
)
private val emailStatementNoticeRegex = Regex(
    """\b(?:e-?statement|monthly\s+statement|statement\s+(?:is\s+)?(?:ready|generated|sent|mailed)|bill\s+(?:is\s+)?(?:ready|generated)|total\s+(?:amt\.?|amount)\s+due|min(?:imum)?\.?\s+(?:amt\.?|amount)\s+due)\b""",
    RegexOption.IGNORE_CASE
)
private val emailFutureRegex = Regex(
    """\b(?:will\s+be\s+(?:debited|charged|auto-?debited|deducted)|to\s+be\s+debited|upcoming\s+(?:debit|payment|bill|emi)|standing\s+instruction|auto-?pay\s+mandate|installment\s+amount[^\n]{0,60}will\s+be\s+debited|is\s+due\s+on|due\s+by\s+\d)\b""",
    RegexOption.IGNORE_CASE
)
private val emailFailedRegex = Regex(
    """\b(?:transaction\s+(?:failed|declined|unsuccessful)|payment\s+(?:failed|declined|unsuccessful)|could\s+not\s+be\s+processed|was\s+declined|insufficient\s+(?:funds|balance))\b""",
    RegexOption.IGNORE_CASE
)
private val emailFinancialKeywords = Regex(
    """\b(?:inr|rs\.?|₹|usd|eur|gbp|aed|sgd|aud|cad|jpy|upi|imps|neft|rtgs|card|account|a/c|acct|bank|debited|credited|spent|paid|charged|refund|reversal|statement|invoice|receipt|transaction|payment)\b""",
    RegexOption.IGNORE_CASE
)
private val emailStatementTotalLine = Regex(
    """\b(?:total\s+(?:amt\.?|amount)\s+due|min(?:imum)?\.?\s+(?:amt\.?|amount)\s+due|total\s+dues?|statement\s+balance|closing\s+balance|opening\s+balance|previous\s+balance|outstanding\s+amount|credit\s+limit|available\s+(?:credit\s+)?limit)\b""",
    RegexOption.IGNORE_CASE
)
private val emailInrAmountRegex = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    RegexOption.IGNORE_CASE
)
private val emailFxAmountRegex = Regex(
    """\b(USD|EUR|GBP|AED|SGD|AUD|CAD|JPY)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    RegexOption.IGNORE_CASE
)
private val emailPairedFxInrRegex = Regex(
    """\b(USD|EUR|GBP|AED|SGD|AUD|CAD|JPY)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:\(|/|\|)?\s*(?:billed(?:\s+amount)?\s*[:=-]?\s*)?(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*\)?""",
    RegexOption.IGNORE_CASE
)
private val emailRefRegex = Regex(
    """\b(?:upi\s*(?:ref(?:erence)?|txn|rrn|utr)|ref(?:erence)?(?:\s*no\.?|\s*id)?|utr(?:\s*no\.?)?|rrn|txn\s*id|transaction\s*(?:id|ref(?:erence)?|no\.?))\s*[:#=-]?\s*([A-Z0-9]{8,22})\b""",
    RegexOption.IGNORE_CASE
)
private val emailCardSuffixRegex = Regex(
    """\b(?:card|a/c|acct|account)\s*(?:no\.?\s*)?(?:ending(?:\s+in)?|xx+)\s*[: -]*(?:[X*•]+\s*[- ]*\s*)*(\d{4})\b""",
    RegexOption.IGNORE_CASE
)
private val emailIsoDateRegex = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")
private val emailSlashDateRegex = Regex("""\b(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4})\b""")
private val emailShortMonthDateRegex = Regex("""\b(\d{1,2}[-\s][A-Za-z]{3}[-\s]\d{2,4})\b""")
private val emailCardRepaymentRegex = Regex(
    """\b(?:payment\s+(?:of[^\n]{0,60})?(?:received|credited|processed)[^\n]{0,80}(?:credit|debit)\s+card|received\s+payment[^\n]{0,100}(?:credit|debit)\s+card|thank\s+you\s+for\s+(?:your\s+)?payment[^\n]{0,60}card|(?:sbi\s+cards?|cred\s+club|onecard\s+bill|credit\s+card\s+bill\s+payment))\b""",
    RegexOption.IGNORE_CASE
)
private val emailRefundRegex = Regex("""\b(?:refund(?:ed)?|reversal(?:\s+received)?)\b""", RegexOption.IGNORE_CASE)
private val emailCreditWordRegex = Regex("""\b(?:credited|received|deposited)\b""", RegexOption.IGNORE_CASE)
private val emailDebitWordRegex = Regex("""\b(?:debited|spent|paid|charged|withdrawn|deducted|purchase)\b""", RegexOption.IGNORE_CASE)
private val emailMerchantPaidToRegex = Regex(
    """\b(?:paid|sent|spent|charged)\s+(?:(?:₹|\bINR\b|\bRs\.?|USD|EUR|GBP|AED|SGD)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?\s+)?(?:to|at|for)\s+([^|.\r\n,;]{2,60}?)(?:\s+(?:on|via|using|from|with|ref|upi)\b|$)""",
    RegexOption.IGNORE_CASE
)
private val emailAtMerchantRegex = Regex(
    """\b(?:spent|charged|purchase|txn|transaction)\b[^\r\n]{0,80}?\bat\s+([^|.\r\n,;]{2,60}?)(?:\s+(?:on|via|using|from|with|ref|upi|for|av(?:l|ailable))\b|$)""",
    RegexOption.IGNORE_CASE
)

private val emailDateSlash4 = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val emailDateSlash2 = DateTimeFormatter.ofPattern("d/M/uu").withResolverStyle(ResolverStyle.STRICT)
private val emailDateMonth4 = DateTimeFormatterBuilder().parseCaseInsensitive()
    .appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
private val emailDateMonth2 = DateTimeFormatterBuilder().parseCaseInsensitive()
    .appendPattern("d MMM uu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

private fun parseFlexibleDate(text: String): LocalDate? {
    emailIsoDateRegex.find(text)?.let { m ->
        runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull()?.let { return it }
    }
    emailSlashDateRegex.find(text)?.let { m ->
        val raw = m.groupValues[1].replace('-', '/').replace('.', '/')
        val fmt = if (raw.substringAfterLast('/').length == 4) emailDateSlash4 else emailDateSlash2
        runCatching { LocalDate.parse(raw, fmt) }.getOrNull()?.let { return it }
    }
    emailShortMonthDateRegex.find(text)?.let { m ->
        val raw = m.groupValues[1].replace('-', ' ').replace(Regex("""\s+"""), " ")
        val fmt = if (raw.substringAfterLast(' ').length == 4) emailDateMonth4 else emailDateMonth2
        runCatching { LocalDate.parse(raw, fmt) }.getOrNull()?.let { return it }
    }
    return null
}

private fun parseMinorUnits(raw: String): Long? =
    parseAmount(raw.replace(",", ""))

private fun emailHeaderDate(root: MimePart?, fallbackMs: Long): LocalDate {
    val dateHeader = root?.header("Date")
    if (!dateHeader.isNullOrBlank()) {
        runCatching {
            ZonedDateTime.parse(dateHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toLocalDate()
        }.getOrNull()?.let { return it }
    }
    return if (fallbackMs > 0L) {
        Instant.ofEpochMilli(fallbackMs).atZone(ZoneId.systemDefault()).toLocalDate()
    } else {
        LocalDate.now()
    }
}

private fun parseKeyValueTable(text: String): Map<String, String> {
    val map = mutableMapOf<String, String>()
    for (rawLine in text.lines()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        val cells = when {
            line.contains(" | ") -> line.split(" | ").map { it.trim() }.filter { it.isNotEmpty() }
            line.contains(':') && line.indexOf(':') in 2..32 -> {
                val idx = line.indexOf(':')
                listOf(line.substring(0, idx).trim(), line.substring(idx + 1).trim())
            }
            else -> continue
        }
        if (cells.size >= 2) {
            val k = cells[0].lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9 ]+"""), " ").trim()
            val v = cells[1].trim()
            if (k.isNotEmpty() && v.isNotEmpty() && k !in map) {
                map[k] = v
            }
        }
    }
    return map
}

private fun extractFromStructuredTable(
    kv: Map<String, String>,
    fullText: String,
    defaultDate: LocalDate,
    messageId: String,
    senderFallback: String,
): ExtractedEmailTx? {
    val statusVal = kv["status"] ?: kv["transaction status"] ?: kv["txn status"]
    if (statusVal != null && emailFailedRegex.containsMatchIn(statusVal)) return null

    val billedVal = kv["billed amount"] ?: kv["inr amount"] ?: kv["amount in inr"]
    val amountVal = kv["amount"] ?: kv["transaction amount"] ?: kv["txn amount"] ?: kv["total paid"] ?: kv["order total"] ?: kv["payment amount"]
    if (amountVal == null && billedVal == null) return null

    val merchantRaw = kv["merchant"] ?: kv["merchant name"] ?: kv["paid to"] ?: kv["payee"] ?: kv["vendor"] ?: kv["description"]
    val dateVal = kv["transaction date"] ?: kv["txn date"] ?: kv["date"]
    val refVal = kv["reference"] ?: kv["reference no"] ?: kv["ref no"] ?: kv["utr"] ?: kv["rrn"] ?: kv["transaction id"] ?: kv["txn id"] ?: kv["upi ref"]
    val cardVal = kv["card"] ?: kv["card ending"] ?: kv["card no"] ?: kv["account"] ?: kv["account no"]
    val typeVal = kv["type"] ?: kv["transaction type"] ?: ""

    val combinedAmt = listOfNotNull(amountVal, billedVal).joinToString(" ")
    val pairedFx = emailPairedFxInrRegex.find(combinedAmt)
    val inrMatch = emailInrAmountRegex.find(billedVal ?: amountVal.orEmpty())
    val fxMatch = emailFxAmountRegex.find(amountVal.orEmpty())

    val paise: Long
    val currency: String
    val origCurrency: String?
    val origMinor: Long?

    when {
        pairedFx != null -> {
            val fxAmt = parseMinorUnits(pairedFx.groupValues[2]) ?: return null
            val inrAmt = parseMinorUnits(pairedFx.groupValues[3]) ?: return null
            paise = inrAmt
            currency = "INR"
            origCurrency = pairedFx.groupValues[1].uppercase(Locale.ROOT)
            origMinor = fxAmt
        }
        inrMatch != null && fxMatch != null -> {
            val inrAmt = parseMinorUnits(inrMatch.groupValues[1]) ?: return null
            val fxAmt = parseMinorUnits(fxMatch.groupValues[2]) ?: return null
            paise = inrAmt
            currency = "INR"
            origCurrency = fxMatch.groupValues[1].uppercase(Locale.ROOT)
            origMinor = fxAmt
        }
        inrMatch != null -> {
            paise = parseMinorUnits(inrMatch.groupValues[1]) ?: return null
            currency = "INR"
            origCurrency = null
            origMinor = null
        }
        fxMatch != null -> {
            paise = parseMinorUnits(fxMatch.groupValues[2]) ?: return null
            currency = fxMatch.groupValues[1].uppercase(Locale.ROOT)
            origCurrency = null
            origMinor = null
        }
        else -> return null
    }
    if (paise <= 0L) return null

    val isRefund = emailRefundRegex.containsMatchIn(typeVal) || emailRefundRegex.containsMatchIn(merchantRaw.orEmpty())
    val isRepayment = emailCardRepaymentRegex.containsMatchIn(fullText) && !isRefund
    val isCredit = emailCreditWordRegex.containsMatchIn(typeVal)
    val kind = when {
        isRepayment -> MailTxKind.TRANSFER
        isRefund -> MailTxKind.REFUND
        isCredit -> MailTxKind.CREDIT
        else -> MailTxKind.DEBIT
    }
    val txDate = dateVal?.let(::parseFlexibleDate) ?: defaultDate
    val ref = refVal?.replace(Regex("""[^A-Za-z0-9]"""), "")?.takeIf { it.length >= 6 }
        ?: emailRefRegex.find(fullText)?.groupValues?.get(1)
    val cardSuffix = (cardVal?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length == 4 })
        ?: emailCardSuffixRegex.find(fullText)?.groupValues?.get(1)
    val cleanedMerchant = cleanMerchantDisplayName(merchantRaw ?: senderFallback)
        .ifBlank { senderFallback }
        .take(80)
    val displayName = if (isRefund && !cleanedMerchant.startsWith("Refund:", ignoreCase = true)) {
        "Refund: $cleanedMerchant".take(80)
    } else cleanedMerchant
    val category = if (kind == MailTxKind.DEBIT) inferExpenseCategory(displayName) else kind.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
    val sourceId = "mail:$messageId:${UUID.nameUUIDFromBytes("$txDate|$paise|$currency|$kind|$displayName|$ref".toByteArray())}"

    return ExtractedEmailTx(
        tx = MailTx(
            reference = ref,
            date = txDate,
            paise = paise,
            currency = currency,
            kind = kind,
            merchant = cleanedMerchant,
            sourceId = sourceId,
            accountSuffix = cardSuffix,
            originalCurrency = origCurrency,
            originalMinorUnits = origMinor,
            sourceType = MailSourceType.EMAIL,
        ),
        category = category,
        displayName = displayName,
        isRefund = isRefund,
    )
}

private fun extractFromProse(
    text: String,
    defaultDate: LocalDate,
    messageId: String,
    senderFallback: String,
): Pair<ExtractedEmailTx?, EmailParseSkipReason?> {
    val flat = text.replace(Regex("""[\s\u00A0]+"""), " ").trim()
    if (flat.isBlank()) return null to null

    // 1. Check paired FX + billed INR in prose (e.g., "USD 12.50 (INR 1,054.20)")
    val pairedFx = emailPairedFxInrRegex.find(flat)
    if (pairedFx != null) {
        val fxCur = pairedFx.groupValues[1].uppercase(Locale.ROOT)
        val fxMinor = parseMinorUnits(pairedFx.groupValues[2])
        val inrPaise = parseMinorUnits(pairedFx.groupValues[3])
        if (fxMinor != null && inrPaise != null && inrPaise > 0L) {
            val isRefund = emailRefundRegex.containsMatchIn(flat)
            val kind = if (isRefund) MailTxKind.REFUND else MailTxKind.DEBIT
            val merchant = cleanMerchantDisplayName(
                emailMerchantPaidToRegex.find(flat)?.groupValues?.get(1) ?: senderFallback
            ).ifBlank { senderFallback }.take(80)
            val ref = emailRefRegex.find(flat)?.groupValues?.get(1)
            val suffix = emailCardSuffixRegex.find(flat)?.groupValues?.get(1)
            val txDate = parseFlexibleDate(flat) ?: defaultDate
            return ExtractedEmailTx(
                tx = MailTx(
                    reference = ref,
                    date = txDate,
                    paise = inrPaise,
                    currency = "INR",
                    kind = kind,
                    merchant = merchant,
                    sourceId = "mail:$messageId:fx:$inrPaise",
                    accountSuffix = suffix,
                    originalCurrency = fxCur,
                    originalMinorUnits = fxMinor,
                    sourceType = MailSourceType.EMAIL,
                ),
                category = if (kind == MailTxKind.DEBIT) inferExpenseCategory(merchant) else "Income",
                displayName = if (isRefund) "Refund: $merchant".take(80) else merchant,
                isRefund = isRefund,
            ) to null
        }
    }

    // 2. Reuse our hardened cross-bank FinancialSms classifier first.
    val cleanedForSms = emailStatementTotalLine.replace(flat, " ")
    val smsClass = classifyFinancialSms(cleanedForSms)
    when (val res = smsClass.result) {
        is FinancialSms.Payment -> {
            val kind = when {
                res.isRefund -> MailTxKind.REFUND
                res.direction == SmsDirection.TRANSFER -> MailTxKind.TRANSFER
                res.direction == SmsDirection.CREDIT -> MailTxKind.CREDIT
                else -> MailTxKind.DEBIT
            }
            val merchantRaw = res.cardPurchase?.merchant
                ?: res.merchant
                ?: emailAtMerchantRegex.find(flat)?.groupValues?.get(1)
                ?: emailMerchantPaidToRegex.find(flat)?.groupValues?.get(1)
                ?: senderFallback
            val cleaned = cleanMerchantDisplayName(merchantRaw).ifBlank { senderFallback }.take(80)
            val displayName = when {
                res.isRefund && !cleaned.startsWith("Refund:", ignoreCase = true) -> "Refund: $cleaned".take(80)
                kind == MailTxKind.TRANSFER && !cleaned.contains("payment", ignoreCase = true) &&
                    !cleaned.contains("transfer", ignoreCase = true) -> "$cleaned card payment".take(80)
                else -> cleaned
            }
            val txDate = res.cardPurchase?.day ?: res.settledDay ?: parseFlexibleDate(flat) ?: defaultDate
            val ref = res.reference ?: emailRefRegex.find(flat)?.groupValues?.get(1)
            val suffix = res.accountSuffix ?: emailCardSuffixRegex.find(flat)?.groupValues?.get(1)
            return ExtractedEmailTx(
                tx = MailTx(
                    reference = ref,
                    date = txDate,
                    paise = res.paise,
                    currency = "INR",
                    kind = kind,
                    merchant = cleaned,
                    sourceId = "mail:$messageId:${ref ?: res.paise}",
                    accountSuffix = suffix,
                    sourceType = MailSourceType.EMAIL,
                ),
                category = if (kind == MailTxKind.DEBIT) inferExpenseCategory(displayName) else when (kind) {
                    MailTxKind.TRANSFER -> "Transfer"
                    else -> "Income"
                },
                displayName = displayName,
                isRefund = res.isRefund,
            ) to null
        }
        FinancialSms.Review -> {
            // 3. Check pure foreign currency alert (e.g. "charged USD 12.50 at ...")
            val fx = emailFxAmountRegex.find(cleanedForSms)
            if (fx != null) {
                val fxCur = fx.groupValues[1].uppercase(Locale.ROOT)
                val fxMinor = parseMinorUnits(fx.groupValues[2]) ?: return null to EmailParseSkipReason.ZERO_AMOUNT
                val merchant = cleanMerchantDisplayName(
                    emailMerchantPaidToRegex.find(cleanedForSms)?.groupValues?.get(1) ?: senderFallback
                ).ifBlank { senderFallback }.take(80)
                val ref = emailRefRegex.find(cleanedForSms)?.groupValues?.get(1)
                val suffix = emailCardSuffixRegex.find(cleanedForSms)?.groupValues?.get(1)
                val txDate = parseFlexibleDate(cleanedForSms) ?: defaultDate
                return ExtractedEmailTx(
                    tx = MailTx(
                        reference = ref,
                        date = txDate,
                        paise = fxMinor,
                        currency = fxCur,
                        kind = if (emailRefundRegex.containsMatchIn(cleanedForSms)) MailTxKind.REFUND else MailTxKind.DEBIT,
                        merchant = merchant,
                        sourceId = "mail:$messageId:fx:$fxCur:$fxMinor",
                        accountSuffix = suffix,
                        sourceType = MailSourceType.EMAIL,
                    ),
                    category = inferExpenseCategory(merchant),
                    displayName = merchant,
                ) to null
            }
            if (smsClass.reviewReason?.contains("More than one") == true) {
                return null to EmailParseSkipReason.AMBIGUOUS_AMOUNT
            }
        }
        FinancialSms.Ignore -> Unit
    }

    // 4. Email-specific fallback for card bill payment confirmations or explicit paid-to / refund prose.
    val hasInr = emailInrAmountRegex.findAll(cleanedForSms).toList()
    val hasFx = emailFxAmountRegex.findAll(cleanedForSms).toList()
    if (hasInr.isEmpty() && hasFx.size == 1 && (emailDebitWordRegex.containsMatchIn(cleanedForSms) || emailRefundRegex.containsMatchIn(cleanedForSms))) {
        val fx = hasFx.single()
        val fxCur = fx.groupValues[1].uppercase(Locale.ROOT)
        val fxMinor = parseMinorUnits(fx.groupValues[2]) ?: return null to EmailParseSkipReason.ZERO_AMOUNT
        val merchant = cleanMerchantDisplayName(
            emailMerchantPaidToRegex.find(cleanedForSms)?.groupValues?.get(1) ?: senderFallback
        ).ifBlank { senderFallback }.take(80)
        return ExtractedEmailTx(
            tx = MailTx(
                reference = emailRefRegex.find(cleanedForSms)?.groupValues?.get(1),
                date = parseFlexibleDate(cleanedForSms) ?: defaultDate,
                paise = fxMinor,
                currency = fxCur,
                kind = if (emailRefundRegex.containsMatchIn(cleanedForSms)) MailTxKind.REFUND else MailTxKind.DEBIT,
                merchant = merchant,
                sourceId = "mail:$messageId:fxonly:$fxCur:$fxMinor",
                accountSuffix = emailCardSuffixRegex.find(cleanedForSms)?.groupValues?.get(1),
                sourceType = MailSourceType.EMAIL,
            ),
            category = inferExpenseCategory(merchant),
            displayName = merchant,
        ) to null
    }
    return null to null
}

private fun senderDisplayFromHeader(fromHeader: String?): String {
    if (fromHeader.isNullOrBlank()) return "Email"
    val clean = fromHeader.substringBefore('<').trim().trim('"').trim()
    if (clean.isNotBlank() && !clean.contains('@')) return clean.take(40)
    val domain = fromHeader.substringAfter('@', "").substringBefore('>').substringBefore('.')
    return domain.replaceFirstChar { it.uppercase() }.ifBlank { "Email" }
}

private fun txDedupKey(item: ExtractedEmailTx): String {
    val t = item.tx
    val ref = t.reference?.uppercase(Locale.ROOT)?.takeIf { it.length >= 6 }
    return if (ref != null) {
        "ref:$ref:${t.paise}:${t.currency}:${t.kind}"
    } else {
        "fld:${t.date}:${t.paise}:${t.currency}:${t.kind}:${t.merchant.lowercase(Locale.ROOT)}"
    }
}

internal fun extractEmailTransactions(email: RawEmail): EmailExtractionResult {
    var parseError: String? = null
    val rawAttachments = try {
        findPdfAttachments(email.messageId, email.root)
    } catch (_: Exception) {
        parseError = "Failed reading attachment metadata"
        emptyList()
    }

    val (plainBody, htmlBody) = try {
        extractBodyText(email.root)
    } catch (_: Exception) {
        parseError = "Malformed MIME body encoding"
        "" to ""
    }

    val subject = email.root?.header("Subject").orEmpty()
    val from = email.root?.header("From").orEmpty()
    val senderName = senderDisplayFromHeader(from)
    val defaultDate = emailHeaderDate(email.root, email.internalDateMs)

    val combinedHeader = "$subject\n$from".trim()
    val snippet = email.snippet.trim()
    val primaryText = when {
        plainBody.isNotBlank() && htmlBody.isNotBlank() -> "$subject\n$plainBody"
        plainBody.isNotBlank() -> "$subject\n$plainBody"
        htmlBody.isNotBlank() -> "$subject\n$htmlBody"
        else -> "$subject\n$snippet"
    }.trim()
    val secondaryText = if (plainBody.isNotBlank() && htmlBody.isNotBlank()) "$subject\n$htmlBody" else ""
    val fullInspect = "$combinedHeader\n$primaryText\n$secondaryText"

    val statementSuffix = if (rawAttachments.isEmpty()) null else emailCardSuffixRegex.findAll(fullInspect)
        .map { it.groupValues[1] }.distinct().take(2).singleOrNull()
    val pdfAttachments = rawAttachments.map {
        it.copy(issuer = statementIssuer(from, subject), instructions = hasStatementInstructions(fullInspect), statementSuffix = statementSuffix)
    }
    if (!emailFinancialKeywords.containsMatchIn(fullInspect) && pdfAttachments.isEmpty()) {
        return EmailExtractionResult(
            isFinancial = false,
            skipReason = if (parseError != null) EmailParseSkipReason.UNSUPPORTED_FORMAT else EmailParseSkipReason.NON_FINANCIAL,
            parseError = parseError,
        )
    }

    val totalExcludedCount = emailStatementTotalLine.findAll(fullInspect).count()

    // Try extracting transactions from structured HTML/plain tables AND prose across alternatives.
    val extracted = mutableListOf<ExtractedEmailTx>()
    val seenKeys = hashSetOf<String>()
    var skipHint: EmailParseSkipReason? = null

    fun addUnique(item: ExtractedEmailTx?) {
        if (item == null) return
        val key = txDedupKey(item)
        if (seenKeys.add(key)) extracted += item
    }

    val isStatementNoticeOnly = emailStatementNoticeRegex.containsMatchIn(fullInspect) &&
        !Regex("""\b(?:spent\s+at|debited\s+(?:for|rs|inr|₹)|refund\s+of|payment\s+(?:of[^\n]{0,60})?received|charged\s+(?:usd|eur|gbp|inr|rs|₹)|paid\s+(?:rs|inr|₹|usd))\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(fullInspect)

    val isFutureOnly = emailFutureRegex.containsMatchIn(fullInspect) &&
        !Regex("""\b(?:has\s+been\s+(?:debited|credited|received|processed)|was\s+(?:debited|credited|spent)|refund\s+(?:received|credited|processed))\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(fullInspect)

    if (!isStatementNoticeOnly && !isFutureOnly && !emailFailedRegex.containsMatchIn(primaryText)) {
        val sources = listOf(primaryText, secondaryText, snippet).filter { it.isNotBlank() }
        for (src in sources) {
            val kv = parseKeyValueTable(src)
            if (kv.isNotEmpty()) {
                addUnique(extractFromStructuredTable(kv, src, defaultDate, email.messageId, senderName))
            }
            val (proseTx, hint) = extractFromProse(src, defaultDate, email.messageId, senderName)
            addUnique(proseTx)
            if (hint != null && skipHint == null) skipHint = hint
        }
    }

    if (extracted.isNotEmpty()) {
        return EmailExtractionResult(
            isFinancial = true,
            transactions = extracted,
            statementAttachments = pdfAttachments,
            parseError = parseError,
            statementTotalExcluded = totalExcludedCount,
        )
    }

    // Determine exact, honest privacy-safe skip reason when zero inline transactions extracted.
    val reason = when {
        pdfAttachments.isNotEmpty() -> EmailParseSkipReason.STATEMENT_ATTACHMENT
        emailFailedRegex.containsMatchIn(fullInspect) -> EmailParseSkipReason.FAILED_OR_DECLINED
        isStatementNoticeOnly -> EmailParseSkipReason.STATEMENT_NOTICE
        isFutureOnly -> EmailParseSkipReason.FUTURE_REMINDER
        emailPromoRegex.containsMatchIn(fullInspect) && !emailSettledAlertRegex.containsMatchIn(fullInspect) ->
            EmailParseSkipReason.PROMOTIONAL
        skipHint != null -> skipHint
        Regex("""(?:₹|\bINR\b|\bRs\.?|\bUSD\b|\bEUR\b|\bGBP\b)\s*0+(?:\.0+)?(?![\d])""", RegexOption.IGNORE_CASE)
            .containsMatchIn(fullInspect) -> EmailParseSkipReason.ZERO_AMOUNT
        parseError != null -> EmailParseSkipReason.UNSUPPORTED_FORMAT
        !emailInrAmountRegex.containsMatchIn(fullInspect) && !emailFxAmountRegex.containsMatchIn(fullInspect) ->
            EmailParseSkipReason.NO_AMOUNT
        else -> EmailParseSkipReason.NON_FINANCIAL
    }

    return EmailExtractionResult(
        isFinancial = reason != EmailParseSkipReason.NON_FINANCIAL && reason != EmailParseSkipReason.PROMOTIONAL,
        transactions = emptyList(),
        statementAttachments = pdfAttachments,
        skipReason = reason,
        parseError = parseError,
        statementTotalExcluded = totalExcludedCount,
    )
}
