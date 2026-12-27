package com.mbazed.budgify

import android.content.Context
import java.util.Locale

internal data class CategoryRule(
    val key: String,
    val label: String,
    val category: String
)

fun interface CategoryRuleLookup {
    fun categoryForKey(key: String): String?
}

private val fxEstimateSuffix = Regex("""\s*\([^)]*\best\.?\)\s*$""", RegexOption.IGNORE_CASE)
private val genericBankPlaceholderKey = Regex(
    """^(?:[a-z0-9]{3,10}\s+(?:upi|debit|credit|fx|refund|card\s+payment)|(?:axis|hdfc|icici|sbi|kotak|bob|hsbc|slice)(?:\s+(?:bank|card)(?:\s+alerts)?)?|self\s+transfer|card\s+bill\s+payment|bill\s+payment|email)$""",
    RegexOption.IGNORE_CASE
)
private val nonAlnum = Regex("""[^a-z0-9]+""")

/**
 * Returns a stable normalized key for user-remembered merchant category rules, or null for
 * generic bank/UPI placeholders, refunds, and names too short to match safely.
 */
internal fun merchantRuleKey(rawName: String): String? {
    val trimmed = rawName.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("Refund:", ignoreCase = true)) return null
    val withoutFx = trimmed.replace(fxEstimateSuffix, "").trim()
    if (withoutFx.isBlank() || genericBankPlaceholderKey.matches(withoutFx)) return null
    val cleaned = cleanMerchantDisplayName(withoutFx).ifBlank { withoutFx }
    if (genericBankPlaceholderKey.matches(cleaned)) return null
    val normalized = cleaned.lowercase(Locale.ENGLISH).replace(nonAlnum, " ").trim()
    val letterCount = normalized.count { it.isLetter() }
    if (letterCount < 3) return null
    return normalized
}

/**
 * Resolves an expense category with user-remembered merchant rules taking precedence over
 * built-in deterministic heuristics.
 */
internal fun resolveExpenseCategory(
    name: String,
    rawContext: String = "",
    remembered: CategoryRuleLookup? = null
): String {
    if (remembered != null) {
        val key = merchantRuleKey(name)
        if (key != null) {
            val saved = remembered.categoryForKey(key)
            if (saved != null && saved in expenseCategories) return saved
        }
    }
    return inferExpenseCategory(name, rawContext)
}

internal object CategoryMemory {
    private const val SEP = "|"

    private fun prefs(context: Context) =
        context.getSharedPreferences(accountScope(context).categoryRules, Context.MODE_PRIVATE)

    fun snapshot(context: Context): CategoryRuleLookup {
        val map = rules(context).associate { it.key to it.category }
        return CategoryRuleLookup { key -> map[key] }
    }

    fun rules(context: Context): List<CategoryRule> {
        val all = prefs(context).all
        return all.entries.mapNotNull { (key, raw) ->
            val value = raw as? String ?: return@mapNotNull null
            val idx = value.indexOf(SEP)
            val category = if (idx > 0) value.substring(0, idx) else value
            val label = if (idx > 0) value.substring(idx + 1).ifBlank { key } else key
            if (category !in expenseCategories) return@mapNotNull null
            CategoryRule(key = key, label = label, category = category)
        }.sortedBy { it.label.lowercase(Locale.ENGLISH) }
    }

    fun lookup(context: Context, merchantName: String): String? {
        val key = merchantRuleKey(merchantName) ?: return null
        val raw = prefs(context).getString(key, null) ?: return null
        val category = raw.substringBefore(SEP)
        return category.takeIf { it in expenseCategories }
    }

    fun remember(context: Context, merchantName: String, category: String): CategoryRule? {
        if (category !in expenseCategories) return null
        val key = merchantRuleKey(merchantName) ?: return null
        val withoutFx = merchantName.trim().replace(fxEstimateSuffix, "").trim()
        val label = cleanMerchantDisplayName(withoutFx).ifBlank { withoutFx }.take(60)
        prefs(context).edit().putString(key, "$category$SEP$label").apply()
        return CategoryRule(key = key, label = label, category = category)
    }

    fun forget(context: Context, key: String) {
        prefs(context).edit().remove(key).apply()
    }
}
