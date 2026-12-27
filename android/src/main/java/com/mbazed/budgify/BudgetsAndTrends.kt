package com.mbazed.budgify

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class BudgetStatus {
    UNSET,
    ON_TRACK,
    APPROACHING,
    EXCEEDED
}

internal data class BudgetPlan(
    val overallPaise: Long = 0L,
    val categoryPaise: Map<String, Long> = emptyMap()
) {
    val hasAnyBudget: Boolean
        get() = overallPaise > 0L || categoryPaise.values.any { it > 0L }

    fun limitFor(category: String): Long = categoryPaise[category]?.takeIf { it > 0L } ?: 0L
}

internal data class BudgetProgress(
    val spentPaise: Long,
    val limitPaise: Long,
    val remainingPaise: Long,
    val fraction: Float,
    val percentInt: Int,
    val status: BudgetStatus
)

internal fun evaluateBudget(spentPaise: Long, limitPaise: Long): BudgetProgress {
    val safeSpent = spentPaise.coerceAtLeast(0L)
    if (limitPaise <= 0L) {
        return BudgetProgress(
            spentPaise = safeSpent,
            limitPaise = 0L,
            remainingPaise = 0L,
            fraction = 0f,
            percentInt = 0,
            status = BudgetStatus.UNSET
        )
    }
    val rawRatio = safeSpent.toDouble() / limitPaise.toDouble()
    val pct = (rawRatio * 100.0).roundToInt()
    val status = when {
        safeSpent > limitPaise -> BudgetStatus.EXCEEDED
        rawRatio >= 0.80 -> BudgetStatus.APPROACHING
        else -> BudgetStatus.ON_TRACK
    }
    return BudgetProgress(
        spentPaise = safeSpent,
        limitPaise = limitPaise,
        remainingPaise = limitPaise - safeSpent,
        fraction = rawRatio.toFloat().coerceIn(0f, 1f),
        percentInt = pct,
        status = status
    )
}

internal data class MonthSpendPoint(
    val month: YearMonth,
    val label: String,
    val spentPaise: Long
)

internal data class SpendingTrend(
    val points: List<MonthSpendPoint>,
    val currentPaise: Long,
    val previousPaise: Long,
    val deltaPaise: Long,
    val deltaPercent: Int?,
    val summaryLabel: String
)

private val shortMonthFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

internal fun computeMonthlyTrend(
    entries: List<Entry>,
    anchorMonth: YearMonth,
    months: Int = 6
): SpendingTrend {
    val count = months.coerceAtLeast(2)
    val totalsByMonth = HashMap<String, Long>()
    for (entry in entries) {
        if (entry.kind != "Expense" || entry.day.length < 7) continue
        val key = entry.day.substring(0, 7)
        totalsByMonth[key] = (totalsByMonth[key] ?: 0L) + entry.paise
    }
    val points = (count - 1 downTo 0).map { offset ->
        val ym = anchorMonth.minusMonths(offset.toLong())
        MonthSpendPoint(
            month = ym,
            label = ym.format(shortMonthFormatter),
            spentPaise = totalsByMonth[ym.toString()] ?: 0L
        )
    }
    val current = points.last().spentPaise
    val previous = points[points.lastIndex - 1].spentPaise
    val prevLabel = points[points.lastIndex - 1].label
    val delta = current - previous
    val deltaPct = if (previous > 0L) {
        ((delta.toDouble() / previous.toDouble()) * 100.0).roundToInt()
    } else null
    val summary = when {
        previous <= 0L && current <= 0L -> "No spending recorded yet"
        previous <= 0L -> "First active month"
        deltaPct == 0 -> "On par with $prevLabel"
        deltaPct != null && deltaPct > 0 -> "↑ ${deltaPct}% vs $prevLabel"
        deltaPct != null -> "↓ ${abs(deltaPct)}% vs $prevLabel"
        else -> "Comparing with $prevLabel"
    }
    return SpendingTrend(
        points = points,
        currentPaise = current,
        previousPaise = previous,
        deltaPaise = delta,
        deltaPercent = deltaPct,
        summaryLabel = summary
    )
}

