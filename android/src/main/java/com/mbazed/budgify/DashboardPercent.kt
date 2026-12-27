package com.mbazed.budgify

import java.math.BigDecimal
import java.math.RoundingMode

private val ONE_HUNDRED = BigDecimal.valueOf(100L)

internal fun spendingPercent(spent: Long, income: Long): String {
    if (income <= 0L) return "—"
    if (spent == 0L) return "0%"
    if (spent == income) return "100%"

    val rounded = BigDecimal.valueOf(spent)
        .multiply(ONE_HUNDRED)
        .divide(BigDecimal.valueOf(income), 1, RoundingMode.HALF_UP)

    if (spent > 0L && rounded.compareTo(BigDecimal.ZERO) == 0) return "<0.1%"
    if (rounded.compareTo(ONE_HUNDRED) == 0) return if (spent > income) ">100%" else "<100%"

    return "${rounded.toPlainString().removeSuffix(".0")}%"
}
