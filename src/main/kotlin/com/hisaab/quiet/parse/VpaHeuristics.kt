package com.hisaab.quiet.parse

private val PERSONAL_VPA_HOST_SUFFIXES = listOf(
    "@okicici", "@okaxis", "@oksbi", "@okhdfcbank", "@ybl", "@ibl", "@axl",
)

val PERSON_BUSINESS_WORDS: Set<String> = setOf(
    "nation", "kitchen", "cafe", "restaurant", "dhaba", "foods", "food", "bakery", "sweets", "pizza",
    "biryani", "chai", "tea", "bar", "hotel", "mart", "store", "stores", "shop", "medical", "chemist",
    "pharmacy", "pharma", "clinic", "hospital", "salon", "studio", "fitness", "gym", "travels", "motors",
    "auto", "services", "service", "enterprises", "enterprise", "traders", "trader", "industries", "solutions",
    "technologies", "technology", "labs", "club", "centre", "center", "pvt", "ltd", "llp", "inc", "co",
    "corp", "bank", "finance", "insurance", "booth", "dairy", "fruits", "veg", "paneer", "bhandar", "general",
    "campus", "sector", "metro", "parking", "petrol", "fuel", "filling", "station", "haldiram", "kirana",
    "limited", "india", "digital", "pay", "entertainment", "logistics", "delivery", "plus",
    "subscription", "chatgpt", "grok", "help", "software", "private", "payouts",
    "hosteller", "lounge", "airport", "airlines", "travel", "retail", "express", "mobility",
)

private val PERSON_NAME_HONORIFICS = setOf(
    "mr", "mrs", "ms", "miss", "shri", "sri", "dr", "prof",
)

private fun vpaHostIsPersonal(vpa: String): Boolean {
    val lower = vpa.trim().lowercase()
    return PERSONAL_VPA_HOST_SUFFIXES.any { lower.endsWith(it) }
}

private fun vpaHostIsMerchantPsp(vpa: String): Boolean {
    val lower = vpa.trim().lowercase()
    if (lower.contains("@ptys") || lower.contains("@pty") || lower.contains("paytm")) return true
    if (lower.contains(".rzp") || lower.endsWith("@rzp")) return true
    if (SmsRules.regex("""@hdfcbank$""").matchesPart(lower) && !lower.endsWith("@okhdfcbank")) return true
    return false
}

fun vpaLooksLikePerson(vpa: String?): Boolean {
    if (vpa.isNullOrBlank()) return false
    if (vpaHostIsMerchantPsp(vpa)) return false
    if (!vpaHostIsPersonal(vpa)) return false
    val local = vpa.substringBefore('@').lowercase()
    if (vpaLocalPartIsOpaque(local)) return false
    if (local.length <= 2) return false
    if (local.all { it.isDigit() }) return true
    val merchantish = listOf(
        "pay", "store", "shop", "mart", "biz", "merchant", "pg", "bill", "recharge",
        "paytmqr", "bharatpe", "qr", "rzp", "ptys", "collect",
    )
    if (merchantish.any { local.contains(it) }) return false
    if (local.matches(SmsRules.regex("""^[a-z]+\d{1,4}$"""))) return true
    if (local.contains('.') && local.split('.').all { p -> p.length in 2..20 && p.all { c -> c.isLetter() } }) {
        return true
    }
    return local.matches(SmsRules.regex("""^[a-z]{3,15}$""")) && !local.contains("swiggy") &&
        !local.contains("zomato") && !local.contains("amazon")
}

private fun nameWordsWithoutHonorifics(raw: String): List<String> {
    val words = raw.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val dropHonorific = words.dropWhile { it.lowercase().trimEnd('.') in PERSON_NAME_HONORIFICS }
    return dropHonorific.ifEmpty { words }
}

fun counterpartyNameLooksLikePerson(raw: String): Boolean {
    val words = nameWordsWithoutHonorifics(raw)
    if (words.isEmpty() || words.size > 4) return false
    if (words.size < 2) return false
    if (!words.all { w -> w.all { c -> c.isLetter() } }) return false
    if (words.any { w -> w.lowercase().trimEnd('.') in PERSON_BUSINESS_WORDS }) return false
    if (words.count { it.length >= 2 } < 1) return false
    val longTokens = words.count { it.length >= 3 }
    if (longTokens < 1) return false
    if (words.any { it.length > 24 }) return false
    return true
}

fun vpaLocalPartIsOpaque(local: String): Boolean {
    val l = local.lowercase()
    if (l.length <= 1) return true
    if (l == "q") return true
    if (l.startsWith("paytmqr")) return true
    if (l.startsWith("bharatpe")) return true
    if (l.contains("rzp")) return true
    if (l.matches(SmsRules.regex("""^q\d+$"""))) return true
    if (l.matches(SmsRules.regex("""^\*\d+$"""))) return true
    if (l.length in 10..13 && l.all { it.isDigit() }) return false
    if (l.all { it.isDigit() || it == '*' }) return true
    return false
}

fun vpaLooksLikeOpaqueMerchant(vpa: String?): Boolean {
    if (vpa.isNullOrBlank()) return false
    val local = vpa.substringBefore('@')
    return vpaLocalPartIsOpaque(local) || vpaHostIsMerchantPsp(vpa)
}

fun isJunkOnlyMerchantLabel(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val t = raw.trim()
    if (t.equals("Q", ignoreCase = true)) return true
    if (t.equals("Shop", ignoreCase = true)) return true
    if (t.equals("NA", ignoreCase = true)) return true
    if (t.equals("At NA", ignoreCase = true)) return true
    return false
}

fun debitOnlyOpaqueIdentifier(
    merchantRaw: String?,
    counterpartyVpa: String?,
    counterpartyName: String?,
): Boolean {
    val name = rejectJunkMerchantName(counterpartyName?.trim())
    if (!name.isNullOrBlank() && counterpartyNameLooksLikePerson(name)) return false
    if (vpaLooksLikePerson(counterpartyVpa)) return false

    val cleaned = sanitizeMerchantRaw(merchantRaw)
    if (BrandTable.match(buildHaystack(cleaned, counterpartyVpa, name)) != null) {
        return false
    }

    if (isJunkOnlyMerchantLabel(merchantRaw)) return true
    if (vpaLooksLikeOpaqueMerchant(counterpartyVpa)) {
        if (cleaned.isNullOrBlank()) return true
        if (merchantRaw?.trim()?.equals(counterpartyVpa?.trim(), ignoreCase = true) == true) return true
        if (isJunkOnlyMerchantLabel(cleaned)) return true
    }
    return false
}