internal data class RecurringExpense(
    val key: String,
    val displayName: String,
    val category: String,
    val typicalPaise: Long,
    val monthCount: Int,
    val lastDay: String
)

/**
 * Deterministically identifies repeating monthly expenses across the trailing [lookbackMonths]
 * months (same normalized merchant key appearing in >= 2 distinct months with consistent amount).
 */
internal fun detectRecurringExpenses(
    entries: List<Entry>,
    anchorMonth: YearMonth,
    lookbackMonths: Int = 4
): List<RecurringExpense> {
    val earliest = anchorMonth.minusMonths((lookbackMonths - 1).coerceAtLeast(1).toLong()).atDay(1)
    val latest = anchorMonth.atEndOfMonth()

    val recentExpenses = entries.filter { entry ->
        if (entry.kind != "Expense" || entry.paise <= 0L) return@filter false
        val day = runCatching { LocalDate.parse(entry.day) }.getOrNull() ?: return@filter false
        !day.isBefore(earliest) && !day.isAfter(latest)
    }

    val grouped = LinkedHashMap<String, MutableList<Entry>>()
    for (entry in recentExpenses) {
        val key = merchantRuleKey(entry.name) ?: continue
        grouped.getOrPut(key) { mutableListOf() }.add(entry)
    }

    val results = mutableListOf<RecurringExpense>()
    for ((key, list) in grouped) {
        val byMonth = list.groupBy { it.day.take(7) }
        if (byMonth.size < 2) continue
        // Ignore high-frequency daily merchants (e.g., frequent coffee/cab rides > 2x/month average)
        if (list.size > byMonth.size * 2) continue

        val monthlyAmounts = byMonth.values.map { monthEntries ->
            monthEntries.maxOf { it.paise }
        }.sorted()
        val median = monthlyAmounts[monthlyAmounts.size / 2]
        val minVal = monthlyAmounts.first()
        val maxVal = monthlyAmounts.last()
        val tolerance = maxOf(10_000L, (median * 0.15).toLong()) // ₹100 or ±15%
        if (maxVal - minVal > tolerance) continue

        val newest = list.maxByOrNull { it.day } ?: continue
        val cleanName = cleanMerchantDisplayName(newest.name).ifBlank { newest.name }
        val category = list.groupingBy { it.category }.eachCount().maxByOrNull { it.value }?.key ?: newest.category
        results += RecurringExpense(
            key = key,
            displayName = cleanName,
            category = category,
            typicalPaise = median,
            monthCount = byMonth.size,
            lastDay = newest.day
        )
    }

    return results.sortedByDescending { it.typicalPaise }
}

internal object BudgetMemory {
    private const val KEY_OVERALL = "overall_paise"
    private const val CAT_PREFIX = "cat_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(accountScope(context).budgets, Context.MODE_PRIVATE)

    fun load(context: Context): BudgetPlan {
        val sp = prefs(context)
        val overall = sp.getLong(KEY_OVERALL, 0L).coerceAtLeast(0L)
        val cats = buildMap {
            for (cat in expenseCategories) {
                val limit = sp.getLong(CAT_PREFIX + cat, 0L).coerceAtLeast(0L)
                if (limit > 0L) put(cat, limit)
            }
        }
        return BudgetPlan(overallPaise = overall, categoryPaise = cats)
    }

    fun saveOverall(context: Context, paise: Long) {
        val editor = prefs(context).edit()
        if (paise > 0L) editor.putLong(KEY_OVERALL, paise) else editor.remove(KEY_OVERALL)
        editor.apply()
    }

    fun saveCategory(context: Context, category: String, paise: Long) {
        if (category !in expenseCategories) return
        val editor = prefs(context).edit()
        if (paise > 0L) editor.putLong(CAT_PREFIX + category, paise) else editor.remove(CAT_PREFIX + category)
        editor.apply()
    }

    fun clearAll(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
