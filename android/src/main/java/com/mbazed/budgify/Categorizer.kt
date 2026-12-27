package com.mbazed.budgify

import java.util.Locale

internal val expenseCategories = listOf(
    "Food", "Travel", "Shopping", "Bills", "Entertainment", "Health", "Other"
)

internal enum class MerchantBrand {
    FOOD_DELIVERY,
    CAFE_TEA,
    GROCERY,
    CAB_RIDE,
    RAIL_TRANSIT,
    FLIGHT_TRAVEL,
    FUEL,
    ECOMMERCE,
    RETAIL_STORE,
    CINEMA_EVENT,
    DIGITAL_APP,
    CARD_BILL,
    UTILITY_TELECOM,
    HEALTH_CLINIC,
    GENERIC
}

internal enum class BankBrand(val label: String, val colorHex: Long) {
    HDFC("HDFC", 0xFF5B9BFF),
    ICICI("ICICI", 0xFFFF944D),
    AXIS("Axis", 0xFFE85D94),
    KOTAK("Kotak", 0xFFFF6470),
    SBI("SBI", 0xFF47B8FF),
    BOB("BOB", 0xFFFF7D4D),
    SLICE("slice", 0xFFB98EFF),
    ONECARD("OneCard", 0xFFD0D6E8),
    HSBC("HSBC", 0xFFFF6B6B)
}

private val gatewayPrefix = Regex("""^(?:[A-Z]{2,4}\*|PAY\s*|POS[:\s]*|ECOM[:\s]*)""", RegexOption.IGNORE_CASE)
private val gatewaySuffix = Regex(
    """(?:\s*-\s*PD|\s+CYBS|\s+RZP|\s+PVT\.?\s*LTD\.?.*|\s+PRIVATE\s+LIMITED.*|\s+INDIA\s+SYSTE(?:MS)?(?:\s+PVT.*)?|\s+LIMITED)$""",
    RegexOption.IGNORE_CASE
)

private val canonicalMerchants = listOf(
    Regex("""\bswiggy\s*instamart\b""", RegexOption.IGNORE_CASE) to "Swiggy Instamart",
    Regex("""\bswiggy\s*grocery\b""", RegexOption.IGNORE_CASE) to "Swiggy Grocery",
    Regex("""\b(?:swiggy|bundl\s+technologies)\b""", RegexOption.IGNORE_CASE) to "Swiggy",
    Regex("""\bdistrict\s+dining\b|\bdistrict\s+di\b""", RegexOption.IGNORE_CASE) to "District Dining",
    Regex("""\b(?:zomato|eternal\s+limited)\b""", RegexOption.IGNORE_CASE) to "Zomato",
    Regex("""\bblink\s+commerce\b|\bblinkit\b""", RegexOption.IGNORE_CASE) to "Blinkit",
    Regex("""\bzepto\b.*""", RegexOption.IGNORE_CASE) to "Zepto",
    Regex("""\binnovative\s+retail\b|\bbig\s*basket\b""", RegexOption.IGNORE_CASE) to "BigBasket",
    Regex("""\bsulu\s+caf(?:e)?\b""", RegexOption.IGNORE_CASE) to "Sulu Cafe",
    Regex("""\bolam\s+caf(?:e)?\b""", RegexOption.IGNORE_CASE) to "Olam Cafe",
    Regex("""\bkhadeeja\s+cateri(?:ng)?\b.*""", RegexOption.IGNORE_CASE) to "Khadeeja Catering",
    Regex("""\bsnackery\s+ventur(?:es?)?\b""", RegexOption.IGNORE_CASE) to "Snackery Ventures",
    Regex("""\blunchbox\s+cool\s*b(?:ar)?\b""", RegexOption.IGNORE_CASE) to "Lunchbox Cool Bar",
    Regex("""\buber\b.*""", RegexOption.IGNORE_CASE) to "Uber",
    Regex("""\bindian\s+railways?\b.*|\birctc\b.*""", RegexOption.IGNORE_CASE) to "Indian Railways",
    Regex("""\beasy\s*trip\s*planners?\w*|\beasemytrip\b""", RegexOption.IGNORE_CASE) to "EaseMyTrip",
    Regex("""\babhibus\b""", RegexOption.IGNORE_CASE) to "AbhiBus",
    Regex("""\bflipkart\w*""", RegexOption.IGNORE_CASE) to "Flipkart",
    Regex("""\bamazon\s+pay\b.*|\bamazon\b""", RegexOption.IGNORE_CASE) to "Amazon",
    Regex("""\bikea\s+india\b.*|\bikea\b""", RegexOption.IGNORE_CASE) to "IKEA",
    Regex("""\bzudio\b.*""", RegexOption.IGNORE_CASE) to "Zudio",
    Regex("""\bnykaa\b.*""", RegexOption.IGNORE_CASE) to "Nykaa",
    Regex("""\bpothys\b.*""", RegexOption.IGNORE_CASE) to "Pothys",
    Regex("""\bbig\s*tree\s*entertainment\b.*|\bpaybookmyshow\b|\bbook\s*my\s*show\w*.*""", RegexOption.IGNORE_CASE) to "BookMyShow",
    Regex("""\b(?:medibuddy|phasorz)\b.*""", RegexOption.IGNORE_CASE) to "MediBuddy",
    Regex("""\borbgen\s+technologies\b.*|\bticketnew\b.*""", RegexOption.IGNORE_CASE) to "Ticketnew",
    Regex("""\bwonderla\w*""", RegexOption.IGNORE_CASE) to "Wonderla",
    Regex("""\bcodashop\b.*""", RegexOption.IGNORE_CASE) to "Codashop",
    Regex("""\bcinepolis\b.*""", RegexOption.IGNORE_CASE) to "Cinepolis",
    Regex("""\bpvr\b.*""", RegexOption.IGNORE_CASE) to "PVR Cinemas",
    Regex("""\bgoogle\s*play\b.*""", RegexOption.IGNORE_CASE) to "Google Play",
    Regex("""\badobe\s+sys(?:tems)?\b.*|\badobe\b""", RegexOption.IGNORE_CASE) to "Adobe",
    Regex("""\bcred\s+club\b|\b^cred$\b|\bdreamplug\s+(?:tech|paytech)\w*.*""", RegexOption.IGNORE_CASE) to "CRED",
    Regex("""\bsbi\s+cards?\s+and\s+p.*""", RegexOption.IGNORE_CASE) to "SBI Card Bill",
    Regex("""\bbil\*inft\*f(?:lp|ky|kp)\w*\b""", RegexOption.IGNORE_CASE) to "Card Bill Payment",
    Regex("""\bbil\*bpay\*\w*\b""", RegexOption.IGNORE_CASE) to "Bill Payment"
)

