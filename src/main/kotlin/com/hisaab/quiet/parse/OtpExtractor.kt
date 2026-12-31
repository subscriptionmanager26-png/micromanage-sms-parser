package com.hisaab.quiet.parse

data class OtpExtraction(val code: String, val sourceLabel: String)

/** Pure OTP / verification-code extraction from SMS bodies. */
object OtpExtractor {
    private val keywordPresence = Regex(
        """(?i)(?:\botp\b|one[-\s]?time[-\s]?password|verification\s+code|login\s+code|""" +
            """security\s+code|passcode|\bpin\b|delivery\s+code|ओटीपी|(?:\bcode\s+is\b|\bcode:))""",
    )

    private val strongPatterns = listOf(
        Regex("""(?i)(?:verification\s+)?otp\s+is\s+(\d{4,8})\b"""),
        Regex(
            """(?i)(?:one[-\s]?time[-\s]?password(?:\s*\(\s*otp\s*\))?|\botp)\s+for\s+.{1,80}?\s+is\s+(\d{4,8})\b""",
        ),
        Regex("""(?i)\b(?:login\s+)?otp:\s*(\d{4,8})\b"""),
        Regex("""(?i)\busing\s+otp\s+(\d{4,8})\b"""),
        Regex("""(?i)\b(\d{4,8})\s+is\s+your\s+(?:otp|one[-\s]?time[-\s]?password)\b"""),
        Regex("""(?i)\b(\d{4,8})\s+is\s+one[-\s]?time[-\s]?password\b"""),
        Regex("""(?i)\b(\d{4,8})\s+is\s+your\b.*?\b(?:otp|passcode|verification\s+code|login\s+code)\b"""),
        Regex("""(?i)(?:login|verification|security|delivery)\s+code\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)(?:secure\s+)?delivery\s+code\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)\b(\d{4,8})\s+is\s+your\s+.+?\s+login\s+code\b"""),
        Regex("""(?i)\botp\s+for\s+.+?\s+login\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)\bcode\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)\bcode:\s*(\d{4,8})\b"""),
        Regex("""(?i)\bpasscode\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)\bpin\s+is\s+(\d{4,8})\b"""),
        Regex("""(?i)ओटीपी\s*[:\s]?\s*(\d{4,8})\b"""),
        Regex("""(?i)\b(\d{4,8})\s+ओटीपी\b"""),
        Regex("""(?i)\botp\s+to\s+[a-z].{0,160}?\bis\s+(\d{4,8})\b"""),
        Regex("""(?i)\b(\d{4,8})\s+is\s+your\s+otp\s+to\s+pay\b"""),
    )

    /** Bill / due / recharge reminders: digit runs in them (IDs, amounts) are never codes. */
    fun isBillOrDueReminder(body: String): Boolean = billOrDueReminder.matchesPart(body)

    private val billOrDueReminder = Regex(
        """(?i)(?:\bbill of (?:rs|inr)|\bis due (?:on|by|today|tomorrow|for)|""" +
            """\bdue for (?:payment|debit)|\bpostpaid bill|\belectricity bill|""" +
            """\boutstanding bill|\b(?:recharge|usage alert).*\bexpir|\bmin(?:imum)?\.?\s*(?:amount\s+)?due\b|""" +
            """\bbill (?:is\s+)?(?:due|overdue)|\bto avoid (?:disconnection|penalty))""",
    )

    private val withoutOtp = Regex("""(?i)without\s+(?:pin/)?otp""")

    private val dateTimePattern = Regex(
        """\d{4}-\d{2}-\d{2}(?::\d{2}:\d{2}(?::\d{2})?)?|\d{1,2}[/-]\d{1,2}[/-]\d{4}|\d{4}[/-]\d{2}[/-]\d{2}""",
    )

    private val proximityKeywords = Regex(
        """(?i)(?:\botp\b|one[-\s]?time[-\s]?password|verification\s+code|login\s+code|""" +
            """security\s+code|passcode|\bpin\b|is\s+your|code\s+is|code:|delivery\s+code|ओटीपी)""",
    )

    private val digitNearKeyword = Regex("""\b(\d{4,8})\b""")
    private val alphaNearKeyword = Regex("""\b([A-Za-z0-9]{6,8})\b""")

    fun extract(body: String, sender: String = ""): OtpExtraction? {
        if (body.isBlank()) return null
        val code = extractCode(body) ?: return null
        val label = resolveLabel(body, sender)
        return OtpExtraction(code, label)
    }

    private class LastCode(var body: String? = null, var code: String? = null)
    private val lastCode = ThreadLocal.withInitial { LastCode() }

    fun extractCode(body: String): String? {
        val last = lastCode.get()
        if (last.body === body) return last.code
        val code = findCode(body)
        last.body = body
        last.code = code
        return code
    }

