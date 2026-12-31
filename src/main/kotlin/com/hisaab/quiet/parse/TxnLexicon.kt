package com.hisaab.quiet.parse

/**
 * Generic transaction vocabulary (debit/credit verbs, amounts, payee cues) shared by
 * classification, direction, amount, and merchant extraction — not per-bank templates.
 */
object TxnLexicon {
    val DECLINED = Regex(
        "(?i)\\b(declined|failed|unsuccessful|could not be processed|not debited)\\b",
    )

    val CLASSIFIER_MONEY_KEYWORDS = Regex(
        "(?i)\\b(debited|credited|spent|withdrawn|sent|received|txn|upi|a/c|card|" +
            "avl\\s*bal|neft|imps|rtgs|mandate|autopay|due|statement|emi|refund|reversed|" +
            "deducted|debit|payment|alert|paid|dr\\.?|cr\\.?|loaded|transfer|merchant|wallet|" +
            "gpay|purchase|charged|reversal|deposit|withdrawal)\\b",
    )

    private val AMOUNT_INR_DR = Regex("(?i)(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+dr\\.?\\b")
    private val AMOUNT_DR_RS = Regex("(?i)\\bdr\\.?\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    private val AMOUNT_CR_INR = Regex("(?i)\\b(?:neft\\s+)?cr\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    private val AMOUNT_RS_UPI_DR = Regex(
        "(?i)(?:^|\\s)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+upi-dr\\b",
    )
    private val AMOUNT_LEADING_RS_TXN = Regex(
        "(?i)^(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+(?:upi\\s+)?(?:payment|txn)\\b",
    )
    private val AMOUNT_GPAY_PAID = Regex("(?i)(?:you\\s+)?paid\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    private val AMOUNT_REFUND_OF = Regex("(?i)refund\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
    private val AMOUNT_WALLET_ADDED = Regex("(?i)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+added\\s+to")
    private val AMOUNT_WALLET_LOADED = Regex("(?i)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+loaded\\s+in")
    private val AMOUNT_PAID_AT = Regex("(?i)paid\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+at\\b")
    private val AMOUNT_WALLET_TRANSFER = Regex(
        "(?i)(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+transferred\\s+from",
    )

    val PRIMARY_AMOUNT_KEYWORDS = Regex(
        "(?i)(debited|credited|spent|withdrawn|paid|purchase|\\bsent\\b|received|deducted|txn|INR|Rs|" +
            "used|money transfer|thanks for paying|dr\\.?|cr\\.?|upi-dr|upi-cr|payment|charged|refund|" +
            "loaded|added|transferred)",
    )

    private val CLASSIFIER_AMOUNT_INR_DR = Regex(
        "(?i)(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+dr\\.?\\b",
    )
    private val CLASSIFIER_AMOUNT_DR_RS = Regex(
        "(?i)\\bdr\\.?\\s+(?:rs\\.?|inr|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?",
    )
    private val CLASSIFIER_AMOUNT_CR_INR = Regex(
        "(?i)\\b(?:neft\\s+)?cr\\s+(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?",
    )
    private val CLASSIFIER_AMOUNT_UPI_DR = Regex(
        "(?i)(?:rs\\.?|inr|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+upi-dr\\b",
    )

    fun classifierHasAmount(body: String): Boolean =
        CLASSIFIER_AMOUNT_INR_DR.matchesPart(body) ||
            CLASSIFIER_AMOUNT_DR_RS.matchesPart(body) ||
            CLASSIFIER_AMOUNT_CR_INR.matchesPart(body) ||
            CLASSIFIER_AMOUNT_UPI_DR.matchesPart(body)

    fun appendLexiconAmounts(body: String, out: MutableList<Pair<Int, Long>>) {
        fun add(re: Regex, index: Int, num: String) {
            Money.parse(num)?.let { out += index to it }
        }
        AMOUNT_INR_DR.findAll(body).forEach { m -> add(AMOUNT_INR_DR, m.range.first, m.groupValues[1]) }
        AMOUNT_DR_RS.findAll(body).forEach { m -> add(AMOUNT_DR_RS, m.range.first, m.groupValues[1]) }
        AMOUNT_CR_INR.findAll(body).forEach { m -> add(AMOUNT_CR_INR, m.range.first, m.groupValues[1]) }
        AMOUNT_RS_UPI_DR.findAll(body).forEach { m -> add(AMOUNT_RS_UPI_DR, m.range.first, m.groupValues[1]) }
        AMOUNT_LEADING_RS_TXN.findAll(body.trim()).forEach { m ->
            add(AMOUNT_LEADING_RS_TXN, m.range.first, m.groupValues[1])
        }
        AMOUNT_GPAY_PAID.findAll(body).forEach { m -> add(AMOUNT_GPAY_PAID, m.range.first, m.groupValues[1]) }
        AMOUNT_REFUND_OF.findAll(body).forEach { m -> add(AMOUNT_REFUND_OF, m.range.first, m.groupValues[1]) }
        AMOUNT_WALLET_ADDED.findAll(body).forEach { m -> add(AMOUNT_WALLET_ADDED, m.range.first, m.groupValues[1]) }
        AMOUNT_WALLET_LOADED.findAll(body).forEach { m -> add(AMOUNT_WALLET_LOADED, m.range.first, m.groupValues[1]) }
        AMOUNT_PAID_AT.findAll(body).forEach { m -> add(AMOUNT_PAID_AT, m.range.first, m.groupValues[1]) }
        AMOUNT_WALLET_TRANSFER.findAll(body).forEach { m ->
            add(AMOUNT_WALLET_TRANSFER, m.range.first, m.groupValues[1])
        }
    }

    private fun isStatementBalanceDr(body: String): Boolean =
        SmsRules.contains("(?i)\\b(?:total|min(?:imum)?)\\s+(?:amt|amount)\\b", body) &&
            SmsRules.contains("(?i)\\binr\\s+dr\\.?\\s*[\\d,]", body)

    fun directionFromVerbs(body: String): String? {
        if (SmsRules.contains("(?i)\\bnot\\s+debited\\b", body)) return null
        val trimmed = body.trim()
        if (isStatementBalanceDr(body)) return null

        // "Card has a credit balance … will be credited to your Savings Account" — money coming to you.
        if (SmsRules.contains("(?i)\\bcredit\\s+balance\\b|\\bwill\\s+be\\s+credited\\b", body)) {
            return Direction.CREDIT
        }
        // Card spend without a verb: "Card **4242: Rs 2,750.00 at MAKEMYTRIP", "Swipe of INR 150 … at DMART".
        if (isVerblessCardSpend(body)) return Direction.DEBIT

        // "Acct XX12345 Dr. INR 500.00 …" / "A/c XX12345 Cr. INR 500.00 …": the abbreviation right after the account.
        SmsRules.regex("(?i)\\b(?:acct|a/?c)\\.?\\s*(?:no\\.?\\s*)?[x*]+\\d{3,}\\s+(dr|cr)\\.?\\s+(?:inr|rs\\.?|₹)").findPart(body)?.let {
            return if (it.groupValues[1].equals("dr", ignoreCase = true)) Direction.DEBIT else Direction.CREDIT
        }
        // "INR 500.00 Cr to A/c XX12345" / "INR 500.00 Dr from A/c …"
        if (SmsRules.regex("(?i)\\b(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+cr\\.?\\s+to\\s+a/?c").matchesPart(body)) {
            return Direction.CREDIT
        }
        if (SmsRules.regex("(?i)\\b(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+dr\\.?\\s+(?:to|from)\\s+a/c")
            .matchesPart(body)
        ) {
            return Direction.DEBIT
        }
        if (SmsRules.contains("(?i)\\bdr\\.?\\s+(?:rs\\.?|inr|₹)\\s*[\\d,]", body) &&
            SmsRules.contains("(?i)\\bfrom\\b[^.\\n]{0,60}\\ba/c", body)
        ) {
            return Direction.DEBIT
        }
        // "INR 900 deposited in HDFC Bank A/c XX1234 … for Interest paid", "Your A/C XX1234 has credit for ADVANCE PAID":
        // the account named is the user's and money came in, whatever "paid" says further on.
        if (SmsRules.contains("(?i)\\b(?:inr|rs\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+(?:deposited|credited)\\s+(?:in|to|into)\\s+(?:your\\s+)?(?:[a-z]+\\s+bank\\s+)?a/?c\\b", body) ||
            SmsRules.contains("(?i)\\byour\\s+a/?c\\s+\\S+\\s+has\\s+credit\\s+for\\b", body)
        ) {
            return Direction.CREDIT
        }
        if (SmsRules.contains("(?i)\\b(?:neft\\s+)?cr\\s+(?:inr|rs)", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)\\bupi-cr\\b", body)) return Direction.CREDIT
        if (SmsRules.contains("(?i)\\bupi-dr\\b", body)) return Direction.DEBIT
        if (SmsRules.contains("(?i)\\byou\\s+paid\\b", body)) return Direction.DEBIT
        if (SmsRules.contains("(?i)\\b(?:upi\\s+)?(?:payment|txn)\\s+from\\b[^.\\n]{0,48}\\ba/c", body)) {
            return Direction.DEBIT
        }
        if (SmsRules.contains("(?i)\\brefund\\s+of\\b", body) &&
            SmsRules.contains("(?i)\\bcredited\\b", body)
        ) {
            return Direction.CREDIT
        }
        if (SmsRules.regex(
                "(?i)\\bpaid\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+at\\s+",
            ).matchesPart(body) && SmsRules.contains("(?i)\\bfrom\\s+wallet\\b", body)
        ) {
            return Direction.DEBIT
        }
        if (isWalletTopup(body)) return Direction.CREDIT
        if (isWalletToBankTransfer(body)) return Direction.DEBIT
        if (SmsRules.regex("(?i)^gpay:").matchesPart(trimmed) && SmsRules.contains("(?i)\\bpaid\\b", body)) {
            return Direction.DEBIT
        }
        if (SmsRules.contains("(?i)\\btxn\\b", body) &&
            SmsRules.contains("(?i)\\bfrom\\s+a/c", body) &&
            !SmsRules.contains("(?i)\\bfailed\\b", body)
        ) {
            return Direction.DEBIT
        }
        if (DEBIT_VERB.matchesPart(body) && !SmsRules.contains("(?i)amount to be paid", body)) {
            return Direction.DEBIT
        }
        if (CREDIT_VERB.matchesPart(body) &&
            !SmsRules.contains("(?i)\\brefund\\s+of\\b[^.\\n]{0,80}\\binitiated\\b", body)
        ) {
            return Direction.CREDIT
        }
        return null
    }

    private val DEBIT_VERB = Regex(
        "(?i)\\b(debited|withdrawn|spent|(?<!to be )\\bpaid\\b|purchase|(?<!has )\\bsent\\b|" +
            "deducted|used|charged|auto-debited|auto\\s+debit|transferred\\s+from\\s+(?:your\\s+)?(?:a/c|account)|" +
            "payment\\s+of\\s+(?:rs|inr)[^.\\n]{0,40}\\s+from\\s+a/c)\\b",
    )

    private val CREDIT_VERB = Regex(
        "(?i)\\b(credited|received|deposited|refund(?:ed)?|reversal|cashback\\s+credited|" +
            "added\\s+to\\s+(?:your\\s+)?a/c|added\\s+to\\s+(?:your\\s+)?\\w+\\s+wallet|loaded\\s+in\\s+\\w+\\s+wallet)\\b",
    )

    fun isWalletTopup(body: String): Boolean =
        SmsRules.regex(
            "(?i)(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+(?:added|loaded)\\s+(?:to|in)\\s+\\w+\\s+wallet\\b",
        ).matchesPart(body) ||
            SmsRules.contains("(?i)\\badded\\s+to\\s+\\w+\\s+wallet\\s+from\\s+a/c", body)

    fun isWalletSpend(body: String): Boolean =
        SmsRules.contains("(?i)\\bpaid\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+at\\s+", body) &&
            SmsRules.contains("(?i)\\bfrom\\s+wallet\\b", body)

    fun isWalletToBankTransfer(body: String): Boolean =
        SmsRules.contains("(?i)\\btransferred\\s+from\\b[^.\\n]{0,60}\\bwallet\\b[^.\\n]{0,40}\\bbank\\b", body)

    fun isWalletLedgerPhrase(body: String): Boolean =
        isWalletTopup(body) || isWalletSpend(body) || isWalletToBankTransfer(body)

    private val CARD_CONTEXT = Regex("(?i)\\b(?:card|cc)\\b")
    private val CREDITED_TO_AC_FROM_NAME_ON = Regex(
        "(?i)\\bcredited\\s+to\\s+(?:your\\s+)?[^.\\n]{0,40}?\\b(?:a/?c|account)\\b[^.\\n]{0,24}?\\s+from\\s+" +
            "(?!(?:your|a/?c|ac|account|vpa|card)\\b)([A-Za-z][A-Za-z0-9 .&'-]{1,60}?)\\s+on\\s+\\d",
    )

    private val AMOUNT_AT_MERCHANT = Regex(
        "(?i)(?:swipe\\s+of\\s+|txn\\s+|charge\\s+)?(?:rs\\.?|inr|₹|usd|eur|gbp)\\s*[\\d,]+(?:\\.\\d{1,2})?" +
            "(?:\\s*\\([^)]{0,30}\\))?(?:\\s+on\\s+[^\\n]{0,50}?)?\\s+at\\s+([A-Za-z0-9][A-Za-z0-9 .&'*-]{1,40}?)" +
            "(?=\\s+on\\s|\\s+ref|\\.\\s|\\.$|\\s*$|,|\\s+via|\\s+for\\s)",
    )
    private val NOT_A_SPEND = Regex(
        "(?i)\\b(?:declined|failed|unsuccessful|reversed|refund|credited|cashback|limit|offer|discount|eligible|win|" +
            "pay\\s+(?:now|your)|due|bill)\\b",
    )

    /** Card context + "amount at MERCHANT" with no credit/decline/marketing words. */
    fun isVerblessCardSpend(body: String): Boolean =
        CARD_CONTEXT.matchesPart(body) && AMOUNT_AT_MERCHANT.matchesPart(body) &&
            !NOT_A_SPEND.matchesPart(body)

    fun payeeMerchant(body: String): String? {
        if (isVerblessCardSpend(body)) {
            AMOUNT_AT_MERCHANT.findPart(body)?.let { m -> polishPayee(trimParty(m.groupValues[1]))?.let { return it } }
        }
        // "Salary of Rs N credited to your X Bank A/c XX1234 from EMPLOYER NAME on <date>": the payer
        // follows "from", not the account after "to".
        CREDITED_TO_AC_FROM_NAME_ON.findPart(body)?.let { m ->
            polishPayee(trimParty(m.groupValues[1]))?.let { return it }
        }
        SmsRules.regex("(?i)\\bto\\s+merchant\\s+([A-Za-z][A-Za-z0-9 .&'-]{1,48}?)(?:\\s+via|\\s+on|\\.\\s|$)")
            .findPart(body)?.let {
            return polishPayee(trimParty(it.groupValues[1]))
        }
        SmsRules.regex(
            "(?i)\\bpaid\\s+(?:rs\\.?|inr)\\s*[\\d,]+(?:\\.\\d{1,2})?\\s+at\\s+" +
                "([A-Za-z][A-Za-z0-9 .&'-]{1,40}?)(?:\\s+from\\s+wallet|\\.|\\s+on\\s)",
        ).findPart(body)?.let {
            return polishPayee(trimParty(it.groupValues[1]))
        }
        SmsRules.regex("(?i)\\bUPI-([A-Za-z][A-Za-z0-9 ]{1,40})/([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let { m ->
            polishPayee(m.groupValues[1])?.let { return it }
            return displayVpaLocal(m.groupValues[2])
        }
        SmsRules.regex("(?i)\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return displayVpaLocal(it.groupValues[1])
        }
        SmsRules.regex("(?i)(?:payment|txn)\\s+from\\s+a/c[^.\\n]{0,48}\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return displayVpaLocal(it.groupValues[1])
        }
        SmsRules.regex("(?i)\\byou\\s+paid\\s+(?:rs|inr)[^.\\n]{0,40}\\bto\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return it.groupValues[1]
        }
        SmsRules.regex("(?i)\\bupi-dr\\s+to\\s+([a-z0-9._-]+@[a-z0-9]+)").findPart(body)?.let {
            return displayVpaLocal(it.groupValues[1])
        }
        return null
    }

    private fun displayVpaLocal(vpa: String): String? {
        val local = vpa.substringBefore("@").trim()
        if (local.isEmpty()) return null
        return if (local.contains('.')) {
            polishPayee(local)
        } else {
            polishPayee(local.replace('_', ' ').trim())
        }
    }

    private fun polishPayee(raw: String): String? {
        val s = raw.trim().trimEnd('.', ',', ';', '-').replacePart(SmsRules.regex("\\s+"), " ")
        if (s.length < 2) return null
        return s
    }

    private fun trimParty(raw: String): String =
        raw.trim().trimEnd('.', ',', ';')
}