private val preserveUppercaseTokens = setOf(
    "UPI", "HDFC", "ICICI", "SBI", "BOB", "AXIS", "HSBC", "PVR", "IKEA", "IRCTC",
    "CRED", "NEFT", "IMPS", "RTGS", "ATM", "SR", "RV", "MS", "VJ", "PN", "PT", "PP"
)

internal fun cleanMerchantDisplayName(raw: String): String {
    val collapsed = raw.replace(Regex("""[\s\u00A0\u200B-\u200D\uFEFF]+"""), " ").trim()
        .trim('.', ',', ';', '-', '/')
    if (collapsed.isBlank()) return ""
    for ((pattern, canonical) in canonicalMerchants) {
        if (pattern.containsMatchIn(collapsed)) return canonical
    }
    if (collapsed.contains('*')) {
        val stripped = collapsed.replace(gatewayPrefix, "").trim()
        for ((pattern, canonical) in canonicalMerchants) {
            if (pattern.containsMatchIn(stripped)) return canonical
        }
        if (!stripped.contains('*')) return smartTitleCase(stripped)
        return stripped.take(80)
    }
    val trimmed = collapsed.replace(gatewayPrefix, "").replace(gatewaySuffix, "").trim()
    if (trimmed.isBlank()) return collapsed.take(80)
    // Title-case ALL-CAPS merchant names while preserving acronyms and already mixed-case names
    val letters = trimmed.filter { it.isLetter() }
    return if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) {
        smartTitleCase(trimmed).take(80)
    } else {
        trimmed.take(80)
    }
}

private val lowercaseShortWords = setOf("AT", "IN", "ON", "OF", "TO", "BY", "OR", "AN", "AS")

private fun smartTitleCase(input: String): String =
    input.split(' ').filter { it.isNotBlank() }.joinToString(" ") { word ->
        val clean = word.uppercase(Locale.ENGLISH)
        if (clean in preserveUppercaseTokens || (clean.length <= 2 && clean.all { it.isLetter() } && clean !in lowercaseShortWords)) {
            clean
        } else {
            clean.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
        }
    }

