package com.mbazed.budgify

import java.time.LocalDate
import kotlin.math.abs

enum class MailTxKind {
    DEBIT,
    CREDIT,
    REFUND,
    TRANSFER,
    STATEMENT_TOTAL,
}

enum class MailSourceType {
    SMS,
    EMAIL,
    STATEMENT_PDF,
    MANUAL,
}

data class MailTx(
    val reference: String?,
    val date: LocalDate,
    val paise: Long,
    val currency: String,
    val kind: MailTxKind,
    val merchant: String,
    val sourceId: String,
    val accountSuffix: String? = null,
    val originalCurrency: String? = null,
    val originalMinorUnits: Long? = null,
    val bankRef: String? = null,
    val sourceType: MailSourceType = MailSourceType.EMAIL,
)

enum class MailMatchStatus {
    EXACT_DUPLICATE,
    AMBIGUOUS,
    MISSING_FOR_REVIEW,
    STATEMENT_TOTAL_EXCLUDED,
    FX_REVIEW,
    FX_RECONCILED,
}

data class MailMatchDecision(
    val mail: MailTx,
    val status: MailMatchStatus,
    val matchedSmsIds: List<String> = emptyList(),
    val reason: String,
)

data class MailMatchPlan(
    val decisions: List<MailMatchDecision>,
) {
    val exactDuplicates: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.EXACT_DUPLICATE }

    val ambiguous: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.AMBIGUOUS }

    val missingForReview: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.MISSING_FOR_REVIEW }

    val statementTotalsExcluded: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.STATEMENT_TOTAL_EXCLUDED }

    val fxReview: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.FX_REVIEW }

    val fxReconciled: List<MailMatchDecision>
        get() = decisions.filter { it.status == MailMatchStatus.FX_RECONCILED }
}

object MailMatchPlanner {
    private const val DEFAULT_BASE_CURRENCY = "INR"
    private const val ALERT_DATE_DIFF_DAYS = 1L
    private const val TRANSFER_DATE_DIFF_DAYS = 2L
    private const val STATEMENT_DATE_DIFF_DAYS = 3L

    fun plan(
        gmailTransactions: List<MailTx>,
        smsTransactions: List<MailTx>,
        baseCurrency: String = DEFAULT_BASE_CURRENCY,
    ): MailMatchPlan {
        val normalizedBase = normalizeCurrency(baseCurrency)
        val existingPool = smsTransactions.filter { it.kind != MailTxKind.STATEMENT_TOTAL }
        val decisions = gmailTransactions.map { mail ->
            classify(mail, existingPool, normalizedBase)
        }
        return MailMatchPlan(decisions)
    }