    private fun findCode(body: String): String? {
        if (body.contains("without", ignoreCase = true) && withoutOtp.matchesPart(body)) return null
        if (!keywordPresence.matchesPart(body)) return null

        for (pattern in strongPatterns) {
            val match = pattern.findPart(body) ?: continue
            val group = match.groups[1] ?: continue
            val code = match.groupValues[1]
            if (!isExcluded(body, code, group.range.first)) return code
        }

        if (billOrDueReminder.matchesPart(body)) return null

        val keywordRanges = proximityKeywords.findAll(body).map { it.range }.toList()
        if (keywordRanges.isEmpty()) return null

        val digitCandidates = digitNearKeyword.findAll(body)
            .mapNotNull { m ->
                val code = m.groupValues[1]
                if (!isNearKeyword(m.range.first, m.range.last, keywordRanges)) return@mapNotNull null
                if (isExcluded(body, code, m.range.first)) return@mapNotNull null
                ProximityCandidate(code, m.range.first, digitScore(code, m.range.first, keywordRanges))
            }
            .sortedWith(compareByDescending<ProximityCandidate> { it.score }.thenBy { it.start })

        digitCandidates.firstOrNull()?.code?.let { return it }

        val alphaCandidates = alphaNearKeyword.findAll(body)
            .mapNotNull { m ->
                val code = m.groupValues[1]
                if (!isAlphanumericOtp(code)) return@mapNotNull null
                if (!isNearKeyword(m.range.first, m.range.last, keywordRanges)) return@mapNotNull null
                if (isExcluded(body, code, m.range.first)) return@mapNotNull null
                ProximityCandidate(code, m.range.first, digitScore(code, m.range.first, keywordRanges))
            }
            .sortedWith(compareByDescending<ProximityCandidate> { it.score }.thenBy { it.start })

        return alphaCandidates.firstOrNull()?.code
    }

    fun resolveLabel(body: String, sender: String): String {
        bodyBrand(body)?.let { return it }
        senderKeyLabel(sender)?.let { return it }
        return "SMS"
    }

    fun formatTitleGrouped(code: String): String {
        val grouped = if (code.length <= 4) code else code.chunked(3).joinToString(" ")
        return "OTP $grouped"
    }

    private data class ProximityCandidate(val code: String, val start: Int, val score: Int)

    private fun digitScore(code: String, start: Int, keywords: List<IntRange>): Int {
        val end = start + code.length - 1
        val dist = keywords.minOf { kw ->
            minOf(kotlin.math.abs(start - kw.last), kotlin.math.abs(end - kw.first))
        }
        return 1000 - dist + code.length
    }

    private fun isNearKeyword(start: Int, end: Int, keywords: List<IntRange>): Boolean {
        val maxGap = 48
        return keywords.any { kw ->
            val gap = when {
                end < kw.first -> kw.first - end
                start > kw.last -> start - kw.last
                else -> 0
            }
            gap <= maxGap
        }
    }

    private fun isAlphanumericOtp(code: String): Boolean {
        if (code.length !in 6..8) return false
        val hasLetter = code.any { it.isLetter() }
        val hasDigit = code.any { it.isDigit() }
        return hasLetter && hasDigit && code.all { it.isLetterOrDigit() }
    }

    fun isExcluded(body: String, code: String, start: Int): Boolean {
        val end = start + code.length
        val before = body.substring(0, start)
        val after = body.substring(end.coerceAtMost(body.length))

        if (overlapsDateTime(body, start, end)) return true
        if (isEmbeddedInPhoneNumber(body, start, end)) return true
        if (code.length == 4 && start > 0 && body[start - 1] == 'x') return true

        if (after.startsWith(".") && after.getOrNull(1)?.isDigit() == true) return true
        if (before.endsWith(".") && start >= 2 && body[start - 2].isDigit()) return true
        if (start > 0 && body[start - 1] == ',') return true
        if (end < body.length && body[end] == ',') return true

        val tail = before.takeLast(48)
        if (SmsRules.regex("""(?i)(?:Rs\.?|INR|₹)\s*[\d,.\s]*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)(?:txn|transaction)\s+of\s+(?:INR|Rs\.?|₹)\s*[\d,.\s]*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)(?:ending|card|credit\s+card|debit\s+card)\s+\w*\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)(?:xx|x\*?)\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)(?:a/c|ac|account)\s*[*#]?\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)valid\s+(?:till|until|for)\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)expire(?:s|d)?\s+(?:at|on)\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)\bref\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""(?i)#\s*$""").matchesPart(tail) && code.length == 4) return false
        if (SmsRules.regex("""(?i)#\s*$""").matchesPart(tail)) {
            // trailing hashtag duplicate of OTP — still valid if also near keyword at front; prefer earlier match
        }

        if (SmsRules.regex("""(?i)\d{1,2}:\d{2}\s*$""").matchesPart(tail)) return true
        if (SmsRules.regex("""\d{10,}$""").matchesPart(tail)) return true

        return false
    }

