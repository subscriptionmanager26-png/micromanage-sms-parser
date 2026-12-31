package com.hisaab.quiet.sms

import com.hisaab.quiet.parse.replacePart
import com.hisaab.quiet.parse.matchesPart
import com.hisaab.quiet.parse.SmsRules
import com.hisaab.quiet.parse.Classifier
import com.hisaab.quiet.parse.OtpExtractor
import com.hisaab.quiet.parse.ParseHelpers
import com.hisaab.quiet.parse.SmsClassifier
import java.util.Locale

/** Human-readable conversation titles from DLT headers and message bodies. */
object SenderDirectory {
    private val phone = Regex("^\\+?\\d{10,15}$")
    private val shortNumeric = Regex("^\\+?\\d{4,8}$")

    private val bodyBrands = listOf(
        "Airtel" to Regex("(?i)\\bairtel\\b"),
        "Swiggy" to Regex("(?i)\\bswiggy\\b"),
        "Zomato" to Regex("(?i)\\bzomato\\b"),
        "Amazon" to Regex("(?i)\\bamazon\\b"),
        "Nykaa" to Regex("(?i)\\bnykaa\\b"),
        "Myntra" to Regex("(?i)\\bmyntra\\b"),
        "Flipkart" to Regex("(?i)\\bflipkart\\b"),
        "IndiGo" to Regex("(?i)\\bindigo\\b"),
        "BookMyShow" to Regex("(?i)\\bbookmyshow\\b"),
        "Google" to Regex("(?i)\\bgoogle\\b"),
        "Hyundai" to Regex("(?i)\\bhyundai\\b"),
        "Guess" to Regex("(?i)\\bguess\\b"),
        "Da Milano" to Regex("(?i)\\bda\\s+milano\\b"),
        "SBI Card" to Regex("(?i)\\bsbi\\s+card\\b"),
    )