    private fun classify(
        mail: MailTx,
        existingPool: List<MailTx>,
        baseCurrency: String,
    ): MailMatchDecision {
        if (mail.kind == MailTxKind.STATEMENT_TOTAL) {
            return MailMatchDecision(
                mail = mail,
                status = MailMatchStatus.STATEMENT_TOTAL_EXCLUDED,
                reason = "Statement total excluded from transaction matching",
            )
        }

        val mailCurrency = normalizeCurrency(mail.currency)
        val origCurrency = mail.originalCurrency?.let(::normalizeCurrency)
        val maxDateDiff = if (mail.sourceType == MailSourceType.STATEMENT_PDF) {
            STATEMENT_DATE_DIFF_DAYS
        } else if (mail.kind == MailTxKind.TRANSFER) {
            TRANSFER_DATE_DIFF_DAYS
        } else {
            ALERT_DATE_DIFF_DAYS
        }

        // Foreign currency charge that STILL lacks a billed base-currency amount.
        if (mailCurrency != baseCurrency) {
            val fxCandidates = existingPool.filter { existing ->
                sameAnyRef(mail, existing) || (
                    abs(mail.date.toEpochDay() - existing.date.toEpochDay()) <= STATEMENT_DATE_DIFF_DAYS &&
                        kindsCompatibleForFx(mail.kind, existing.kind) &&
                        suffixCompatible(mail.accountSuffix, existing.accountSuffix) &&
                        merchantsMatch(mail.merchant, existing.merchant)
                    )
            }
            return MailMatchDecision(
                mail = mail,
                status = MailMatchStatus.FX_REVIEW,
                matchedSmsIds = fxCandidates.map { it.sourceId },
                reason = "Foreign currency ($mailCurrency != $baseCurrency) requires billed INR amount",
            )
        }

        // Foreign currency charge WITH a billed INR amount (e.g., from statement PDF or FX-enriched email).
        if (origCurrency != null && origCurrency != baseCurrency && mail.paise > 0L) {
            val fxMatches = existingPool.filter { existing ->
                val sameRef = sameAnyRef(mail, existing)
                val closeDate = abs(mail.date.toEpochDay() - existing.date.toEpochDay()) <= STATEMENT_DATE_DIFF_DAYS
                val merchantHit = merchantsMatch(mail.merchant, existing.merchant)
                val suffixOk = suffixCompatible(mail.accountSuffix, existing.accountSuffix)
                val exactAlreadyBilled = normalizeCurrency(existing.currency) == baseCurrency &&
                    existing.paise == mail.paise &&
                    closeDate && suffixOk && (sameRef || merchantHit)
                val isEstimatedFx = normalizeCurrency(existing.currency) == baseCurrency &&
                    existing.merchant.contains("($origCurrency ", ignoreCase = true) &&
                    existing.merchant.contains("est.)", ignoreCase = true) &&
                    closeDate && merchantHit
                exactAlreadyBilled || isEstimatedFx || (
                    normalizeCurrency(existing.currency) == origCurrency &&
                        (sameRef || (closeDate && suffixOk && merchantHit))
                    )
            }
            val alreadyBilled = fxMatches.filter {
                normalizeCurrency(it.currency) == baseCurrency && it.paise == mail.paise
            }
            if (alreadyBilled.size == 1 && (sameAnyRef(mail, alreadyBilled.single()) || mail.sourceType == MailSourceType.STATEMENT_PDF)) {
                return MailMatchDecision(
                    mail = mail,
                    status = MailMatchStatus.EXACT_DUPLICATE,
                    matchedSmsIds = listOf(alreadyBilled.single().sourceId),
                    reason = "Billed $baseCurrency amount already matches existing transaction",
                )
            }
            if (fxMatches.isNotEmpty()) {
                return MailMatchDecision(
                    mail = mail,
                    status = MailMatchStatus.FX_RECONCILED,
                    matchedSmsIds = fxMatches.map { it.sourceId },
                    reason = "Reconciles $origCurrency charge with billed $baseCurrency amount",
                )
            }
        }

        // 1. Exact reference matching across UPI RRN / UTR / bank reference IDs.
        val mailRefs = listOfNotNull(normalizeRef(mail.reference), normalizeRef(mail.bankRef)).toSet()
        if (mailRefs.isNotEmpty()) {
            val refMatches = existingPool.filter { existing ->
                val exRefs = listOfNotNull(normalizeRef(existing.reference), normalizeRef(existing.bankRef))
                exRefs.any { it in mailRefs }
            }
            if (refMatches.isNotEmpty()) {
                val compatible = refMatches.filter { existing ->
                    kindsMatchOrTransferPair(mail.kind, existing.kind) &&
                        existing.paise == mail.paise &&
                        normalizeCurrency(existing.currency) == mailCurrency &&
                        suffixCompatible(mail.accountSuffix, existing.accountSuffix)
                }
                return when {
                    compatible.size == 1 && refMatches.size == 1 -> MailMatchDecision(
                        mail = mail,
                        status = MailMatchStatus.EXACT_DUPLICATE,
                        matchedSmsIds = listOf(compatible.single().sourceId),
                        reason = "Unique exact match by reference, amount, currency, and direction",
                    )
                    else -> MailMatchDecision(
                        mail = mail,
                        status = MailMatchStatus.AMBIGUOUS,
                        matchedSmsIds = refMatches.map { it.sourceId },
                        reason = "Reference match conflicts with existing transaction fields",
                    )
                }
            }
        }

        // 2. Cross-source card repayment / transfer deduplication (same paise, <= 2 days).
        if (mail.kind == MailTxKind.TRANSFER) {
            val transferMatches = existingPool.filter { existing ->
                existing.kind == MailTxKind.TRANSFER &&
                    existing.paise == mail.paise &&
                    normalizeCurrency(existing.currency) == mailCurrency &&
                    abs(mail.date.toEpochDay() - existing.date.toEpochDay()) <= TRANSFER_DATE_DIFF_DAYS
            }
            if (transferMatches.size == 1) {
                return MailMatchDecision(
                    mail = mail,
                    status = MailMatchStatus.EXACT_DUPLICATE,
                    matchedSmsIds = listOf(transferMatches.single().sourceId),
                    reason = "Matches existing repayment or self-transfer within 2 days",
                )
            }
            if (transferMatches.size > 1) {
                return MailMatchDecision(
                    mail = mail,
                    status = MailMatchStatus.AMBIGUOUS,
                    matchedSmsIds = transferMatches.map { it.sourceId },
                    reason = "Multiple transfers match amount and date",
                )
            }
        }

        // 3. Never confuse a REFUND with the original same-amount DEBIT purchase.
        val exactFieldMatches = existingPool.filter { existing ->
            kindsMatchForSameEntry(mail.kind, existing.kind) &&
                existing.paise == mail.paise &&
                normalizeCurrency(existing.currency) == mailCurrency &&
                existing.date == mail.date &&
                suffixCompatible(mail.accountSuffix, existing.accountSuffix) &&
                merchantsMatch(mail.merchant, existing.merchant)
        }

        return when {
            exactFieldMatches.size == 1 -> MailMatchDecision(
                mail = mail,
                status = MailMatchStatus.AMBIGUOUS,
                matchedSmsIds = listOf(exactFieldMatches.single().sourceId),
                reason = "Similar transaction without a confirmed reference",
            )
            exactFieldMatches.size > 1 -> MailMatchDecision(
                mail = mail,
                status = MailMatchStatus.AMBIGUOUS,
                matchedSmsIds = exactFieldMatches.map { it.sourceId },
                reason = "Multiple existing transactions match date, amount, currency, direction, and merchant",
            )
            else -> {
                val nearMatches = existingPool.filter { existing ->
                    kindsMatchForSameEntry(mail.kind, existing.kind) &&
                        existing.paise == mail.paise &&
                        normalizeCurrency(existing.currency) == mailCurrency &&
                        suffixCompatible(mail.accountSuffix, existing.accountSuffix) &&
                        abs(mail.date.toEpochDay() - existing.date.toEpochDay()) <= maxDateDiff
                }
                if (nearMatches.isNotEmpty()) {
                    MailMatchDecision(
                        mail = mail,
                        status = MailMatchStatus.AMBIGUOUS,
                        matchedSmsIds = nearMatches.map { it.sourceId },
                        reason = "Potential match within $maxDateDiff day(s) requires manual review",
                    )
                } else {
                    MailMatchDecision(
                        mail = mail,
                        status = MailMatchStatus.MISSING_FOR_REVIEW,
                        reason = if (mail.kind == MailTxKind.REFUND) {
                            "Refund not yet matched to an existing credit"
                        } else {
                            "No matching existing transaction found"
                        },
                    )
                }
            }
        }
    }