    private fun overlapsDateTime(body: String, start: Int, end: Int): Boolean {
        val year = codeYearIfAny(body, start, end)
        if (year != null) {
            val after = body.substring(end, minOf(body.length, end + 14))
            if (SmsRules.regex("""^[-/]\d{2}-\d{2}""").matchesPart(after)) return true
            if (SmsRules.regex("""^[-/]\d{2}-\d{2}:""").matchesPart(after)) return true
        }
        return dateTimePattern.findAll(body).any { dr ->
            dr.range.first < end && dr.range.last >= start
        }
    }

    private fun codeYearIfAny(body: String, start: Int, end: Int): Int? {
        if (end - start != 4) return null
        val n = body.substring(start, end).toIntOrNull() ?: return null
        return if (n in 1990..2099) n else null
    }

    private fun isEmbeddedInPhoneNumber(body: String, start: Int, end: Int): Boolean {
        var s = start
        while (s > 0 && body[s - 1].isDigit()) s--
        var e = end
        while (e < body.length && body[e].isDigit()) e++
        return e - s >= 10
    }

    private val bodyBrands = listOf(
        "Amazon" to Regex("""(?i)amazon"""),
        "Zerodha" to Regex("""(?i)zerodha"""),
        "Kite" to Regex("""(?i)\bkite\b"""),
        "BookMyShow" to Regex("""(?i)bookmyshow"""),
        "Milkbasket" to Regex("""(?i)milkbasket"""),
        "District" to Regex("""(?i)\bdistrict\b"""),
        "Blue Dart" to Regex("""(?i)blue\s+dart"""),
        "Dotpe" to Regex("""(?i)dotpe"""),
        "VIJAY SALES" to Regex("""(?i)vijay\s+sales"""),
        "Swiggy" to Regex("""(?i)swiggy"""),
        "Google Play" to Regex("""(?i)google\s*play"""),
        "HDFC Bank" to Regex("""(?i)hdfc\s+bank"""),
        "ICICI Bank" to Regex("""(?i)icici\s+bank"""),
        "Axis Bank" to Regex("""(?i)axis\s+bank"""),
        "SBI" to Regex("""(?i)\bsbi\b"""),
    )

    private val senderKeyMap = mapOf(
        "HDFCBK" to "HDFC Bank",
        "HDFCBN" to "HDFC Bank",
        "ICICIB" to "ICICI Bank",
        "ICICIT" to "ICICI Bank",
        "AXISBK" to "Axis Bank",
        "SBIBNK" to "SBI",
        "KITEZO" to "Zerodha",
        "ZERODH" to "Zerodha",
        "BKMYSP" to "BookMyShow",
        "AMAZON" to "Amazon",
        "BLUDRT" to "Blue Dart",
    )

    private fun bodyBrand(body: String): String? {
        val hits = bodyBrands.mapNotNull { (name, rx) ->
            rx.findPart(body)?.let { name to it.range.first }
        }
        if (hits.isEmpty()) return null
        if (SmsRules.contains("""(?i)towards\s+.+?\s+using\s+.+bank""", body)) {
            hits.filter { !it.first.contains("Bank", ignoreCase = true) }
                .maxByOrNull { it.second }
                ?.first
                ?.let { return it }
        }
        if (SmsRules.contains("""(?i)(?:on|from)\s+.+bank|bank\s+card""", body)) {
            hits.filter { it.first.contains("Bank", ignoreCase = true) }
                .maxByOrNull { it.second }
                ?.first
                ?.let { return it }
        }
        return hits.maxByOrNull { it.second }?.first
    }

    private fun senderKeyLabel(sender: String): String? {
        val key = SmsRules.regex("""(?i)^[a-z]{2}-([^-]+)""").findPart(sender.trim())?.groupValues?.get(1)?.uppercase()
            ?: return titleCaseSender(sender)
        senderKeyMap[key]?.let { return it }
        return titleCaseKey(key)
    }

    private fun titleCaseKey(key: String): String {
        val spaced = key.replacePart(SmsRules.regex("""([a-z])([A-Z])"""), "$1 $2")
            .replace('_', ' ')
            .replace('-', ' ')
        return spaced.split(SmsRules.regex("""\s+"""))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { part -> part.lowercase().replaceFirstChar { c -> c.titlecase() } }
    }

    private fun titleCaseSender(sender: String): String? {
        if (sender.isBlank()) return null
        val digitsOnly = sender.all { it.isDigit() || it == '+' }
        if (digitsOnly) return null
        return titleCaseKey(sender.take(24))
    }
}