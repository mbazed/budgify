package com.mbazed.budgify

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale

internal data class CardPurchase(val merchant: String, val day: LocalDate? = null)

internal enum class SmsDirection { DEBIT, CREDIT, TRANSFER }

internal sealed interface FinancialSms {
    data object Ignore : FinancialSms
    data object Review : FinancialSms
    data class Payment(
        val paise: Long,
        val direction: SmsDirection,
        val reference: String?,
        val accountSuffix: String?,
        val cardPurchase: CardPurchase? = null,
        val isRefund: Boolean = false,
        val merchant: String? = null,
        val settledDay: LocalDate? = null,
        val isBankInfo: Boolean = false
    ) : FinancialSms
}

private val otp = Regex("""\b(?:otp|one[- ]time password|verification code)\b""", RegexOption.IGNORE_CASE)
private val failedOnly = Regex("""\b(?:failed|declined|unsuccessful)\b""", RegexOption.IGNORE_CASE)
private val futureActionClause = Regex(
    """\b(?:will\s+be|to\s+be|shall\s+be|going\s+to\s+be|scheduled\s+to\s+be)\s+(?:debited|credited|charged|deducted|paid|processed|withdrawn|refunded)\b""",
    RegexOption.IGNORE_CASE
)
private val negatedReceiptClause = Regex(
    """\b(?:if\s+not\s+received|not\s+received|may\s+have\s+received)\b""",
    RegexOption.IGNORE_CASE
)
private val nonTransactionAdvisory = Regex(
    """\b(?:standing\s+instruction|autopay\s+mandate|towards\s+your\s+sip|pls\s+ignore|please\s+ignore|technical\s+glitch|e-statement\b[^\r\n]{0,60}\bmailed)\b""",
    RegexOption.IGNORE_CASE
)
private val unsuccessful = Regex("""\b(?:failed|declined|unsuccessful|pending|reversed|reversal|refund(?:ed)?|collect request|scheduled|will be|autopay mandate)\b""", RegexOption.IGNORE_CASE)
private val refundDisqualifiers = Regex(
    """\b(?:failed|declined|unsuccessful|pending|collect request|scheduled|autopay mandate|initiated|requested|under process|(?:but|was|is)\s+reversed|will\s+be\s+(?:debited|charged|credited|processed|refunded))\b""",
    RegexOption.IGNORE_CASE
)
private val settledRefundIndicator = Regex(
    """\b(?:refund(?:ed)?|reversal(?:/cashback)?)\b""",
    RegexOption.IGNORE_CASE
)
private val settledRefundAction = Regex(
    """(?<!will\sbe\s)(?<!to\sbe\s)\b(?:received|credited|processed|posted)\b""",
    RegexOption.IGNORE_CASE
)
private val refundMerchantFromPattern = Regex(
    """\b(?:refund|reversal(?:/cashback)?)\b[^\r\n]{0,60}\bfrom\s+([^;.!\r\n]{1,60}?)\s+(?:has\s+been\s+|is\s+)?(?:received|credited|processed|posted|for\s+trxn|on\s+\d|dated\b|to\b|in\b)""",
    RegexOption.IGNORE_CASE
)
private val refundMerchantPrefixPattern = Regex(
    """^([A-Z0-9][A-Z0-9 *&.,'/-]{1,50}?)\s+refund\s+of\s+(?:₹|\bINR\b|\bRs\.?)""",
    RegexOption.IGNORE_CASE
)
private val nonMerchantRefundPrefix = Regex(
    """^(?:upi|imps|neft|rtgs|card|debit\s+card|credit\s+card|bank|your|a|an|the)$""",
    RegexOption.IGNORE_CASE
)
private val refundMerchantDoneAtPattern = Regex(
    """\breversal\b[^\r\n]{0,80}\bdone\s+at\s+([^;.!\r\n]{2,60}?)\s+on\s+\d""",
    RegexOption.IGNORE_CASE
)
private val statementDue = Regex(
    """\b(?:(?:revised\s+)?total\s+(?:amt\.?\s+|amount\s+)?due|min(?:imum)?\.?\s+(?:amt\.?\s+|amount\s+)?due)\s*(?:is\s*)?[:=-]?\s*(?:₹|INR\b|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?""",
    RegexOption.IGNORE_CASE
)
private val cardExcessTransferPattern = Regex(
    """\bexcess\s+amount\b[^\r\n]{0,80}\b(?:credit|debit)\s+card\b[^\r\n]{0,80}\bcredited\s+to\s+(?:your\s+)?(?:a/c|acct|account)\b""",
    RegexOption.IGNORE_CASE
)
private val foreignMoneyPattern = Regex(
    """(?:\b(?:USD|EUR|GBP|AED|SGD|AUD|CAD|JPY)\b|[$€£])\s*([0-9][0-9,]*(?:\.[0-9]+)?)(?![\d,]|\.\d)""",
    RegexOption.IGNORE_CASE
)
private val loyaltyPointsPattern = Regex(
    """\b\d[\d,]*\s+(?:reward\s+|loyalty\s+|club\s+|bonus\s+)?(?:points?|pts\.?|miles|coins?|stars)\b""",
    RegexOption.IGNORE_CASE
)
private val strictBankingContext = Regex(
    """\b(?:upi|imps|neft|rtgs|a/c|acct|card|avl\.?\s*bal|available\s+balance)\b""",
    RegexOption.IGNORE_CASE
)
private val debit = Regex("""\b(?:debited|paid|spent|withdrawn|deducted)\b""", RegexOption.IGNORE_CASE)
private val moneySentClause = Regex(
    """\bsent\s+(?:₹|\bINR\b|\bRs\.?)\s*[0-9]|\b(?:₹|\bINR\b|\bRs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?\s+sent\s+from\b""",
    RegexOption.IGNORE_CASE
)
private val selfTransferClause = Regex(
    """\btransferred\s+(?:₹|\bINR\b|\bRs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?\s+from\b[^\r\n]{1,60}\bto\b[^\r\n]{1,60}\bsavings\b|\bpayment\s+of\s+(?:₹|\bINR\b|\bRs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?\s+for\s+your\b[^\r\n]{0,40}\bcredit\s+card\s+has\s+been\s+(?:successfully\s+)?processed\b|\bexcess\s+amount\b[^\r\n]{0,80}\b(?:credit|debit)\s+card\b[^\r\n]{0,80}\bcredited\s+to\s+(?:your\s+)?(?:a/c|acct|account)\b""",
    RegexOption.IGNORE_CASE
)
private val creditCardBillPaidOutgoing = Regex(
    """\b(?:sbi\s+cards?\s+and\s+p\w*|cred\s+club|\bcred\b|dreamplug\s+(?:tech|paytech)\w*|onecard(?:\s+bill)?|bil\*inft\*f(?:lp|ky|kp)\w*|bil\*bpay\*\w*)""",
    RegexOption.IGNORE_CASE
)
private val credit = Regex("""\b(?:credited|received|deposited)\b""", RegexOption.IGNORE_CASE)
private val financialContext = Regex("""\b(?:upi|imps|neft|rtgs|acct|account|card|a/c|savings|avl bal|available balance)\b""", RegexOption.IGNORE_CASE)
private val moneyPattern = Regex("""(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)(?![\d,]|\.\d)""", RegexOption.IGNORE_CASE)
private val amountWithDirection = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s*(?:has been |was |is )?(?:debited|credited|withdrawn|deducted|deposited)\b""",
    RegexOption.IGNORE_CASE
)
private val balance = Regex(
    """\b(?:avl\.?\s*bal(?:ance|\.)?|available\s+(?:account\s+)?balance|(?:updated|current|closing)\s+balance)\s*(?:is\s*)?[:=-]?\s*(?:₹|INR\b|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?""",
    RegexOption.IGNORE_CASE
)
private val limit = Regex(
    """\b(?:avl\.?\s*(?:lmt|limit)\.?|available\s+(?:credit\s+)?limit)\s*(?:is\s*)?[:=-]?\s*(?:₹|INR\b|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]+)?""",
    RegexOption.IGNORE_CASE
)
private val upiReference = Regex(
    """\bUPI[\s/-]*(?:ref(?:erence)?|txn|transaction|rrn|utr)\.?\s*(?:no\.?|number|id)?\s*[:#=-]?\s*(\d{12})\b""",
    RegexOption.IGNORE_CASE
)
private val compactUpiReference = Regex(
    """\bUPI\s*[:#=-]?\s+(\d{12})\b|\bUPI\s*[:#=-]\s*(\d{12})\b""",
    RegexOption.IGNORE_CASE
)
private val slashUpiReference = Regex(
    """\bUPI/[A-Z0-9]{2,6}/(\d{12})\b""",
    RegexOption.IGNORE_CASE
)
private val slashUpiPayee = Regex(
    """\bUPI/[A-Z0-9]{2,6}/\d{12}/([^\r\n;.!]{2,60})""",
    RegexOption.IGNORE_CASE
)
private val slashUpiPayeeStop = Regex("""\s+(?:Not\s+you\??|SMS\s+|Avl\b|Bal\b).*$""", RegexOption.IGNORE_CASE)
private val iciciRecipientCreditedPayee = Regex(
    """;\s*([^;.!\r\n]{2,60}?)\s+credited\b""",
    RegexOption.IGNORE_CASE
)
private val rupayCardUpiPayee = Regex(
    """\bfor\s+UPI-\d{12}-([^.\r\n]{2,50})""",
    RegexOption.IGNORE_CASE
)
private val moneySentToPayee = Regex(
    """\bsent\b[^\r\n]{0,70}?\bto\s+([^(\r\n;.!]{2,60}?)\s+(?:on\s+\d|\(upi\b|ref\s+\d)""",
    RegexOption.IGNORE_CASE
)
private val moneyReceivedFromSender = Regex(
    """\breceived\b[^\r\n]{0,70}?\bfrom\s+([^(\r\n;.!]{2,60}?)\s+(?:on\s+\d|via\s+upi\b|\(upi\b)""",
    RegexOption.IGNORE_CASE
)
private val bankAccountInfoPattern = Regex(
    """\b(?:acc(?:ount)?|a/c|acct)\s*(?:no\.?\s*)?([X*•]+\s*\d{3,4})\s+(?:is\s+|has\s+been\s+)?(debited|credited)\s+(?:for\s+|with\s+|by\s+)?(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+on\s+(\d{2}-[A-Za-z]{3}-\d{2})\s+Info\s*:?\s*([^.\r\n]{2,60})""",
    RegexOption.IGNORE_CASE
)
private val accountDebitWithRecipientCredit = Regex(
    """\b(?:a/c|acct|account)\s*(?:no\.?\s*)?[: -]*[X*•]+\s*\d{2,4}\s+debited\b[^;]*;\s*[^;.!?]{1,80}\s+credited\b""",
    RegexOption.IGNORE_CASE
)
private val genericReference = Regex(
    """\b(?:ref(?:erence)?|txn|transaction|rrn|utr)\.?\s*(?:no\.?|number|id)?\s*[:#=-]?\s*(\d{12})\b""",
    RegexOption.IGNORE_CASE
)
private val upi = Regex("""\bUPI\b""", RegexOption.IGNORE_CASE)
private val account = Regex("""\b(?:a/c|acct|account|card)\s*(?:no\.?\s*)?(?:ending\s+(?:in\s+)?)?[: -]*[Xx*•]+\s*(\d{4})\b""", RegexOption.IGNORE_CASE)
private val cardPurchasePattern = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+(?:was\s+)?spent\s+(?:via|using|on)\s+(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\s+(?:ending\s+(?:in\s+)?)?([X*•]+\s*\d{4})\s+at\s+([^;!\r\n]{1,80}?)\s+on\s+(\d{1,2}[/.-]\d{1,2}[/.-]\d{4})\b""",
    RegexOption.IGNORE_CASE
)
private val cardPurchaseMerchantFirstPattern = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+(?:was\s+)?(?:spent|paid)\s+at\s+([^;!\r\n]{1,80}?)\s+(?:on|with)\s+(?:your\s+)?(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\s+(?:no\.?\s*)?(?:ending\s+(?:in\s+)?)?([X*•]+\s*\d{4})\b""",
    RegexOption.IGNORE_CASE
)
private val cardPurchaseVerbFirstMerchantPattern = Regex(
    """\b(?:spent|paid)\s+(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+at\s+([^;!\r\n]{1,80}?)\s+(?:on|with)\s+(?:your\s+)?(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\s+(?:no\.?\s*)?(?:ending\s+(?:in\s+)?(?:[X*•]+\s*)?|[X*•]+\s*)(\d{4})\b""",
    RegexOption.IGNORE_CASE
)
private val cardPurchaseSpentFirstPattern = Regex(
    """\bspent\s+(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+(?:via|using|on)\s+(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\s+(?:no\.?\s*)?(?:ending\s+(?:in\s+)?)?([X*•]+\s*\d{4})\s+on\s+(\d{2}-\d{2}-\d{2})(?:\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s+[A-Z]{2,5})?)?\s+at\s+([^;.!\r\n]{1,80}?)(?:\.(?=\s|$)|$)""",
    RegexOption.IGNORE_CASE
)
private val cardPurchaseShortMonthPattern = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+(?:was\s+)?spent\s+(?:via|using|on)\s+(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:(?:debit|credit)\s+)?card\s+(?:no\.?\s*)?(?:ending\s+(?:in\s+)?)?([X*•]+\s*\d{4})\s+on\s+(\d{2}-[A-Za-z]{3}-\d{2})\s+(?:on|at)\s+([^;.!\r\n]{1,80}?)(?:\.(?=\s|$)|$)""",
    RegexOption.IGNORE_CASE
)
private val cardPurchaseEndingShortDatePattern = Regex(
    """(?:₹|\bINR\b|\bRs\.?)\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s+(?:was\s+)?spent\s+(?:via|using|on)\s+(?:your\s+)?(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\s+(?:no\.?\s*)?ending\s+(?:in\s+)?(?:[X*•]+\s*)?(\d{4})\s+at\s+([^;!\r\n]{1,80}?)\s+on\s+(\d{2}/\d{2}/\d{2})\b""",
    RegexOption.IGNORE_CASE
)
private val ignoreIfPaid = Regex(
    """\b(?:please\s+)?(?:ignore|disregard)(?:\s+(?:this|the))?(?:\s+(?:sms|message|alert|reminder))?\s+if\s+(?:you(?:'ve|\s+have)\s+)?(?:already\s+)?paid\b""",
    RegexOption.IGNORE_CASE
)
private val billCardContext = Regex("""\b(?:credit|debit)\s+card\b|\bcard\b""", RegexOption.IGNORE_CASE)
private val billDueIndicator = Regex(
    """\b(?:min(?:imum)?\.?\s+(?:amt\.?|amount)\s+due|total\s+(?:amt\.?|amount)\s+due|is\s+due\s+on\s+\d{1,2}[-/.][A-Za-z0-9]{2,9}[-/.]\d{2,4})\b""",
    RegexOption.IGNORE_CASE
)
private val reminderDisqualifiers = Regex(
    """\b(?:failed|declined|unsuccessful|pending|reversed|reversal|refund(?:ed)?|collect request|autopay mandate)\b""",
    RegexOption.IGNORE_CASE
)
private val cardDate = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val cardDateShortYear = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT)
private val cardDateSlashShortYear = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val cardDateShortMonthYear = DateTimeFormatterBuilder()
    .parseCaseInsensitive()
    .appendPattern("dd-MMM-uuuu")
    .toFormatter(Locale.ENGLISH)
    .withResolverStyle(ResolverStyle.STRICT)
private val groupedAmount = Regex("""(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})*,[0-9]{3})(?:\.[0-9]{1,2})?""")

/** Parse content from a sender approved by the ingestion layer. Content alone cannot verify the sender. */
internal fun parseFinancialSms(message: String): FinancialSms {
    return classifyFinancialSms(message).result
}

internal data class SmsClassification(
    val result: FinancialSms,
    val reviewReason: String? = null,
    val isBillReminder: Boolean = false,
    val isLoyaltyNotice: Boolean = false,
    val isNonTransactionNotice: Boolean = false
) {
    val autoDismiss: Boolean get() = isBillReminder || isLoyaltyNotice || isNonTransactionNotice
}

internal data class ReviewDraft(
    val name: String,
    val paise: Long,
    val kind: String,
    val category: String,
    val day: LocalDate
)

private val cardBillPaymentReceived = Regex(
    """\b(?:payment\b[^\r\n]{0,90}\b(?:received|credited|processed)\b[^\r\n]{0,90}\b(?:credit|debit)\s+card\b|\breceived\s+payment\b[^\r\n]{0,110}\b(?:credit|debit)\s+card\b|\b(?:credit|debit)\s+card\b[^\r\n]{0,80}\bpayment\b[^\r\n]{0,50}\b(?:received|credited|processed)\b)""",
    RegexOption.IGNORE_CASE
)
private val refundIndicator = Regex("""\brefund(?:ed)?\b|\brevers(?:ed|al)\b""", RegexOption.IGNORE_CASE)

private val foreignCardMerchantPattern = Regex(
    """\b(?:spent|paid)\s+at\s+([^;!\r\n]{1,80}?)\s+(?:on|with)\s+(?:your\s+)?(?:[A-Z][A-Z0-9 .&-]{0,39}\s+)?(?:debit|credit)\s+card\b""",
    RegexOption.IGNORE_CASE
)

internal fun suggestReviewDraft(sender: String, receivedDay: LocalDate, message: String): ReviewDraft {
    val text = message.replace(Regex("""[\s\u00A0]+"""), " ").trim()
    val classification = classifyFinancialSms(text)
    val payment = classification.result as? FinancialSms.Payment
    val paymentText = limit.replace(balance.replace(text, " "), " ")
    val inferredPaise = payment?.paise ?: moneyPattern.findAll(paymentText)
        .mapNotNull { match ->
            val raw = match.groupValues[1]
            if (groupedAmount.matches(raw)) parseAmount(raw.replace(",", "")) else null
        }
        .firstOrNull() ?: 0L
    val isBillPayment = cardBillPaymentReceived.containsMatchIn(paymentText)
    val isRefund = refundIndicator.containsMatchIn(text)
    val isCreditOnly = payment?.direction == SmsDirection.CREDIT ||
        (credit.containsMatchIn(paymentText) && !debit.containsMatchIn(paymentText))
    val kind = when {
        isBillPayment -> "Transfer"
        isRefund || isCreditOnly -> "Income"
        else -> "Expense"
    }
    val foreignMerchant = foreignCardMerchantPattern.find(paymentText)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    val name = when {
        payment?.isRefund == true && payment.merchant?.isNotBlank() == true -> "Refund: ${payment.merchant}"
        payment?.cardPurchase?.merchant?.isNotBlank() == true -> payment.cardPurchase.merchant
        isBillPayment -> "$sender card payment"
        payment?.merchant?.isNotBlank() == true -> payment.merchant
        foreignMerchant != null -> foreignMerchant
        isRefund -> "$sender refund"
        else -> "$sender alert"
    }.take(80)
    val cleanName = cleanMerchantDisplayName(name).ifBlank { name }.take(80)
    val category = if (kind == "Expense") inferExpenseCategory(cleanName, text) else kind
    val day = payment?.cardPurchase?.day?.takeIf { !it.isAfter(LocalDate.now()) } ?: receivedDay
    return ReviewDraft(name = cleanName, paise = inferredPaise, kind = kind, category = category, day = day)
}

private fun isZeroCurrencyAmount(raw: String): Boolean =
    raw.replace(",", "").toBigDecimalOrNull()?.compareTo(java.math.BigDecimal.ZERO) == 0

internal fun classifyFinancialSms(message: String): SmsClassification {
    val cleanRaw = message.replace(Regex("""[\u200B-\u200D\uFEFF]"""), "")
    val text = cleanRaw.replace(Regex("""[\s\u00A0]+"""), " ").trim()
    if (otp.containsMatchIn(text) || !financialContext.containsMatchIn(text)) return SmsClassification(FinancialSms.Ignore)
    val strippedBalanceLimit = limit.replace(balance.replace(text, " "), " ")
    val reminderCheckText = negatedReceiptClause.replace(ignoreIfPaid.replace(strippedBalanceLimit, " "), " ")
    val isReminderDebit = debit.containsMatchIn(reminderCheckText) || moneySentClause.containsMatchIn(reminderCheckText)
    val isReminderCredit = credit.containsMatchIn(reminderCheckText)
    if (!isReminderDebit && !isReminderCredit &&
        !reminderDisqualifiers.containsMatchIn(reminderCheckText) &&
        billCardContext.containsMatchIn(reminderCheckText) &&
        billDueIndicator.containsMatchIn(reminderCheckText)
    ) {
        return SmsClassification(FinancialSms.Ignore, isBillReminder = true)
    }
    if (moneyPattern.findAll(text).none() &&
        loyaltyPointsPattern.containsMatchIn(text) &&
        !strictBankingContext.containsMatchIn(text)
    ) {
        return SmsClassification(FinancialSms.Ignore, isLoyaltyNotice = true)
    }
    if (selfTransferClause.containsMatchIn(strippedBalanceLimit) && !unsuccessful.containsMatchIn(strippedBalanceLimit)) {
        val transferAmounts = moneyPattern.findAll(strippedBalanceLimit).map { it.groupValues[1] }.toList()
        if (transferAmounts.size == 1) {
            val raw = transferAmounts.single()
            if (groupedAmount.matches(raw)) {
                parseAmount(raw.replace(",", ""))?.let { paise ->
                    val label = when {
                        strippedBalanceLimit.contains("savings", ignoreCase = true) -> "savings transfer"
                        strippedBalanceLimit.contains("excess amount", ignoreCase = true) -> "card balance transfer"
                        else -> "card payment"
                    }
                    return SmsClassification(FinancialSms.Payment(
                        paise = paise,
                        direction = SmsDirection.TRANSFER,
                        reference = null,
                        accountSuffix = account.find(text)?.groupValues?.get(1),
                        merchant = label
                    ))
                }
            }
        }
    }
    val settledActionCheck = negatedReceiptClause.replace(futureActionClause.replace(strippedBalanceLimit, " "), " ")
    val hasSettledDebit = debit.containsMatchIn(settledActionCheck) || moneySentClause.containsMatchIn(settledActionCheck)
    val hasSettledCredit = credit.containsMatchIn(settledActionCheck)
    if (!hasSettledDebit && !hasSettledCredit) {
        val hadFutureOrAdvisory = futureActionClause.containsMatchIn(strippedBalanceLimit) ||
            negatedReceiptClause.containsMatchIn(strippedBalanceLimit) ||
            nonTransactionAdvisory.containsMatchIn(strippedBalanceLimit)
        return SmsClassification(FinancialSms.Ignore, isNonTransactionNotice = hadFutureOrAdvisory)
    }
    val paymentText = statementDue.replace(settledActionCheck, " ")
    val inrMatches = moneyPattern.findAll(paymentText).map { it.groupValues[1] }.toList()
    if (inrMatches.isEmpty()) {
        val foreignMatches = foreignMoneyPattern.findAll(paymentText).map { it.groupValues[1] }.toList()
        if (foreignMatches.isEmpty() || foreignMatches.all(::isZeroCurrencyAmount)) {
            return SmsClassification(FinancialSms.Ignore, isNonTransactionNotice = true)
        }
        return SmsClassification(FinancialSms.Review, "Foreign currency alert (no INR amount)")
    }
    if (inrMatches.all(::isZeroCurrencyAmount)) {
        return SmsClassification(FinancialSms.Ignore, isNonTransactionNotice = true)
    }
    if (failedOnly.containsMatchIn(paymentText) &&
        !Regex("""\b(?:reversed|reversal|refund(?:ed)?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(paymentText)
    ) {
        return SmsClassification(FinancialSms.Ignore, isNonTransactionNotice = true)
    }
    val isDebit = debit.containsMatchIn(paymentText) || moneySentClause.containsMatchIn(paymentText)
    val isCredit = credit.containsMatchIn(paymentText)
    if (!isDebit && !isCredit) return SmsClassification(FinancialSms.Ignore, isNonTransactionNotice = true)
    fun review(reason: String) = SmsClassification(FinancialSms.Review, reason)
    if (settledRefundIndicator.containsMatchIn(paymentText) &&
        !isDebit &&
        isCredit &&
        !refundDisqualifiers.containsMatchIn(paymentText) &&
        settledRefundAction.containsMatchIn(paymentText)
    ) {
        val refundAmounts = moneyPattern.findAll(paymentText).map { it.groupValues[1] }.toList()
        if (refundAmounts.size == 1) {
            val raw = refundAmounts.single()
            if (!groupedAmount.matches(raw)) return review("Amount format needs review")
            val paise = parseAmount(raw.replace(",", "")) ?: return review("Amount format needs review")
            val refundRefs = if (upi.containsMatchIn(text)) {
                (upiReference.findAll(text).map { it.groupValues[1] } +
                    compactUpiReference.findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } } +
                    slashUpiReference.findAll(text).map { it.groupValues[1] } +
                    genericReference.findAll(text).map { it.groupValues[1] }).distinct().toList()
            } else {
                genericReference.findAll(text).filter { it.value.startsWith("RRN", ignoreCase = true) }
                    .map { it.groupValues[1] }.distinct().toList()
            }
            if (refundRefs.size > 1) return review("Multiple payment references")
            val merchant = (
                refundMerchantFromPattern.find(paymentText)?.groupValues?.get(1)
                    ?: refundMerchantDoneAtPattern.find(paymentText)?.groupValues?.get(1)
                    ?: refundMerchantPrefixPattern.find(paymentText)?.groupValues?.get(1)
                        ?.takeIf { !nonMerchantRefundPrefix.matches(it.trim()) }
                )?.trim()?.trimEnd('.')?.takeIf { it.isNotBlank() }
            return SmsClassification(FinancialSms.Payment(
                paise = paise,
                direction = SmsDirection.CREDIT,
                reference = refundRefs.singleOrNull(),
                accountSuffix = account.find(text)?.groupValues?.get(1),
                isRefund = true,
                merchant = merchant
            ))
        }
    }
    if (unsuccessful.containsMatchIn(paymentText)) return review("Status or refund needs review")
    if (isCredit &&
        !refundDisqualifiers.containsMatchIn(paymentText) &&
        !settledRefundIndicator.containsMatchIn(paymentText) &&
        cardBillPaymentReceived.containsMatchIn(paymentText) &&
        !Regex("""\bdebited\s+for\b""", RegexOption.IGNORE_CASE).containsMatchIn(paymentText)
    ) {
        val billAmounts = moneyPattern.findAll(paymentText).map { it.groupValues[1] }.toList()
        if (billAmounts.size == 1) {
            val raw = billAmounts.single()
            if (!groupedAmount.matches(raw)) return review("Amount format needs review")
            val paise = parseAmount(raw.replace(",", "")) ?: return review("Amount format needs review")
            return SmsClassification(FinancialSms.Payment(
                paise = paise,
                direction = SmsDirection.TRANSFER,
                reference = null,
                accountSuffix = account.find(text)?.groupValues?.get(1),
                merchant = "card payment"
            ))
        }
    }
    if (isDebit != isCredit && !upi.containsMatchIn(text)) {
        val bankInfo = bankAccountInfoPattern.findAll(paymentText).toList().singleOrNull()
        if (bankInfo != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = bankInfo.groupValues[3]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val rawDate = bankInfo.groupValues[4]
            val date = runCatching {
                LocalDate.parse("${rawDate.substring(0, 7)}20${rawDate.substring(7)}", cardDateShortMonthYear)
            }.getOrNull() ?: return review("Transaction date needs review")
            val narration = bankInfo.groupValues[5].trim()
            if (narration.isBlank()) return review("Transaction description needs review")
            val suffix = bankInfo.groupValues[1].filter { it.isDigit() }.takeLast(4).ifEmpty { null }
            val isBillPay = creditCardBillPaidOutgoing.containsMatchIn(narration)
            val dir = when {
                isBillPay && bankInfo.groupValues[2].equals("debited", ignoreCase = true) -> SmsDirection.TRANSFER
                bankInfo.groupValues[2].equals("debited", ignoreCase = true) -> SmsDirection.DEBIT
                else -> SmsDirection.CREDIT
            }
            return SmsClassification(FinancialSms.Payment(
                paise = paise,
                direction = dir,
                reference = null,
                accountSuffix = suffix,
                merchant = if (isBillPay) "card payment" else narration,
                settledDay = date,
                isBankInfo = true
            ))
        }
    }
    if (isDebit && !isCredit && !upi.containsMatchIn(text)) {
        val purchases = cardPurchasePattern.findAll(paymentText).toList()
        val purchase = purchases.singleOrNull()
        if (purchase != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = purchase.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = purchase.groupValues[3].trim()
            val date = runCatching {
                LocalDate.parse(purchase.groupValues[4].replace('-', '/').replace('.', '/'), cardDate)
            }.getOrNull() ?: return review("Card purchase date needs review")
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, purchase.groupValues[2].takeLast(4),
                CardPurchase(merchant, date)
            ))
        }
        val merchantFirstPurchases = cardPurchaseMerchantFirstPattern.findAll(paymentText).toList()
        val merchantFirst = merchantFirstPurchases.singleOrNull()
        if (merchantFirst != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = merchantFirst.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = merchantFirst.groupValues[2].trim()
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, merchantFirst.groupValues[3].takeLast(4),
                CardPurchase(merchant, null)
            ))
        }
        val verbFirstMerchant = cardPurchaseVerbFirstMerchantPattern.findAll(paymentText).toList().singleOrNull()
        if (verbFirstMerchant != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = verbFirstMerchant.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = verbFirstMerchant.groupValues[2].trim()
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, verbFirstMerchant.groupValues[3],
                CardPurchase(merchant, null)
            ))
        }
        val spentFirst = cardPurchaseSpentFirstPattern.findAll(paymentText).toList().singleOrNull()
        if (spentFirst != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = spentFirst.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = spentFirst.groupValues[4].trim().trimEnd('.')
            val rawDate = spentFirst.groupValues[3]
            val date = runCatching {
                LocalDate.parse("${rawDate.substring(0, 6)}20${rawDate.substring(6)}", cardDateShortYear)
            }.getOrNull() ?: return review("Card purchase date needs review")
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, spentFirst.groupValues[2].takeLast(4),
                CardPurchase(merchant, date)
            ))
        }
        val shortMonth = cardPurchaseShortMonthPattern.findAll(paymentText).toList().singleOrNull()
        if (shortMonth != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = shortMonth.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = shortMonth.groupValues[4].trim().trimEnd('.')
            val rawDate = shortMonth.groupValues[3]
            val date = runCatching {
                LocalDate.parse("${rawDate.substring(0, 7)}20${rawDate.substring(7)}", cardDateShortMonthYear)
            }.getOrNull() ?: return review("Card purchase date needs review")
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, shortMonth.groupValues[2].takeLast(4),
                CardPurchase(merchant, date)
            ))
        }
        val endingShortDate = cardPurchaseEndingShortDatePattern.findAll(paymentText).toList().singleOrNull()
        if (endingShortDate != null && moneyPattern.findAll(paymentText).count() == 1) {
            val amount = endingShortDate.groupValues[1]
            if (!groupedAmount.matches(amount)) return review("Amount format needs review")
            val paise = parseAmount(amount.replace(",", "")) ?: return review("Amount format needs review")
            val merchant = endingShortDate.groupValues[3].trim().trimEnd('.')
            val rawDate = endingShortDate.groupValues[4]
            val date = runCatching {
                LocalDate.parse("${rawDate.substring(0, 6)}20${rawDate.substring(6)}", cardDateSlashShortYear)
            }.getOrNull() ?: return review("Card purchase date needs review")
            if (merchant.isBlank()) return review("Card merchant needs review")
            return SmsClassification(FinancialSms.Payment(
                paise, SmsDirection.DEBIT, null, endingShortDate.groupValues[2],
                CardPurchase(merchant, date)
            ))
        }
    }
    val recipientCredit = isDebit && isCredit && upi.containsMatchIn(text) &&
        accountDebitWithRecipientCredit.containsMatchIn(paymentText) &&
        moneyPattern.findAll(paymentText).count() == 1 &&
        debit.findAll(paymentText).count() == 1 && credit.findAll(paymentText).count() == 1
    if (isDebit == isCredit && !recipientCredit) return review("Conflicting debit and credit indicators")

    val adjacentAmounts = amountWithDirection.findAll(paymentText).map { it.groupValues[1] }.toList()
    val amounts = adjacentAmounts.ifEmpty { moneyPattern.findAll(paymentText).map { it.groupValues[1] }.toList() }
    if (amounts.isEmpty()) return review("No recognizable amount")
    val raw = amounts.singleOrNull() ?: return review("More than one possible amount")
    if (!groupedAmount.matches(raw)) return review("Amount format needs review")
    val paise = parseAmount(raw.replace(",", "")) ?: return review("Amount format needs review")
    val references = if (upi.containsMatchIn(text) || moneySentClause.containsMatchIn(paymentText)) {
        (upiReference.findAll(text).map { it.groupValues[1] } +
            compactUpiReference.findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } } +
            slashUpiReference.findAll(text).map { it.groupValues[1] } +
            genericReference.findAll(text).map { it.groupValues[1] }).distinct().toList()
    } else {
        // Preserve support for the RRN format already accepted by the importer.
        genericReference.findAll(text).filter { it.value.startsWith("RRN", ignoreCase = true) }
            .map { it.groupValues[1] }.distinct().toList()
    }
    if (references.size > 1) return review("Multiple payment references")
    val extractedCounterparty = (
        slashUpiPayee.find(cleanRaw)?.groupValues?.get(1)?.replace(slashUpiPayeeStop, "")
            ?: rupayCardUpiPayee.find(paymentText)?.groupValues?.get(1)
            ?: (if (recipientCredit) iciciRecipientCreditedPayee.find(paymentText)?.groupValues?.get(1) else null)
            ?: (if (isDebit) moneySentToPayee.find(paymentText)?.groupValues?.get(1) else null)
            ?: (if (isCredit) moneyReceivedFromSender.find(paymentText)?.groupValues?.get(1) else null)
        )
        ?.replace(Regex("""[\s\u00A0]+"""), " ")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    val isOutgoingCardBill = isDebit && !isCredit && extractedCounterparty != null &&
        creditCardBillPaidOutgoing.containsMatchIn(extractedCounterparty) &&
        paise >= 10_000L
    return SmsClassification(FinancialSms.Payment(
        paise = paise,
        direction = when {
            isOutgoingCardBill -> SmsDirection.TRANSFER
            isDebit -> SmsDirection.DEBIT
            else -> SmsDirection.CREDIT
        },
        reference = references.singleOrNull(),
        accountSuffix = account.find(text)?.groupValues?.get(1),
        merchant = extractedCounterparty
    ))
}

internal data class ForeignSmsPayment(
    val currency: String,
    val minorUnits: Long,
    val direction: SmsDirection,
    val merchant: String?,
    val day: LocalDate?,
    val reference: String?,
    val accountSuffix: String?,
)

private val foreignMoneyWithCodePattern = Regex(
    """\b(USD|EUR|GBP|AED|SGD|AUD|CAD|JPY)\s*([0-9][0-9,]*(?:\.[0-9]+)?)(?![\d,]|\.\d)|([$€£])\s*([0-9][0-9,]*(?:\.[0-9]+)?)(?![\d,]|\.\d)""",
    RegexOption.IGNORE_CASE
)
private val foreignAtMerchantPattern = Regex(
    """\bat\s+([^;!\r\n,]{2,60}?)(?:\s+(?:on|via|using|from|with|av(?:l|ailable)|ref|upi)\b|\s*\d{2}[-/]\d{2}[-/]\d{2,4}|$)""",
    RegexOption.IGNORE_CASE
)
private val foreignDateSlashPattern = Regex("""\b(\d{1,2}[-/]\d{1,2}[-/]\d{2,4})\b""")
private val foreignDebitPattern = Regex("""\b(?:debited|paid|spent|charged|withdrawn|deducted|purchase(?:d)?)\b""", RegexOption.IGNORE_CASE)
private val foreignCreditPattern = Regex("""\b(?:credited|received|deposited|refund(?:ed)?|reversal)\b""", RegexOption.IGNORE_CASE)
private val foreignCardSuffixPattern = Regex(
    """\b(?:card|a/c|acct|account)\s*(?:no\.?\s*)?(?:ending(?:\s+in)?|xx+)\s*[: -]*(?:[X*•]+\s*[- ]*\s*)*(\d{4})\b""",
    RegexOption.IGNORE_CASE
)

internal fun extractForeignSmsPayment(message: String): ForeignSmsPayment? {
    val cleanRaw = message.replace(Regex("""[\u200B-\u200D\uFEFF]"""), "")
    val text = cleanRaw.replace(Regex("""[\s\u00A0]+"""), " ").trim()
    if (otp.containsMatchIn(text) || !financialContext.containsMatchIn(text)) return null
    val strippedBalanceLimit = limit.replace(balance.replace(text, " "), " ")
    val settledActionCheck = negatedReceiptClause.replace(futureActionClause.replace(strippedBalanceLimit, " "), " ")
    val paymentText = statementDue.replace(settledActionCheck, " ")
    if (moneyPattern.containsMatchIn(paymentText)) return null

    val fxMatches = foreignMoneyWithCodePattern.findAll(paymentText).toList()
    if (fxMatches.size != 1) return null
    val match = fxMatches.single()
    val currency = when {
        match.groupValues[1].isNotEmpty() -> match.groupValues[1].uppercase()
        match.groupValues[3] == "$" -> "USD"
        match.groupValues[3] == "€" -> "EUR"
        match.groupValues[3] == "£" -> "GBP"
        else -> return null
    }
    val rawAmount = match.groupValues[2].ifEmpty { match.groupValues[4] }
    if (isZeroCurrencyAmount(rawAmount) || !groupedAmount.matches(rawAmount)) return null
    val normalizedAmt = rawAmount.replace(",", "")
    val minorUnits = if (currency == "JPY") {
        normalizedAmt.substringBefore('.').toLongOrNull()?.takeIf { it > 0L } ?: return null
    } else {
        parseAmount(normalizedAmt) ?: return null
    }
    val isDebit = foreignDebitPattern.containsMatchIn(paymentText) || moneySentClause.containsMatchIn(paymentText)
    val isCredit = foreignCreditPattern.containsMatchIn(paymentText)
    if (isDebit == isCredit) return null
    if (failedOnly.containsMatchIn(paymentText) &&
        !Regex("""\b(?:reversed|reversal|refund(?:ed)?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(paymentText)
    ) return null

    val merchant = (
        foreignCardMerchantPattern.find(paymentText)?.groupValues?.get(1)
            ?: foreignAtMerchantPattern.find(paymentText)?.groupValues?.get(1)
        )?.trim()?.trimEnd('.')?.takeIf { it.isNotBlank() }

    val txDay = foreignDateSlashPattern.find(paymentText)?.groupValues?.get(1)?.let { raw ->
        val norm = raw.replace('-', '/')
        val fmt = if (norm.substringAfterLast('/').length == 4) {
            java.time.format.DateTimeFormatter.ofPattern("d/M/uuuu")
        } else {
            java.time.format.DateTimeFormatter.ofPattern("d/M/uu")
        }
        runCatching { LocalDate.parse(norm, fmt) }.getOrNull()
    }
    val ref = genericReference.find(paymentText)?.groupValues?.get(1)
    return ForeignSmsPayment(
        currency = currency,
        minorUnits = minorUnits,
        direction = if (isCredit) SmsDirection.CREDIT else SmsDirection.DEBIT,
        merchant = merchant,
        day = txDay,
        reference = ref,
        accountSuffix = account.find(text)?.groupValues?.get(1)
            ?: foreignCardSuffixPattern.find(text)?.groupValues?.get(1),
    )
}
