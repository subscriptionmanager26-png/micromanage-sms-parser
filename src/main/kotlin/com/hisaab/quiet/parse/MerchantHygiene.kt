package com.hisaab.quiet.parse

private val JUNK_MERCHANT_PREFIXES = listOf(
    "your card",
    "your card ending",
    "your a/c",
    "a/c",
    "hdfc bank a/c",
)

private val JUNK_MERCHANT_EXACT = setOf("q", "shop", "na", "at na")

fun rejectJunkMerchantName(name: String?): String? {
    if (name.isNullOrBlank()) return null
    val trimmed = name.trim()
    val lower = trimmed.lowercase()
    if (lower in JUNK_MERCHANT_EXACT) return null
    if (JUNK_MERCHANT_PREFIXES.any { lower.startsWith(it) }) return null
    if (SmsRules.regex("""(?i)^a/c\s*\*""").matchesPart(trimmed)) return null
    return trimmed
}

fun sanitizeMerchantRaw(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    var s = raw.trim()
    s = s.replacePart(SmsRules.regex("""(?i)\bumrn:.*$"""), "").trim()
    s = s.replacePart(SmsRules.regex("""(?i)https?://\S+"""), " ")
    s = s.replacePart(SmsRules.regex("""(?i)\b\w+\.(com|in|io|co|net|org)(/\S*)?"""), " ")
    s = s.replacePart(SmsRules.regex("""(?i)\binf\S*"""), " ")
    s = s.replacePart(SmsRules.regex("""(?i)\bref\.?\s*(no\.?|#)?\s*:?\s*[\w-]+"""), " ")
    s = s.replacePart(SmsRules.regex("""(?i)\breference\s*(id|no\.?|number)?\s*[:#]?\s*[\w-]+"""), " ")
    s = s.trimStart('_')
    s = s.trimEnd('.', '_', ' ')
    s = s.replacePart(SmsRules.regex("""\s+"""), " ").trim()
    if (s.isBlank()) return null
    if (s.contains("http", ignoreCase = true)) return null
    if (isMostlyDigits(s)) return null
    if (looksLikeDate(s)) return null
    if (s.count { it.isLetter() } < 3) return null
    return rejectJunkMerchantName(s)
}

fun isMostlyDigits(s: String): Boolean {
    val letters = s.count { it.isLetter() }
    val digits = s.count { it.isDigit() }
    if (letters == 0 && digits > 0) return true
    val alnum = letters + digits
    return alnum > 0 && digits.toDouble() / alnum > 0.6
}

fun looksLikeDate(s: String): Boolean {
    val t = s.trim()
    return t.matches(SmsRules.regex("""\d{1,2}[/\-.]\d{1,2}[/\-.]\d{2,4}""")) ||
        t.matches(SmsRules.regex("""\d{4}[/\-.]\d{1,2}[/\-.]\d{1,2}""")) ||
        t.matches(SmsRules.regex("""\d{8}"""))
}

fun buildHaystack(merchantRaw: String?, vpa: String?, counterpartyName: String? = null): String =
    listOfNotNull(merchantRaw, vpa, counterpartyName)
        .joinToString(" ") { it.trim().lowercase() }
