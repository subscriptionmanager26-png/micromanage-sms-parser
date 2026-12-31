package com.hisaab.quiet.parse

import com.hisaab.quiet.sms.DltPrincipalEntities
import com.hisaab.quiet.parse.Money
import com.hisaab.quiet.parse.AccountType
import com.hisaab.quiet.parse.ParsedSms
import com.hisaab.quiet.parse.Cadence
import com.hisaab.quiet.parse.Direction
import com.hisaab.quiet.parse.TxnMode
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

data class ForeignSpend(
    val currency: String,
    /** Amount in that currency's minor units (e.g. USD 29.50 → 2950). */
    val amountMinor: Long,
    /** INR paise from [FOREIGN_RATES] — approximate only; actual billing rate may differ. */
    val estimatedPaise: Long,
)

object ParseHelpers {
    /** Rough FX for INR estimate when SMS quotes foreign currency; not the card issuer's rate. */
    val FOREIGN_RATES = mapOf(
        "USD" to 88.0,
        "EUR" to 95.0,
        "GBP" to 112.0,
        "AED" to 24.0,
        "SGD" to 66.0,
    )
    private val FOREIGN_SPEND = Regex(
        "(?i)\\b(USD|EUR|GBP|AED|SGD)\\.?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?|\\.\\d{1,2})" +
            "|(?i)(?:txn\\s+amt:|amt:)\\s*(USD|EUR|GBP|AED|SGD)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )

    val AMOUNT = SmsRules.regex("(?i)(?:rs\\.?|inr\\.?|₹)\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?|\\.\\d{1,2})")
    private val TXN_AMT_INR = Regex("(?i)txn\\s+amt:\\s*INR\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    /** "500 INR", on one line: in "Card no. XX1234\nINR 384" the number before INR is the card's. */
    private val AMOUNT_BEFORE_INR = Regex("(?i)(?<![A-Za-z*\\d,.])(\\d[\\d,]*(?:\\.\\d{1,2})?)[ \\t]+INR\\b(?!\\s*\\d)")
    private val BARE_AMOUNT = Regex(
        "(?i)(?:debited|credited)\\s+(?:by|for|with)\\s+([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val DEBITED_BY = Regex("(?i)\\bdebited\\s+by\\s+([\\d,]+(?:\\.\\d{1,2})?)")
    private val SENT_RECEIVED_AMOUNT = Regex(
        "(?i)^(?:sent|received)\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val RS_AT_START = Regex("(?i)^rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    private val USED_RS = Regex("(?i)Used Rs\\.?([\\d,]+(?:\\.\\d{1,2})?)")
    private val MONEY_TRANSFER = Regex("(?i)Money Transfer:Rs\\.?([\\d,]+(?:\\.\\d{1,2})?)")
    private val SPENT_VIA_CARD = Regex("(?i)spent Rs\\.?([\\d,]+(?:\\.\\d{1,2})?)\\s+via")
    private val LEADING_AMOUNT = Regex("(?i)^([\\d,]+(?:\\.\\d{1,2})?)\\s+transferred")
    private val HAS_BEEN_ACTION_LEAD = Regex(
        "(?i)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+has been\\s+(?:deducted|debited|credited|received)",
    )
    private val CONTRIBUTION_OF = Regex(
        "(?i)contribution\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )

    private val REF_PATTERN = Regex(
        "(?i)(?:UPI\\s+ref(?:erence)?\\.?\\s*no\\.?|Ref\\.?\\s*(?:No\\.?|no)?|txn\\s*id|UTR)[:\\s#]*(\\w{8,22})",
    )
    private val UPI_SLASH_REF = Regex("(?i)UPI/P2A/(\\d{10,16})/")
    private val UPI_BY_REF = Regex("(?i)\\bby\\s+UPI\\s+(\\d{10,16})")

    private val VPA_PATTERN = Regex("""(?i)(?:VPA[:\s]+|from\s+VPA\s+)([a-z0-9._-]+@[a-z0-9]+)""")
    private val AT_VPA = Regex("""(?i)\nAt\s+([a-z0-9._-]+@[a-z0-9]+)\s""")

    private val INSTITUTION_BY_KEY = mapOf(
        "HDFCBK" to "HDFC Bank",
        "HDFCBN" to "HDFC Bank",
        "ICICIB" to "ICICI Bank",
        "ICICIT" to "ICICI Bank",
        "ICICIBANK" to "ICICI Bank",
        "SBIBNK" to "SBI",
        "SBYONO" to "SBI",
        "SBIINB" to "SBI",
        "CBSSBI" to "SBI",
        "ATMSBI" to "SBI",
        "SBIRWZ" to "SBI",
        "SBGMBS" to "SBI",
        "SBIUPI" to "SBI",
        "SBIPSG" to "SBI",
        "SBICRD" to "SBI",
        "SBIMFD" to "SBI",
        "AIRBNK" to "Airtel Payments Bank",
        "AXISBK" to "Axis Bank",
        "KOTAKB" to "Kotak Mahindra Bank",
        "IDFCFB" to "IDFC First Bank",
        "IDFCFBK" to "IDFC First Bank",
        "YESBNK" to "Yes Bank",
        "AUBANK" to "AU Small Finance Bank",
        "FEDBNK" to "Federal Bank",
        "FEDERAL" to "Federal Bank",
        "INDBNK" to "IndusInd Bank",
        "INDUSB" to "IndusInd Bank",
        "PNBMBK" to "PNB",
        "PNBSMS" to "PNB",
        "BOBTXN" to "Bank of Baroda",
        "BOBSMS" to "Bank of Baroda",
        "CANBNK" to "Canara Bank",
        "PAYTMB" to "Paytm Payments Bank",
    )

    fun institutionFor(senderKey: String): String? {
        val key = senderKey.uppercase(Locale.ENGLISH)
        INSTITUTION_BY_KEY[key]?.let { return it }
        return INSTITUTION_BY_KEY.entries.firstOrNull { key.contains(it.key) }?.value
    }

    /** The bank's display name from the sender header alone (our table, else the registered DLT entity). */
    fun institutionFromSender(sender: String): String? {
        val key = SmsClassifier.senderKey(sender)
        institutionFor(key)?.let { return it }
        val legal = DltPrincipalEntities.principalName(key) ?: return null
        return dltDisplayName(legal.trim(), key)
    }

    /** A short display name for a registered entity: brand names for a few legal names, else the legal name without "Pvt Ltd". */
    fun dltDisplayName(legal: String, senderKey: String): String = when (legal) {
        "Finzoom Investment" -> "INDmoney"
        "Amica Financial" -> "Jupiter"
        else -> institutionFor(senderKey) ?: legal.replacePart(
            SmsRules.regex("(?i)\\s+(PRIVATE\\s+LIMITED|PVT\\.?\\s*LTD\\.?|LIMITED|LTD\\.?)\\s*$"),
            "",
        ).trim()
    }

    fun institutionForBody(body: String, senderKey: String): String? {
        institutionFor(senderKey)?.let { inst ->
            if (SmsRules.contains("(?i)\\bSBI Credit Card\\b", body)) return "SBI Card"
            if (SmsRules.contains("(?i)\\bHDFC Credit Card\\b", body) &&
                !SmsRules.contains("(?i)\\bHDFC Bank A/c\\b", body)
            ) {
                return "HDFC Bank"
            }
            return inst
        }
        return institutionFromBody(body)
    }

    fun institutionFromBody(body: String): String? = when {
        SmsRules.contains("(?i)\\bHDFC\\s+BANK\\s+CREDIT\\s+CARD\\b", body) -> "HDFC Bank"
        SmsRules.contains("(?i)\\bHDFC\\s+CREDIT\\s+CARD\\b", body) -> "HDFC Bank"
        SmsRules.contains("(?i)\\bSBI\\s+Credit\\s+Card\\b", body) -> "SBI Card"
        SmsRules.contains("(?i)\\bAxis\\s+Bank\\s+Credit\\s+Card\\b", body) -> "Axis Bank"
        else -> null
    }

    fun isStatementGeneratedForCard(body: String): Boolean =
        (
            SmsRules.contains("(?i)statement\\s+generated", body) ||
                SmsRules.contains("(?i)your\\s+statement\\s+for\\s+.+\\s+credit\\s+card", body) &&
                SmsRules.contains("(?i)is\\s+generated", body)
            ) &&
            SmsRules.contains("(?i)credit\\s+card\\s+(?:no\\.?\\s+)?XX?\\d{4}", body)

    /** Rs / INR / ₹ are interchangeable in bank SMS copy. */
    private val currencyToken = "(?:rs\\.?|inr|₹)"

    /** Negative / credit-balance statement totals are not money owed. */
    private fun normalizeStatementTotalDue(paise: Long?): Long? {
        if (paise == null) return null
        return if (paise < 0) 0L else paise
    }

    /** Amount after statement labels; supports `INR  Dr.` and signed `Rs.-412.50`. */
    private fun captureLabeledBillAmount(body: String, label: String): Long? {
        val re = SmsRules.regex(
            "(?is)(?<![\\w/])$label(?![\\w/])\\s*:?\\s*(?:$currencyToken)\\.?\\s*(?:(dr|cr)\\.?\\s*)?(-?[\\d,]+(?:\\.\\d{1,2})?)",
        )
        val m = re.findPart(body) ?: return null
        val paise = m.groupValues[2].replace(",", "").toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: return null
        // "Cr." = credit balance on the card: the bank owes the customer, nothing is due.
        return if (m.groupValues[1].equals("cr", ignoreCase = true)) -kotlin.math.abs(paise) else paise
    }

    private fun isAxisCardStatementBody(body: String): Boolean =
        SmsRules.regex(
            "(?i)(?:e-?statement|statement)\\s+(?:of\\s+)?your\\s+axis\\s+bank\\s+credit\\s+card|" +
                "your\\s+statement\\s+for\\s+axis\\s+bank\\s+credit\\s+card|" +
                "statement\\s+for\\s+your\\s+axis\\s+bank\\s+credit\\s+card",
        ).matchesPart(body)

    /** Axis: `Total amt: INR Dr. 10184.49` (Dr = debit balance, not a separate currency). */
    private fun parseAxisStatementTotals(body: String): Pair<Long?, Long?>? {
        if (!isAxisCardStatementBody(body)) return null
        val total = listOf(
            "total\\s+amt",
            "total\\s+amount\\s+due",
            // "Statement for your Axis Bank Credit Card XX1234 of INR 12345.6 has been generated…"
            "credit\\s+card\\s+(?:no\\.?\\s+)?xx\\d{4}\\s+of",
            // "…Credit Card XX1234 due on 07-06-24 for INR 12345.67 is ready."
            "due\\s+on\\s+\\d{2}[-/]\\d{2}[-/]\\d{2,4}\\s+for",
        ).firstNotNullOfOrNull { captureLabeledBillAmount(body, it) }
        val min = listOf(
            "min(?:imum)?\\s+am(?:oun)?t\\s+due\\s+is",
            "min\\s+amt\\s+due",
            "minimum\\s+amt(?:ount)?\\s+due",
            "minimum\\s+amount\\s+due",
        ).firstNotNullOfOrNull { captureLabeledBillAmount(body, it) }
        if (total == null && min == null) return null
        return normalizeStatementTotalDue(total) to min
    }

    private fun parseExplicitBillAmountLabels(body: String): Pair<Long?, Long?>? {
        var total: Long? = captureLabeledBillAmount(body, "total\\s+due\\s+amt")
            ?: captureLabeledBillAmount(body, "total\\s+due\\b(?!\\s+amt)")
        var min: Long? = captureLabeledBillAmount(body, "min\\s+due\\s+amt")
        if (min == null) {
            min = captureLabeledBillAmount(body, "minimum\\s+due")
                ?: captureLabeledBillAmount(body, "min\\.?\\s+due")
                ?: captureLabeledBillAmount(body, "min\\s+due\\b(?!\\s+amt)")
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)total\\s+(?:amount\\s+)?of\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (min == null) {
            min = SmsRules.regex(
                "(?i)minimum\\s+(?:amount\\s+)?of\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)bill\\s+for[^\\n]{0,160}of\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            // Paytm reminders: "Payment of Rs 4500 for Credit Card ending 1234 is due on …" / "… is due today on your … Card"
            total = SmsRules.regex(
                "(?i)payment\\s+of\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+(?:for\\s+credit\\s+card[^.]{0,40}\\s+)?is\\s+due\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = captureLabeledBillAmount(body, "total\\s+due")
                ?: captureLabeledBillAmount(body, "stmt\\s+total")
                ?: captureLabeledBillAmount(body, "(?<!min\\.\\s)(?<!minimum\\s)amount\\s+due")
                ?: captureLabeledBillAmount(body, "total\\s+payment\\s+due")
                ?: captureLabeledBillAmount(body, "total\\s+amt\\s+due")
                ?: captureLabeledBillAmount(body, "total\\s+rs")
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)pay\\s+(?:total\\s+)?(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+by\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)(?:electricity|postpaid|broadband|png|gas)\\s+bill\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+due\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)premium\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+due\\s+on\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)bill\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+(?:for|due\\s+on)\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)(?:amount|bill)\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+due\\s+(?:on|by)\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)toll\\s+dues\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)pending\\s+fare\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)bill\\s+for[^.\\n]{0,80}?\\bis\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+due\\s+on\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)emi\\s+reminder\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+due\\s+on\\b",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)recharge\\s+due\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)broadband\\s+bill\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+is\\s+due\\s+on",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)subsidy\\s+bill\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null) {
            total = SmsRules.regex(
                "(?i)outstanding\\s+of\\s+(?:$currencyToken)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
        }
        if (total == null && min == null) return null
        return normalizeStatementTotalDue(total) to min
    }

    fun statementCardLast4(body: String): String? =
        SmsRules.regex("(?i)credit\\s+card\\s+XX?(\\d{4})").findPart(body)?.groupValues?.getOrNull(1)

    /** SBI e-statement often masks as `ending XX20` (last two digits only). */
    fun cardMaskSuffix2(body: String): String? =
        SmsRules.regex("(?i)(?:credit\\s+card|card)\\s+ending\\s+XX(\\d{2})\\b").findPart(body)?.groupValues?.getOrNull(1)

    fun parseAmounts(body: String): List<Pair<Int, Long>> {
        val out = mutableListOf<Pair<Int, Long>>()
        AMOUNT.findAll(body).forEach { m ->
            Money.parse(m.value)?.let { out += m.range.first to it }
        }
        TXN_AMT_INR.findAll(body).forEach { m ->
            Money.parse("INR ${m.groupValues[1]}")?.let { out += m.range.first to it }
        }
        BARE_AMOUNT.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        DEBITED_BY.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        SENT_RECEIVED_AMOUNT.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        AMOUNT_BEFORE_INR.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        RS_AT_START.findAll(body.trim()).forEach { m ->
            Money.parse("Rs ${m.groupValues[1]}")?.let { out += m.range.first to it }
        }
        USED_RS.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        MONEY_TRANSFER.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        SPENT_VIA_CARD.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        LEADING_AMOUNT.findAll(body.trim()).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        HAS_BEEN_ACTION_LEAD.findAll(body).forEach { m ->
            Money.parse(m.groupValues[1])?.let { out += m.range.first to it }
        }
        TxnLexicon.appendLexiconAmounts(body, out)
        return out.sortedBy { it.first }.distinctBy { it.first to it.second }
    }

    /** True when the amount sits in a running/available-balance phrase, not the txn movement. */
    fun isAmountInBalanceContext(body: String, amountIndex: Int): Boolean {
        val from = (amountIndex - 100).coerceAtLeast(0)
        val prefix = body.substring(from, amountIndex)
        if (SmsRules.regex("(?i)passbook\\s+balance\\s+against").matchesPart(prefix)) return true
        if (SmsRules.regex("(?i)\\bbalance\\s+against[^.\\n]{0,100}?\\bis\\s*$").matchesPart(prefix)) return true
        if (SmsRules.regex("(?i)(?:updated|total|available)\\s+(?:[\\w.]+\\s+){0,4}balance\\s+is\\s*$").matchesPart(prefix)) {
            return true
        }
        if (SmsRules.regex("(?i)\\b(?:avl\\.?\\s*bal|avail(?:able)?\\.?\\s*bal|available\\s+limit)\\b").matchesPart(prefix)) {
            return true
        }
        if (SmsRules.regex("(?i)\\bbalance\\s+is\\s*$").matchesPart(prefix) &&
            !SmsRules.contains("(?i)apay\\s+balance\\s+is\\s+successful", body)
        ) {
            return true
        }
        return false
    }

    private val balancePhrasePatterns by lazy {
        listOf(
            Regex("(?i)passbook\\s+balance\\s+against"),
            Regex("(?i)(?:updated\\s+)?(?:total\\s+)?(?:swiggy\\s+money\\s+)?balance\\s+is\\s+(?:rs\\.?|inr|₹)"),
            Regex("(?i)updated\\s+wallet\\s+balance\\s+is\\s+(?:rs\\.?|inr|₹)"),
            Regex("(?i)balance\\s+against[^.\\n]{0,60}?\\bis\\s+(?:rs\\.?|inr|₹)"),
            Regex("(?i)avail(?:able)?\\.?\\s*bal(?:ance)?[:\\s]+(?:rs\\.?|inr|₹)"),
        )
    }

    private val cardPatterns by lazy {
        listOf(
            Regex("""(?i)(?:Credit\s+)?Card\s+statement\s+for\s+XX(\d{4})\b"""),
            Regex("""(?i)\bCard\s+XX(\d{4})\b"""),
            Regex("""(?i)\bCard\s+\*\*(\d{4})\b"""),
            Regex("""(?i)\bCC\s+XX(\d{4})\b"""),
            Regex("""(?i)\bCC\s+\*\*(\d{4})\b"""),
            Regex("""(?i)\bbill\s+for\s+\*\*(\d{4})\b"""),
            Regex("""(?i)\b(?:OneCard|Fi)\s+Card\s+XX(\d{4})\b"""),
            Regex("""(?i)\bCard\s+(\d{4})\s+statement\b"""),
            Regex("""(?i)\bCiti\s+Card\s+(\d{4})\b"""),
            Regex("""(?i)\b(?:American Express|Amex)\s+Card\s+ending\s+(\d{4})\b"""),
            Regex("""(?i)\bstatement\s+for\s+XX(\d{4})\b"""),
            Regex("""(?i)(?:processed through|charging)\s+\w+\s+card\s+ending\s+(\d{4})"""),
            Regex("""(?i)E-statement for Card ending\s+(\d{4})"""),
            Regex("""(?i)Mini Statement for Card\s+\*+(\d{4})"""),
            Regex("""(?i)for Card\s+\*+(\d{4})"""),
            Regex("""(?i)\bcard\s+ending\s+(\d{4})"""),
            Regex("""(?i)\bCC\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)\bCredit\s+Card\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)\bCredit\s+Card\s+\*\*(\d{4})"""),
            Regex("""(?i)\bCredit\s+Card\s+(\d{4})\s+bill\b"""),
            Regex("""(?i)\bfor\s+Credit\s+Card\s+(\d{4})\b"""),
            Regex("""(?i)\bCredit\s+Card\s+(\d{4})\b"""),
            Regex("""(?i)Card\s+no\.?:\s*XX(\d{4})"""),
            Regex("""(?i)Card\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)On\s+HDFC\s+Bank\s+Card\s+(\d{4})"""),
            Regex("""(?i)On\s+HDFCBank\s+Card\s+(\d{4})"""),
            Regex("""(?i)via\s+Debit\s+Card\s+(?:x|X|\*){0,2}(\d{4})"""),
            Regex("""(?i)Via:HDFC Bank CC\s+(\d{4})"""),
            Regex("""(?i)Bank\s+Card\s+XX(\d{4})"""),
            Regex("""(?i)(?:HDFC|ICICI|Axis|SBI|IndusInd|Kotak)\s+Bank\s+Card\s+(?:no\.?\s*)?(?:x|X|\*)?(\d{4})\b"""),
            Regex("""(?i)Bank\s+Card\s+(?:x|X)?(\d{4})\b"""),
            Regex("""(?i)\bCC\s+(\d{4})\b"""),
            Regex("""(?i)ending\s+with\s+(\d{4})"""),
            Regex("""(?i)ending\s+(\d{4})"""),
            Regex("""(?i)Credit\s+Card\s+XX(\d{4})"""),
            Regex("""(?i)CREDIT\s+Card\s+xx(\d{4})"""),
            Regex("""(?i)Credit\s+Card\s+(\d{4})\."""),
            Regex("""(?i)Credit\s+Card\s+(\d{4})\s*&"""),
            Regex("""(?i)CREDIT\s+CARD\s+ENDING\s+(\d{4})"""),
            Regex("""(?i)HDFC Bank Credit Card\s+(\d{4})"""),
            Regex("""(?i)bill generated for axis bank credit card[^\d]{0,24}(\d{4})"""),
            Regex("""(?i)axis bank credit card[^\d]{0,16}(?:XX)?(\d{4})"""),
            // RBL: "on Edition Classic Card (xx1234)"; HDFC: "Credit Card no ****1234".
            Regex("""(?i)\bcard\s*\(\s*[x*]*(\d{4})\)"""),
            Regex("""(?i)\bcard\s+no\.?\s*[x*]+(\d{4})(?!\d)"""),
        )
    }

    private val maskedBankPatterns by lazy {
        listOf(
            Regex("""(?i)(?<![A-Za-z])\b(?:A/?c|Ac)\s+X+(\d{4,})(?!\d)"""),
            // "Acct XXXXX12345 Dr. INR …"
            Regex("""(?i)(?<![A-Za-z])\bAcct\.?\s+X+(\d{4,})(?!\d)"""),
            Regex("""(?i)from\s+ac\s+X+(\d{4,})(?!\d)"""),
            // SBI ATM: "withdrawn at SBI ATM … from A/cX9352" (no space after A/c).
            Regex("""(?i)(?<![A-Za-z])A/c\s*X+(\d{4,})(?!\d)"""),
            Regex("""(?i)chq\s+\d+[^.]{0,120}?ac\s+X+(\d{4,})(?!\d)"""),
        )
    }

    private val bankPatterns by lazy {
        listOf(
            // YONO / CBS: "Your Ac Xx1234 debited" (spaced Ac, no slash) — word boundary, not "vacation".
            Regex("""(?i)(?<![A-Za-z])your\s+ac\s+(?:no\.?\s*)?(?:Xx|XX|x+|X+)(\d{4,})\s+debited"""),
            Regex("""(?i)(?<![A-Za-z])ac\s+(?:no\.?\s*)?(?:Xx|XX|x+|X+)(\d{4,})(?=\s+(?:debited|credited|is\s))"""),
            Regex("""(?i)(?<![A-Za-z])ac\s+(?:no\.?\s*)?Xx(\d{4,})\b"""),
            Regex("""(?i)from\s+[A-Za-z][A-Za-z0-9 ]{0,24}\s+Bank\s+\*\*(\d{4})\b"""),
            Regex("""(?i)\bA/c\s+\*\*(\d{4})\b"""),
            Regex("""(?i)\bA/c\s+XX(\d{4})\b"""),
            // Axis: "Debit\nINR 3540.00\nA/c: XX1234".
            Regex("""(?i)\bA/c:\s*XX(\d{4,})\b"""),
            // A bare masked number is an account only with account context — never a masked
            // mobile/helpline ("SMS BLOCK UPI to XXXXXX5678", "linked to mobile XXXXXX1234").
            Regex("""(?i)(?:a/c|acct|account|card|ending)[^\n]{0,20}?\bXXXXXX(\d{4})\b"""),
            Regex("""(?i)\bending\s+(\d{4})\b"""),
            Regex("""(?i)\b(?:towards\s+)?(?:\w+\s+)?Loan\s+XX(\d{4})\b"""),
            Regex("""(?i)\bloan\s+a/c\s+(\d{4})\d*\b"""),
            Regex("""(?i)\b(?:consumer durable loan|vehicle loan)\s+\w{0,4}(\d{4})\b"""),
            Regex("""(?i)\b(?:interest|gold loan)\s+\w*\s*(\d{4})\d*\b"""),
            Regex("""(?i)From\s+[^:]+:\s*A/?C\s*\*?(\d{4})"""),
            Regex("""(?i)from\s+[^:]+:\s*A/c\s+(?:x|X|\*)?(\d{4})"""),
            Regex("""(?i)will be deducted from[^\n]{0,80}?A/c\s+(?:no\.?\s+)?XX?(\d{4})"""),
            Regex("""(?i)will be debited from[^\n]{0,80}?A/c\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)deducted from[^\n]{0,80}?A/?C\s+No\.?\s*(\d{4})"""),
            Regex("""(?i)debited from[^\n]{0,80}?A/C\s+No\.?\s*(\d{4})"""),
            Regex("""(?i)debited from[^\n]{0,80}?A/c\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)debited from[^\n]{0,80}?A/?c\s+(?:x|X|\*)?(\d{4})"""),
            Regex("""(?i)debited from[^\n]{0,80}?XX(\d{4})"""),
            Regex("""(?i)debited from[^\n]{0,80}?\*\*(\d{4})"""),
            Regex("""(?i)credited to[^\n]{0,80}?A/c\s+no\.?\s+XX(\d{4})"""),
            Regex("""(?i)credited to[^\n]{0,60}?XX(\d{4})"""),
            Regex("""(?i)in your HDFC Bank A/C\s*\*(\d{4})"""),
            Regex("""(?i)A/c\s+no\.?\s+X+(\d{4,})"""),
            Regex("""(?i)A/C\s+No\.?\s*(\d{4})"""),
            Regex("""(?i)A/C\s+No\s+(\d{4})"""),
            Regex("""(?i)A/C\s+X(\d{4})"""),
            Regex("""(?i)A/c\s+x(\d{4})"""),
            Regex("""(?i)A/c\s+X+(\d{4,})"""),
            Regex("""(?i)from\s+A/?c\s+(?:no\.?\s*)?X*(\d{4})\b"""),
            Regex("""(?i)account\s+ending\s+(\d{4})"""),
            Regex("""(?i)A/c\s+\*\*(\d{4})"""),
            Regex("""(?i)A/c\s+(\d{4})\b"""),
            Regex("""(?i)Bank A/c\s+XX(\d{4})"""),
            Regex("""(?i)A/c\s*\*(\d{4})"""),
            Regex("""(?i)A/C\s*\*(\d{4})"""),
            // Not "account No. XXXX1234": a landline or gas bill's own number reads that way.
            Regex("""(?i)\b(?:a/c|acc|acct|account)\s+(?:(?:no\.?\s+)?ending\s+with\s+)?[xX*.]+(\d{4})(?!\d)"""),
        )
    }

    private val balancePatterns by lazy {
        listOf(
            Regex(
                "(?i)updated\\s+swiggy\\s+money\\s+balance\\s+is\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ),
            Regex(
                "(?i)total\\s+balance\\s+is\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ),
            // Axis: "Avbl Bal-INR 12,345.67" / "AVBL BAL INR" — not Avl Limit.
            Regex(
                "(?i)(?:avail(?:able)?|avl|avbl)\\.?\\s*bal(?:ance)?" +
                    """[-:\s]+(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d{1,2})?)""",
            ),
            Regex(
                "(?i)(?:avail(?:able)?|avl|avbl)\\.?\\s*bal(?:ance)?" +
                    """[-:\s]+([\d,]+(?:\.\d{1,2})?)""",
            ),
            Regex(
                "(?i)(?:avail(?:able)?|avl|avbl)\\.?\\s*bal(?:ance)?\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ),
            Regex(
                "(?i)(?:available|avail|avl|avbl)\\.?\\s*bal(?:ance)?\\b.{0,80}?" +
                    """is\s+(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d{1,2})?)""",
            ),
            Regex("(?i)avl\\.?\\s*bal\\s+rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)avl\\s+bal:INR\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)a/c\\s*bal[:\\s]+(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)(?:clear\\s+)?bal(?:ance)?\\s+of[^.\\n]{0,40}?is\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)balance\\s+is\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            // Balance-enquiry replies: "has a balance of INR X", "has Avl Bal of INR X".
            Regex("(?i)\\bhas\\s+(?:a\\s+)?(?:avl\\.?\\s+|available\\s+)?bal(?:ance)?\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            // "Balance in/for A/c no. XX1234 as on … is INR X" (not "minimum/low balance").
            // "Balance in account no. ending with 1234 is Rs. X", "Bal for your Axis Bank\nA/c no. XX1234 - INR X".
            BALANCE_STATEMENT_AMOUNT,
            // Axis: "Bal INR 24425.82" / "Bal: INR 68,771.43".
            Regex("(?<![A-Za-z])(?i:bal)\\s*:?\\s+(?i:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            // Saraswat "Current Bal is INR 1.00CR", Bank of Baroda "Total Bal:Rs.1CR", FASTag "Remaining balance INR 1".
            Regex(
                "(?i)(?<!minimum |min |low |credit |average |outstanding )(?<![A-Za-z])(?:bal|balance)\\.?\\s*(?:is|:|-)?\\s*(?:rs\\.?|inr|₹)\\s*" +
                    "([\\d,]+(?:\\.\\d{1,2})?)(?!\\s*(?:dr|debit)\\b)",
            ),
        )
    }

    private val cardLimitPatterns by lazy {
        listOf(
            Regex("(?i)avl\\.?\\s+lmt:?\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)avl\\.?\\s*limit:?\\s*(?:inr|rs\\.?|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
            Regex("(?i)available\\s+limit\\s+is\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
        )
    }

    private fun firstBalancePhraseStart(body: String): Int? {
        return balancePhrasePatterns.mapNotNull { it.findPart(body)?.range?.first }.minOrNull()
    }

    fun parseForeignSpend(body: String): ForeignSpend? {
        val m = FOREIGN_SPEND.findPart(body) ?: return null
        val ccy = (m.groupValues.getOrNull(1).orEmpty().ifBlank { m.groupValues.getOrNull(3).orEmpty() })
            .uppercase(Locale.US)
        val num = m.groupValues.getOrNull(2).orEmpty().ifBlank { m.groupValues.getOrNull(4).orEmpty() }
        if (ccy.isBlank() || num.isBlank()) return null
        val rate = FOREIGN_RATES[ccy] ?: return null
        val amountMinor = Money.parse(num) ?: Money.parse("Rs $num") ?: return null
        val estimatedPaise = (amountMinor * rate).toLong()
        return ForeignSpend(currency = ccy, amountMinor = amountMinor, estimatedPaise = estimatedPaise)
    }

    fun foreignAmountPaise(body: String): Long? = parseForeignSpend(body)?.estimatedPaise

    fun attachForeign(body: String, parsed: ParsedSms): ParsedSms {
        val fx = parseForeignSpend(body) ?: return parsed
        return parsed.copy(
            foreignCurrency = fx.currency,
            foreignAmountMinor = fx.amountMinor,
        )
    }

    private fun isMinDueAmountPrefix(body: String, amountIndex: Int): Boolean {
        val from = (amountIndex - 80).coerceAtLeast(0)
        val prefix = body.substring(from, amountIndex)
        return SmsRules.regex("(?i)\\bmin(?:imum)?(?:\\s+amt(?:ount)?|\\s+due|\\s+of)\\b").matchesPart(prefix)
    }

    fun amountNear(body: String, keyword: Regex, skipMinDue: Boolean = false): Long? {
        val kw = keyword.findPart(body) ?: return null
        val after = parseAmounts(body).filter { it.first >= kw.range.first }
        if (after.isEmpty()) return null
        if (!skipMinDue) return after.first().second
        return after.firstOrNull { !isMinDueAmountPrefix(body, it.first) }?.second
    }

    fun primaryTxnAmount(body: String, directionHint: String?): Long? {
        foreignAmountPaise(body)?.let { return it }
        HAS_BEEN_ACTION_LEAD.findPart(body)?.let { m ->
            Money.parse(m.groupValues[1])?.let { return it }
        }
        if (SmsRules.contains("(?i)\\breceived\\b", body)) {
            CONTRIBUTION_OF.findPart(body)?.let { m ->
                Money.parse(m.groupValues[1])?.let { return it }
            }
        }
        val amounts = parseAmounts(body).filter { !isAmountInBalanceContext(body, it.first) }
        if (amounts.isEmpty()) return null
        val balanceCutoff = firstBalancePhraseStart(body) ?: body.length
        val avlIdx = SmsRules.regex("(?i)avl\\.?\\s*bal").findPart(body)?.range?.first ?: body.length
        val cut = minOf(balanceCutoff, avlIdx)
        val kw = TxnLexicon.PRIMARY_AMOUNT_KEYWORDS.findPart(body)
        if (kw != null) {
            amounts.firstOrNull { it.first >= kw.range.first - 8 && it.first < cut }
                ?.second?.let { return it }
            amounts.lastOrNull { it.first < kw.range.first && kw.range.first - it.first <= 35 }
                ?.second?.let { return it }
        }
        amounts.firstOrNull { it.first < cut }?.second?.let { return it }
        return amounts.first().second
    }

  /** Debit: your account is the one money leaves ("debited from a/c *1111 … to a/c **2222"). */
    private val OWN_ACCOUNT_FROM = Regex(
        "(?i)\\b(?:debited|deducted|withdrawn|sent|paid|transferred)\\b[^.\\n]{0,40}?\\bfrom\\s+(?:your\\s+)?" +
            "(?:[a-z][a-z ]{0,24}\\s)?a/?c\\.?\\s*(?:no\\.?\\s*)?[*xX#]*\\s*(\\d{4})\\b",
    )
    /** Credit: your account is the one money arrives in ("credited to a/c XX1111 from a/c 2222"). */
    private val OWN_ACCOUNT_TO = Regex(
        "(?i)\\b(?:credited|deposited|received)\\b[^.\\n]{0,40}?\\b(?:to|in|into)\\s+(?:your\\s+)?" +
            "(?:[a-z][a-z ]{0,24}\\s)?a/?c\\.?\\s*(?:no\\.?\\s*)?[*xX#]*\\s*(\\d{4})\\b",
    )
    private val TWO_ACCOUNTS = Regex("(?i)a/?c[^\\n]{0,80}\\ba/?c\\b")

    /**
     * In an account-to-account transfer only one side is the user's. Applies when the SMS names two
     * accounts, it isn't a card bill/AutoPay reminder (there the card is the account) and isn't future tense.
     */
    private fun ownAccountInTransfer(body: String): String? {
        if (!TWO_ACCOUNTS.matchesPart(body)) return null
        if (SmsRules.contains("(?i)\\bwill\\s+be\\b|credit\\s+card\\s+\\d{4}\\s+bill|card\\s+bill", body)) return null
        val dir = TxnLexicon.directionFromVerbs(body)
        return when (dir) {
            Direction.CREDIT -> OWN_ACCOUNT_TO.findPart(body)?.groupValues?.get(1)
            Direction.DEBIT -> OWN_ACCOUNT_FROM.findPart(body)?.groupValues?.get(1)
            else -> OWN_ACCOUNT_FROM.findPart(body)?.groupValues?.get(1) ?: OWN_ACCOUNT_TO.findPart(body)?.groupValues?.get(1)
        }
    }

  fun last4(body: String, cardFirst: Boolean? = null): String? {
        if (cardFirst != true) ownAccountInTransfer(body)?.let { return it }
        val preferCard = cardFirst ?: when {
            isCardPrimaryContext(body) -> true
            isBankPrimaryContext(body) -> false
            else -> null
        }
        return when (preferCard) {
            true -> last4Card(body) ?: last4Bank(body)
            false -> last4Bank(body) ?: last4Card(body)
            null -> last4Card(body) ?: last4Bank(body)
        }
    }

    fun last4Card(body: String): String? {
        for (re in cardPatterns) {
            re.findPart(body)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    /** Trailing digits from masked bank A/C (SBI CBS `A/C XXXXX501234` → `1234`). */
    fun last4FromMaskedDigitRun(digits: String): String = digits.takeLast(4)

    fun last4Bank(body: String): String? {
        for (re in maskedBankPatterns) {
            re.findPart(body)?.groupValues?.getOrNull(1)?.let { return last4FromMaskedDigitRun(it) }
        }
        for (re in bankPatterns) {
            re.findPart(body)?.groupValues?.getOrNull(1)?.let { digits ->
                return if (digits.length > 4) last4FromMaskedDigitRun(digits) else digits
            }
        }
        return null
    }

    fun isBankOperationalOrSecuritySms(body: String): Boolean =
        SmsRules.contains("(?i)successfully logged in", body) ||
            SmsRules.contains("(?i)you logged into your", body) ||
            SmsRules.contains("(?i)never hand over your (?:credit )?card", body) ||
            SmsRules.contains("(?i)do not click links or attachments", body) ||
            SmsRules.contains("(?i)register nomination in your", body) ||
            (SmsRules.contains("(?i)nominee (?:details|particulars)", body) &&
                SmsRules.contains("(?i)updated", body)) ||
            SmsRules.contains("(?i)kyc (?:renewal|up-?dation)", body) ||
            SmsRules.contains("(?i)hold for rs.*has been removed", body) ||
            SmsRules.contains("(?i)view your account statements", body) ||
            SmsRules.contains("(?i)we will never call you", body) ||
            SmsRules.contains("(?i)schedule of charges for your", body) ||
            SmsRules.contains("(?i)free accident insurance cover", body) ||
            SmsRules.contains("(?i)fastag balance is low", body) ||
            (SmsRules.contains("(?i)be vigilant", body) &&
                SmsRules.contains("(?i)unverified payment requests", body))

    /** Card is the account when the message is about card due/statement/autopay-for-bill. */
    fun isCardPrimaryContext(body: String): Boolean {
        if (SmsRules.regex("(?i)^Amount Due\\b").matchesPart(body.trim())) return true
        if (SmsRules.regex("(?i)^Amt Due:\\s*Rs").matchesPart(body.trim())) return true
        if (SmsRules.contains("(?i)spent\\s+(?:on\\s+|using\\s+)?[^\\n]*[Cc]ard", body)) return true
        if (SmsRules.regex("(?i)^Txn\\s").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)On\\s+HDFC\\s+Bank\\s+Card", body)
        ) {
            return true
        }
        if (SmsRules.regex("(?i)^Used Rs").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)On\\s+HDFCBank\\s+Card", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\b(?:onecard|slice|fi|citi)\\s+card\\b", body)) return true
        if (SmsRules.contains("(?i)\\bcard\\s+\\d{4}\\s+statement\\b", body)) return true
        if (SmsRules.contains("(?i)\\b(?:american express|amex)\\s+card\\b", body)) return true
        if (SmsRules.contains("(?i)\\bcard\\s+ending\\s+\\d{4}\\b", body)) return true
        // Axis: "Txn reversal of INR 2 at SHOP was successful.\nCard no. XX1234" (not a debit card).
        if (SmsRules.contains("(?i)(?:^|\\n)\\s*Card\\s+no\\.?\\s*XX\\d{4}\\b", body) &&
            !SmsRules.contains("(?i)\\bdebit\\s+card\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\bcard\\s+(?:XX|\\*\\*)\\d{4}\\b.*\\bstatement\\b", body)) return true
        if (SmsRules.contains("(?i)\\b(?:bank\\s+)?cc\\s+(?:XX|\\*\\*)\\d{4}\\b", body)) return true
        if (isStatementOrBillDue(body) &&
            (
                SmsRules.contains("(?i)credit\\s+card|cc\\s+no", body) ||
                    SmsRules.regex("(?i)mini statement for card|e-statement for card|your card bill of|\\bfor card\\b")
                        .matchesPart(body)
                )
        ) {
            return true
        }
        if (!isUpcomingOrReminder(body)) return false
        if (SmsRules.contains("(?i)is due for payment", body)) return true
        if (SmsRules.contains("(?i)credit\\s+card|cc\\s+no", body)) return true
        if (SmsRules.contains("(?i)for\\s+Credit\\s+Card\\s+\\d{4}", body)) return true
        if (SmsRules.contains("(?i)credit\\s+card\\s+\\d{4}\\s+bill", body) &&
            SmsRules.contains("(?i)will be deducted from", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)will be debited", body) &&
            SmsRules.contains("(?i)\\bbank\\s+card\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\b(?:HDFC|SBI|ICICI|Axis)\\s+Credit\\s+Card\\s+bill\\b", body)) {
            return true
        }
        if (SmsRules.contains("(?i)credit\\s+card ending\\s+\\d{4}", body)) return true
        if (SmsRules.contains("(?i)will be processed through", body) &&
            SmsRules.contains("(?i)card ending", body)
        ) {
            return true
        }
        return false
    }

    /** Bank is the account when the money movement is from a savings/current A/c. */
    fun isBankPrimaryContext(body: String): Boolean {
        if (isCardBillAutopayTransfer(body)) return true
        val trimmed = body.trim()
        if (SmsRules.regex("(?i)^(Sent|UPI Mandate:|Mandate Set)").matchesPart(trimmed)) return true
        if (SmsRules.regex("(?i)^Mandate Set\\b").matchesPart(trimmed)) return true
        if (SmsRules.contains("(?i)cancel+ed\\b", body) &&
            SmsRules.contains("(?i)mandate", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)(?:^|\\n)From\\s+[^\\n]*A/?C", body) &&
            !SmsRules.regex("(?i)^Txn\\s").matchesPart(trimmed) &&
            !SmsRules.contains("(?i)On\\s+HDFC\\s+Bank\\s+Card", body)
        ) {
            return true
        }
        if (SmsRules.regex("(?i)Debit\\s+(?:INR|Rs)").matchesPart(trimmed) &&
            SmsRules.contains("(?i)A/c\\s+XX", body)
        ) {
            return true
        }
        // Axis: "Debit\nINR 3540.00\nA/c: XX1234\n…\nCreditCard Payment XXXX 53": the account pays the card.
        if (SmsRules.regex("(?i)^(?:Debit|Credit)\\s*\\n").matchesPart(trimmed) &&
            SmsRules.contains("(?i)(?:^|\\n)\\s*(?:Axis\\s+Bank\\s+)?A/c(?:\\s*:|\\s+no\\.?)?\\s*XX\\d{2,}", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)PAYMENT\\s+ALERT", body) &&
            SmsRules.contains("(?i)deducted from.*A/C", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)debited from", body) &&
            SmsRules.contains("(?i)A/c|A/C|\\*\\*\\d{4}", body) &&
            !SmsRules.contains("(?i)spent\\s+[^\\n]*[Cc]ard", body)
        ) {
            return true
        }
        // Axis (2025+): "INR 44.48 debited\nA/c no. XX1234\n…\nUPI/P2M/…"
        if (SmsRules.regex("(?i)^INR\\s+[\\d,.]+\\s+(?:debited|credited)\\b").matchesPart(trimmed) &&
            SmsRules.contains("(?i)A/c\\s+no", body)
        ) {
            return true
        }
        if (SmsRules.regex("(?i)^INR\\s+[\\d,.]+\\s+credited\\s+to\\s+A/c\\s+no").matchesPart(trimmed)) {
            return true
        }
        if (SmsRules.contains("(?i)\\b(?:inr|rs)\\s*[\\d,]+(?:\\.\\d+)?\\s+dr\\.?\\s+to\\s+a/c", body)) {
            return true
        }
        if (SmsRules.contains("(?i)\\bdr\\.?\\s+(?:rs|inr)", body) &&
            SmsRules.contains("(?i)\\ba/c\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\b(?:upi\\s+)?(?:payment|txn)\\s+from\\s+a/c", body)) {
            return true
        }
        return false
    }

    fun referenceId(body: String): String? {
        UPI_BY_REF.findPart(body)?.groupValues?.get(1)?.let { return it }
        UPI_SLASH_REF.findPart(body)?.groupValues?.get(1)?.let { return it }
        return REF_PATTERN.findPart(body)?.groupValues?.get(1)
    }

    fun vpa(body: String): String? {
        AT_VPA.findPart(body)?.groupValues?.get(1)?.lowercase(Locale.US)?.let { return it }
        SmsRules.regex("(?i)sent to\\s+(?:VPA\\s+)?([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.groupValues?.get(1)
            ?.lowercase(Locale.US)?.let { return it }
        SmsRules.regex("(?i)(?:^|\\n|\\s)At\\s+\\*?([a-z0-9._-]+@[a-z0-9]+)").findPart(body)
            ?.groupValues?.get(1)?.lowercase(Locale.US)?.let { return it.removePrefix("*") }
        SmsRules.regex("(?i)(?:^|\\n)From\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.groupValues?.get(1)
            ?.lowercase(Locale.US)?.let { return it }
        VPA_PATTERN.findPart(body)?.groupValues?.get(1)?.lowercase(Locale.US)?.let { return it }
        // "… Dr. INR 650.00 on 13/12/26 to shop.fake@okaxis; UPI: 634…"
        return SmsRules.regex("(?i)\\b(?:to|from)\\s+([a-z0-9._-]+@[a-z0-9]+)\\s*;\\s*UPI\\s*:").findPart(body)
            ?.groupValues?.get(1)?.lowercase(Locale.US)
    }

    private fun isValidMerchant(raw: String): Boolean {
        val s = raw.trim()
        if (s.isBlank()) return false
        if (s.equals("NA", ignoreCase = true)) return false
        if (s.contains("http", ignoreCase = true)) return false
        if (SmsRules.regex("^\\d+$").matches(s)) return false
        if (SmsRules.regex("^\\d{2}[-/]\\d{2}").matches(s)) return false
        return true
    }

    private fun cleanMerchant(raw: String): String? {
        var s = raw.trim()
        s = s.removePrefix("_").trim()
        s = s.trimEnd('.', ',', '-', ' ')
        if (!isValidMerchant(s)) return null
        return s
    }

    private fun displayNameFromSmsCaps(raw: String): String? {
        val collapsed = raw.trim().replacePart(SmsRules.regex("\\s+"), " ")
        if (collapsed.isBlank() || !isValidMerchant(collapsed)) return null
        return if (collapsed.any { it.isLetter() && it.isLowerCase() }) {
            cleanMerchant(collapsed)
        } else {
            collapsed.lowercase(Locale.US).split(' ').joinToString(" ") { w ->
                w.replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase(Locale.US) else c.toString() }
            }
        }
    }

    /** HDFC `UPDATE:` lines — `Info: UPI-Merchant-vpa@bank-…` or `Info: ACH D- ORG-…`. */
    private fun hdfcInfoFieldMerchant(body: String): String? {
        SmsRules.regex("(?i)Info:\\s*ACH\\s+D-\\s*(.+?)-[A-Za-z0-9]+(?:\\.|\\s)").findPart(body)?.let {
            return displayNameFromSmsCaps(it.groupValues[1])
        }
        SmsRules.regex("(?i)(?:Info:\\s*|\\bfor\\s+)UPI-([^-]+)-[a-z0-9._-]+@[a-z0-9]+").findPart(body)?.let {
            val name = it.groupValues[1].trim()
            if (name.contains("@")) return null
            return displayNameFromSmsCaps(name) ?: cleanMerchant(name)
        }
        return null
    }

    /** HDFC multiline card UPI spend: `Used Rs…\\nAt payee@ybl\\nby UPI`. */
    private fun hdfcUsedRsUpiAtMerchant(body: String): String? {
        if (!SmsRules.regex("(?i)^Used Rs").matchesPart(body.trim())) return null
        SmsRules.regex("(?i)\\bAt\\s+\\*?([a-z0-9._*-]+@[a-z0-9]+)").findPart(body)?.let {
            val raw = it.groupValues[1].trim().removePrefix("*")
            if (raw.equals("NA", ignoreCase = true)) return null
            return cleanMerchant(raw)
        }
        SmsRules.regex("(?i)Used Rs[\\s\\S]+?\\bAt\\s+(.+?)\\s*\\n?\\s*by\\s+UPI").findPart(body)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.contains("@")) return cleanMerchant(raw)
            return cleanMerchant(raw)
        }
        return null
    }

    private val PARTY_STOP = Regex(
        """(?i)(\s+On\s+\d{4}|\s+On\s+|\s+on\s+\d{2}|\s+Refno|\s+Ref(?:\s+no)?|\s+UPI\s+Ref|\s+by\s+UPI|\s+UPI\s|\. Not|\n\s*Not|\s+Avl|\s+To\s+dispute)""",
    )

    private fun trimPartyText(raw: String): String {
        val trimmed = raw.trim()
        val stop = PARTY_STOP.findPart(trimmed)
        val cut = if (stop != null) trimmed.substring(0, stop.range.first) else trimmed
        return cut.trim().trimEnd('.', ',', '-', ' ')
    }

    private val PERSON_BUSINESS_WORDS = setOf(
        "pvt", "ltd", "limited", "technologies", "technology", "store", "mart", "services", "service",
        "club", "foods", "food", "restaurant", "cafe", "enterprise", "enterprises", "traders", "trader",
        "india", "digital", "shop", "pay", "bank", "entertainment", "logistics", "delivery", "solutions",
    )

    /** Payee looks like a person (2–4 name words), not a business label. */
    fun looksLikePersonPayee(raw: String): Boolean {
        val words = raw.trim().split(SmsRules.regex("""\s+""")).filter { it.isNotEmpty() }
        if (words.size !in 2..4) return false
        if (!words.all { w -> w.all { c -> c.isLetter() } }) return false
        if (words.any { w -> w.lowercase(Locale.US) in PERSON_BUSINESS_WORDS }) return false
        return true
    }

    private val MF_DEAR_INVESTOR = Regex("(?i)\\bdear\\s+investor\\b")
    private val MF_FOLIO = Regex("(?i)\\bfolio\\b")
    private val MF_NAV_UNITS_ALLOTTED = Regex("(?i)\\b(nav|units?\\s+.*allotted|allotted\\s+.*units?)\\b")
    private val MF_NAV = Regex("(?i)\\bnav\\b")
    private val MF_UNITS = Regex("(?i)\\bunits?\\b")
    private val MF_ALLOTTED = Regex("(?i)\\ballotted\\b")
    private val MF_PAYMENT_OF_RS = Regex("(?i)payment\\s+of\\s+(?:rs\\.?|inr)")
    private val MF_SIP_IN = Regex("(?i)\\bsip\\s+in\\b")
    private val MF_FUND = Regex("(?i)\\bfund\\b")
    private val MF_RECEIVED = Regex("(?i)\\breceived\\b")
    private val MF_SIP_REQUEST_RECEIVED = Regex("(?i)\\bsip\\s+request\\s+received\\b")
    private val MF_SIP_REVERSED = Regex("(?i)reversed your sip purchase transaction")
    private val MF_NPS_ACCOUNT = Regex("(?i)\\bnps\\s+account\\b")
    private val MF_CONTRIBUTION = Regex("(?i)\\bcontribution\\b")
    private val MF_CREDITED_PRAN = Regex("(?i)\\bcredited\\s+to\\s+your\\s+pran\\b")

    private val MF_NAME = Regex(
        "(?i)\\b(?:in\\s+fund\\s*:|in\\s+(?:the\\s+)?scheme\\s*:?|towards|under|from|in)\\s+(?!(?:the|your|folio|fund|scheme)\\b)" +
            "([A-Z][^.\\n:/]{2,80}?)\\s+(?:-\\s+/|-\\s+\\d|(?:has|for|with|is|under|processed)\\b)",
    )

    /** The fund a purchase went into; never the price per unit ("NAV 12.34"), which general rules pick up. */
    fun fundName(body: String): String? =
        MF_NAME.findPart(body)?.groupValues?.get(1)?.let(::cleanMerchant)
            ?: extractMerchant(body)?.takeUnless { MF_NAV.matchesPart(it) }

    fun isMutualFundConfirmation(body: String): Boolean {
        if (MF_DEAR_INVESTOR.matchesPart(body)) return true
        if (MF_FOLIO.matchesPart(body) && MF_NAV_UNITS_ALLOTTED.matchesPart(body)) {
            return true
        }
        if (MF_NAV.matchesPart(body) && MF_UNITS.matchesPart(body) && MF_ALLOTTED.matchesPart(body)) {
            return true
        }
        if (MF_PAYMENT_OF_RS.matchesPart(body) &&
            MF_SIP_IN.matchesPart(body) &&
            MF_FUND.matchesPart(body) &&
            MF_RECEIVED.matchesPart(body)
        ) {
            return true
        }
        if (MF_SIP_REQUEST_RECEIVED.matchesPart(body)) return true
        if (MF_SIP_REVERSED.matchesPart(body)) return true
        if (MF_NPS_ACCOUNT.matchesPart(body) && MF_CONTRIBUTION.matchesPart(body)) {
            return true
        }
        if (MF_CREDITED_PRAN.matchesPart(body)) return true
        return false
    }

    /** True when the SMS names a bank savings/current account (not spurious matches like "Access"). */
    private val NOT_A_PARTY = Regex("(?i)^your\\b|^(?:rs|inr)\\.?(?:\\s*[\\d,.]+)?$|^credit\\s+alert$")
    private val PARTY_ACCOUNT_TAIL = Regex("(?i)\\s*\\b(?:from\\s+|to\\s+)?(?:a/?c|ac|account)\\.?\\s*(?:no\\.?\\s*)?[xX*]*\\d{3,}.*$")
    private val PARTY_DATE_TAIL = Regex("(?i)\\s+(?:(?:dt|on|dated)\\.?\\s+\\d|\\d{1,2}/\\d{1,2}/\\d{2}).*$")
    /** Terminal / vehicle / reference ids inside a name: "S1BD050581001", "DL8CAF6564" (one digit is a shop: "SWIGGYFOOD1"). */
    private val PARTY_ID_TOKEN = Regex("\\b(?=(?:[A-Z]*\\d){3})(?=[A-Z0-9]*[A-Z])[A-Z0-9]{8,}\\b")
    /** Words around the name, not in it: "ACH Debit:ACME LTD", "TO ASHA", "Mall Parking with entry time". */
    private val PARTY_WRAPPER = Regex("(?i)^(?:ach\\s+debit\\s*:|to\\s+)\\s*|\\s+with\\s+entry\\s+time\\b.*$|\\s+for\\s+[A-Z]{2}\\d{1,2}[A-Z].*$|\\s+UPI\\s*:\\s*\\d*$|:\\s*\\d*$|" +
            "^for\\s+(?:imps|neft|rtgs)\\s*-\\s*|\\s*\\(geo\\s+coordinates.*$|(?<=plaza)\\s+of$|\\s+using\\s+your\\b.*$|" +
            "\\s+a/?c\\s+x+$|^(?:neft|rtgs|imps)\\s+with\\s+utr\\s+(?:\\S+\\s+)?sent\\s+to\\s+|\\s*/\\s*[A-Z0-9]+\\s+with\\s+umr.*$|\\s*-\\s*SBI$|\\s*-\\s+\\d+$")
    private val PARTY_VPA = Regex("(?i)^vpa\\s+([^@\\s(]{2,})@")
    private val PARTY_DANGLING = Regex("(?i)(?:\\s+(?:for|from|to|at|by|on|with))+\\s*$")
    private val NEFT_CREDIT_PAYER = Regex(
        "(?i)\\bthrough\\s+(?:neft|rtgs|imps)\\b[^,]{0,60}?\\bby\\s+([A-Za-z][A-Za-z0-9 &.()'-]{2,80}?)\\s*(?:,|\\binfo\\b|$)",
    )
    private val CASH_BY_CHEQUE = Regex("(?i)\\bcash\\s+(?:payment|withdrawal)\\s+by\\s+(?:cheque|chq)|\\bself\\s+(?:cheque|chq)\\b")

    private fun tidyPartyName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        if (NOT_A_PARTY.matchesPart(raw.trim())) return null
        // "VPA cafe.fake@okaxis(UPI Ref …": the name is the part before "@".
        PARTY_VPA.findPart(raw.trim())?.let { return it.groupValues[1] }
        val noisy = PARTY_ACCOUNT_TAIL.matchesPart(raw) || PARTY_DATE_TAIL.matchesPart(raw) ||
            PARTY_ID_TOKEN.matchesPart(raw) || PARTY_WRAPPER.matchesPart(raw)
        if (!noisy) return raw
        var s = PARTY_ACCOUNT_TAIL.replacePart(raw.trim(), "")
        s = PARTY_DATE_TAIL.replacePart(s, "")
        s = PARTY_WRAPPER.replacePart(s, "")
        s = PARTY_ID_TOKEN.replacePart(s, "").replacePart(SmsRules.regex("\\s+"), " ").trim()
        s = PARTY_DANGLING.replacePart(s, "").trim().trimEnd(',', '.', '-', ':')
        return s.takeIf { it.length >= 2 && it.any(Char::isLetter) }
    }

    /**
     * Last pass over a parse: names that are really the user's own account ("your A/c No XX4321"),
     * a currency token ("Rs"), or carry an account mask / date / terminal id are trimmed or dropped,
     * and a NEFT credit's payer ("… through NEFT with UTR … by ACME LTD, INFO: …") is named.
     */
    fun tidyParties(parsed: ParsedSms, body: String): ParsedSms {
        if (!parsed.isTransaction) return parsed
        var out = parsed.copy(
            merchantRaw = tidyPartyName(parsed.merchantRaw),
            counterpartyName = tidyPartyName(parsed.counterpartyName),
        )
        if (out.direction == Direction.CREDIT && out.counterpartyName == null &&
            (out.merchantRaw == null || out.merchantRaw != parsed.merchantRaw)
        ) {
            NEFT_CREDIT_PAYER.findPart(body)?.groupValues?.get(1)?.let(::tidyPartyName)?.let {
                out = out.copy(merchantRaw = it)
            }
        }
        if (out.direction == Direction.DEBIT && CASH_BY_CHEQUE.matchesPart(body)) {
            out = out.copy(merchantRaw = "Cash withdrawal (cheque)", isTransfer = false)
        }
        return out
    }

    fun mentionsBankAccount(body: String): Boolean {
        if (SmsRules.contains("(?i)\\bbank\\s+a\\s*/\\s*c\\b", body)) return true
        if (SmsRules.contains("(?i)\\ba\\s*/\\s*c\\s*(?:no\\.?|xx|\\*|x)\\b", body)) return true
        if (SmsRules.contains("(?i)\\baccount\\s+no\\.?\\b", body)) return true
        if (SmsRules.contains("(?i)\\bin\\s+(?:your\\s+)?[^\\n]{0,72}?\\bbank\\b", body) &&
            SmsRules.contains("(?i)\\ba\\s*/\\s*c\\b", body)
        ) {
            return true
        }
        return false
    }

    private val REWARD_CREDIT_DEST = Regex(
        "(?i)(?:credited\\s+to\\s+your\\s+(?:[\\w.]+\\s+){0,6}(?:power\\s+)?cash\\s+wallet\\b" +
            "|(?:added|successfully added)\\s+to\\s+your\\s+(?:[\\w.]+\\s+){0,8}(?:power\\s+)?cash\\s+wallet\\b" +
            "|credit\\s+alert[^.\\n]{0,100}?\\b(?:power\\s+)?cash\\s+wallet\\b" +
            "|credited\\s+to\\s+your\\s+.+?\\bwallet\\b" +
            "|credited\\s+(?:rs\\.?|inr|₹)?\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+to\\s+your\\s+wallet\\b" +
            "|wallet\\s+has\\s+been\\s+credited\\s+with\\s+(?:rs\\.?|inr)" +
            "|\\bin\\s+your\\s+.+?\\s+power\\s+cash\\s+wallet\\b" +
            "|credited\\s+(?:with\\s+)?(?:[\\d,*]+\\s+)?(?:reward\\s+points?|super\\s*coins?|neu\\s*coins?)" +
            "|\\b(?:reward\\s+points?|super\\s*coins?|neu\\s*coins?|cashback)\\b[^.\\n]{0,40}?\\bcredited\\b" +
            "|\\bcredited\\b[^.\\n]{0,60}?\\b(?:reward\\s+points?|super\\s*coins?|neu\\s*coins?|cashback)\\b)",
    )

    private val NBWC_CREDIT_ALERT = Regex("(?i)\\bcredit\\s+alert\\b")
    private val NBWC_WALLET = Regex("(?i)\\bwallet\\b")
    private val NBWC_SWIGGY_MONEY = Regex("(?i)\\bswiggy\\s+money\\b")
    private val NBWC_CREDITED = Regex("(?i)\\bcredited\\b")
    private val NBWC_PAYZAPP_WALLET = Regex("(?i)credited to payzapp prepaid wallet")
    private val NBWC_CREDITED_TO_GENERIC_WALLET = Regex(
        "(?i)credited\\s+rs\\.?\\s*[\\d,]+(?:\\.\\d+)?\\s+to your\\s+\\w+\\s+wallet",
    )
    private val NBWC_SWIGGY_MONEY_VOUCHER = Regex("(?i)credited\\s+to\\s+your\\s+swiggy\\s+money")
    private val NBWC_MONEY_VOUCHERS = Regex("(?i)money\\s+vouchers?")
    private val NBWC_MILKBASKET_TOPUP = Regex("(?i)\\bmilkbasket\\s+top-up\\b")
    private val NBWC_POWER_CASH = Regex("(?i)\\bpower\\s+cash\\b")
    private val NBWC_GIFT_CARD = Regex("(?i)credited\\s+with\\s+a\\s+gift\\s+card")
    private val NBWC_TOPUP_SWIGGY = Regex("(?i)\\b(?:top-?up|swiggy\\s+money)\\b")
    private val NBWC_UPDATED_WALLET_BAL = Regex("(?i)updated\\s+wallet\\s+balance")

    fun isNonBankWalletCredit(body: String): Boolean {
        if (SmsRules.regex("(?i)(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d+)?\\s+credited\\s+to\\s+your\\s+\\w+\\s+wallet\\b")
            .matchesPart(body)
        ) {
            return true
        }
        if (SmsRules.regex("(?i)(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d+)?\\s+added\\s+to\\s+(?:your\\s+)?\\w+\\s+wallet\\b")
            .matchesPart(body)
        ) {
            if (SmsRules.contains("(?i)\\bfrom\\s+a/?c\\b", body)) return false
            return true
        }
        if (SmsRules.contains("(?i)cashback\\s+credited\\s+to\\s+google\\s+pay\\s+balance", body)) {
            return true
        }
        if (mentionsBankAccount(body)) return false
        if (REWARD_CREDIT_DEST.matchesPart(body)) return true
        if (NBWC_CREDIT_ALERT.matchesPart(body) && NBWC_WALLET.matchesPart(body)) {
            return true
        }
        if (NBWC_SWIGGY_MONEY.matchesPart(body) && NBWC_CREDITED.matchesPart(body)) {
            return true
        }
        if (NBWC_PAYZAPP_WALLET.matchesPart(body)) return true
        if (NBWC_CREDITED_TO_GENERIC_WALLET.matchesPart(body) && !mentionsBankAccount(body)) {
            return true
        }
        if (NBWC_SWIGGY_MONEY_VOUCHER.matchesPart(body) && NBWC_MONEY_VOUCHERS.matchesPart(body)) {
            return true
        }
        if (NBWC_MILKBASKET_TOPUP.matchesPart(body) && NBWC_CREDITED.matchesPart(body)) {
            return true
        }
        if (NBWC_POWER_CASH.matchesPart(body) && NBWC_CREDITED.matchesPart(body)) {
            return true
        }
        if (NBWC_GIFT_CARD.matchesPart(body) && NBWC_TOPUP_SWIGGY.matchesPart(body)) {
            return true
        }
        if (NBWC_UPDATED_WALLET_BAL.matchesPart(body) &&
            NBWC_CREDITED.matchesPart(body) &&
            NBWC_WALLET.matchesPart(body)
        ) {
            return true
        }
        if (isGyFtrGiftWalletCredit(body)) return true
        return NBWC_CREDITED.matchesPart(body) && REWARD_CREDIT_DEST.matchesPart(body)
    }

    /** LIC / ULIP-style promos: hypothetical maturity credits, not account movements. */
    fun isInsuranceInvestmentPromo(body: String): Boolean =
        SmsRules.contains("(?i)\\bcan be credited in your account at maturity\\b", body) ||
            (SmsRules.contains("(?i)\\btax benefit by investing\\b", body) &&
                SmsRules.contains("(?i)\\bto know more\\b|trku\\.in", body))

    /** Salon / app wallet bill ack — not a bank ledger txn. */
    fun isMerchantWalletBillNotice(body: String): Boolean =
        SmsRules.contains("(?i)thanks for payment of rs", body) &&
            SmsRules.contains("(?i)wallet money net balance", body) &&
            !mentionsBankAccount(body)

    /** Loan-app / lender promos that mention Rs credited but are not account movements. */
    fun isPersonalLoanMarketing(body: String): Boolean {
        if (isInsuranceInvestmentPromo(body)) return true
        if (SmsRules.contains("(?i)get\\s+rs\\.?\\s*[\\d,]+.*credited to your bank a/c at\\s*\\d+%", body)) {
            return true
        }
        if (SmsRules.contains("(?i)\\bcan be credited\\b", body)) return true
        if (SmsRules.contains("(?i)bajaj finance personal loan", body)) return true
        if (SmsRules.contains("(?i)\\bpersonal\\s+loan\\b", body) &&
            SmsRules.contains("(?i)vap1\\.in|rupeeq\\.|trku\\.in", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\bpersonal\\s+loan\\b", body) &&
            SmsRules.contains("(?i)\\bcredited\\b", body) &&
            (SmsRules.contains("(?i)vap1\\.in|nxm1\\.in|rupeeq\\.|\\.in/[\\w/]+", body) ||
                !mentionsBankAccount(body))
        ) {
            return true
        }
        if (SmsRules.contains("(?i)credited in just\\s+\\d+\\s+min", body) &&
            SmsRules.contains("(?i)minimum documents|online process|\\bclick\\b|t&c", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)loan\\s+request\\b", body) &&
            SmsRules.contains("(?i)\\bmarketing\\b|verify your details|nxm1\\.in", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)credited to your loan account", body) &&
            !mentionsBankAccount(body) &&
            SmsRules.contains("(?i)loan\\s+request|approved", body)
        ) {
            return true
        }
        return isPersonalLoanMarketingSpam(body)
    }

    /** Action amount for branded-wallet credit alerts (not running balance). */
    fun walletInfoCreditAmount(body: String): Long? {
        if (!isNonBankWalletCredit(body)) return null
        SmsRules.regex("(?i)gift\\s+card\\s+of\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)").findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex(
            "(?i)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+is\\s+credited\\s+to\\s+your\\s+\\w+\\s+wallet",
        ).findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex(
            "(?i)credited\\s+(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+to\\s+your\\s+wallet\\b",
        ).findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex(
            "(?i)(?:rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+(?:added|credited)\\s+to\\s+(?:your\\s+)?\\w+\\s+wallet",
        ).findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex(
            "(?i)(?:rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+cashback\\s+credited\\s+to\\s+google\\s+pay\\s+balance",
        ).findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { return it }
        }
        return null
    }

    fun walletCreditMerchantLabel(body: String): String? = when {
        SmsRules.contains("(?i)cut & style|app\\.cradlee\\.com", body) -> "Cut & Style"
        SmsRules.contains("(?i)\\bplay on mpl\\b|mplplay\\.in", body) -> "MPL"
        SmsRules.contains("(?i)vijay sales-pay|powered by gyftr", body) -> "Vijay Sales"
        SmsRules.contains("(?i)\\bgyftr\\b", body) -> "GyFTR"
        SmsRules.contains("(?i)pokerbaazi wallet", body) -> "PokerBaazi"
        SmsRules.contains("(?i)payzapp prepaid wallet", body) -> "PayZapp"
        else -> null
    }

    fun bankTransferChannelMerchant(body: String): String? {
        SmsRules.regex("(?i)\\bby\\s+(TRFR|CASH\\s+DEP|CASH\\s+WDL|ATM\\s+WDL|NEFT|IMPS|RTGS)(?:\\.|\\s+Avl|\\s*$)")
            .findPart(body)?.let { m ->
                return when (m.groupValues[1].uppercase().replacePart(SmsRules.regex("\\s+"), " ")) {
                    "TRFR" -> "Transfer"
                    "CASH DEP" -> "Cash deposit"
                    "CASH WDL", "ATM WDL" -> "Cash withdrawal"
                    "NEFT" -> "NEFT"
                    "IMPS" -> "IMPS"
                    "RTGS" -> "RTGS"
                    else -> cleanMerchant(m.groupValues[1])
                }
            }
        if (SmsRules.contains("(?i)\\bTwds\\s+CHQ\\s+No", body)) return "Cheque payment"
        return null
    }

    /** Merchant/app refund SMS — bank reversal SMS is the real transaction. */
    fun isMerchantRefundNotice(body: String): Boolean {
        if (!SmsRules.contains("(?i)\\brefund\\b", body)) return false
        if (SmsRules.regex(
                "(?i)refund\\s+of\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+credited\\s+to\\s+a/c",
            ).matchesPart(body)
        ) {
            return false
        }
        if (mentionsBankAccount(body)) return false
        if (SmsRules.contains("(?i)debited from|credited to your\\s+\\w+\\s+bank\\s+a\\s*/\\s*c", body)) {
            return false
        }
        if (SmsRules.contains("(?i)\\b(?:your\\s+)?a\\s*/\\s*c\\s+(?:no\\.?|xx|\\*)", body)) return false
        return SmsRules.contains("(?i)(?:refund\\s+of\\s+(?:rs\\.?|inr)|for your\\s+\\w+\\s+order)", body) ||
            SmsRules.contains("(?i)refund of rs.*initiated against your booking", body) ||
            SmsRules.contains("(?i)(?:processed|initiated)\\s+(?:a\\s+)?refund\\s+of\\s+(?:rs\\.?|inr)", body) ||
            SmsRules.contains("(?i)security deposit refund of amount", body) ||
            SmsRules.contains("(?i)processed your refund request of rs", body) ||
            SmsRules.contains("(?i)your refund for the order", body)
    }

    /** GyFTR / brand-PAY stored-value credits — not a bank account movement. */
    fun isGyFtrGiftWalletCredit(body: String): Boolean {
        if (SmsRules.contains("(?i)powered by gyftr", body)) return true
        return SmsRules.contains("(?i)credit\\s+alert", body) &&
            SmsRules.contains("(?i)added to your\\s+[^\\n]+-pay\\s+account", body)
    }

    fun isCars24TestDriveBooking(body: String): Boolean =
        SmsRules.contains("(?i)cars24", body) &&
            SmsRules.contains("(?i)test\\s+drive", body) &&
            SmsRules.contains("(?i)(?:booking|order\\s+id|received your booking)", body)

    fun isNobrokerRentPaymentNotice(body: String): Boolean =
        SmsRules.contains("(?i)nobroker\\s+pay", body) &&
            (SmsRules.contains("(?i)rent\\s+payment", body) ||
                SmsRules.contains("(?i)successfully received your payment", body))

    /** IPO application money received / UPI block notice — not an account credit yet. */
    fun isIpoApplicationReceived(body: String): Boolean =
        SmsRules.contains("(?i)\\bipo\\b", body) &&
            SmsRules.contains("(?i)app\\s+no", body) &&
            SmsRules.contains("(?i)for\\s+rs\\s*[\\d,]+(?:\\.\\d+)?\\s+received", body)

    fun isSbmPassiveBankCredit(body: String): Boolean =
        SmsRules.contains("(?i)sbm bank \\(india\\)|sbm bank india", body) &&
            SmsRules.contains("(?i)Info:[^:]+:(?:Int\\.Pd|PenalChargeColl)", body)

    /** Promo / loyalty wallet or points credits — not a bank ledger movement. */
    fun isWalletMarketingCredit(body: String): Boolean {
        if (isGyFtrGiftWalletCredit(body)) return true
        if (SmsRules.contains("(?i)unlock\\s+.+?credit\\s+card", body) &&
            SmsRules.contains("(?i)(?:cashback|neu\\s*coins?|get it now)", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)(?:get|claim)\\s+\\d+x\\s+reward\\s+points", body) &&
            SmsRules.contains("(?i)apply for|claim card", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)apply for\\s+sbi card", body)) return true
        if (SmsRules.contains("(?i)get\\s+rs\\.?\\s*[\\d,]+.*credited to your bank a/c at\\s*\\d+%", body)) {
            return true
        }
        if (SmsRules.contains("(?i)play,\\s*score and win", body)) return true
        if (SmsRules.contains("(?i)(?:extra|free)\\s+cliq\\s+cash", body) &&
            SmsRules.contains("(?i)credited:", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)you'?ve received cashback worth", body) &&
            SmsRules.contains("(?i)shop now:", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)expiry alert:.*credited.*unused.*wallet", body)) return true
        if (SmsRules.contains("(?i)1mgcash credited", body)) return true
        if (SmsRules.contains("(?i)free\\s+zepto\\s+cash credited", body)) return true
        if (SmsRules.contains("(?i)credited with\\s+\\d+\\s+smiles\\s+worth", body)) return true
        if (SmsRules.contains("(?i)credited\\s+rs\\.?\\s*[\\d,]+.*bigbasket\\s+wallet", body) &&
            SmsRules.contains("(?i)not able to deliver", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)pre-credited\\s+\\d+\\s+pts", body)) return true
        if (SmsRules.contains("(?i)power club\\s+(?:silver|gold)", body) &&
            SmsRules.contains("(?i)earn\\s+\\d+\\s+points", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)exclusive coupon for inr\\s*[\\d,]+\\s+voucher", body)) return true
        if (SmsRules.contains("(?i)will be charged for the cancelled ride", body)) return true
        if (SmsRules.contains("(?i)thank you for using your citi card", body) &&
            SmsRules.contains("(?i)you have spent rs", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)payment of inr\\s*[\\d,]+ was received for card", body) &&
            SmsRules.contains("(?i)earned\\s+\\d+\\s+cred\\s+coins", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)dhani cash has been debited", body) &&
            SmsRules.contains("(?i)monthly expiry", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)credited\\s+to\\s+your\\s+jupiter account", body) &&
            SmsRules.contains("(?i)happy banking", body)
        ) {
            return true
        }
        return false
    }

    /** Biller/app payment confirmation — not the bank debit/credit SMS. */
    fun isBillerPaymentReceipt(body: String): Boolean {
        if (mentionsBankAccount(body)) return false
        if (SmsRules.contains("(?i)\\bdebited from\\b|\\bcredit\\s+card\\s+\\d", body)) return false
        return SmsRules.contains("(?i)we have received a payment of", body) ||
            SmsRules.contains("(?i)payment of .+ is updated against your", body) ||
            SmsRules.contains("(?i)bill of .+ is successfully processed for your", body) ||
            SmsRules.contains("(?i)payment of .+ done via upi has been processed", body) ||
            SmsRules.contains("(?i)we have processed rs.*for your airtel", body) ||
            SmsRules.contains("(?i)your payment\\(id-", body) &&
            SmsRules.contains("(?i)is successful", body) ||
            SmsRules.contains("(?i)thank you for your payment of", body) ||
            SmsRules.contains("(?i)thanks for payment of rs.*at .+\\. your wallet", body) ||
            SmsRules.contains("(?i)we have received your\\s+.+?\\s+order\\s+", body) ||
            SmsRules.contains("(?i)received rs\\.?\\s*[\\d,]+.*against new registration fee", body) ||
            SmsRules.contains("(?i)we have received online payment of rs", body) ||
            SmsRules.contains("(?i)payment of inr\\s*[\\d,]+(?:\\.\\d{1,2})? has been received via upi", body) ||
            SmsRules.contains("(?i)refund amount of rs.*has been processed successfully", body)
    }

    fun isUtilityBillGenerated(body: String): Boolean =
        SmsRules.contains("(?i)bill for your .+ has been generated", body) &&
            SmsRules.contains("(?i)amount to be paid", body)

    fun isSubscriptionBillInfo(body: String): Boolean =
        SmsRules.contains("(?i)subscription is about to end", body) &&
            SmsRules.contains("(?i)will be added to your .+ bill", body)

    fun isCdslShareDebitInfo(body: String): Boolean =
        SmsRules.regex("(?i)^CDSL:\\s*Debit in a/c").matchesPart(body.trim())

    fun isBankRefundInitiated(body: String): Boolean =
        SmsRules.regex("(?i)^refund\\s+initiated:").matchesPart(body.trim()) &&
            (mentionsBankAccount(body) || SmsRules.contains("(?i)\\bcredit\\s+card\\b", body))

    private val UTIL_AIRTEL_DTV = Regex("(?i)due date for airtel digitaltv")
    private val UTIL_LANDLINE_BILL = Regex("(?i)landline bill payment of rs")
    private val UTIL_WAS_DUE_PAY = Regex("(?i)was due by|please pay")
    private val UTIL_HAS_BEEN_BILLED = Regex("(?i)has been billed(?:\\s+with\\s+(?:rs\\.?|inr))?")
    private val UTIL_DUE_DATE = Regex("(?i)due date")
    private val UTIL_PAYMENT_RECEIVED = Regex("(?i)\\bpayment\\s+of\\s+.+\\s+received\\b")
    private val UTIL_BILL_OF_RS = Regex("(?i)\\bbill\\s+of\\s+(?:rs\\.?|inr)")
    private val UTIL_BILL_PAYMENT_RS = Regex("(?i)bill payment of rs")
    private val UTIL_ALREADY_PAID = Regex(
        "(?i)\\b(?:debited|paid|successful|successfully\\s+processed|payment\\s+of\\s+.+\\s+received)\\b",
    )
    private val UTIL_DUE_REMINDER = Regex(
        "(?i)\\b(?:due|overdue|reminder|clear\\s+your\\s+bill|pay\\s+now|pay\\s+immediately|is\\s+due\\s+today|" +
            "bill\\s+payment\\s+reminder|was\\s+due\\s+on|don't\\s+lose)",
    )

    fun isUtilityBillDueReminder(body: String): Boolean {
        if (UTIL_AIRTEL_DTV.matchesPart(body)) return true
        if (UTIL_LANDLINE_BILL.matchesPart(body) && UTIL_WAS_DUE_PAY.matchesPart(body)) {
            return true
        }
        if (UTIL_HAS_BEEN_BILLED.matchesPart(body) &&
            UTIL_DUE_DATE.matchesPart(body) &&
            !UTIL_PAYMENT_RECEIVED.matchesPart(body)
        ) {
            return true
        }
        if (!UTIL_BILL_OF_RS.matchesPart(body) && !UTIL_BILL_PAYMENT_RS.matchesPart(body)) {
            return false
        }
        if (UTIL_ALREADY_PAID.matchesPart(body)) {
            return false
        }
        return UTIL_DUE_REMINDER.matchesPart(body)
    }

    fun isWalletBalancePayment(body: String): Boolean =
        SmsRules.contains("(?i)(?:using|from)\\s+(?:apay balance|amazon pay balance|zomato money balance)", body) ||
            SmsRules.contains("(?i)apay balance is successful", body) ||
            SmsRules.contains("(?i)zomato money balance is successful", body) ||
            SmsRules.contains("(?i)has been deducted from your swiggy money", body) ||
            SmsRules.contains("(?i)has been debited from your swiggy money", body) ||
            SmsRules.contains("(?i)debited from your amazon pay balance", body) ||
            SmsRules.contains("(?i)paid from paytm wallet\\b", body) ||
            SmsRules.contains("(?i)transferred from your paytm wallet to a/c", body) ||
            SmsRules.contains("(?i)used from zip by mobikwik", body) ||
            SmsRules.contains("(?i)debited from(?: your)?\\s+paytm wallet", body) ||
            SmsRules.contains("(?i)debited from(?: your)?\\s+mobikwik wallet", body) ||
            SmsRules.contains("(?i)debited from wallet for", body) ||
            SmsRules.contains("(?i)amazon pay balance:", body) ||
            SmsRules.contains("(?i)spent at\\s+", body) && SmsRules.contains("(?i)amazon pay balance", body) ||
            SmsRules.contains("(?i)swiggy money:[^.\\n]{0,96}?paid from wallet", body) ||
            SmsRules.contains("(?i)for payment to\\s+", body) &&
                SmsRules.contains("(?i)\\bwallet\\b", body) ||
            SmsRules.regex(
                "(?i)\\bpaid\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+at\\s+[^.\\n]{0,80}\\bfrom\\s+wallet\\b",
            ).matchesPart(body) ||
            SmsRules.contains("(?i)\\bloaded\\s+in\\s+\\w+\\s+wallet\\b", body) ||
            SmsRules.contains("(?i)\\badded\\s+to\\s+\\w+\\s+wallet\\b", body) ||
            SmsRules.regex("(?i)\\btransferred\\s+from\\b[^.\\n]{0,80}\\bwallet\\b[^.\\n]{0,40}\\bbank\\b")
                .matchesPart(body)

    fun walletDebitInstitution(body: String): String? = when {
        SmsRules.contains("(?i)swiggy\\s+money", body) -> "Swiggy"
        SmsRules.contains("(?i)amazon pay balance|apay balance", body) -> "Amazon Pay"
        SmsRules.contains("(?i)paytm wallet", body) -> "Paytm"
        SmsRules.contains("(?i)zomato money|zomato credits", body) -> "Zomato"
        SmsRules.contains("(?i)mobikwik", body) -> "MobiKwik"
        SmsRules.contains("(?i)phonepe wallet", body) -> "PhonePe"
        SmsRules.contains("(?i)freecharge", body) -> "Freecharge"
        SmsRules.contains("(?i)jiomoney", body) -> "JioMoney"
        SmsRules.contains("(?i)ola money", body) -> "Ola Money"
        SmsRules.contains("(?i)airtel money", body) -> "Airtel"
        SmsRules.contains("(?i)bharatpe wallet", body) -> "BharatPe"
        SmsRules.contains("(?i)google pay balance", body) -> "Google Pay"
        SmsRules.regex("(?i)(?:amazon pay later|flipkart pay later|paytm postpaid|uni card|slice account|cred cash)")
            .matchesPart(body) -> null
        else -> null
    }

    fun walletPaymentMerchant(body: String): String? {
        genericWalletSpendMerchant(body)?.let { return it }
        SmsRules.regex("(?i)paid from paytm wallet to merchant\\s+(.+?)\\.").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)for order[^.\\n]{0,80}\\bat\\s+([A-Za-z0-9][A-Za-z0-9 &_-]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        return when {
            SmsRules.contains("(?i)apay balance|at a\\.in\\b", body) &&
                !SmsRules.contains("(?i)spent at\\s+", body) -> "Amazon"
            SmsRules.contains("(?i)zomato money", body) -> "Zomato"
            SmsRules.contains("(?i)swiggy\\s+money", body) -> "Swiggy"
            else -> null
        }
    }

    fun isEpfPassbookStatement(body: String): Boolean =
        SmsRules.contains("(?i)passbook\\s+balance\\s+against", body) &&
            SmsRules.contains("(?i)contribution\\s+of\\s+(?:rs\\.?|inr)", body)

    fun isRazorpaySubscriptionMandate(body: String): Boolean =
        SmsRules.contains("(?i)subscription to .+ is successful", body) &&
            SmsRules.contains("(?i)recurring subscription payments will be automatically charged", body)

    fun isPersonalLoanMarketingSpam(body: String): Boolean =
        SmsRules.contains("(?i)get personal loan upto rs", body) &&
            SmsRules.contains("(?i)(?:click to know more|get started now)", body) &&
            SmsRules.contains("(?i)https?://", body)

    private fun canaraSyndicateMerchant(body: String): String? {
        if (SmsRules.contains("(?i)\\bfor\\s+Service\\s+Charges\\b", body)) return "Bank charges"
        if (SmsRules.contains("(?i)\\bby\\s+CASH\\s+WDL\\b", body)) return "Cash withdrawal"
        if (SmsRules.contains("(?i)\\bby\\s+I/W CLG CHQ\\b", body) &&
            !SmsRules.contains("(?i)\\bpaid\\s+to\\b", body)
        ) {
            return "Cheque clearing"
        }
        SmsRules.regex("(?i)\\bpaid\\s+to\\s+(.+?)\\s*\\.\\s*(?:Avl|Avl\\.)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        if (SmsRules.contains("(?i)\\bby\\s+Interest\\b", body)) return "Interest"
        return null
    }

    private fun canaraNeftCreditMerchant(body: String): String? {
        SmsRules.regex("(?i)by\\s+NEFT:[^:]+:([^.;]+)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)by\\s+RTGS:[^:]+:([^.;]+)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    private fun sbiVpaSentMerchant(body: String): String? {
        SmsRules.regex("(?i)sent to\\s+VPA\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1].substringBefore("@"))
        }
        return null
    }

    /** Paytm Payments Bank (AD-PAYTMB): `Rs.N sent to payee from PPBL a/c`. */
    private fun ppblPaytmMerchant(body: String): String? {
        SmsRules.regex(
            "(?i)received\\s+rs\\.?\\s*[\\d,#]+(?:\\.\\d{1,2})?\\s+in your a/c[^.\\n]*?\\s+from\\s+(.+?)\\s+a/c",
        ).findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        if (!SmsRules.contains("(?i)\\b(?:PPBL|paytm payments bank|m\\.paytm\\.me)\\b", body)) return null
        SmsRules.regex("(?i)rs\\.?\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+sent\\s+to\\s+([^\\s;]+)").findPart(body)?.let {
            val payee = it.groupValues[1]
            if (payee.contains("@")) return cleanMerchant(payee.substringBefore("@"))
            return cleanMerchant(payee)
        }
        SmsRules.regex("(?i)rs\\.?\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+received\\s+from\\s+(.+?)\\s+in\\s+PPBL").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex(
            "(?i)received\\s+rs\\.?\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+in your a/c\\s+\\S+\\s+from\\s+(.+?)\\s+a/c",
        ).findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        if (SmsRules.contains("(?i)credited to your a/c.*as refund", body) &&
            SmsRules.contains("(?i):\\s*PPBL", body)
        ) {
            return "Paytm Payments Bank"
        }
        return null
    }

    /** HDFC card UPI spend: `Txn Rs… At payee@pty by UPI` (multiline or single line). */
    private fun hdfcCardUpiAtMerchant(body: String): String? {
        if (!SmsRules.contains("(?i)\\bTxn\\s+Rs", body)) return null
        SmsRules.regex("(?i)\\bAt\\s+\\*?([a-z0-9._*-]+@[a-z0-9]+)").findPart(body)?.let {
            val raw = it.groupValues[1].trim().removePrefix("*")
            if (raw.equals("NA", ignoreCase = true)) return null
            return cleanMerchant(raw.substringBefore("@"))
        }
        SmsRules.regex("(?i)\\bAt\\s+(?!\\d{1,2}-)([A-Za-z][^\\n]+?)\\s+by\\s+UPI").findPart(body)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.equals("NA", ignoreCase = true)) return null
            return cleanMerchant(raw)
        }
        return null
    }

    private fun sbmCreditMerchant(body: String): String? {
        if (!SmsRules.contains("(?i)sbm bank \\(india\\)|sbm bank india", body)) return null
        if (SmsRules.contains("(?i)Info:[^:]+:Int\\.Pd", body)) return "Interest"
        if (SmsRules.contains("(?i)Info:[^:]+:PenalChargeColl", body)) return "Bank charges"
        if (SmsRules.contains("(?i)Info:IMPS", body)) return "IMPS transfer"
        if (SmsRules.contains("(?i)Info:PG_", body)) return "Online payment"
        return "SBM Bank"
    }

    private fun sbiUpiTransferMerchant(body: String): String? {
        if (SmsRules.contains("(?i)debited@SBI UPI", body) &&
            !SmsRules.contains("(?i)transfer to\\s+", body)
        ) {
            return "SBI UPI"
        }
        if (!SmsRules.contains("(?i)\\b(?:debited@SBI UPI|transfer to)\\b", body)) return null
        SmsRules.regex("(?i)transfer to\\s+(.+?)\\s+Ref").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    private fun brandedWalletTxnMerchant(body: String): String? = when {
        SmsRules.contains("(?i)debited from your MobiKwik wallet", body) -> "MobiKwik"
        SmsRules.contains("(?i)debited from your PayZapp wallet", body) -> "PayZapp"
        SmsRules.contains("(?i)debited from your Swiggy Money", body) -> "Swiggy"
        SmsRules.contains("(?i)Dear Swiggy customer, your refund", body) -> "Swiggy"
        else -> null
    }

    private fun iciciCardSpendMerchant(body: String): String? {
        SmsRules.regex(
            "(?i)(?:Rs\\s*[\\d,]+(?:\\.\\d+)?|INR\\s*[\\d,]+(?:\\.\\d+)?)\\s+spent (?:on|using)\\s+" +
                "ICICI Bank Card[^.\\n]+?\\s+on\\s+\\d{1,2}-[A-Za-z]{3}-\\d{2,4}\\s+(?:on|at)\\s+([^.\\n]+?)\\.",
        ).findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex(
            "(?i)(?:Rs\\s*[\\d,]+(?:\\.\\d+)?|INR\\s*[\\d,]+(?:\\.\\d+)?)\\s+spent (?:on|using)\\s+" +
                "ICICI Bank Card[^.\\n]+?\\s+at\\s+([^.\\n]+?)\\.",
        ).findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    private fun merchantAppSignature(body: String): String? = when {
        SmsRules.contains("(?i)bookmyshow", body) -> "BookMyShow"
        SmsRules.contains("(?i)for your trip with Flynote", body) -> "Flynote"
        SmsRules.contains("(?i)for your Spectra A/C", body) -> "Spectra"
        SmsRules.contains("(?i)Doodhvale\\.com", body) -> "Doodhvale"
        SmsRules.contains("(?i)(?:Gift Code|Gift Voucher) from GyFTR", body) -> "GyFTR"
        SmsRules.contains("(?i)Thank you for using Vijay Sales-PAY", body) -> "Vijay Sales"
        SmsRules.contains("(?i)have been deducted from your airtel mobile balance", body) -> "Airtel"
        SmsRules.contains("(?i)recharge of rs.*successful for your jio number", body) -> "Jio"
        SmsRules.contains("(?i)towards the reversal of non-maintenance charges", body) -> "Bank reversal"
        SmsRules.contains("(?i)\\bby\\s+CASA CPS\\b", body) -> "CASA CPS"
        SmsRules.contains("(?i)deducted against irctc", body) -> "IRCTC"
        SmsRules.contains("(?i)(?:Refund Initiated|Team Myntra|^Myntra :)", body) -> "Myntra"
        SmsRules.contains("(?i)Amount deducted is Rs\\.?\\s*[\\d,]+(?:\\.\\d+)?\\s*-Easebuzz", body) -> "Easebuzz"
        else -> null
    }

    fun cardBillPaymentMerchant(body: String): String? {
        if (!SmsRules.contains("(?i)payment\\s+of\\s+(?:rs\\.?|inr)", body) &&
            !SmsRules.contains("(?i)thanks\\s+for\\s+(?:rs\\.?|inr)", body) &&
            !SmsRules.regex("(?i)^credit\\s+of\\s+(?:rs\\.?|inr)").matchesPart(body.trim())
        ) {
            if (!isBbpsCardBillPayment(body)) return null
        }
        SmsRules.regex("(?i)payment of Rs\\.?\\s*[\\d,]+(?:\\.\\d+)?\\s+received for your credit card").findPart(body)?.let {
            return "Credit card payment"
        }
        if (!SmsRules.contains("(?i)credit\\s+card|card\\s+no\\.?|card\\s+number|card\\s+ending", body)) {
            return null
        }
        if (!SmsRules.regex(
                "(?i)(?:received\\s+towards|was\\s+received\\s+for your|received\\s+via\\s+neft|" +
                    "credited\\s+to\\s+your\\s+credit\\s+card|has been processed on your)",
            ).matchesPart(body)
        ) {
            if (!isBbpsCardBillPayment(body)) return null
        }
        SmsRules.regex("(?i)(?:received\\s+towards your|was\\s+received for your)\\s+(.+?)\\s+(?:Credit\\s+)?Card")
            .findPart(body)?.let {
                val bank = trimPartyText(it.groupValues[1])
                if (bank.isNotBlank() && !bank.equals("credit", ignoreCase = true)) return cleanMerchant(bank) ?: "Credit card payment"
            }
        SmsRules.regex("(?i)(?:credited|processed)\\s+on your\\s+(.+?)\\s+Credit\\s+Card").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1])) ?: "Credit card payment"
        }
        institutionForBody(body, "")?.let { return it }
        SmsRules.regex("(?i)-\\s*([A-Za-z][A-Za-z ]{1,24})\\s*$").findPart(body.trim())?.let {
            return cleanMerchant(it.groupValues[1])
        }
        return "Credit card payment"
    }

    private fun lenderOrAppPrefixMerchant(body: String): String? {
        SmsRules.regex("(?i)^([A-Za-z][A-Za-z0-9 &./]+?):").findPart(body.trim())?.let {
            val label = cleanMerchant(it.groupValues[1].trim()) ?: return null
            if (label.equals("UPDATE", ignoreCase = true) ||
                label.equals("ALERT", ignoreCase = true) ||
                label.equals("INFO", ignoreCase = true) ||
                label.startsWith("Refund Initiated", ignoreCase = true) ||
                label.startsWith("UPI Mandate", ignoreCase = true) ||
                label.equals("Money Transfer", ignoreCase = true) ||
                // "Amount Spent: Rs.130 … at SHOP": a field name, not who was paid.
                SmsRules.regex("(?i)^(?:amount|txn|transaction)?\\s*(?:spent|debited|credited|paid|amount|amt)$").matchesPart(label)
            ) {
                return null
            }
            if (SmsRules.regex("(?i)\\bbank\\b").matchesPart(label)) return null
            if (label.length in 2..28) return label
        }
        return null
    }

    private fun genericWalletSpendMerchant(body: String): String? {
        SmsRules.regex("(?i)for payment to\\s+(.+?)\\.").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)debited from wallet for\\s+(.+?)(?:\\.| Ref)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)paid from wallet to\\s+(.+?)(?:\\.|\\s*$)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)spent at\\s+(.+?)(?:\\.| on\\s+\\d)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)charged at\\s+(.+?)(?:\\.| on)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)debited from wallet for\\s+(.+?)(?:\\.| Ref|\\s*$)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)debited for\\s+(.+?)(?:\\.| on\\s+\\d| Ref)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)from UPI transfer by\\s+(.+?)(?:\\.|\\s*$)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)redeemed\\s+rs[^.\\n]{0,40}?against\\s+(.+?)(?:\\.|$)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)received from\\s+(.+?)\\s+settlement").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    private fun genericUpiPayeeMerchant(body: String): String? {
        if (SmsRules.regex("(?i)^money transfer:rs").matchesPart(body.trim())) return null
        SmsRules.regex("(?i)you\\s+paid\\s+rs[^.\\n]{0,80}?\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)(?:paid|payment)\\s+rs[^.\\n]{0,80}?\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)sent to\\s+([A-Za-z][A-Za-z0-9 ]+?)\\s+using\\b").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)from\\s+([a-z0-9._-]+@[a-z0-9]+)\\s+in your").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)for\\s+UPI\\s+to\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)UPI (?:txn )?failed for Rs[^.\\n]{0,48}?\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)UPI payment to\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)thru IMPS to\\s+(.+?)\\.").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    fun extractMerchant(body: String): String? {
        TxnLexicon.payeeMerchant(body)?.let { return it }
        namedInFixedPlace(body)?.let { return it }
        lenderOrAppPrefixMerchant(body)?.let { return it }
        genericWalletSpendMerchant(body)?.let { return it }
        SmsRules.regex("(?i)Money Transfer:Rs[^\\n]+?\\bto\\s+(.+?)\\s+Not").findPart(body)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.contains(':')) return raw
            return cleanMerchant(raw)
        }
        axisUpiRailMerchant(body)?.let { return it }
        axisDebitedTowardsMerchant(body)?.let { return it }
        canaraSyndicateMerchant(body)?.let { return it }
        sbmCreditMerchant(body)?.let { return it }
        canaraNeftCreditMerchant(body)?.let { return it }
        sbiVpaSentMerchant(body)?.let { return it }
        ppblPaytmMerchant(body)?.let { return it }
        sbiUpiTransferMerchant(body)?.let { return it }
        brandedWalletTxnMerchant(body)?.let { return it }
        hdfcCardUpiAtMerchant(body)?.let { return it }
        hdfcUsedRsUpiAtMerchant(body)?.let { return it }
        iciciCardSpendMerchant(body)?.let { return it }
        merchantAppSignature(body)?.let { return it }
        bankTransferChannelMerchant(body)?.let { return it }
        hdfcInfoFieldMerchant(body)?.let { return it }
        cardBillPaymentMerchant(body)?.let { return it }
        hdfcSentMerchant(body)?.let { return it }
        axisMultilineMerchant(body)?.let { return it }
        interAccountDestMerchant(body)?.let { return it }
        genericUpiPayeeMerchant(body)?.let { return it }
        SmsRules.regex("(?i)Used Rs[^\\n]+?\\bAt\\s+(.+?)\\s+by\\s+UPI").findPart(body)?.let {
            val raw = it.groupValues[1].trim()
            if (raw.contains("@")) return cleanMerchant(raw.substringBefore("@"))
            return cleanMerchant(raw)
        }
        SmsRules.regex("(?i)Money Transfer:Rs[^\\n]+?\\bto\\s+(.+?)\\s+Not").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)Thanks for paying Rs[^\\n]+?\\bto\\s+(.+?)\\s+via").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)Payment of Rs\\.?[^\\n]+?\\bto\\s+(.+?)\\s+for\\s+SI").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)spent Rs\\.?[^\\n]+?via Debit Card[^\\n]+?\\bat\\s+([A-Za-z0-9.]+)\\s+on").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)you'?ve spent\\s+inr\\s+[\\d,#]+(?:\\.\\d+)?\\s+at\\s+(.+?)\\s+on\\s+").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)Transaction Reversed![^\\n]*?\\bBy\\s+(.+?)\\s+On\\s+\\d{4}").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)refunded by UPI-([^\\s&]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)for RTGS\\s+Cr-(?:[^-]+)-([^-]+)-").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)\\bFor\\s+IMPS\\s*-\\s*([^\\n.]+)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)(?:^|\\n)From\\s+([a-z0-9._-]+)@([a-z0-9]+)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)on\\s+\\d{1,2}-[A-Za-z]{3}-\\d{2,4}\\s+on\\s+([^.\\n]+)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)on\\s+\\d{1,2}-[A-Za-z]{3}-\\d{2,4}\\s+at\\s+([^.\\n]+)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        interAccountDestMerchant(body)?.let { return it }
        SmsRules.regex("(?i)\\bTo\\s+(.+?)\\s+On\\s+\\d").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)\\bTo\\s+(.+?)\\s+UPI\\s+Ref").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1].trim())
        }
        axisUpiRailMerchant(body)?.let { return it }
        SmsRules.regex("(?i)ending\\s+\\d{4}\\s+at\\s+([A-Za-z0-9]+)\\s+on\\s+").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\nAt\\s+([^\\n]+)").findPart(body)?.let {
            val v = trimPartyText(it.groupValues[1])
            if (v.contains("@")) return null
            return cleanMerchant(v)
        }
        SmsRules.regex("(?i)\\bat\\s+([A-Za-z][A-Z0-9]+)\\s+on\\s+\\d{4}").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\bAt\\s+_?([A-Za-z][^\\n.]{1,60})").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)towards\\s+(.+?)(?:\\.|\\s+UMRN:|\\s+Ref|$)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        SmsRules.regex("(?i)\\bsuccess!?\\s+for\\s+([A-Za-z][A-Za-z0-9 ]+?)\\s+txn\\b").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)^For\\s+([^\\n]+?)(?:\\s+Txn|\\s*$)").findPart(body.trim())?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\bfor\\s+([A-Za-z][A-Za-z0-9 ]+?)\\s+txn\\b").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        merchantLegacy(body)?.let { return it }
        return null
    }

    /** Banks that always print the other party between the same two words. */
    private fun namedInFixedPlace(body: String): String? {
        if (SmsRules.contains("(?i)\\bdebited\\b[^\\n]{0,60}\\bagainst\\s+cheque\\s+no", body)) return "Cheque payment"
        if (SmsRules.contains("(?i)\\b(?:sms|operation)\\s+charge\\s+of\\b[\\s\\S]{0,120}\\bdebited\\s+from\\s+your", body)) return "Bank charges"
        if (SmsRules.contains("(?i)^cheque\\s+no\\b[^\\n]{0,60}\\bis\\s+credited\\s+to\\s+your", body)) return "Cheque deposit"
        // HSBC card: "used at MERCHANT for INR 250.00 on …".
        val m = SmsRules.regex("(?i)\\bcard\\s+[x*\\d]{4,}\\s+used\\s+at\\s+(.{2,60}?)\\s+for\\s+[A-Z]{3}\\s*[\\d,]").findPart(body)
            // HDFC card: "At MERCHANT In: CITY Date: …".
            ?: SmsRules.regex("(?i)\\bcard\\s+[x*\\d]{4,}\\s+at\\s+(.{2,60}?)\\s+in:").findPart(body)
            // PNB: "to NAME thru UPI" / "by NAME thru UPI".
            ?: SmsRules.regex("(?i)\\b(?:to|by)\\s+([A-Za-z][A-Za-z .&'-]{1,60}?)\\s+thru\\s+UPI\\b").findPart(body)
            // HDFC shop QR: "You have received Rs. 80 via … from NAME . RRN-…".
            ?: SmsRules.regex("(?i)\\breceived\\s+rs[^\\n]{0,80}?\\bvyapar\\s+from\\s+(.{2,60}?)\\s*\\.?\\s*RRN").findPart(body)
            // HDFC card refund: "refunded by MERCHANT   CITY   IN on 04/JUN/2026 & adjusted".
            ?: SmsRules.regex("(?i)\\brefunded\\s+by\\s+(?!UPI)([A-Za-z].{1,60}?)(?:-\\d[\\d-]*|\\s{2,}[^\\n]{0,40}?)?\\s+on\\s+\\d{1,2}/").findPart(body)
            ?: SmsRules.regex("(?i)\\bfor\\s+NEFT\\s+Cr-[^-\\n]+-([A-Za-z][^-\\n]{2,60})-").findPart(body)
            // ICICI: "debited … MPS*SHOP. Bal Rs" / "credited … by NAME linked to mobile number".
            ?: SmsRules.regex("(?i)\\bMPS\\*([A-Za-z][^.*\\n]{1,40}?)\\s*\\.\\s*Bal\\b").findPart(body)
            ?: SmsRules.regex("(?i)\\bcredited\\b[^\\n]{0,60}?\\bby\\s+([A-Za-z][A-Za-z .]{1,40}?)\\s+linked\\s+to\\s+mobile\\b").findPart(body)
            // HDFC dividends and interest: "for ACH C- ACME BONDS-123".
            ?: SmsRules.regex("(?i)\\bfor\\s+ACH\\s+C-\\s*([A-Za-z][^\\n]{2,60}?)-[A-Z0-9]+\\s*\\.").findPart(body)
            // Saraswat: "towards TO NAME Bal is INR" / "BY NAME Bal is INR".
            ?: SmsRules.regex("(?i)\\b(?:towards\\s+to|by)\\s+([A-Za-z][A-Za-z .&]{1,50}?)\\.?\\s+(?:(?:your\\s+)?current\\s+)?Bal\\s+is\\b").findPart(body)
        return m?.let { cleanMerchant(it.groupValues[1]) }
    }

    /** HDFC / PPBL "Sent Rs…" multiline (To on its own line) and inline `to … from`. */
    private fun hdfcSentMerchant(body: String): String? {
        if (!SmsRules.contains("(?i)(?:^|\\n)Sent\\s+Rs\\.?", body)) return null
        val head = body.lines().firstOrNull()?.trim().orEmpty()
        SmsRules.regex("(?i)Sent\\s+Rs\\.?[^\\n]+?\\bto\\s+(.+?)\\s+from\\b").findPart(head)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.contains("@")) return cleanMerchant(raw.substringBefore("@"))
            return cleanMerchant(raw)
        }
        SmsRules.regex("(?i)Sent\\s+Rs\\.?[^\\n]+?\\bto\\s+(.+?)\\s+UPI\\s+Ref").findPart(head)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.contains("@")) return cleanMerchant(raw.substringBefore("@"))
            return cleanMerchant(raw)
        }
        SmsRules.regex("(?i)Sent\\s+Rs\\.?[^\\n]+?\\bTo\\s+(.+?)\\s+On\\s+").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        val skipTo = SmsRules.regex("(?i)^to\\s+(?:check\\s+balance|dispute)")
        for (line in body.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
            SmsRules.regex("(?i)^To\\s+(.+)$").findPart(line)?.let { m ->
                if (skipTo.matchesPart(line)) return@let
                return cleanMerchant(trimPartyText(m.groupValues[1]))
            }
        }
        return null
    }

    private fun axisUpiRailMerchant(body: String): String? =
        SmsRules.regex("(?i)UPI/P2[AM]/[0-9]+/([^/\n|]+)").findPart(body)?.let {
            // The name can share its line with the bank's footer: "…/ASHA RAO Not you? SMS BLOCKUPI …".
            val raw = trimPartyText(it.groupValues[1].replace(Regex("(?i)\\s+not\\s+you\\b.*$"), ""))
            val name = raw.substringAfterLast('/').trim().ifBlank { raw }
            cleanMerchant(name)
        }

    private fun axisDebitedTowardsMerchant(body: String): String? {
        SmsRules.regex("(?i)\\bdebited towards\\s+(.+?)\\s+for\\s+(?:inr|rs\\.?)\\s*[\\d,]").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    private fun axisMultilineMerchant(body: String): String? {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        SmsRules.regex("(?i)^spent\\s+inr\\s+[\\d,#]+(?:\\.\\d+)?\\s+at\\s+(.+)$").findPart(lines.first())?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        val skipLine = SmsRules.regex(
            "(?i)^(axis bank|avl|not you|whatsapp|query|spent inr|debit inr|inr\\s+[\\d,]+|" +
                "card no\\.?|credit card|a/c|helpline|call)",
        )
        val dateLine = SmsRules.regex("""\d{2}-\d{2}-\d{2}(?:[, ]\s*\d{2}:\d{2}:\d{2})?""")
        val dateIdx = lines.indexOfFirst { dateLine.matchesPart(it) }
        if (dateIdx >= 0 && dateIdx + 1 < lines.size) {
            val candidate = lines[dateIdx + 1]
            if (!skipLine.matchesPart(candidate)) {
                SmsRules.regex("(?i)^UPI/P2[AM]/\\d+/[^/\\n]+/([^/\\n|]+)").findPart(candidate)?.let {
                    return cleanMerchant(trimPartyText(it.groupValues[1]))
                }
                return cleanMerchant(candidate)
            }
        }
        val anchor = lines.indexOfFirst {
            SmsRules.regex("(?i)^(spent|debit)\\s+inr").matchesPart(it) ||
                SmsRules.regex("(?i)axis bank (?:card|a/c)").matchesPart(it)
        }
        if (anchor >= 0) {
            for (i in anchor + 1 until lines.size) {
                val line = lines[i]
                if (skipLine.matchesPart(line) || dateLine.matchesPart(line)) continue
                SmsRules.regex("(?i)^to\\s+(.+)$").findPart(line)?.let {
                    return cleanMerchant(trimPartyText(it.groupValues[1]))
                }
                return cleanMerchant(line)
            }
        }
        return null
    }

    fun interAccountDestMerchant(body: String): String? {
        val m = SmsRules.regex("(?i)\\bto\\s+a/c\\s+\\*+([0-9]{4})").findPart(body) ?: return null
        return "Account ••${m.groupValues[1]}"
    }

    fun axisFixedDepositMerchant(body: String): String? {
        if (!SmsRules.contains("(?i)\\b(?:IBB|MOB|SID|INB)-TD/", body)) return null
        return "Fixed deposit"
    }

    private fun merchantLegacy(body: String): String? {
        vpa(body)?.let { return it.substringBefore("@") }
        SmsRules.regex("(?i)(?:^|\\n)\\s*To\\s+(.+)").findPart(body)?.let {
            val v = trimPartyText(it.groupValues[1])
            if (!v.contains("@")) return cleanMerchant(v)
        }
        SmsRules.regex("(?i)\\bat\\s+(?!\\d{1,2}:\\d{2})([A-Za-z].*)").findPart(body)?.let {
            return cleanMerchant(trimPartyText(it.groupValues[1]))
        }
        return null
    }

    fun personPayeeFromBody(body: String): String? {
        fun maybePerson(raw: String): String? {
            val name = cleanMerchant(trimPartyText(raw)) ?: return null
            return name.takeIf { looksLikePersonPayee(it) }
        }
        fun maybePersonFromUpiInfo(raw: String): String? {
            val name = displayNameFromSmsCaps(trimPartyText(raw)) ?: cleanMerchant(trimPartyText(raw)) ?: return null
            return name.takeIf { looksLikePersonPayee(it) }
        }
        SmsRules.regex("(?i)(?:Info:\\s*|\\bfor\\s+)UPI-([^-]+)-[a-z0-9._-]+@[a-z0-9]+").findPart(body)?.let {
            maybePersonFromUpiInfo(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex("(?i)trf\\s+to\\s+([^\\n.]+?)\\s+Refno").findPart(body)?.let { return maybePerson(it.groupValues[1]) }
        SmsRules.regex("(?i)trf\\s+to\\s+(.+)").findPart(body)?.let {
            val v = trimPartyText(it.groupValues[1])
            val trimmed = if (SmsRules.regex("(?i)refno").matchesPart(it.groupValues[1])) {
                v.substringBefore(" Refno", "").substringBefore(" refno", "")
            } else {
                v
            }
            maybePerson(trimmed)?.let { return it }
        }
        SmsRules.regex("(?i)UPI/P2[AM]/\\d+/([^.\n|]+)").findPart(body)?.let { return maybePerson(it.groupValues[1]) }
        // "… Dr. INR 500.00 on 15/12/26 to RAVI KUMAR; UPI: 634…" / "… credited with … from RAVI KUMAR; UPI:…"
        SmsRules.regex("(?i)\\b(?:to|from)\\s+([^;@\\n]{2,60}?)\\s*\\.?\\s*;\\s*UPI\\s*:").findPart(body)?.let {
            maybePerson(it.groupValues[1])?.let { return it }
        }
        SmsRules.regex("(?i)(?:^|\\n)\\s*From\\s+(.+)").findPart(body)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (raw.contains("@")) return null
            if (SmsRules.regex("(?i)^(HDFC|ICICI|Axis|Kotak|SBI|Bank)").matchesPart(raw)) return null
            return maybePerson(raw)
        }
        SmsRules.regex("(?i)\\bTo\\s+(.+?)\\s+On\\s+\\d").findPart(body)?.let { return maybePerson(it.groupValues[1]) }
        SmsRules.regex("(?i)(?:^|\\n)\\s*To\\s+(.+)").findPart(body)?.let {
            val raw = trimPartyText(it.groupValues[1])
            if (!raw.contains("@")) return maybePerson(raw)
        }
        SmsRules.regex("(?i)\\bTo\\s+(.+?)\\s+UPI\\s+Ref").findPart(body)?.let { return maybePerson(it.groupValues[1]) }
        return null
    }

    fun counterpartyName(body: String): String? = personPayeeFromBody(body)

    fun resolveCounterpartyForTxn(
        body: String,
        direction: String,
        merchant: String?,
        vpa: String?,
    ): String? {
        if (interAccountDestMerchant(body) != null) return null
        personPayeeFromBody(body)?.let { return it }
        if (direction == Direction.CREDIT && vpa != null &&
            merchant != null && merchant.equals(vpa.substringBefore("@"), ignoreCase = true)
        ) {
            return null
        }
        if (merchant != null && looksLikePersonPayee(merchant)) return merchant
        return null
    }

    fun mandateMerchant(body: String): String? {
        SmsRules.regex("(?i)\\bfor\\s+(Google Play)(?:\\s+ID:)?").findPart(body)?.let {
            return it.groupValues[1]
        }
        SmsRules.regex("(?i)\\bsuccess!?\\s+for\\s+([A-Za-z][A-Za-z0-9 ]+?)\\s+txn\\b").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\bmerchant:\\s*(.+?)(?:\\s+axis\\s+bank|\\s+max\\s+limit|$)").findPart(body)?.let {
            val raw = it.groupValues[1].trim()
            if (raw.equals("null", ignoreCase = true)) return null
            return cleanMerchant(raw)
        }
        SmsRules.regex("(?i)\\bfor\\s+([A-Za-z][A-Za-z0-9]+PteLtd)\\b").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)mandate has been successfully created towards\\s+(.+?)\\s+from\\s+").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)upi-mandate for rs[^\\n]+?created towards\\s+(.+?)\\s+and\\s+funds").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)subscription to\\s+(.+?)\\s+is successful").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)mandate to\\s+(.+?)\\s+has been cancel").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)(?:mandate\\s+)?is successfully revoked towards\\s+(.+?)\\s+for\\s+(?:inr|rs)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)upi-mandate (?:created|set) for rs[^\\n]+?to\\s+(.+?)\\s+a/c").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)autopay \\(e-mandate\\) stopped for\\s+(.+?)\\s+bill").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)For\\s+(.+?)\\s+mandate").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\bFor\\s+([A-Za-z][A-Za-z0-9* ]{0,40}?)(?:\\s+Txn\\b)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)For\\s+([^\\n]+?)(?:\\s*\\n|\\s+Txn\\b)").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)^For\\s+([^\\n]+)").findPart(body.trim())?.let {
            return cleanMerchant(it.groupValues[1])
        }
        extractMerchant(body)?.let { return it }
        return null
    }

    fun detectMode(body: String): String = when {
        isWalletBalancePayment(body) -> TxnMode.WALLET
        SmsRules.contains("(?i)\\bby\\s+upi\\b|\\bUPI\\s+\\d{12}", body) -> TxnMode.UPI
        SmsRules.contains("(?i)UPI Mandate", body) -> TxnMode.AUTOPAY
        SmsRules.contains("(?i)autopay.*success|e-mandate\\)\\s*success", body) -> TxnMode.AUTOPAY
        SmsRules.contains("(?i)\\b(atm|cash\\s*withdrawal)\\b", body) -> TxnMode.ATM
        SmsRules.contains("(?i)\\b(neft|imps|rtgs)\\b", body) -> TxnMode.NEFT_IMPS
        SmsRules.contains("(?i)\\bupi\\b|vpa|(?i)@(?:pty|ybl|okicici|okhdfcbank|axl|paytm)", body) ->
            TxnMode.UPI
        SmsRules.contains("(?i)\\bcard\\b", body) -> TxnMode.CARD
        // A bare mask is a card only when it is not an account mask ("Your Ac Xx1234 debited").
        SmsRules.contains("(?i)(?<!a/c\\s)(?<!ac\\s)(?<!a/c)\\b(xx\\d{4}|\\*\\*\\d{4})\\b", body) -> TxnMode.CARD
        SmsRules.contains("(?i)\\b(mandate|autopay|e-mandate)\\b", body) -> TxnMode.AUTOPAY
        SmsRules.contains("(?i)\\bemi\\b", body) -> TxnMode.EMI
        else -> TxnMode.OTHER
    }

    fun isPrepaidWalletTopupTxn(body: String): Boolean {
        if (SmsRules.regex("(?i)play on mpl|money vouchers|reward\\s+points|power\\s+cash|gift\\s+card|milkbasket|top-?up\\b")
            .matchesPart(body)
        ) {
            return false
        }
        if (SmsRules.contains("(?i)cashback\\s+credited\\s+to\\s+google\\s+pay\\s+balance", body)) {
            return true
        }
        return SmsRules.regex(
            "(?i)(?:rs\\.?|inr|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+(?:added|credited)\\s+to\\s+(?:your\\s+)?(?:paytm|phonepe)\\s+wallet\\b",
        ).matchesPart(body) ||
            SmsRules.contains("(?i)added\\s+to\\s+(?:your\\s+)?phonepe\\s+wallet\\b", body)
    }

    fun isWalletLedgerMovement(body: String): Boolean {
        if (isWalletBalancePayment(body)) return true
        if (SmsRules.contains("(?i)debited from(?: your)?\\s+(?:paytm|mobikwik|freecharge|phonepe|\\w+)\\s+wallet", body)) {
            return true
        }
        if (SmsRules.contains("(?i)amazon pay balance:", body)) return true
        if (SmsRules.contains("(?i)(?:jiomoney|ola money|bharatpe wallet):", body)) return true
        if (SmsRules.contains("(?i)airtel thanks:.*airtel money", body)) return true
        if (SmsRules.contains("(?i)(?:paid from|debited for)[^.\\n]{0,40}\\bwallet\\b", body)) return true
        if (SmsRules.contains("(?i)swiggy money:[^.\\n]{0,80}?paid from wallet", body)) return true
        if (SmsRules.contains("(?i)zomato credits:", body)) return true
        if (SmsRules.contains("(?i)(?:added|credited) to (?:your )?(?:phonepe|paytm) wallet", body)) {
            return true
        }
        if (SmsRules.contains("(?i)credited to your paytm wallet", body)) return true
        if (SmsRules.contains("(?i)cashback credited to google pay balance", body)) return true
        if (SmsRules.contains("(?i)tata neu coins:.*redeemed", body)) return true
        if (SmsRules.contains("(?i)(?:amazon pay later|flipkart pay later|paytm postpaid|uni card|slice account)", body) &&
            SmsRules.contains("(?i)(?:spent|charged|debited)", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)cred cash:.*disbursed", body)) return true
        if (SmsRules.contains("(?i)\\bloaded\\s+in\\s+\\w+\\s+wallet\\b", body)) return true
        if (SmsRules.contains("(?i)\\badded\\s+to\\s+\\w+\\s+wallet\\b", body)) return true
        if (SmsRules.regex(
                "(?i)\\bpaid\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+at\\s+[^.\\n]{0,48}\\bfrom\\s+wallet\\b",
            ).matchesPart(body)
        ) {
            return true
        }
        if (TxnLexicon.isWalletLedgerPhrase(body)) return true
        return false
    }

    fun isLoanEmiMovement(body: String): Boolean {
        if (SmsRules.contains("(?i)cred cash:.*disbursed", body)) return true
        if (!SmsRules.contains("(?i)\\bemi\\b", body) && !SmsRules.contains("(?i)\\bloan\\b", body)) {
            return false
        }
        if (SmsRules.contains("(?i)\\bemi\\b", body) &&
            SmsRules.contains("(?i)\\bloan\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)(?:personal|home|auto|vehicle|gold)\\s+loan\\b", body)) return true
        if (SmsRules.contains("(?i)towards\\s+[^.\\n]{0,40}\\s+loan\\b", body)) return true
        if (SmsRules.contains("(?i)(?:bajaj finance|hdbfs|tata capital|fullerton|mahindra finance|muthoot|kissht|lazypay)", body) &&
            SmsRules.contains("(?i)\\bemi\\b", body)
        ) {
            return true
        }
        return false
    }

    fun accountType(body: String, cardFirst: Boolean? = null): String {
        if (isWalletLedgerMovement(body)) return AccountType.WALLET
        if (isLoanEmiMovement(body)) return AccountType.LOAN
        if (isCardPrimaryContext(body) && SmsRules.regex("(?i)\\b(?:statement|amount\\s+due|total\\s+(?:amt|payment)\\s+due)\\b")
            .matchesPart(body)
        ) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)UPI/P2[AM]/", body) &&
            SmsRules.contains("(?i)A/c\\s+no", body)
        ) {
            return AccountType.BANK
        }
        when (cardFirst ?: when {
            isCardPrimaryContext(body) -> true
            isBankPrimaryContext(body) -> false
            else -> null
        }) {
            true -> return AccountType.CREDIT_CARD
            false -> return AccountType.BANK
            null -> { /* fall through */ }
        }
        if (SmsRules.regex("(?i)^Txn\\s").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)On\\s+HDFC\\s+Bank\\s+Card", body)
        ) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)payment.*credit\\s+card|towards\\s+your\\s+credit\\s+card", body)) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)\\bcredit\\s*card\\b", body) &&
            !isBankPrimaryContext(body)
        ) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)\\b(?:bank\\s+)?card\\s+(?:xx|\\*\\*|x\\d|ending|\\d)", body)) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)\\bcc\\s+\\*\\*\\d{4}\\b", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)\\bamerican express\\s+card\\b", body)) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)\\bspent\\s+", body) &&
            SmsRules.contains("(?i)\\bcard\\b", body)
        ) {
            return AccountType.CREDIT_CARD
        }
        if (SmsRules.contains("(?i)\\bVia:.*\\bCC\\s+\\d{4}", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)\\bcard\\s+ending\\b", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)\\bOn HDFC Bank Card\\b", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)\\bOn HDFCBank Card\\b", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)via\\s+debit\\s+card", body)) return AccountType.BANK
        if (SmsRules.contains("(?i)\\bcc\\s+no\\.?\\s+xx", body)) return AccountType.CREDIT_CARD
        if (SmsRules.contains("(?i)\\bA/c\\b|\\bA/C\\b|\\bAccount\\b", body)) return AccountType.BANK
        return AccountType.BANK
    }

    private val UPCOMING_UPI_REQUEST = Regex("(?i)has requested rs.*from you through upi")
    private val UPCOMING_PAYMENT_PROCESSED = Regex("(?i)your payment to .+ for rs .+ due by .+ will be processed")
    private val UPCOMING_SUB_RENEWAL = Regex("(?i)subscription renewal with .+ of rs.*is due on")
    private val UPCOMING_SPECTRA_OVERDUE = Regex("(?i)spectra bill for .+ of rs.*is overdue")
    private val UPCOMING_PAYMENT_REMIND = Regex("(?i)wanted to remind that your payment for rs")
    private val UPCOMING_DUE_DEBIT = Regex("(?i)is due for debit|is due for payment")
    private val UPCOMING_WILL_DEDUCT = Regex("(?i)will be (?:auto[\\s-]?)?(?:deducted|debited)")
    private val UPCOMING_INR_DEBITED = Regex("(?i)(?:^|\\n)inr[^\\n]{0,30}\\bdebited from\\b")
    private val UPCOMING_AUTOPAY = Regex("(?i)AutoPay Reminder")
    private val UPCOMING_E_MANDATE = Regex("(?i)^E-Mandate!")
    private val UPCOMING_BILL_DUE_ON = Regex("(?i)\\bbill of rs.*\\bis due on\\b")
    private val UPCOMING_SIP_DUE = Regex("(?i)\\bsip(?:\\s+of\\s+rs|\\s+txn\\s+under\\s+folio).*\\bis due for debit\\b")

    /** `Alert: INR.2,164.00 will be debited on …` and similar pre-debit card mandate lines. */
    fun upcomingScheduledDebitAmount(body: String): Long? =
        SmsRules.regex(
            "(?i)(?:alert:\\s*)?(?:inr|rs)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+will be (?:debited|deducted)",
        ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }

    fun isUpcomingOrReminder(body: String): Boolean {
        if (isPaymentCollectRequest(body)) return true
        if (UPCOMING_UPI_REQUEST.matchesPart(body)) return true
        if (UPCOMING_PAYMENT_PROCESSED.matchesPart(body)) {
            return true
        }
        if (UPCOMING_SUB_RENEWAL.matchesPart(body)) return true
        if (UPCOMING_SPECTRA_OVERDUE.matchesPart(body)) return true
        if (UPCOMING_PAYMENT_REMIND.matchesPart(body)) return true
        if (isUtilityBillDueReminder(body)) return true
        if (UPCOMING_DUE_DEBIT.matchesPart(body)) return true
        if (UPCOMING_WILL_DEDUCT.matchesPart(body) && !UPCOMING_INR_DEBITED.matchesPart(body)) {
            return true
        }
        if (UPCOMING_AUTOPAY.matchesPart(body)) return true
        if (UPCOMING_E_MANDATE.matchesPart(body.trim())) return true
        if (UPCOMING_BILL_DUE_ON.matchesPart(body)) return true
        if (UPCOMING_SIP_DUE.matchesPart(body)) return true
        if (SmsRules.contains("(?i)\\bemi\\s+reminder\\b", body)) return true
        if (SmsRules.contains("(?i)loan\\s+emi\\s+of\\b", body) &&
            SmsRules.contains("(?i)will\\s+be\\s+debited\\s+on\\b", body)
        ) {
            return true
        }
        return false
    }

    private val SOBD_EXCLUDE_FLEXIPAY = Regex("(?i)can\\s+be\\s+paid\\s+in\\s+parts|flexipay|convert\\s+txn")
    private val SOBD_AMOUNT_DUE = Regex("(?i)^Amount Due\\b")
    private val SOBD_AMT_DUE_RS = Regex("(?i)^Amt Due:\\s*Rs")
    private val SOBD_AMT_DUE_INLINE = Regex("(?i)amt due rs")
    private val SOBD_HDFC_CC = Regex("(?i)hdfc bank card|credit card")
    private val SOBD_STATEMENT_OF = Regex("(?i)statement of (?:rs\\.?|inr)")
    private val SOBD_DUE_DATE_MIN = Regex("(?i)due date|min amt due")
    private val SOBD_BILL_GEN_AC = Regex("(?i)bill for a/c no.*has been generated")
    private val SOBD_OUTSTANDING = Regex("(?i)outstanding of\\s+(?:rs\\.?|inr)")
    private val SOBD_CC_ENDING = Regex("(?i)credit\\s+card ending")
    private val SOBD_CC_BILL_OF = Regex("(?i)credit\\s+card bill of\\s+(?:rs\\.?|inr)")
    private val SOBD_IS_DUE_READY = Regex("(?i)\\b(?:is due|due tomorrow|due in|is ready)\\b")
    private val SOBD_STMT_CC_GENERATED = Regex("(?i)statement for.*credit\\s+card.*(?:is\\s+)?generated")
    private val SOBD_STMT_YOUR_CC = Regex("(?i)statement for your .+ credit card")
    private val SOBD_DUE_ON = Regex("(?i)due on")
    private val SOBD_IS_DUE_ON = Regex("(?i)is due on")
    private val SOBD_CARD_BILL_RS = Regex("(?i)your card bill of rs")
    private val SOBD_HAS_GENERATED = Regex("(?i)has been generated")
    private val SOBD_ELECTRICITY = Regex("(?i)hey, your electricity bill of amount")
    private val SOBD_PAYMENT_OF_RS = Regex("(?i)^payment of rs")
    private val SOBD_CC_ENDING_DUE = Regex("(?i)for credit card ending.*is due")
    private val SOBD_PAYMENT_DUE_TODAY = Regex("(?i)^payment of rs.*is due (?:today|tomorrow) on your")
    private val SOBD_DEBIT_CARD_CHARGE = Regex("(?i)debit card annual charge of rs")
    private val SOBD_STATEMENT_WORD = Regex("(?i)\\bstatement\\b")
    private val SOBD_TOTAL_MIN_DUE = Regex("(?i)(total due|min\\.?due|is due by|is sent to|total\\s+amt)")
    private val SOBD_TOTAL_RS_DUE = Regex("(?i)total of rs.*is due by")
    private val SOBD_TOTAL_AMOUNT_DUE = Regex(
        "(?i)total\\s+amount\\s+due|total\\s+amt\\s+due|min(?:imum)?\\.?\\s+due",
    )
    private val SOBD_DEBITED_FROM = Regex("(?i)\\bdebited from\\b")

    /** Pure on the SMS text and checked many times per SMS (parse, inbox label, bill pass), so remembered. */
    fun isStatementOrBillDue(body: String): Boolean = BodyMemo.statement.get(body, ::isStatementOrBillDueUncached)

    private fun isStatementOrBillDueUncached(body: String): Boolean {
        if (SOBD_EXCLUDE_FLEXIPAY.matchesPart(body)) {
            return false
        }
        if (isUtilityBillDueReminder(body)) return true
        if (isUtilityBillGenerated(body)) return true
        if (SOBD_AMOUNT_DUE.matchesPart(body.trim())) return true
        if (SOBD_AMT_DUE_RS.matchesPart(body.trim())) return true
        if (SOBD_AMT_DUE_INLINE.matchesPart(body) && SOBD_HDFC_CC.matchesPart(body)) {
            return true
        }
        if (SOBD_STATEMENT_OF.matchesPart(body) && SOBD_DUE_DATE_MIN.matchesPart(body)) {
            return true
        }
        if (SOBD_BILL_GEN_AC.matchesPart(body)) return true
        if (SOBD_OUTSTANDING.matchesPart(body) && SOBD_CC_ENDING.matchesPart(body)) {
            return true
        }
        if (SOBD_CC_BILL_OF.matchesPart(body) && SOBD_IS_DUE_READY.matchesPart(body)) {
            return true
        }
        if (SOBD_STMT_CC_GENERATED.matchesPart(body)) {
            return true
        }
        if (isStatementGeneratedForCard(body)) return true
        if (SOBD_STMT_YOUR_CC.matchesPart(body) && SOBD_DUE_ON.matchesPart(body)) {
            return true
        }
        if (SOBD_CARD_BILL_RS.matchesPart(body) && SOBD_HAS_GENERATED.matchesPart(body)) {
            return true
        }
        if (isAxisCardBillGeneratedLine(body)) return true
        if (SOBD_ELECTRICITY.matchesPart(body) && SOBD_IS_DUE_ON.matchesPart(body)) {
            return true
        }
        if (SOBD_PAYMENT_OF_RS.matchesPart(body.trim()) && SOBD_CC_ENDING_DUE.matchesPart(body)) {
            return true
        }
        if (SOBD_PAYMENT_DUE_TODAY.matchesPart(body.trim())) {
            return true
        }
        if (SOBD_DEBIT_CARD_CHARGE.matchesPart(body) && SOBD_IS_DUE_ON.matchesPart(body)) {
            return true
        }
        if (SOBD_STATEMENT_WORD.matchesPart(body) && SOBD_TOTAL_MIN_DUE.matchesPart(body)) {
            return true
        }
        if (SOBD_TOTAL_RS_DUE.matchesPart(body)) return true
        if (SOBD_TOTAL_AMOUNT_DUE.matchesPart(body) && !SOBD_DEBITED_FROM.matchesPart(body)) {
            return true
        }
        if (SmsRules.contains("(?i)\\b(?:credit\\s+)?card\\s+(?:XX|\\*\\*)\\d{4}\\b.*\\bstatement\\b", body)) {
            return true
        }
        if (SmsRules.contains("(?i)\\bstatement\\s+ready\\b", body) &&
            SmsRules.contains("(?i)\\b(?:pay\\s+(?:by|rs)|total\\s+due|amount\\s+due)\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\btotal\\s+due\\s+(?:rs|inr)\\b", body) &&
            SmsRules.contains("(?i)\\b(?:card|credit\\s+card|cc)\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\bstmt\\s+total\\b", body)) return true
        if (SmsRules.contains("(?i)\\bbill\\s+for\\s+\\*\\*\\d{4}\\b", body)) return true
        if (SmsRules.contains("(?i)\\bamount\\s+due\\s+(?:rs|inr)\\b", body)) return true
        if (SmsRules.contains("(?i)\\bpay\\s+total\\s+(?:rs|inr)\\b.*\\bby\\b", body)) return true
        if (SmsRules.contains("(?i)\\bstatement\\b", body) &&
            SmsRules.contains("(?i)\\bdue\\s+date\\b", body) &&
            SmsRules.contains("(?i)\\btotal\\s+(?:rs|inr)\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\bcc\\s+\\*\\*\\d{4}\\b", body) &&
            SmsRules.contains("(?i)\\bstatement\\b", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)\\bstatement\\b", body) &&
            SmsRules.contains("(?i)\\bdue\\s+on\\b", body) &&
            SmsRules.contains("(?i)\\b(?:cc|card|credit\\s+card)\\b", body)
        ) {
            return true
        }
        if (isConsumerBillDue(body)) return true
        return false
    }

    /** Telecom / utility / insurer bills with a due date (not card statements). */
    fun isConsumerBillDue(body: String): Boolean {
        if (SmsRules.regex("(?i)\\b(?:debited|successfully\\s+paid|payment\\s+received|has been processed)\\b")
            .matchesPart(body)
        ) {
            return false
        }
        val hasMoney = AMOUNT.matchesPart(body)
        if (!hasMoney) return false
        val dueCue = SmsRules.regex(
            "(?i)\\b(?:due\\s+on|due\\s+by|due\\s+date|due\\s+today|last\\s+day\\s+for\\s+payment|pay\\s+by|is\\s+due\\s+on|pending\\s+fare|toll\\s+dues?|" +
                "overdue since|immediate payment of|make an immediate payment)\\b",
        ).matchesPart(body)
        val billCue = SmsRules.regex(
            "(?i)\\b(?:bill|premium|rental|fare|electricity|postpaid|broadband|fibernet|png|gas|recharge due|toll)\\b",
        ).matchesPart(body)
        return dueCue && billCue
    }

    fun billerMerchantFromBody(body: String, senderKey: String = ""): String? {
        val knownBillers = listOf(
            "LIC" to SmsRules.regex("(?i)^LIC\\b"),
            "BSNL" to SmsRules.regex("(?i)^BSNL\\b"),
            "ACT" to SmsRules.regex("(?i)^ACT\\b"),
            "IGL" to SmsRules.regex("(?i)^IGL\\b"),
            "HP Gas" to SmsRules.regex("(?i)^HP Gas\\b"),
            "Airtel" to SmsRules.regex("(?i)^Airtel\\b"),
            "Jio" to SmsRules.regex("(?i)^Jio\\b"),
            "Tata Power" to SmsRules.regex("(?i)^Tata Power\\b"),
            "Dish" to SmsRules.regex("(?i)^Dish\\b"),
            "Adani" to SmsRules.regex("(?i)^Adani\\b"),
            "FASTag" to SmsRules.regex("(?i)^FASTag\\b"),
            "IRCTC" to SmsRules.regex("(?i)^IRCTC\\b"),
            "Vi" to SmsRules.regex("(?i)^Vi\\b"),
            "UPPCL" to SmsRules.regex("(?i)^UPPCL\\b"),
            "MSEDCL" to SmsRules.regex("(?i)^MSEDCL\\b"),
            "TPDDL" to SmsRules.regex("(?i)^TPDDL\\b"),
            "BESCOM" to SmsRules.regex("(?i)\\bBESCOM\\b"),
            "Sun Direct" to SmsRules.regex("(?i)^Sun Direct\\b"),
            "Excitel" to SmsRules.regex("(?i)^Excitel\\b"),
        )
        knownBillers.firstOrNull { it.second.matchesPart(body.trim()) }?.let {
            return it.first
        }
        SmsRules.regex("(?i)^([A-Za-z][A-Za-z0-9]+(?:\\s+[A-Za-z][A-Za-z0-9]+){0,4}):").findPart(body.trim())?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)Dear Consumer,\\s*([A-Za-z][A-Za-z0-9]+)\\s+bill").findPart(body)?.let {
            return cleanMerchant(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\b([A-Za-z][A-Za-z0-9]+(?:\\s+[A-Za-z][A-Za-z0-9]+){0,2})\\s+bill\\s+for\\b")
            .findPart(body)?.let {
                return cleanMerchant(it.groupValues[1])
            }
        SmsRules.regex("(?i)Your\\s+([A-Za-z][A-Za-z0-9]+(?:\\s+[A-Za-z][A-Za-z0-9]+){0,2})\\s+bill\\b")
            .findPart(body)?.let {
                return cleanMerchant(it.groupValues[1])
            }
        institutionFor(senderKey)?.let { return it }
        SmsRules.regex("(?i)-\\s*([A-Za-z][A-Za-z0-9 ]{1,24})\\s*$").findPart(body.trim())?.let {
            return cleanMerchant(it.groupValues[1])
        }
        return null
    }

    fun detectDirection(body: String): String? {
        val trimmed = body.trim()
        if (isUtilityBillGenerated(body) || isUtilityBillDueReminder(body) ||
            isBillerPaymentReceipt(body) ||
            isSubscriptionBillInfo(body) ||
            isCdslShareDebitInfo(body) || isBankRefundInitiated(body)
        ) {
            return null
        }
        if (isMerchantRefundNotice(body) &&
            !SmsRules.regex(
                "(?i)refund\\s+of\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+credited\\s+to\\s+a/c",
            ).matchesPart(body)
        ) {
            return null
        }
        if (SmsRules.contains("(?i)activation\\s+successful", body) &&
            SmsRules.contains("(?i)\\bautopay\\b", body)
        ) {
            return null
        }
        if (isNonBankWalletCredit(body)) return null
        if (isMutualFundConfirmation(body)) return null
        if (isGyFtrGiftWalletCredit(body)) return null
        if (isCars24TestDriveBooking(body)) return null
        if (isNobrokerRentPaymentNotice(body)) return null
        if (isIpoApplicationReceived(body)) return null
        if (isWalletMarketingCredit(body)) return null
        if (isSbmPassiveBankCredit(body)) return null
        if (SmsRules.regex("(?i)^txn\\s").matchesPart(trimmed)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^sent\\s+(?:rs\\.?|inr|₹)").matchesPart(trimmed)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^received!?\\s*(?:rs\\.?|inr|₹)").matchesPart(trimmed)) return Direction.CREDIT
        if (SmsRules.regex("(?i)^received!").matchesPart(trimmed) &&
            SmsRules.contains("(?i)(?:rs\\.?|inr|₹)", body)
        ) {
            return Direction.CREDIT
        }
        if (SmsRules.regex("(?i)^received\\s").matchesPart(trimmed) &&
            SmsRules.contains("(?i)(?:rs\\.?|inr)", body)
        ) {
            return Direction.CREDIT
        }
        if (SmsRules.regex("(?i)payment\\s+of\\s+(?:rs\\.?|inr).*received").matchesPart(trimmed)) {
            return Direction.CREDIT
        }
        if (SmsRules.regex("(?i)credit\\s+alert").matchesPart(trimmed)) return Direction.CREDIT
        if (SmsRules.regex("(?i)^debit\\s+inr|^debit\\s+rs").matchesPart(trimmed)) return Direction.DEBIT
        if (SmsRules.contains("(?i)without\\s+otp", body)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^money transfer:rs|^used rs").matchesPart(trimmed)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^thanks for paying rs").matchesPart(trimmed)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^[\\d,]+(?:\\.\\d+)?\\s+transferred from your paytm wallet").matchesPart(trimmed)) {
            return Direction.DEBIT
        }
        if (SmsRules.contains("(?i)payment of rs.*has been processed successfully on your", body)) {
            return Direction.DEBIT
        }
        if (SmsRules.contains("(?i)withdrawal request for rs", body) &&
            !SmsRules.contains("(?i)\\bprocessed\\b", body)
        ) {
            return null
        }
        if (SmsRules.contains("(?i)\\(fd amount:", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)settlement payout for rs", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)withdrawal request for rs.*\\bprocessed\\b", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)initiated a credit of rs.*to your credit card", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)has requested rs.*from you through upi", body)) return null
        if (SmsRules.contains("(?i)\\bauto\\s+debit\\s+(?:rs\\.?|inr)", body)) return Direction.DEBIT
        if (SmsRules.contains("(?i)\\bsip\\s+(?:debit|of\\s+rs)", body)) return Direction.DEBIT
        if (SmsRules.contains("(?i)\\bredeemed\\s+rs", body)) return Direction.DEBIT
        if (SmsRules.contains("(?i)\\bdisbursed\\s+to\\s+your\\s+bank", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)uPI (?:txn )?failed", body)) return Direction.DEBIT
        TxnLexicon.directionFromVerbs(body)?.let { return it }
        return when {
            SmsRules.regex("(?i)\\b(debited|spent|withdrawn|(?<!to be )\\bpaid\\b|purchase|\\bsent\\b|deducted)\\b")
                .matchesPart(body) && !SmsRules.contains("(?i)amount to be paid", body) -> Direction.DEBIT
            SmsRules.contains("(?i)\\b(credited|received|deposited)\\b", body) &&
                !SmsRules.contains("(?i)\\brefund\\b", body) -> Direction.CREDIT
            else -> null
        }
    }

    fun parseDueDate(body: String, referenceMs: Long = System.currentTimeMillis()): Long? {
        val zone = ZoneId.of("Asia/Kolkata")
        val refDay = Instant.ofEpochMilli(referenceMs).atZone(zone).toLocalDate()

        if (SmsRules.contains("(?i)due\\s+by\\s*:\\s*nil\\b", body)) return null
        if (SmsRules.contains("(?i)\\bis\\s+due\\s+today\\b|\\btoday\\s+is\\s+the\\s+last\\s+day\\s+for\\s+payment\\b", body)) {
            return refDay.atStartOfDay(zone).toInstant().toEpochMilli()
        }

        val labelledPatterns = listOf(
            SmsRules.regex("""(?i)pay\s+by\s*:?\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)pay\s+by\s*:?\s*(\d{2}[-/][A-Za-z]{3,}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s+is\s*-?\s*(\d{1,2}[-/][A-Za-z]{3,}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s+is\s+(\d{2}[-/]\d{2}[-/]\d{4})"""),
            SmsRules.regex("""(?i)due\s+by\s*:\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)(?:was\s+)?due\s+by\s*:?\s*(\d{1,2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)is\s+due\s+by\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s*:?\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+on\s*:?\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s*:?\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+date\s*:?\s*(\d{1,2}-[A-Za-z]{3}-\d{2,4})"""),
            SmsRules.regex("""(?i)is\s+due\s+on\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+on\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+by\s*:?\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+by\s*:\s*(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)\bdue\s+(\d{2}[-/]\d{2}[-/]\d{2,4})\b"""),
            SmsRules.regex("""(?i)due\s+on\s+(\d{1,2}(?:st|nd|rd|th)\s+[A-Za-z]+\s+\d{4})"""),
            SmsRules.regex("""(?i)pay\s+by\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)pay\s+by\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)pay\s+by\s+(\d{2}/[A-Za-z]{3}/\d{2,4})"""),
            SmsRules.regex("""(?i)payment\s+due\s+on\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)payment\s+due\s+on\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)payment\s+due\s+by\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)payment\s+due\s+by\s+(\d{2}/[A-Za-z]{3}/\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+for\s+payment\s+on\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s+on\s+(\d{4}-\d{2}-\d{2})"""),
            SmsRules.regex("""(?i)due\s+for\s+renewal\s+on\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s*date[:\s]+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)due\s*(?:on|date)?[:\s]+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)by\s+(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})"""),
            SmsRules.regex("""(?i)by\s+(\d{2}[-/]\d{2}[-/]\d{2,4})"""),
        )
        for (p in labelledPatterns) {
            val m = p.findPart(body) ?: continue
            val raw = m.groupValues[1].trim()
            if (raw.equals("nil", ignoreCase = true)) return null
            val d = parseDueDateToken(raw, refDay) ?: continue
            return d.atStartOfDay(zone).toInstant().toEpochMilli()
        }

        // "Pay by 21-Dec", "due on 4 Jan": no year, so the nearest such day to the message.
        SmsRules.regex(
            """(?i)\b(?:pay(?:able)?\s+by|due\s+(?:by|on|date(?:\s+is)?))\s*:?\s*(\d{1,2})(?:st|nd|rd|th)?[-/ ]([A-Za-z]{3,9})\b(?![-/ ,]*\d{2,4})""",
        ).findPart(body)?.let { m ->
            parseDayMonth("${m.groupValues[1]}-${m.groupValues[2]}", refDay)?.let {
                return it.atStartOfDay(zone).toInstant().toEpochMilli()
            }
        }
        // "is due in 3 days", "due tomorrow": counted from the day the message came.
        SmsRules.regex("""(?i)\bdue\s+(?:(today)|(tomorrow)|in\s+(\d{1,2})\s+days?)\b""").findPart(body)?.let { m ->
            val days = when {
                m.groupValues[1].isNotEmpty() -> 0L
                m.groupValues[2].isNotEmpty() -> 1L
                else -> m.groupValues[3].toLong()
            }
            return refDay.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
        }

        SmsRules.regex("""(?i)will be (?:debited|deducted) on\s+(\d{2}[-/]\d{2}[-/]\d{2,4})""")
            .findPart(body)?.groupValues?.get(1)?.let { raw ->
                parseDueDateToken(raw, refDay)?.let {
                    return it.atStartOfDay(zone).toInstant().toEpochMilli()
                }
            }
        if (SmsRules.contains("(?i)will\\s+be\\s+deducted\\s+from", body)) {
            val m = SmsRules.regex("""(?i)\bOn\s*:?\s*(\d{2}[-/][A-Za-z]{3}[-/]\d{2,4})""").findPart(body)
            if (m != null) {
                val d = parseDueDateToken(m.groupValues[1], refDay)
                if (d != null) return d.atStartOfDay(zone).toInstant().toEpochMilli()
            }
        }

        val ordinal = SmsRules.regex("""(?i)(\d{1,2}(?:st|nd|rd|th)\s+[A-Za-z]+\s+\d{4})""").findPart(body)
        if (ordinal != null) {
            val d = parseDueDateToken(ordinal.groupValues[1], refDay)
            if (d != null) return d.atStartOfDay(zone).toInstant().toEpochMilli()
        }

        val bare = SmsRules.regex("""(\d{2}[-/]\d{2}[-/]\d{4})""")
        for (m in bare.findAll(body)) {
            val before = body.substring(0, m.range.first)
            if (isExcludedBareDueContext(before)) continue
            val d = parseDueDateToken(m.groupValues[1], refDay) ?: continue
            return d.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return null
    }

    private fun isExcludedBareDueContext(before: String): Boolean {
        val tail = before.takeLast(96)
        return SmsRules.regex(
            "(?i)(billed\\s+(?:with\\s+[^.]{0,96}\\s+)?on|generated\\s+on|" +
                "statement\\s+date|dated|received\\s+on|paid\\s+on)\\s*$",
        ).matchesPart(tail)
    }

    private fun caseInsensitiveDateFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)

    private val dueDateFormatters = listOf(
        caseInsensitiveDateFormatter("dd-MM-yyyy"),
        caseInsensitiveDateFormatter("dd/MM/yyyy"),
        caseInsensitiveDateFormatter("dd-MMM-yyyy"),
        caseInsensitiveDateFormatter("dd-MMM-yy"),
        caseInsensitiveDateFormatter("dd/MMM/yyyy"),
        caseInsensitiveDateFormatter("dd/MMM/yy"),
        caseInsensitiveDateFormatter("dd-MM-yy"),
        caseInsensitiveDateFormatter("dd/MM/yy"),
        caseInsensitiveDateFormatter("yyyy-MM-dd"),
        caseInsensitiveDateFormatter("d['st']['nd']['rd']['th'] MMM yyyy"),
        caseInsensitiveDateFormatter("d['st']['nd']['rd']['th'] MMMM yyyy"),
    )

    private fun parseDueDateToken(raw: String, ref: LocalDate): LocalDate? {
        val trimmed = raw.trim().trimStart('-').trim()
        SmsRules.regex("""(?i)^(\d{1,2})(?:st|nd|rd|th)\s+([A-Za-z]+)\s+(\d{4})$""").matchEntire(trimmed)?.let { m ->
            val day = m.groupValues[1].toInt()
            val year = m.groupValues[3].toInt()
            val month = try {
                Month.from(caseInsensitiveDateFormatter("MMMM").parse(m.groupValues[2]))
            } catch (_: Exception) {
                try {
                    Month.from(caseInsensitiveDateFormatter("MMM").parse(m.groupValues[2].take(3)))
                } catch (_: Exception) {
                    return null
                }
            }
            val leap = Year.isLeap(year.toLong())
            val safeDay = day.coerceIn(1, month.length(leap))
            return LocalDate.of(year, month, safeDay)
        }
        if (Regex("""^\d{2}[-/][A-Za-z]{3}$""", RegexOption.IGNORE_CASE).matches(trimmed)) {
            return parseDayMonth(trimmed, ref)
        }
        for (fmt in dueDateFormatters) {
            try {
                return LocalDate.parse(trimmed, fmt)
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun parseDayMonth(raw: String, ref: LocalDate): LocalDate? {
        val normalized = raw.replace('/', '-')
        val parts = normalized.split("-")
        if (parts.size != 2) return null
        val day = parts[0].toIntOrNull() ?: return null
        val month = try {
            Month.from(caseInsensitiveDateFormatter("MMM").parse(parts[1].take(3)))
        } catch (_: Exception) {
            return null
        }
        var year = ref.year
        fun at(y: Int): LocalDate {
            val leap = Year.isLeap(y.toLong())
            val d = day.coerceIn(1, month.length(leap))
            return LocalDate.of(y, month, d)
        }
        var candidate = at(year)
        if (candidate.isBefore(ref.minusDays(60))) {
            year++
            candidate = at(year)
        }
        return candidate
    }

    private val HPCC_BILL_GENERATED = Regex("(?i)bill\\s+generated\\s+for\\s+.+\\s+credit\\s+card")
    private val HPCC_E_STATEMENT = Regex("(?i)e-statement\\s+of\\s+.+credit\\s+card")
    private val HPCC_STATEMENT_GENERATED = Regex("(?i)statement\\s+generated")
    private val HPCC_CREDIT_CARD = Regex("(?i)credit\\s+card")
    private val HPCC_CARD_CONTEXT = Regex("(?i)credit\\s+card|cc\\s+no|card\\s+bill|towards\\s+.+\\s+cc\\b")

    /** Pure on the SMS text and checked many times per SMS (parse, inbox label, bill pass), so remembered. */
    fun isHighPriorityCardBillSms(body: String): Boolean = BodyMemo.priority.get(body, ::isHighPriorityCardBillSmsUncached)

    private fun isHighPriorityCardBillSmsUncached(body: String): Boolean {
        if (isStatementOrBillDue(body)) return true
        if (HPCC_BILL_GENERATED.matchesPart(body)) return true
        if (HPCC_E_STATEMENT.matchesPart(body)) return true
        if (HPCC_STATEMENT_GENERATED.matchesPart(body) && HPCC_CREDIT_CARD.matchesPart(body)) {
            return true
        }
        return isUpcomingOrReminder(body) && HPCC_CARD_CONTEXT.matchesPart(body)
    }

    fun parseCardBillAmounts(body: String): Pair<Long?, Long?> {
        val base = parseStatementAmounts(body)
        if (base.first != null) return base
        SmsRules.regex("(?i)outstanding\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)").findPart(body)?.let {
            Money.parse(it.groupValues[1])?.let { paise ->
                return paise to base.second
            }
        }
        if (!isHighPriorityCardBillSms(body)) return base
        val total = SmsRules.regex(
            "(?i)inr\\s+([\\d,]+(?:\\.\\d{1,2})?)\\s+is\\s+due\\s+for\\s+payment",
        ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
            ?: SmsRules.regex(
                "(?i)(?:total\\s+)?amount\\s+due\\s+(?:is\\s+)?(?:rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
            ?: SmsRules.regex(
                "(?i)total\\s+amt\\.?\\s+due\\s+rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)",
            ).findPart(body)?.groupValues?.get(1)?.let { Money.parse(it) }
            ?: billContextPrimaryAmount(body)
        return total to base.second
    }

    private fun billContextPrimaryAmount(body: String): Long? {
        val avlCut = SmsRules.regex("(?i)avl\\.?\\s*limit|available\\s+limit|avl\\s*bal")
            .findPart(body)?.range?.first ?: body.length
        val anchor = SmsRules.regex(
            "(?i)total\\s+amt|total\\s+amount|amt\\.?\\s+due|payment\\s+due|bill\\s+amount|" +
                "is\\s+due\\s+for\\s+payment|credit\\s+card\\s+bill",
        ).findPart(body)?.range?.first ?: return null
        return parseAmounts(body)
            .asSequence()
            .filter { !isAmountInBalanceContext(body, it.first) }
            .filter { it.first in anchor..minOf(anchor + 96, avlCut) }
            .minByOrNull { it.first - anchor }
            ?.second
    }

    fun finalizeBillParse(body: String, referenceMs: Long, parsed: ParsedSms): ParsedSms {
        if (!isHighPriorityCardBillSms(body) &&
            parsed.infoKind != InfoKind.STATEMENT &&
            parsed.infoKind != InfoKind.DUE_REMINDER
        ) {
            return parsed
        }
        val (total, min) = parseCardBillAmounts(body)
        val dueDate = parsed.dueDate ?: parseDueDate(body, referenceMs)
        val last4 = parsed.last4 ?: last4(body, cardFirst = true)
        return parsed.copy(
            isTransaction = false,
            infoKind = when (parsed.infoKind) {
                InfoKind.NONE, InfoKind.BALANCE -> when {
                    SmsRules.contains("(?i)payment\\s+due|due\\s+for\\s+payment|autopay", body) ->
                        InfoKind.DUE_REMINDER
                    else -> InfoKind.STATEMENT
                }
                else -> parsed.infoKind
            },
            dueAmountPaise = parsed.dueAmountPaise ?: total,
            amountPaise = parsed.amountPaise ?: total,
            minDuePaise = parsed.minDuePaise ?: min,
            dueDate = dueDate,
            last4 = last4,
            institution = parsed.institution ?: institutionFromBody(body),
            accountType = parsed.accountType ?: if (last4 != null || isCardPrimaryContext(body)) {
                AccountType.CREDIT_CARD
            } else {
                parsed.accountType
            },
        )
    }

    fun parseStatementAmounts(body: String): Pair<Long?, Long?> {
        parseAxisStatementTotals(body)?.let { (total, min) ->
            if (total != null || min != null) return total to min
        }
        val explicit = parseExplicitBillAmountLabels(body)
        val total = explicit?.first
            ?: amountNear(body, SmsRules.regex("(?i)statement of (?:rs\\.?|inr|₹)"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+amt\\.?\\s+due\\s+rs"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+amt\\s+due"))
            ?: amountNear(body, SmsRules.regex("(?i)amt due rs"))
            ?: amountNear(body, SmsRules.regex("(?i)amt due:\\s*rs"))
            ?: amountNear(body, SmsRules.regex("(?i)has been billed with rs"))
            ?: amountNear(body, SmsRules.regex("(?i)landline bill payment of rs"))
            ?: amountNear(body, SmsRules.regex("(?i)bill of"), skipMinDue = true)
            ?: amountNear(body, SmsRules.regex("(?i)outstanding of"))
            ?: amountNear(body, SmsRules.regex("(?i)amount to be paid"))
            ?: amountNear(body, SmsRules.regex("(?i)credit\\s+card bill of"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+due:"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+due\\s+(?:rs|amt)"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+amt:"))
            ?: amountNear(body, SmsRules.regex("(?i)total of rs"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+amount\\s+due"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+amount\\s+due\\s+on"))
            ?: amountNear(body, SmsRules.regex("(?i)payment\\s+due"), skipMinDue = true)
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+payment\\s+due"))
            ?: amountNear(body, SmsRules.regex("(?i)stmt\\s+total"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+rs"))
            ?: amountNear(body, SmsRules.regex("(?i)total\\s+due"))
            ?: SmsRules.regex("(?i)amount\\s+due\\s+on[^\\n]{0,40}(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
                .findPart(body)?.let { Money.parse(it.groupValues[1]) }
            ?: if (SmsRules.regex("(?i)^Amount Due\\b").matchesPart(body.trim())) {
                primaryTxnAmount(body, null)
            } else {
                null
            }
        val minDue = explicit?.second
            ?: amountNear(body, SmsRules.regex("(?i)min\\.?\\s+amount\\s+due"))
            ?: amountNear(body, SmsRules.regex("(?i)min\\.?due:"))
            ?: amountNear(body, SmsRules.regex("(?i)min\\s+amt\\s+due"))
            ?: amountNear(body, SmsRules.regex("(?i)min(?:imum)?\\.?\\s+due"))
            ?: SmsRules.regex("(?i)minimum of\\s+(?:rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)").findPart(body)?.let {
                Money.parse(it.groupValues[1])
            }
        return normalizeStatementTotalDue(total) to minDue
    }

    fun mandateCadence(body: String): String? = when {
        SmsRules.contains("(?i)\\bweekly\\b", body) -> Cadence.WEEKLY
        SmsRules.contains("(?i)\\bmonthly\\b", body) -> Cadence.MONTHLY
        SmsRules.contains("(?i)\\bquarterly\\b", body) -> Cadence.QUARTERLY
        SmsRules.contains("(?i)\\byearly\\b", body) -> Cadence.YEARLY
        else -> null
    }

    private val hasAvailableLimit = Regex("(?i)available\\s+limit|avl\\.?\\s*limit", RegexOption.IGNORE_CASE)
    private val availableLimitPatterns = listOf(
        Regex("(?i)your\\s+available\\s+limit\\s+is\\s+rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
        Regex("(?i)available\\s+limit\\s+is\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
        Regex("(?i)avl\\.?\\s*limit[:\\s-]+(?:inr|rs\\.?|₹)?\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
        Regex("(?i)your\\s+available\\s+limit\\s+is\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"),
    )

    /** Card **available** limit from payment / spend SMS (not statement total due). */
    fun parseAvailableLimitPaise(body: String): Long? {
        if (!hasAvailableLimit.matchesPart(body)) return null
        for (re in availableLimitPatterns) {
            val m = re.findPart(body) ?: continue
            Money.parse(m.groupValues[1])?.let { return it }
        }
        return null
    }

    /** True when the amount near “avl” is a credit *limit*, not savings balance. */
    fun isCreditFacility(body: String): Boolean =
        SmsRules.regex(
            "(?i)avl\\.?\\s*lmt|avl\\.?\\s*limit|available\\s+limit|credit\\s+limit|avail(?:able)?\\s+limit",
        ).matchesPart(body)

    private fun cardLimitBalanceContext(body: String): Boolean =
        SmsRules.regex(
            "(?i)\\b(card|credit\\s+card|cc\\s+no|spent\\s+using|without\\s+otp|avl\\s+limit|available\\s+limit)\\b",
        ).matchesPart(body)

    /** "Balance in/for <your account> … is/-/: INR X" — balance-enquiry replies. Not "minimum/low balance". */
    private val BALANCE_STATEMENT_AMOUNT = Regex(
        "(?i)(?<!min\\s)(?<!minimum\\s)(?<!low\\s)\\bbal(?:ance)?\\s+(?:in|for)\\s+(?:your\\s+)?" +
            "(?:a/c|account|[a-z]+\\s+bank)[\\s\\S]{0,70}?(?:\\bis\\s+|\\s[-:]\\s*)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )

    /** The SMS states an account balance and nothing else (e.g. a reply to a balance enquiry). */
    fun isBalanceStatement(body: String): Boolean = BALANCE_STATEMENT_AMOUNT.matchesPart(body)

    private val BANK_MOVEMENT = Regex("(?i)\\b(?:debited|credited)\\b[^.\\n]{0,80}\\ba/c\\b")
    private val BARE_BAL = Regex(
        "(?<![A-Za-z])(?i:bal(?:ance)?)\\s*:\\s*([\\d,]*\\d(?:\\.\\d{1,2})?)(?![\\d.,]*\\s*(?i:gb|mb|kb|sms|mins?|days?)\\b)",
    )

    fun balancePaise(body: String): Long? {
        // Airtel Payments Bank: "debited from Airtel Payments Bank a/c Txn ID … Bal:1234.56" (no currency).
        if (BANK_MOVEMENT.matchesPart(body)) {
            BARE_BAL.findPart(body)?.let { m -> Money.parse("Rs ${m.groupValues[1]}")?.let { return it } }
        }
        for (re in balancePatterns) {
            val m = re.findPart(body) ?: continue
            val parsed = Money.parse(m.groupValues[1]) ?: Money.parse("Rs ${m.groupValues[1]}")
            if (parsed != null) return parsed
        }
        if (cardLimitBalanceContext(body)) {
            for (re in cardLimitPatterns) {
                val m = re.findPart(body) ?: continue
                val parsed = Money.parse(m.groupValues[1]) ?: Money.parse("Rs ${m.groupValues[1]}")
                if (parsed != null) return parsed
            }
        }
        return null
    }

    fun isMandateExecuted(body: String): Boolean {
        if (SmsRules.contains("(?i)activation\\s+successful", body)) return false
        if (SmsRules.contains("(?i)UPI Mandate:\\s*\\nSent|UPI Mandate:.*?\\nSent", body)) return true
        if (SmsRules.contains("(?i)e-mandate\\)\\s*success", body)) return true
        if (SmsRules.contains("(?i)autopay.*success", body) &&
            !SmsRules.contains("(?i)activation\\s+successful", body)
        ) {
            return true
        }
        if (SmsRules.contains("(?i)mandate\\s+executed", body)) return true
        if (SmsRules.contains("(?i)\\bexecuted\\b", body) &&
            SmsRules.contains("(?i)mandate|autopay", body)
        ) return true
        return false
    }

    fun isMandateRegistration(body: String): Boolean {
        if (isMandateExecuted(body)) return false
        if (isRazorpaySubscriptionMandate(body)) return true
        if (SmsRules.contains("(?i)mandate has been successfully created", body)) return true
        if (SmsRules.contains("(?i)your upi-mandate for rs", body) &&
            SmsRules.contains("(?i)successfully created", body)
        ) {
            return true
        }
        return SmsRules.contains("(?i)\\bregistered\\b", body) &&
            SmsRules.contains("(?i)mandate|autopay", body)
    }

    fun isBbpsCardBillPayment(body: String): Boolean =
        SmsRules.contains("(?i)received payment of", body) &&
            SmsRules.contains("(?i)via bbps", body) &&
            SmsRules.contains("(?i)credited to your .+ credit card", body)

    fun isCardBillAutopayTransfer(body: String): Boolean =
        SmsRules.contains("(?i)debited from", body) &&
            SmsRules.contains("(?i)(info:\\s*cc|autopay\\s+si|towards.*credit\\s+card\\s+bill)", body)

    fun isCredCardBillPayment(body: String): Boolean =
        SmsRules.contains("(?i)\\bTo\\s+CRED(?:\\s+Club)?\\b", body) ||
            SmsRules.regex("(?i)\\bonline\\s+payment\\s+of\\s+(?:rs\\.?|inr).*\\bcredited\\s+to\\s+your\\s+card\\b")
                .matchesPart(body) ||
            SmsRules.regex(
                "(?i)\\bpayment\\s+of\\s+(?:rs\\.?|inr).*(?:was\\s+)?credited\\s+to\\s+your\\s+(?:credit\\s+)?card\\b",
            ).matchesPart(body)

    fun isMandateSetup(body: String): Boolean =
        SmsRules.regex("(?i)^Mandate Set\\b").matchesPart(body.trim()) ||
            SmsRules.contains("(?i)\\bautopay\\s+activation\\s+successful", body) ||
            isAutopayMandateActiveNotice(body) ||
            SmsRules.contains("(?i)upi-mandate (?:created|set) for rs", body) ||
            SmsRules.contains("(?i)upi-mandate set:", body)

    fun isMandateCancelled(body: String): Boolean =
        SmsRules.contains("(?i)\\b(?:mandate|autopay|upi-mandate)\\b", body) &&
            (
                SmsRules.contains("(?i)cancel+ed|revoked|successfully revoked", body) ||
                    SmsRules.contains("(?i)autopay \\(e-mandate\\) stopped for", body)
                ) &&
            !isMandateExecuted(body)

    fun isCreditLimitChangeNotice(body: String): Boolean =
        SmsRules.contains("(?i)changed the spend limit on your", body) ||
            SmsRules.contains("(?i)the credit limit for your .+ credit card.*has been changed from", body) ||
            (
                SmsRules.contains("(?i)credit limit on your", body) &&
                    SmsRules.contains("(?i)has (?:now )?been (?:increased|decreased|revised)", body)
                ) ||
            (
                SmsRules.contains("(?i)has been revised to inr", body) &&
                    SmsRules.contains("(?i)credit card|edition classic card", body)
                )

    fun isFdMaturityNotice(body: String): Boolean =
        SmsRules.contains("(?i)deposit number.*getting matured on", body)

    fun isConsolidatedBankCharges(body: String): Boolean =
        SmsRules.regex("(?i)^consolidated charges").matchesPart(body.trim()) ||
            SmsRules.regex("(?i)^service charges for a/c no").matchesPart(body.trim())

    fun isPostedCardCashbackInfo(body: String): Boolean =
        SmsRules.contains("(?i)posted\\s+cash\\s*back\\s+of", body) &&
            SmsRules.contains("(?i)hdfc bank credit card|towards ccemi|towards smartbuy", body)

    fun isPaytmUtilityBillReady(body: String): Boolean =
        SmsRules.contains("(?i)new electricity bill for", body) &&
            SmsRules.contains("(?i)is ready", body)

    fun isGoogleAuthVerificationCancel(body: String): Boolean =
        SmsRules.regex("(?i)^trnx of\\s+[\\d.]+\\s*inr on card").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)google \\*servi", body) &&
            SmsRules.contains("(?i)cancel+ed", body)

    fun isSliceCardTxnSuccess(body: String): Boolean =
        SmsRules.contains("(?i)your slice card transaction of rs", body) &&
            SmsRules.contains("(?i)(?:was|is) successful", body)

    fun isCredPaymentRequest(body: String): Boolean =
        SmsRules.regex("(?i)^payment requested:").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)has requested a payment of", body)

    fun isAmazonPayOrderProcessed(body: String): Boolean =
        SmsRules.regex("(?i)^hi, payment of rs.*done via amazonpay has been processed").matchesPart(body.trim())

    fun isSliceRepaymentDue(body: String): Boolean =
        SmsRules.contains("(?i)your repayment of rs.*in card spends is due", body)

    fun isIpoDebitInstruction(body: String): Boolean =
        (
            SmsRules.contains("(?i)your bank is instructed to debit rs", body) ||
                SmsRules.contains("(?i)your bank has been instructed to unblock rs", body) ||
                SmsRules.contains("(?i)informed your bnk\\. to unblk rs", body)
            ) &&
            SmsRules.contains("(?i)ipo|allotment|applno", body)

    fun isIncorrectCvvDecline(body: String): Boolean =
        SmsRules.contains("(?i)incorrect cvv", body)

    fun isCardAuthorizationRequest(body: String): Boolean =
        SmsRules.contains("(?i)has requested a card authorization of", body)

    fun isPpblFdRedemptionCredit(body: String): Boolean =
        SmsRules.contains("(?i)is added to your ppbl a/c for redemption of fd", body)

    fun isPaymentCollectRequest(body: String): Boolean =
        SmsRules.contains("(?i)has requested payment of (?:inr|rs)", body) ||
            SmsRules.contains("(?i)has requested a card authorization of", body) ||
            SmsRules.contains("(?i)requested your authentication on mandate", body)

    fun isAutopayMandateActiveNotice(body: String): Boolean =
        SmsRules.regex("(?i)^autopay \\(e-mandate\\) active").matchesPart(body.trim())

    fun isAxisCardBillGeneratedLine(body: String): Boolean =
        SmsRules.regex("(?i)bill generated for axis bank credit card").matchesPart(body.trim())

    fun isPpfOrSsyTransferCredit(body: String): Boolean =
        SmsRules.contains("(?i)transferred to your ppf/ssy", body)

    fun isEmployerWalletTopup(body: String): Boolean =
        SmsRules.contains("(?i)wallet\\([^)]+\\) has been successfully topped up with", body)

    fun isBankTransferLimitNotice(body: String): Boolean =
        SmsRules.contains("(?i)third party transfer limit is now set to", body)

    fun isUpiSmsAlertPolicyNotice(body: String): Boolean {
        if (!SmsRules.contains("(?i)upi\\s+sms\\s+alert", body)) return false
        if (SmsRules.contains("(?i)\\b(debited|credited|spent|withdrawn|sent|deducted)\\b", body)) {
            return false
        }
        return SmsRules.contains("(?i)(will\\s+stop|get\\s+.*sms\\s+alert|email\\s+alert)", body)
    }

    fun isPaymentProcessingNotice(body: String): Boolean =
        SmsRules.contains("(?i)payment of rs.*is still being processed", body)

    fun isTravelBookingAck(body: String): Boolean =
        SmsRules.contains("(?i)for your travel starting", body) &&
            SmsRules.contains("(?i)booking id", body)

    fun isSubscriptionMerchantPayment(body: String): Boolean =
        SmsRules.regex("(?i)^payment of rs.*towards subscription for").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)successfully made", body)

    private val FUTURE_CREDIT = Regex(
        "(?i)\\b(?:will|shall)\\s+be\\s+(?:directly\\s+)?credited\\s+(?:in)?to\\s+your\\s+(?:registered\\s+)?" +
            "(?:bank|savings|a/?c|account)",
    )
    private val REMITTED_AS_REGISTERED = Regex("(?i)\\bremitted\\s+via\\s+(?:neft|imps|rtgs)\\s+as\\s+registered")
    private val PAST_MOVEMENT = Regex("(?i)\\b(?:debited|credited|withdrawn|spent|deducted)\\b")

    /**
     * A payer (fund house, employer, insurer) announcing money it will send / has sent to "your bank a/c".
     * No movement on the user's account is reported here; the bank's own credit SMS is the transaction.
     * Not a notice when the SMS also reports a real movement ("debited … will be credited back").
     */
    fun isPayoutNotice(body: String): Boolean {
        val future = FUTURE_CREDIT.matchesPart(body)
        if (!future && !REMITTED_AS_REGISTERED.matchesPart(body)) return false
        return !PAST_MOVEMENT.matchesPart(FUTURE_CREDIT.replacePart(body, " "))
    }

    private val MERCHANT_RECEIPT = Regex(
        "(?i)\\breceived\\s+(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s*(?:vide\\s+)?receipt\\s+(?:no|number)",
    )

    /** "Received INR 5791 Receipt No …" — a merchant/insurer acknowledging the user's payment, not a credit. */
    fun isMerchantReceipt(body: String): Boolean =
        MERCHANT_RECEIPT.matchesPart(body) && !mentionsBankAccount(body)

    fun isPaymentInitiatedNotice(body: String): Boolean =
        SmsRules.regex("(?i)^payment initiated:").matchesPart(body.trim())

    fun isCardCreditBalanceNotice(body: String): Boolean {
        if (!SmsRules.contains("(?i)card", body)) return false
        if (SmsRules.contains("(?i)credit balance of rs.*available on your", body)) return true
        // RBL: "Your RBL Bank Credit Card xx32 has a credit balance of Rs. ... To request a refund"
        if (SmsRules.contains("(?i)credit\\s+card[^.\\n]{0,80}has a credit balance of (?:rs|inr)", body)) return true
        // Axis: "You have a credit balance of INR 1234.5/- on your Axis Bank Credit Card no. XX1234. Call … refund request."
        return SmsRules.contains("(?i)you have a credit balance of (?:rs|inr)[^\\n]{0,40}\\bon your\\b[^.\\n]{0,40}credit\\s+card", body)
    }

    /** Axis: "Txn of INR … on … Credit Card XX1234 … is suspicious. Your card has been blocked" — an alert, not a spend. */
    fun isCardSuspiciousTxnBlocked(body: String): Boolean =
        SmsRules.contains("(?i)\\bis suspicious\\b", body) &&
            SmsRules.contains("(?i)\\bcard has been blocked\\b", body)

    /** "You have received (a) UPI(-)mandate collect request from X for INR …" — asks the user to approve. */
    fun isUpiMandateCollectRequest(body: String): Boolean =
        SmsRules.contains("(?i)\\breceived\\s+(?:a\\s+)?UPI[- ]?mandate\\s+collect\\s+request\\b", body)

    /** Axis: "Your AutoPay Mandate with … is successfully created towards X from … to … for INR …" — set up, nothing paid. */
    fun isAutopayMandateCreated(body: String): Boolean =
        SmsRules.contains("(?i)\\bautopay\\s+mandate\\b[^.\\n]{0,60}\\bsuccessfully\\s+created\\b", body)

    /** "w.e.f. 15-12-2024 all mandatory SMS … will be charged at INR 25 paise per SMS" — a price notice. */
    fun isSmsChargePolicyNotice(body: String): Boolean =
        SmsRules.contains("(?i)\\bw\\.?e\\.?f\\.?\\b", body) &&
            SmsRules.contains("(?i)\\bSMS\\b[^.\\n]{0,80}\\bwill be charged\\b", body)

    /** Axis: "Excess amount of INR … on your … Credit Card no. XX1234 has been credited to A/c no. XX5678" — card to bank. */
    fun isCardExcessToBank(body: String): Boolean =
        SmsRules.contains("(?i)\\bexcess amount of (?:rs\\.?|inr)[^\\n]{0,40}\\bcredit\\s+card\\b[^\\n]{0,40}\\bcredited to a/c\\b", body)

    fun isIndigoPaymentInitiated(body: String): Boolean =
        SmsRules.contains("(?i)your payment of inr.*has been initiated under transaction", body)

    fun isHubbleDepositReminder(body: String): Boolean =
        SmsRules.contains("(?i)last day to make a deposit towards your hubble", body)

    fun isHubbleWithdrawalRefundInitiated(body: String): Boolean =
        SmsRules.regex("(?i)^withdrawal initiated.*hubble savings plan").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)refund of rs.*has been initiated", body)

    fun isHubbleSavingsDeposit(body: String): Boolean =
        SmsRules.regex("(?i)^deposit successful").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)hubble savings plan", body)

    fun isHubbleSavingsDepositFailed(body: String): Boolean =
        SmsRules.regex("(?i)^deposit failed").matchesPart(body.trim()) &&
            SmsRules.contains("(?i)hubble savings plan", body)

    fun hubbleSavingsPlanName(body: String): String? =
        SmsRules.regex("(?i)hubble savings plan:\\s*([^.,\\n]+)").findPart(body)?.groupValues?.get(1)?.trim()
}

/** The same body goes through classification and projection back-to-back. */
object BodyMemo {
    private class Entry(var body: String? = null, var answer: Boolean = false)
    class Check {
        private val last = ThreadLocal.withInitial { Entry() }
        fun get(body: String, compute: (String) -> Boolean): Boolean {
            val entry = last.get()
            if (entry.body === body) return entry.answer
            val answer = compute(body)
            entry.body = body
            entry.answer = answer
            return answer
        }
    }
    val statement = Check()
    val priority = Check()
}
