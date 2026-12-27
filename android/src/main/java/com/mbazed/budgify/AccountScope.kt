package com.mbazed.budgify

import android.content.Context
import java.util.UUID

internal data class AccountScope(val owner: String?, val legacy: String?) {
    init {
        require(owner == null || UUID.fromString(owner).toString() == owner)
    }
    val suffix = if (owner == legacy) "" else "_" + (owner ?: "guest")
    val database = "budgify$suffix.db"
    val imports = "sms_import$suffix"
    val gmailPrefs = "gmail_import$suffix"
    val categoryRules = "category_rules$suffix"
    val budgets = "budgets$suffix"
}

internal fun accountScope(context: Context): AccountScope {
    val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    val snapshot = prefs.all
    val owner = snapshot["owner"] as? String
    val legacy = if ("legacyOwner" in snapshot) (snapshot["legacyOwner"] as String).ifEmpty { null } else owner
    return AccountScope(owner, legacy)
}