private val foodDeliveryRegex = Regex(
    """\b(?:swiggy|zomato|eternal\s+limited|bundl|eatsure|magicpin|dominos|pizza\s*hut|mcdonalds|kfc|burger\s*king|subway)\b""",
    RegexOption.IGNORE_CASE
)
private val groceryRegex = Regex(
    """\b(?:instamart|blinkit|blink\s+commerce|big\s*basket|innovative\s+retail|zepto|milma|vanaura\s*organics?|organics?|grocery|groceries|supermarket|hypermarket|fresh|dairy|provisions?)\b""",
    RegexOption.IGNORE_CASE
)
private val cafeDiningRegex = Regex(
    """\b(?:cafe|caf\b|tea\b|chai|coffee|starbucks|bakery|bake\s*shop|bakers?|cater(?:ing|i|ers)?|snack(?:s|ery)?|lunchbox|cool\s*bar|district\s+di(?:ning)?|restaurant|restro|bistro|kitchen|biryani|shawarma|mandi|grill|ice\s*cream|sweets?|food\s+products?|foods?|dining|eatery|dhaba|juice|dolce|kulukki)\b""",
    RegexOption.IGNORE_CASE
)
private val cabRideRegex = Regex(
    """\b(?:uber|ola\s*cabs?|\bola\b|rapido|namma\s*yatri|meru|blu\s*smart)\b""",
    RegexOption.IGNORE_CASE
)
private val railBusRegex = Regex(
    """\b(?:indian\s+railways?|irctc|abhibus|redbus|ksrtc|metro|kmrl|rail|train)\b""",
    RegexOption.IGNORE_CASE
)
private val flightTravelRegex = Regex(
    """\b(?:easy\s+trip|easemytrip|makemytrip|goibibo|cleartrip|yatra|ixigo|indigo|air\s*india|vistara|akasa|spicejet|airlines?|airways?|airport|booking\.com|airbnb|agoda)\b""",
    RegexOption.IGNORE_CASE
)
private val fuelRegex = Regex(
    """\b(?:fuels?|petrol|diesel|hpcl|bpcl|iocl|indian\s*oil|bharat\s*petroleum|hindustan\s*petroleum|nayara|shell|filling\s*station|fastag|toll|coco\s+vytilla|tank'?s\s+full)\b""",
    RegexOption.IGNORE_CASE
)
private val ecommerceRegex = Regex(
    """\b(?:amazon\w*|flipkart\w*|myntra|ajio|meesho|nykaa|tatacliq|snapdeal)\b""",
    RegexOption.IGNORE_CASE
)
private val retailShoppingRegex = Regex(
    """\b(?:ikea|pothys|lulu|zudio|westside|decathlon|croma|reliance\s*(?:digital|trends|smart)|thomsun|brandco|shelfy|cherukathara|lifestyle|max\s+fashion|pantaloons|shoppers\s*stop|garments|textiles|silks?|fashions?|apparels?|footwear|jewel(?:s|lers)?|stores?|mart|mall|retail)\b""",
    RegexOption.IGNORE_CASE
)
private val cinemaEventRegex = Regex(
    """\b(?:book\s*my\s*show\w*|big\s*tree\s*entertainment|ticketnew|orbgen|wonderla|cinepolis|pvr|inox|wknd|district\b|movies?|cinemas?|theatre)\b""",
    RegexOption.IGNORE_CASE
)
private val streamingGamingRegex = Regex(
    """\b(?:netflix|spotify|youtube|hotstar|jiocinema|sonyliv|prime\s*video|apple\s*music|codashop|steam|playstation|xbox)\b""",
    RegexOption.IGNORE_CASE
)
private val digitalAppBillRegex = Regex(
    """\b(?:google\s*play|googleplay|\bgoogle\b|adobe|apple\.com/bill|microsoft|openai|chatgpt|github|cloudflare|aws|digitalocean|notion|servarica|hetzner|vultr|linode|namecheap|godaddy|hostinger|vercel|render|supabase|anthropic|claude|cursor|perplexity|elevenlabs|midjourney|netlify)\b""",
    RegexOption.IGNORE_CASE
)
private val cardOrLoanBillRegex = Regex(
    """\b(?:cred\s+club|\bcred\b|dreamplug|sbi\s+cards?|axis\s+bank\s+limit|axis\s+ban\b|onecard|card\s+bill|bil\*bpay|bil\*inft|bharat\s*billpay|bbps)\b""",
    RegexOption.IGNORE_CASE
)
private val utilityTelecomRegex = Regex(
    """\b(?:jio|airtel|vodafone|\bvi\b|bsnl|kseb|bescom|electricity|water\s*bill|indane|bharat\s*gas|hp\s*gas|lpg|broadband|act\s*fibernet|recharge|utility|insurance|\bgst\b|igst|cgst|sgst|late\s+fee|finance\s+charge|annual\s+fee|markup\s+fee|surcharge|forex)\b""",
    RegexOption.IGNORE_CASE
)
private val healthClinicRegex = Regex(
    """\b(?:transasia|hospital|clinic|beauty\s+clinic|medicals?|pharma(?:cy)?|medplus|medibuddy|phasorz|practo|tata\s*1mg|apollo|1mg|pharmeasy|netmeds|diagnostics?|labs?|pathology|dental|dentist|aster|amrita|lakeshore|rajagiri|health|wellness|ayurveda|optical|gym|fitness|cult\.fit)\b""",
    RegexOption.IGNORE_CASE
)