    private fun kindsMatchOrTransferPair(a: MailTxKind, b: MailTxKind): Boolean = when {
        a == b -> true
        (a == MailTxKind.CREDIT && b == MailTxKind.REFUND) || (a == MailTxKind.REFUND && b == MailTxKind.CREDIT) -> true
        else -> false
    }

    private fun kindsMatchForSameEntry(a: MailTxKind, b: MailTxKind): Boolean = when {
        a == b -> true
        (a == MailTxKind.CREDIT && b == MailTxKind.REFUND) || (a == MailTxKind.REFUND && b == MailTxKind.CREDIT) -> true
        else -> false
    }

    private fun kindsCompatibleForFx(a: MailTxKind, b: MailTxKind): Boolean =
        a == b || (a == MailTxKind.REFUND && b == MailTxKind.CREDIT) || (a == MailTxKind.CREDIT && b == MailTxKind.REFUND)

    private fun sameAnyRef(a: MailTx, b: MailTx): Boolean {
        val aRefs = listOfNotNull(normalizeRef(a.reference), normalizeRef(a.bankRef)).toSet()
        val bRefs = listOfNotNull(normalizeRef(b.reference), normalizeRef(b.bankRef)).toSet()
        return aRefs.isNotEmpty() && aRefs.any { it in bRefs }
    }

    private fun suffixCompatible(a: String?, b: String?): Boolean {
        val na = a?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length >= 2 }
        val nb = b?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length >= 2 }
        return na == null || nb == null || na == nb
    }

    private fun normalizeRef(ref: String?): String? =
        ref?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")?.takeIf { it.length >= 6 }

    private fun normalizeCurrency(currency: String): String =
        currency.trim().uppercase()

    private fun normalizeMerchant(merchant: String): String {
        val withoutEst = merchant.replace(Regex("""\s*\([A-Z]{3}\s+[0-9.,]+\s+est\.\)""", RegexOption.IGNORE_CASE), "")
        val cleaned = cleanMerchantDisplayName(withoutEst).ifBlank { withoutEst }
        return cleaned.trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private fun merchantsMatch(a: String, b: String): Boolean {
        val na = normalizeMerchant(a)
        val nb = normalizeMerchant(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        val minLen = minOf(na.length, nb.length)
        return minLen >= 4 && (na.startsWith(nb) || nb.startsWith(na) || na.contains(nb) || nb.contains(na))
    }
}
