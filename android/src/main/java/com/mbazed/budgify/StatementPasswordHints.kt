package com.mbazed.budgify

internal data class UnlockHintsProfile(
    val cardName: String = "",
    val dobDdMmYyyy: String = "",
    val cardLast4: String = "",
) {
    val isEmpty: Boolean
        get() = cardName.isBlank() && dobDdMmYyyy.isBlank() && cardLast4.isBlank()
}

private val issuers = listOf(
    "HDFC" to "hdfc", "ICICI" to "icici", "SBI Card" to "sbi[ -]?card",
    "SBI" to """\bsbi\b(?!\s*card)|state bank of india|cbssbi""",
    "Axis" to "axis", "Kotak" to "kotak", "Bank of Baroda" to "bank of baroda|bobcard|bobfinancial",
    "IDFC FIRST" to "idfc[ -]?first", "Federal Bank" to """federal\s*bank|federal\.bank\.in""",
    "IndusInd" to "indusind", "RBL" to """\brbl\b|rblbank""", "Yes Bank" to """yes\s*bank|yesbank""",
    "HSBC" to """\bhsbc\b""", "Standard Chartered" to """standard\s*chartered|\bsc\.com\b""",
    "AU Bank" to """au\s*(?:small\s*finance\s*)?bank|aubank""", "Canara" to "canara",
    "PNB" to """\bpnb\b|punjab\s*national""",
    "Slice" to """\bslice\b|sliceit""",
    "Amex" to "amex|american express", "OneCard" to "onecard|fpltechnologies"
).map { (name, pattern) -> name to Regex(pattern, RegexOption.IGNORE_CASE) }

private val titlePrefixRegex = Regex("""^(?:mr|mrs|ms|dr)\.?\s+""", RegexOption.IGNORE_CASE)
private val passwordInstructionLineRegex = Regex(
    """(?i)\b(?:password|passcode|protected|format|ddmm|first\s+4|last\s+4)\b"""
)

// Never retain email instructions, links or example credentials.
internal fun statementIssuer(sender: String, subject: String): String? {
    fun single(text: String) = issuers.filter { it.second.containsMatchIn(text) }.singleOrNull()?.first
    return single(sender) ?: single(subject)
}

internal fun hasStatementInstructions(text: String): Boolean =
    Regex("""(?i)\b(?:password|passcode)\b""").containsMatchIn(text)

internal fun extractPasswordInstructionHint(text: String): String? {
    if (text.isBlank()) return null
    val matching = text.lines()
        .map { it.replace(Regex("""\s+"""), " ").trim() }
        .filter { it.length in 10..200 && passwordInstructionLineRegex.containsMatchIn(it) }
        .distinct()
        .take(2)
    if (matching.isEmpty()) return null
    return matching.joinToString("\n").take(220).trim().ifBlank { null }
}

internal fun deriveStatementPasswords(
    issuer: String?,
    profile: UnlockHintsProfile?,
    statementSuffix: String? = null,
): List<String> {
    if (profile == null || profile.isEmpty) return emptyList()
    val cleanedName = titlePrefixRegex.replace(profile.cardName.trim(), "")
        .filter { it in 'A'..'Z' || it in 'a'..'z' }
    val first4 = cleanedName.take(4).takeIf { it.isNotEmpty() }
    val dobDigits = profile.dobDdMmYyyy.filter(Char::isDigit)
    val ddmm = dobDigits.take(4).takeIf { it.length == 4 }
    val ddmmyyyy = dobDigits.take(8).takeIf { it.length == 8 }
    val suffixDigits = statementSuffix?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length == 4 }
    val profileLast4 = profile.cardLast4.filter(Char::isDigit).takeLast(4).takeIf { it.length == 4 }
    val last4 = suffixDigits ?: profileLast4

    val out = linkedSetOf<String>()
    fun addIf(a: String?, b: String? = "") {
        if (!a.isNullOrEmpty() && b != null) out += (a + b)
    }
    fun addPair(a: String?, b: String?) {
        if (!a.isNullOrEmpty() && !b.isNullOrEmpty()) out += (a + b)
    }

    when (issuer) {
        "HDFC" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.uppercase(), last4)
            addPair(first4?.lowercase(), last4)
        }
        "ICICI" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
            if (!last4.isNullOrEmpty()) out += last4
        }
        "SBI Card" -> {
            addPair(ddmmyyyy, last4)
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
        }
        "Axis" -> {
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
        }
        "Kotak" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
        }
        "Bank of Baroda" -> {
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
        }
        "IDFC FIRST" -> {
            addIf(ddmm)
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
        }
        "Federal Bank" -> {
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
            addIf(ddmmyyyy)
        }
        "IndusInd" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), last4)
        }
        "Yes Bank" -> {
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
            addIf(ddmmyyyy)
        }
        "HSBC" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
            addPair(ddmm, last4)
        }
        "OneCard" -> {
            addPair(first4?.lowercase(), ddmm)
            addPair(first4?.uppercase(), ddmm)
            addIf(ddmmyyyy)
        }
        else -> {
            addPair(first4?.uppercase(), ddmm)
            addPair(first4?.lowercase(), ddmm)
            addPair(ddmmyyyy, last4)
            addIf(ddmmyyyy)
            addPair(first4?.uppercase(), last4)
            addIf(ddmm)
        }
    }
    return out.take(8)
}

