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
    Regex("""\bswiggy\s*dineout\b""", RegexOption.IGNORE_CASE) to "Swiggy Dineout",
    Regex("""\b(?:swiggy|bundl\s+technologies)\b""", RegexOption.IGNORE_CASE) to "Swiggy",
    Regex("""\bdistrict\s+dining\b|\bdistrict\s+di\b""", RegexOption.IGNORE_CASE) to "District Dining",
    Regex("""\b(?:zomato|eternal\s+limited)\b""", RegexOption.IGNORE_CASE) to "Zomato",
    Regex("""\bblink\s+commerce\b|\bblinkit\b""", RegexOption.IGNORE_CASE) to "Blinkit",
    Regex("""\bzepto\b.*""", RegexOption.IGNORE_CASE) to "Zepto",
    Regex("""\binnovative\s+retail\b|\bbig\s*basket\b""", RegexOption.IGNORE_CASE) to "BigBasket",
    Regex("""\bd\s*mart\b|\bavenue\s+supermarts?\b.*""", RegexOption.IGNORE_CASE) to "DMart",
    Regex("""\bjio\s*mart\b.*""", RegexOption.IGNORE_CASE) to "JioMart",
    Regex("""\blicious\b.*""", RegexOption.IGNORE_CASE) to "Licious",
    Regex("""\bcountry\s*delight\b.*""", RegexOption.IGNORE_CASE) to "Country Delight",
    Regex("""\bstarbucks\b.*|\btata\s+starbucks\b.*""", RegexOption.IGNORE_CASE) to "Starbucks",
    Regex("""\bthird\s+wave\s+coffee\b.*""", RegexOption.IGNORE_CASE) to "Third Wave Coffee",
    Regex("""\bblue\s+tokai\b.*""", RegexOption.IGNORE_CASE) to "Blue Tokai",
    Regex("""\bchaayos\b.*""", RegexOption.IGNORE_CASE) to "Chaayos",
    Regex("""\bsulu\s+caf(?:e)?\b""", RegexOption.IGNORE_CASE) to "Sulu Cafe",
    Regex("""\bolam\s+caf(?:e)?\b""", RegexOption.IGNORE_CASE) to "Olam Cafe",
    Regex("""\bkhadeeja\s+cateri(?:ng)?\b.*""", RegexOption.IGNORE_CASE) to "Khadeeja Catering",
    Regex("""\bsnackery\s+ventur(?:es?)?\b""", RegexOption.IGNORE_CASE) to "Snackery Ventures",
    Regex("""\blunchbox\s+cool\s*b(?:ar)?\b""", RegexOption.IGNORE_CASE) to "Lunchbox Cool Bar",
    Regex("""\buber\b.*""", RegexOption.IGNORE_CASE) to "Uber",
    Regex("""\brapido\b.*|\broppen\s+transportation\b.*""", RegexOption.IGNORE_CASE) to "Rapido",
    Regex("""\bola\s*cabs?\b.*|\bani\s+technologies\b.*""", RegexOption.IGNORE_CASE) to "Ola",
    Regex("""\bnamma\s*yatri\b.*""", RegexOption.IGNORE_CASE) to "Namma Yatri",
    Regex("""\bblu\s*smart\b.*""", RegexOption.IGNORE_CASE) to "BluSmart",
    Regex("""\bindian\s+railways?\b.*|\birctc\b.*""", RegexOption.IGNORE_CASE) to "Indian Railways",
    Regex("""\bmake\s*my\s*trip\b.*""", RegexOption.IGNORE_CASE) to "MakeMyTrip",
    Regex("""\bgoibibo\b.*""", RegexOption.IGNORE_CASE) to "Goibibo",
    Regex("""\bcleartrip\b.*""", RegexOption.IGNORE_CASE) to "Cleartrip",
    Regex("""\bixigo\b.*|\ble\s+travenues\b.*""", RegexOption.IGNORE_CASE) to "Ixigo",
    Regex("""\beasy\s*trip\s*planners?\w*|\beasemytrip\b""", RegexOption.IGNORE_CASE) to "EaseMyTrip",
    Regex("""\bred\s*bus\b.*""", RegexOption.IGNORE_CASE) to "redBus",
    Regex("""\babhibus\b""", RegexOption.IGNORE_CASE) to "AbhiBus",
    Regex("""\bindigo\s+air\w*|\binterglobe\s+aviation\b.*""", RegexOption.IGNORE_CASE) to "IndiGo",
    Regex("""\bair\s*india\b.*""", RegexOption.IGNORE_CASE) to "Air India",
    Regex("""\bflipkart\w*""", RegexOption.IGNORE_CASE) to "Flipkart",
    Regex("""\bamazon\s+pay\b.*|\bamazon\b""", RegexOption.IGNORE_CASE) to "Amazon",
    Regex("""\bmyntra\b.*""", RegexOption.IGNORE_CASE) to "Myntra",
    Regex("""\bajio\b.*""", RegexOption.IGNORE_CASE) to "AJIO",
    Regex("""\bmeesho\b.*|\bfashnear\b.*""", RegexOption.IGNORE_CASE) to "Meesho",
    Regex("""\bikea\s+india\b.*|\bikea\b""", RegexOption.IGNORE_CASE) to "IKEA",
    Regex("""\bzudio\b.*""", RegexOption.IGNORE_CASE) to "Zudio",
    Regex("""\bnykaa\b.*|\bfsn\s+e-?commerce\b.*""", RegexOption.IGNORE_CASE) to "Nykaa",
    Regex("""\bdecathlon\b.*""", RegexOption.IGNORE_CASE) to "Decathlon",
    Regex("""\blenskart\b.*""", RegexOption.IGNORE_CASE) to "Lenskart",
    Regex("""\bpothys\b.*""", RegexOption.IGNORE_CASE) to "Pothys",
    Regex("""\bbig\s*tree\s*entertainment\b.*|\bpaybookmyshow\b|\bbook\s*my\s*show\w*.*""", RegexOption.IGNORE_CASE) to "BookMyShow",
    Regex("""\b(?:medibuddy|phasorz)\b.*""", RegexOption.IGNORE_CASE) to "MediBuddy",
    Regex("""\btata\s*1mg\b.*|\b1mg\s+technolog\w*.*""", RegexOption.IGNORE_CASE) to "Tata 1mg",
    Regex("""\bpharmeasy\b.*|\baxelia\s+solutions\b.*""", RegexOption.IGNORE_CASE) to "PharmEasy",
    Regex("""\bapollo\s+pharma\w*.*""", RegexOption.IGNORE_CASE) to "Apollo Pharmacy",
    Regex("""\bcult\.?fit\b.*|\bcure\.?fit\b.*""", RegexOption.IGNORE_CASE) to "cult.fit",
    Regex("""\borbgen\s+technologies\b.*|\bticketnew\b.*""", RegexOption.IGNORE_CASE) to "Ticketnew",
    Regex("""\bwonderla\w*""", RegexOption.IGNORE_CASE) to "Wonderla",
    Regex("""\bcodashop\b.*""", RegexOption.IGNORE_CASE) to "Codashop",
    Regex("""\bcinepolis\b.*""", RegexOption.IGNORE_CASE) to "Cinepolis",
    Regex("""\bpvr\b.*""", RegexOption.IGNORE_CASE) to "PVR Cinemas",
    Regex("""\bnetflix\b.*""", RegexOption.IGNORE_CASE) to "Netflix",
    Regex("""\bspotify\b.*""", RegexOption.IGNORE_CASE) to "Spotify",
    Regex("""\bgoogle\s*play\b.*""", RegexOption.IGNORE_CASE) to "Google Play",
    Regex("""\bgoogle\s*one\b.*""", RegexOption.IGNORE_CASE) to "Google One",
    Regex("""\badobe\s+sys(?:tems)?\b.*|\badobe\b""", RegexOption.IGNORE_CASE) to "Adobe",
    Regex("""\burban\s*company\b.*|\burbanclap\b.*""", RegexOption.IGNORE_CASE) to "Urban Company",
    Regex("""\bnobroker\b.*""", RegexOption.IGNORE_CASE) to "NoBroker",
    Regex("""\bmygate\b.*""", RegexOption.IGNORE_CASE) to "MyGate",
    Regex("""\bzerodha\b.*""", RegexOption.IGNORE_CASE) to "Zerodha",
    Regex("""\bgroww\b.*|\bnextbillion\b.*""", RegexOption.IGNORE_CASE) to "Groww",
    Regex("""\bcheq\s+digital\b.*|\bcheq\b""", RegexOption.IGNORE_CASE) to "CheQ",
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
    """\b(?:swiggy|zomato|eternal\s+limited|bundl|eatsure|eatclub|box8|faasos|behrouz|oven\s*story|magicpin|dominos|pizza\s*hut|mcdonalds|kfc|burger\s*king|subway|taco\s*bell|wendys|wow\s*momo|haldiram|bikanervala|barbeque\s+nation)\b""",
    RegexOption.IGNORE_CASE
)
private val groceryRegex = Regex(
    """\b(?:instamart|blinkit|blink\s+commerce|big\s*basket|innovative\s+retail|zepto|dmart|d\s*mart|avenue\s+supermarts?|jiomart|reliance\s+fresh|more\s+supermarket|spar\s+hyper|spencer'?s|star\s+bazaar|ratnadeep|nature'?s\s+basket|licious|freshtohome|country\s+delight|milkbasket|dunzo|milma|vanaura\s*organics?|organics?|grocery|groceries|supermarket|supermart|hypermarket|kirana|fresh|dairy|fruits?|vegetables?|meat|chicken|fish\s*mart|provisions?)\b""",
    RegexOption.IGNORE_CASE
)
private val cafeDiningRegex = Regex(
    """\b(?:cafe|caf\b|tea\b|chai|chaayos|coffee|starbucks|blue\s+tokai|third\s+wave|ccd\b|bakery|bake\s*shop|bakers?|cater(?:ing|i|ers)?|snack(?:s|ery)?|lunchbox|cool\s*bar|district\s+di(?:ning)?|restaurant|restro|bistro|kitchen|biryani|shawarma|mandi|grill|ice\s*cream|sweets?|food\s+products?|foods?|dining|eatery|dhaba|canteen|tiffins?|mess\b|juice|dolce|kulukki|parlour|pizzeria|burgers?|momos?|rolls?|thali)\b""",
    RegexOption.IGNORE_CASE
)
private val cabRideRegex = Regex(
    """\b(?:uber|ola\s*cabs?|\bola\b|ani\s+technologies|rapido|roppen|namma\s*yatri|meru|blu\s*smart|porter|zoomcar|revv|savaari)\b""",
    RegexOption.IGNORE_CASE
)
private val railBusRegex = Regex(
    """\b(?:indian\s+railways?|irctc|confirmtkt|abhibus|redbus|intrcity|zingbus|ksrtc|bmtc|tsrtc|apsrtc|msrtc|best\s+bus|dmrc|bmrcl|kmrl|metro|rail|train|bus\s+ticket)\b""",
    RegexOption.IGNORE_CASE
)
private val flightTravelRegex = Regex(
    """\b(?:easy\s+trip|easemytrip|makemytrip|goibibo|cleartrip|yatra|ixigo|le\s+travenues|indigo|interglobe\s+aviation|air\s*india|vistara|akasa|spicejet|airlines?|airways?|airport|booking\.com|airbnb|agoda|oyo\b|treebo|fabhotel|zostel|resort|marriott|hyatt|hilton|radisson|novotel|lemon\s+tree|taj\s+hotel)\b""",
    RegexOption.IGNORE_CASE
)
private val fuelRegex = Regex(
    """\b(?:fuels?|petrol|diesel|hpcl|bpcl|iocl|indian\s*oil|bharat\s*petroleum|hindustan\s*petroleum|nayara|shell|jio-?bp|statiq|ev\s+charg\w*|filling\s*station|service\s*station|fastag|nhai|toll|parking|coco\s+vytilla|tank'?s\s+full)\b""",
    RegexOption.IGNORE_CASE
)
private val ecommerceRegex = Regex(
    """\b(?:amazon\w*|flipkart\w*|myntra|ajio|meesho|fashnear|nykaa|tatacliq|snapdeal|firstcry|pepperfry|urban\s+ladder|wakefit|lenskart)\b""",
    RegexOption.IGNORE_CASE
)
private val retailShoppingRegex = Regex(
    """\b(?:ikea|pothys|lulu|zudio|westside|decathlon|croma|vijay\s+sales|reliance\s*(?:digital|trends|smart)|apple\s+store|imagine\s+store|unicorn\s+store|samsung|oneplus|mi\s+store|miniso|mr\.?\s*diy|titan|fastrack|tanishq|caratlane|zara|h&m|uniqlo|nike|adidas|puma|skechers|bata|woodland|crossword|hamleys|thomsun|brandco|shelfy|cherukathara|lifestyle|max\s+fashion|pantaloons|shoppers\s*stop|marks\s*&?\s*spencer|garments|textiles|silks?|fashions?|apparels?|footwear|jewel(?:s|lers)?|electronics?|mobiles?|computers?|stationery|books?\s*store|hardware|stores?|mart|mall|retail)\b""",
    RegexOption.IGNORE_CASE
)
private val cinemaEventRegex = Regex(
    """\b(?:book\s*my\s*show\w*|big\s*tree\s*entertainment|ticketnew|orbgen|wonderla|imagica|cinepolis|pvr|inox|wknd|district\b|movies?|cinemas?|theatre|playo|hudle|turf|bowling|lounge)\b""",
    RegexOption.IGNORE_CASE
)
private val streamingGamingRegex = Regex(
    """\b(?:netflix|spotify|youtube|hotstar|jiohotstar|jiocinema|sonyliv|zee5|aha\s+video|crunchyroll|prime\s*video|apple\s*music|codashop|unipin|steam|playstation|xbox|nintendo|epic\s+games|riot\s+games|valorant)\b""",
    RegexOption.IGNORE_CASE
)
private val digitalAppBillRegex = Regex(
    """\b(?:google\s*play|googleplay|google\s*one|\bgoogle\b|adobe|apple\.com/bill|icloud|apple\s+services|microsoft|openai|chatgpt|github|cloudflare|aws|digitalocean|notion|servarica|hetzner|vultr|linode|namecheap|godaddy|hostinger|vercel|render|supabase|anthropic|claude|cursor|perplexity|elevenlabs|midjourney|netlify|urban\s*company|urbanclap)\b""",
    RegexOption.IGNORE_CASE
)
private val cardOrLoanBillRegex = Regex(
    """\b(?:cred\s+club|\bcred\b|dreamplug|cheq\b|sbi\s+cards?|axis\s+bank\s+limit|axis\s+ban\b|onecard|card\s+bill|bil\*bpay|bil\*inft|bharat\s*billpay|bbps|bajaj\s+finserv|home\s+credit|lazypay|simpl\b|\bemi\b|loan\s+repay\w*)\b""",
    RegexOption.IGNORE_CASE
)
private val utilityTelecomRegex = Regex(
    """\b(?:jio|jiofiber|airtel|vodafone|\bvi\b|bsnl|act\s*fibernet|hathway|excitel|tata\s+play|dishtv|sun\s+direct|kseb|bescom|msedcl|tangedco|tsspdcl|tata\s+power|adani\s+(?:electricity|gas)|bses|igl\b|mgl\b|electricity|water\s*bill|indane|bharat\s*gas|hp\s*gas|lpg|broadband|recharge|utility|nobroker|mygate|apnacomplex|house\s+rent|\brent\b|maintenance|insurance|\blic\b|hdfc\s+life|icici\s+prudential|max\s+life|star\s+health|niva\s+bupa|acko|policybazaar|zerodha|groww|upstox|kuvera|indmoney|mutual\s+fund|\bsip\b|income\s+tax|challan|\bgst\b|igst|cgst|sgst|late\s+fee|finance\s+charge|annual\s+fee|markup\s+fee|surcharge|forex)\b""",
    RegexOption.IGNORE_CASE
)
private val healthClinicRegex = Regex(
    """\b(?:transasia|hospital|clinic|beauty\s+clinic|medicals?|pharma(?:cy)?|medplus|medibuddy|phasorz|practo|tata\s*1mg|apollo|1mg|pharmeasy|truemeds|netmeds|diagnostics?|labs?|pathlabs?|metropolis|thyrocare|orange\s+health|pathology|dental|dentist|physio|aster|amrita|lakeshore|rajagiri|manipal\s+hosp\w*|narayana\s+health|fortis|max\s+health\w*|kims|cloudnine|health(?:ify)?|wellness|ayurveda|optical|gym|fitness|cult\.?fit|cure\.?fit|salon|barber|spa\b)\b""",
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