    /**
     * The name to show for a sender. The sender's own header decides it (a saved contact, our curated
     * names, the brand the header spells, then its registered DLT name); words in a message body come
     * last, because a bank's SMS often names another company ("credited to your ICICI card").
     * [bodies]: a few recent messages from this sender, newest first, to read the brand's spelling.
     */
    fun title(
        sender: String,
        body: String,
        contacts: Map<String, String>,
        institution: String? = null,
        bodies: List<String> = listOf(body),
    ): String {
        val trimmed = sender.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length >= 10) {
            contacts[digits.takeLast(10)]?.let { return it }
        }
        val key = SmsClassifier.senderKey(trimmed)
        SenderNames.curatedName(key)?.let { return it }
        brandPrefixes.entries.firstOrNull { key.uppercase(Locale.ENGLISH).startsWith(it.key) }?.let { return it.value }
        ParseHelpers.institutionFor(key)?.let { return it }
        brandFromKey(key, bodies)?.let { return it }
        DltPrincipalEntities.principalName(key)?.let { return prettyLegalName(it) }
        if (OtpExtractor.extractCode(body) != null || Classifier.isOtp(body)) {
            OtpExtractor.resolveLabel(body, sender).takeIf { it != "SMS" }?.let { return it }
        }
        institution?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        bodyBrands.firstOrNull { it.second.matchesPart(body) }?.first?.let { return it }
        SenderNames.signatureFromBody(body)?.let { return it }
        if (shortNumeric.matches(trimmed) || trimmed.all { it.isDigit() } && trimmed.length in 4..8) {
            SenderNames.titleForNumericShortCode(trimmed, body)?.let { return it }
        }
        if (phone.matches(trimmed)) return trimmed
        if (key.length in 3..8 && key.all { it.isLetter() }) {
            return brandFromBody(body) ?: labelForUnknownKey(key)
        }
        return trimmed.take(32)
    }

    /**
     * The brand a header spells, as the sender's own messages write it: AJIOIN → "AJIO", VISTAR →
     * "Vistara", COINDC → "CoinDCX". The longest prefix of the header (4+ letters, or a whole 3-letter
     * word like "MPL") that starts a word in the bodies; the commonest spelling wins.
     */
    fun brandFromKey(key: String, bodies: List<String>): String? {
        val k = key.uppercase(Locale.ENGLISH)
        if (k.length < 3 || !k.all { it.isLetter() }) return null
        val text = bodies.take(30)
        // Pure on (key, these bodies); a rebuild re-asks for every sender, so remember the answer.
        val memoKey = "$k\u0000${text.size}\u0000${text.hashCode()}"
        brandMemo[memoKey]?.let { return it.takeIf { it !== NO_BRAND } }
        if (brandMemo.size >= BRAND_MEMO_LIMIT) brandMemo.clear()
        return brandFromKeyUncached(k, text).also { brandMemo[memoKey] = it ?: NO_BRAND }
    }

    private const val BRAND_MEMO_LIMIT = 8_192
    private val NO_BRAND = String(charArrayOf('\u0000'))
    private val brandMemo = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun clearMemo() = brandMemo.clear()

    private fun brandFromKeyUncached(k: String, text: List<String>): String? {
        // Only reject ASCII misses. Unicode case folding still uses the original regex.
        val ascii = k.all { it in 'A'..'Z' || it in '0'..'9' } && text.all { body -> body.all(::caseless) }
        for (len in k.length downTo 3) {
            val prefix = k.take(len)
            if (ascii && text.none { it.contains(prefix, ignoreCase = true) }) continue
            val words = HashMap<String, Int>()
            // Not inside a link or address ("bludrt.in/x", "info@ajio"): only words in the sentence.
            if (ascii) {
                text.forEach { b -> asciiWordsWithPrefix(b, prefix) { w -> words.merge(w, 1, Int::plus) } }
            } else {
                val re = Regex("(?i)(?<![A-Za-z0-9./@:_-])(" + Regex.escape(prefix) + "[A-Za-z]{0,6})(?![A-Za-z0-9]|\\.[A-Za-z]|/)")
                text.forEach { b -> re.findAll(b).forEach { m -> words.merge(m.groupValues[1], 1, Int::plus) } }
            }
            val candidates = words.filterKeys { w ->
                w.lowercase(Locale.ENGLISH) !in commonWords &&
                    (if (len == 3) w.length == 3 && w.uppercase() == w else true) &&
                    (len >= 5 || w.length == len) // short prefixes must be the whole word (CRED, not Credit)
            }
            if (candidates.isEmpty()) continue
            // A brand is written the same way across messages; a stray word ("Jiomart" once) loses.
            val best = candidates.maxByOrNull { it.value } ?: continue
            if (best.value < 2 && text.size > 1) continue
            val w = best.key
            if (w.length <= 3 && len == 3 && k.length > 4 && w.equals(prefix, true).not()) continue
            return when {
                w.all { it.isLowerCase() } -> w.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
                w.all { it.isUpperCase() } && w.length > 5 -> w.lowercase().replaceFirstChar { it.titlecase(Locale.ENGLISH) }
                else -> w
            }
        }
        return spelledWithDroppedLetters(k, text)
    }

    /**
     * Headers often drop letters from the brand (CHAYOS for "Chaayos"): a word the messages use at least twice
     * (or in the only message) that starts with the header's first three letters, holds all its letters in
     * order, and is at most three letters longer.
     */
    private fun spelledWithDroppedLetters(k: String, text: List<String>): String? {
        if (k.length < 5 || !k.all { it in 'A'..'Z' }) return null
        val words = HashMap<String, Int>()
        for (b in text) for (m in wordRun.findAll(b)) {
            val w = m.value
            if (w.length < k.length || w.length > k.length + 3 || !w.startsWith(k.take(3), ignoreCase = true)) continue
            if (w.lowercase(Locale.ENGLISH) in commonWords) continue
            val up = w.uppercase(Locale.ENGLISH)
            var at = 0
            if (k.all { ch -> up.indexOf(ch, at).also { at = it + 1 } >= 0 }) words.merge(w, 1, Int::plus)
        }
        val best = words.maxByOrNull { it.value } ?: return null
        if (best.value < 2 && text.size > 1) return null
        val w = best.key
        return if (w.all { it.isLowerCase() } || w.all { it.isUpperCase() }) w.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) } else w
    }

    /** A plain word: not part of a link, handle or address. */
    private val wordRun = Regex("""(?<![A-Za-z0-9./@:_-])[A-Za-z]+(?![A-Za-z0-9]|\.[A-Za-z]|/)""")

    /**
     * ASCII, or a character with no case mapping at all (₹, Indic scripts, general punctuation, variation selectors,
     * emoji halves), so a case-insensitive regex treats it exactly as [asciiWordsWithPrefix] does. Latin letters
     * such as ß, ſ or the Kelvin sign fold to ASCII letters under ICU and keep the regex.
     */
    private fun caseless(c: Char): Boolean = c.code < 128 || c == '₹' || c.code in 0x0900..0x0DFF ||
        c.code in 0x2000..0x206F || c.code in 0xFE00..0xFE0F || c.isSurrogate()

    private fun isAsciiLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z'
    private fun isAsciiAlnum(c: Char) = isAsciiLetter(c) || c in '0'..'9'

    /**
     * The words the brand regex above finds, for ASCII text and a [prefix] of letters and digits, without compiling
     * a regex (each compiled pattern holds native memory on Android until a GC). The regex can only match a whole
     * run of letters and digits: one not preceded by a letter, digit or one of ./@:_- and not followed by "/" or
     * "." plus a letter. The run must start with [prefix] (any case) and continue with at most 6 letters.
     */
    fun asciiWordsWithPrefix(body: String, prefix: String, found: (String) -> Unit) {
        var i = 0
        val n = body.length
        while (i < n) {
            if (!isAsciiAlnum(body[i])) { i++; continue }
            var j = i
            while (j < n && isAsciiAlnum(body[j])) j++
            val before = if (i > 0) body[i - 1] else ' '
            val after = if (j < n) body[j] else ' '
            val startOk = before !in "./@:_-"
            val endOk = !(after == '/' || (after == '.' && j + 1 < n && isAsciiLetter(body[j + 1])))
            if (startOk && endOk && j - i in prefix.length..prefix.length + 6 &&
                body.regionMatches(i, prefix, 0, prefix.length, ignoreCase = true) &&
                (i + prefix.length until j).all { isAsciiLetter(body[it]) }
            ) {
                found(body.substring(i, j))
            }
            i = j
        }
    }

    /** Families of headers that are one brand (JIONET, JIOSVC, JIOVOC… are all Jio). */
    private val brandPrefixes = linkedMapOf("JIOFIB" to "JioFiber", "JIOFBR" to "JioFiber", "JIO" to "Jio", "AIRTEL" to "Airtel")

    /** Words a body uses that are never a brand. */
    private val commonWords = setOf(
        "credit", "credited", "debit", "debited", "account", "payment", "payments", "order", "orders", "delivery", "delivered",
        "dear", "customer", "card", "cards", "bank", "thank", "thanks", "your", "please", "service", "services", "update",
        "booking", "offer", "offers", "amount", "balance", "online", "mobile", "number", "transaction", "request", "status",
        "member", "welcome", "hello", "click", "download", "install", "verify", "verification", "notice", "alert", "reminder",
        "policy", "premium", "renewal", "recharge", "refund", "statement", "summary", "insurance", "invest", "investment",
    )

    private val legalSuffix = Regex(
        "(?i)[\\s,.]+(?:private\\s+limited|pvt\\.?\\s*ltd\\.?|limited|ltd\\.?|llp|inc\\.?|co\\.?|corporation|corp\\.?)\\s*$",
    )

    /**
     * The registered business behind a sender code, as the DLT header list names it
     * ("MYTNEU" → "Tata Digital Private Limited"), in readable case. Null when the list doesn't have it.
     */
    fun registeredEntity(senderKey: String): String? =
        DltPrincipalEntities.principalName(senderKey)?.let(::readableCase)?.takeIf { it.isNotBlank() }

    private val commonShortWords = setOf("BIG", "NEW", "ONE", "TWO", "TOP", "SKY", "SUN", "RED", "BAY", "CAR", "PAY", "BOX", "OLD", "DAY", "WAY", "KEY", "OUR", "AIR", "OIL", "GAS", "TEA", "MY", "GO", "ON", "IN", "AT", "TO", "BY", "AN", "A")
    private val smallWords = setOf("and", "of", "the", "for", "a", "an", "at", "by", "in", "on", "to")

    /** "BIG TREE ENTERTAINMENT PRIVATE LIMITED" → "Big Tree Entertainment Private Limited"; acronyms stay ("HDFC Bank Limited"). */
    fun readableCase(name: String): String {
        val n = name.trim().replacePart(SmsRules.regex("\\s+"), " ")
        if (n.any { it.isLowerCase() } && n.any { it.isUpperCase() }) return n
        return n.split(" ").mapIndexed { i, w ->
            val upper = w.uppercase(Locale.ENGLISH)
            when {
                i > 0 && w.lowercase(Locale.ENGLISH) in smallWords -> w.lowercase(Locale.ENGLISH)
                upper == "PVT" || upper == "LTD" || upper == "CO" -> upper.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) } + ""
                w.contains('&') || w.any { it.isDigit() } -> upper
                w.all { it.isLetter() } && upper !in commonShortWords && (w.length <= 3 || w.none { it.uppercaseChar() in "AEIOUY" }) -> upper
                else -> w.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
            }
        }.joinToString(" ")
    }

    private val genericTail = Regex("(?i)\\s+(?:software|technologies|technology|solutions|services|communications|infocomm|tech)$")

    /** "BLUE DART EXPRESS LIMITED" → "Blue Dart Express"; short acronyms stay upper case ("BSE", "RBL Bank"). */
    fun prettyLegalName(name: String): String {
        var n = name.trim()
        repeat(3) { n = n.replacePart(legalSuffix, "").trim() }
        repeat(2) { n = n.replacePart(genericTail, "").trim() }
        n = n.replacePart(SmsRules.regex("(?i)\\s*\\(india\\)"), "").trim()
        if (n.any { it.isLowerCase() } && n.any { it.isUpperCase() }) return n
        return n.split(SmsRules.regex("\\s+")).joinToString(" ") { w ->
            // Acronyms (HDFC, NSDL, BSE, L&T) stay in capitals; words (BLUE, DART, AND) don't.
            if (w.lowercase() in setOf("and", "of", "the", "for")) w.lowercase()
            else if (w.contains('&')) w.uppercase()
            else if (w.all { it.isLetter() } && w.uppercase() == w && (w.length <= 3 || w.none { it in "AEOU" })) w
            else w.lowercase().replaceFirstChar { it.titlecase(Locale.ENGLISH) }
        }
    }

    private fun brandFromBody(body: String): String? {
        val line = body.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (line.length in 3..40 && !line.contains("rs", ignoreCase = true) && !line.contains("₹")) {
            val words = line.split(SmsRules.regex("\\s+")).take(3)
            if (words.size <= 3 && words.all { it.length <= 20 }) {
                return words.joinToString(" ") { w ->
                    w.lowercase().replaceFirstChar { c -> c.titlecase(Locale.ENGLISH) }
                }
            }
        }
        return null
    }

    private fun labelForUnknownKey(key: String): String {
        val upper = key.uppercase()
        if (upper.length <= 4) return upper
        return upper.lowercase().replaceFirstChar { c -> c.titlecase(Locale.ENGLISH) }
    }

    fun isMarketingInbox(sender: String, body: String): Boolean {
        if (Classifier.isPromotional(sender, body)) return true
        return marketingBody.any { it.matchesPart(body) }
    }

    private val marketingBody = listOf(
        Regex("(?i)power\\s+cash"),
        Regex("(?i)credited to your .{0,48} wallet"),
        Regex("(?i)wallet\\s+balance"),
        Regex("(?i)will be invalid tomorrow"),
        Regex("(?i)insurance is about to expire"),
        Regex("(?i)pre-?approved"),
        Regex("(?i)loan.{0,60}(instantly|approved|eligible)"),
        Regex("(?i)gift\\s+card"),
        Regex("(?i)complimentary add-?on"),
        Regex("(?i)tried calling you"),
        Regex("(?i)call back once"),
        Regex("(?i)\\bmediclaim\\b[^\\n]{0,40}\\bjust\\s+rs|\\bhealth\\s+cover\\s+at\\s+just\\b"),
        Regex("(?i)\\bbhk\\b[^\\n]{0,120}\\b(?:cr|onwards)\\b|\\bnewly\\s+added\\b[^\\n]{0,20}\\bbhk\\b"),
        Regex("(?i)\\bapproved\\s+for\\b[^\\n]{0,40}\\bcredit\\s+card\\b"),
        Regex("(?i)\\bsell\\s+your\\s+car\\b"),
        Regex("(?i)\\breward\\s+points\\s+worth\\b[^\\n]{0,60}\\brewardz\\b"),
        Regex("(?i)\\bbegin\\s+investing\\b|\\bget\\s+interest\\s+rate\\s+up\\s+to\\b"),
    )
}