internal fun inferExpenseCategory(name: String, rawContext: String = ""): String {
    val combined = "$name $rawContext"
    return when {
        groceryRegex.containsMatchIn(combined) ||
            foodDeliveryRegex.containsMatchIn(combined) ||
            cafeDiningRegex.containsMatchIn(combined) ||
            Regex("""\b(?:tasty\s+choice|fresh\s+picks)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawContext) -> "Food"
        cabRideRegex.containsMatchIn(combined) ||
            railBusRegex.containsMatchIn(combined) ||
            flightTravelRegex.containsMatchIn(combined) ||
            fuelRegex.containsMatchIn(combined) ||
            Regex("""\b(?:ride\s+sorted|all\s+set\s+to\s+go|tank'?s\s+full)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawContext) -> "Travel"
        cinemaEventRegex.containsMatchIn(combined) ||
            streamingGamingRegex.containsMatchIn(combined) -> "Entertainment"
        healthClinicRegex.containsMatchIn(combined) -> "Health"
        digitalAppBillRegex.containsMatchIn(combined) ||
            cardOrLoanBillRegex.containsMatchIn(combined) ||
            utilityTelecomRegex.containsMatchIn(combined) -> "Bills"
        ecommerceRegex.containsMatchIn(combined) ||
            retailShoppingRegex.containsMatchIn(combined) ||
            Regex("""\bsuperb\s+choice\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawContext) -> "Shopping"
        else -> "Other"
    }
}

internal fun detectMerchantBrand(name: String): MerchantBrand = when {
    groceryRegex.containsMatchIn(name) -> MerchantBrand.GROCERY
    foodDeliveryRegex.containsMatchIn(name) -> MerchantBrand.FOOD_DELIVERY
    cafeDiningRegex.containsMatchIn(name) -> MerchantBrand.CAFE_TEA
    cabRideRegex.containsMatchIn(name) -> MerchantBrand.CAB_RIDE
    railBusRegex.containsMatchIn(name) -> MerchantBrand.RAIL_TRANSIT
    flightTravelRegex.containsMatchIn(name) -> MerchantBrand.FLIGHT_TRAVEL
    fuelRegex.containsMatchIn(name) -> MerchantBrand.FUEL
    ecommerceRegex.containsMatchIn(name) -> MerchantBrand.ECOMMERCE
    retailShoppingRegex.containsMatchIn(name) -> MerchantBrand.RETAIL_STORE
    cinemaEventRegex.containsMatchIn(name) || streamingGamingRegex.containsMatchIn(name) -> MerchantBrand.CINEMA_EVENT
    digitalAppBillRegex.containsMatchIn(name) -> MerchantBrand.DIGITAL_APP
    cardOrLoanBillRegex.containsMatchIn(name) -> MerchantBrand.CARD_BILL
    utilityTelecomRegex.containsMatchIn(name) -> MerchantBrand.UTILITY_TELECOM
    healthClinicRegex.containsMatchIn(name) -> MerchantBrand.HEALTH_CLINIC
    else -> MerchantBrand.GENERIC
}

internal fun detectBankBrand(text: String): BankBrand? = when {
    Regex("""\b(?:hdfc|hdfcbk|hdfcmf)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.HDFC
    Regex("""\b(?:icici|icicit|bil\*inft|bil\*bpay)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.ICICI
    Regex("""\b(?:axis|axisbk)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.AXIS
    Regex("""\b(?:kotak|kotakb)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.KOTAK
    Regex("""\b(?:sbi|sbicrd|sbicgv|mysbic)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.SBI
    Regex("""\b(?:bob|bobone|bobcrd|bobcard)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.BOB
    Regex("""\b(?:slice|slcbnk)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.SLICE
    Regex("""\b(?:onecard|onecrd)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.ONECARD
    Regex("""\b(?:hsbc|hsbcim)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> BankBrand.HSBC
    else -> null
}