internal fun derivePasswordsFromEmailHint(
    emailText: String,
    profile: UnlockHintsProfile?,
    statementSuffix: String? = null,
    emailAddress: String? = null,
): List<String> {
    if (emailText.isBlank()) return emptyList()
    val cleanedName = profile?.cardName.orEmpty().trim()
        .let { titlePrefixRegex.replace(it, "") }
        .filter { it in 'A'..'Z' || it in 'a'..'z' }
    val emailLocal = emailAddress?.substringBefore('@')
        ?.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }
        ?.takeIf { it.isNotEmpty() }
    val dobDigits = profile?.dobDdMmYyyy.orEmpty().filter(Char::isDigit)
    val ddmm = dobDigits.take(4).takeIf { it.length == 4 }
    val ddmmyyyy = dobDigits.take(8).takeIf { it.length == 8 }
    val ddmmyy = if (dobDigits.length == 8) dobDigits.take(4) + dobDigits.takeLast(2) else null
    val mmyy = if (dobDigits.length == 8) dobDigits.substring(2, 4) + dobDigits.takeLast(2) else null
    val yyyy = if (dobDigits.length == 8) dobDigits.takeLast(4) else null
    val suffixDigits = statementSuffix?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length == 4 }
    val profileLast4 = profile?.cardLast4.orEmpty().filter(Char::isDigit).takeLast(4).takeIf { it.length == 4 }
    val last4 = suffixDigits ?: profileLast4

    val lower = emailText.lowercase()
    val prefersUpper = Regex("""\b(?:upper\s*case|capital|caps)\b""").containsMatchIn(lower)
    val prefersLower = Regex("""\b(?:lower\s*case|small\s+letters?)\b""").containsMatchIn(lower)
    val nameLen = when {
        Regex("""\bfirst\s+(?:3|three)\b""").containsMatchIn(lower) -> 3
        Regex("""\bfirst\s+(?:5|five)\b""").containsMatchIn(lower) -> 5
        else -> 4
    }
    val hasNameCue = Regex("""\bfirst\s+(?:3|three|4|four|5|five)\b|\bname\b""").containsMatchIn(lower)
    val hasEmailCue = Regex("""\b(?:email|e-mail)\b""").containsMatchIn(lower) &&
        Regex("""\bfirst\s+(?:3|three|4|four|5|five)\b""").containsMatchIn(lower)
    val hasDdMmYyyy = Regex("""\bdd\s*[-/]?\s*mm\s*[-/]?\s*yyyy\b""").containsMatchIn(lower)
    val hasDdMmYy = !hasDdMmYyyy && Regex("""\bdd\s*[-/]?\s*mm\s*[-/]?\s*yy\b""").containsMatchIn(lower)
    val hasDdMm = Regex("""\bdd\s*[-/]?\s*mm\b""").containsMatchIn(lower)
    val hasMmYy = Regex("""\bmm\s*[-/]?\s*yy\b""").containsMatchIn(lower)
    val hasYyyy = Regex("""\byyyy\b|\bbirth\s+year\b""").containsMatchIn(lower)
    val hasLast4 = Regex("""\b(?:last\s+(?:4|four)|card\s+number|ending\s+in)\b""").containsMatchIn(lower)

    val nameWords = profile?.cardName.orEmpty().trim()
        .let { titlePrefixRegex.replace(it, "") }
        .split(Regex("""\s+"""))
        .map { w -> w.filter { it in 'A'..'Z' || it in 'a'..'z' } }
        .filter { it.isNotEmpty() }
    val hasDobPhrase = Regex("""\b(?:date\s+of\s+birth|birth\s*date|dob)\b""").containsMatchIn(lower)
    val prefixes = buildList {
        if (hasNameCue && cleanedName.isNotEmpty()) {
            val base = cleanedName.take(nameLen)
            val title = base.lowercase().replaceFirstChar { it.uppercase() }
            if (prefersUpper && !prefersLower) {
                add(base.uppercase())
                add(base.lowercase())
            } else if (prefersLower && !prefersUpper) {
                add(base.lowercase())
                add(base.uppercase())
            } else {
                add(base.uppercase())
                add(base.lowercase())
            }
            if (title !in this) add(title)
            val secondWord = nameWords.getOrNull(1)
            if (secondWord != null && secondWord.length >= 4) {
                val alt = secondWord.take(nameLen)
                val preferredAlt = if (prefersLower && !prefersUpper) alt.lowercase() else alt.uppercase()
                if (preferredAlt !in this) add(preferredAlt)
            }
        }
        if (hasEmailCue && emailLocal != null) {
            val base = emailLocal.take(nameLen)
            if (prefersUpper && !prefersLower) add(base.uppercase())
            else if (prefersLower && !prefersUpper) add(base.lowercase())
            else {
                add(base.lowercase())
                add(base.uppercase())
            }
        }
    }
    val dateParts = buildList {
        if (hasDdMmYyyy && ddmmyyyy != null) add(ddmmyyyy)
        if (hasDdMmYy && ddmmyy != null) add(ddmmyy)
        if (hasDdMm && ddmm != null) add(ddmm)
        if (hasMmYy && mmyy != null) add(mmyy)
        if (hasYyyy && yyyy != null) add(yyyy)
        if (isEmpty() && hasDobPhrase) {
            if (ddmm != null) add(ddmm)
            if (ddmmyyyy != null) add(ddmmyyyy)
            if (ddmmyy != null) add(ddmmyy)
        }
    }

    val out = linkedSetOf<String>()
    // 1. Prefix + date
    for (p in prefixes) {
        for (d in dateParts) out += (p + d)
    }
    // 2. Date + last 4 and prefix + last 4 (both orders)
    if (hasLast4 && last4 != null) {
        for (d in dateParts) {
            out += (d + last4)
            out += (last4 + d)
        }
        for (p in prefixes) {
            out += (p + last4)
            out += (last4 + p)
        }
    }
    // 3. Standalone date or last 4 if explicitly cued without name prefix
    if (!hasNameCue && !hasEmailCue) {
        for (d in dateParts) out += d
        if (hasLast4 && last4 != null && dateParts.isEmpty()) out += last4
    }
    return out.take(16)
}
