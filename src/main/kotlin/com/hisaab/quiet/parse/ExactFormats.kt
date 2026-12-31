package com.hisaab.quiet.parse

/**
 * Whole-message shapes read before the general rules, because the general rules get them wrong: the
 * bank telling the sender that a payee received the money reads like income, a card's due notice reads
 * like a payment, and a biller's own receipt repeats a debit the bank already reported.
 */
object ExactFormats {
    private const val AMT = "(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)"
    private const val DATE = "(\\d{1,2}[-/](?:\\d{1,2}|[A-Za-z]{3})[-/]\\d{2,4})"

    /** [gate] is plain text the message must hold, so other messages never pay for the regex. */
    private class Shape(val gate: String, pattern: String, val read: (SmsMessage, MatchResult) -> ParsedSms?) {
        val regex = Regex("(?is)$pattern")
    }

    private fun info(
        sms: SmsMessage, amount: String?, kind: String = InfoKind.NONE, merchant: String? = null,
        last4: String? = null, accountType: String? = null,
    ) = ParsedSms(
        smsId = sms.id, timestamp = sms.timestamp, isTransaction = false, infoKind = kind,
        amountPaise = amount?.let(Money::parse), institution = institution(sms), merchantRaw = merchant,
        last4 = last4?.takeLast(4), accountType = accountType,
    )

    private fun debit(
        sms: SmsMessage, amount: String, last4: String?, merchant: String?, mode: String,
        accountType: String = AccountType.BANK, balance: String? = null, transfer: Boolean = false,
    ): ParsedSms? = Money.parse(amount)?.let {
        ParsedSms(
            smsId = sms.id, timestamp = sms.timestamp, isTransaction = true, direction = Direction.DEBIT,
            amountPaise = it, institution = institution(sms), mode = mode,
            merchantRaw = merchant?.takeUnless(ParseHelpers::looksLikePersonPayee),
            counterpartyName = merchant?.takeIf(ParseHelpers::looksLikePersonPayee),
            last4 = last4?.takeLast(4), accountType = accountType, balancePaise = balance?.let(Money::parse),
            isTransfer = transfer,
        )
    }

    private fun institution(sms: SmsMessage) =
        ParseHelpers.institutionForBody(sms.body, SmsClassifier.senderKey(sms.sender))
            ?: ParseHelpers.institutionFromSender(sms.sender)

    private fun cardDue(sms: SmsMessage, last4: String, date: String, total: String, min: String) =
        info(sms, total, InfoKind.DUE_REMINDER, last4 = last4, accountType = AccountType.CREDIT_CARD).copy(
            dueAmountPaise = Money.parse(total), minDuePaise = Money.parse(min), dueDate = day(date, sms),
        )

    private fun day(raw: String, sms: SmsMessage) = ParseHelpers.parseDueDate("due on $raw", sms.timestamp)

    /** HDFC writes billers as codes: "VILPOSTPAID", "AdaniMumbai". */
    private fun biller(raw: String): String = when (raw.uppercase()) {
        "VILPOSTPAID" -> "Vi Postpaid"
        "MGL" -> "Mahanagar Gas"
        else -> raw.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
    }

    private val shapes = listOf(
        // The payee's bank got the money the user sent: the debit was its own message.
        Shape("beneficiary", "\\b(?:neft|rtgs|imps|rent)\\b.{0,160}?$AMT.{0,120}?\\b(?:credited|deposited)\\s+to\\s+(?:the\\s+|your\\s+)?beneficiary\\b") { s, m ->
            info(s, m.groupValues[1])
        },
        Shape("money deposited~", "^rtgs money deposited~$AMT~to\\s+([^~]+)~") { s, m ->
            info(s, m.groupValues[1], merchant = m.groupValues[2].trim())
        },
        Shape("transaction initiated", "^rtgs transaction initiated:\\s*of\\s+$AMT\\s+from\\s+your\\s+.{0,30}?a/c\\s+[x*]*(\\d{3,})") { s, m ->
            debit(s, m.groupValues[1], m.groupValues[2], null, TxnMode.NEFT_IMPS)
        },
        Shape("payment successful!", "^payment successful!\\s*$AMT\\s+from\\s+.{0,30}?a/c\\s+[x*]*(\\d{3,})\\s+to\\s+(.+?)\\s+via\\s+[^.]{0,30}netbanking") { s, m ->
            debit(s, m.groupValues[1], m.groupValues[2], m.groupValues[3].trim(), TxnMode.NETBANKING)
        },
        Shape("credit card payment", "\\bpaid\\s+$AMT\\s+for:\\s*credit card payment\\s+from\\s+.{0,30}?a/c\\s+[x*]*(\\d{3,})") { s, m ->
            debit(s, m.groupValues[1], m.groupValues[2], null, TxnMode.NETBANKING, transfer = true)
                ?.copy(merchantRaw = "Credit card payment")
        },
        Shape("dr. inr", "\\bacct\\s+[x*]*(\\d{3,})\\s+dr\\.\\s*$AMT\\s+on\\s+[\\d/-]+\\s+to\\s+(.+?)\\s*;?\\s*upi:\\s*(\\d+);\\s*bal\\s+$AMT") { s, m ->
            val payee = m.groupValues[3].trim()
            debit(s, m.groupValues[2], m.groupValues[1], payee.substringBefore('@'), TxnMode.UPI, balance = m.groupValues[5])
                ?.copy(referenceId = m.groupValues[4], counterpartyVpa = payee.lowercase().takeIf { '@' in it })
        },
        Shape("minimum amount due", "^payment\\s+of\\s+$AMT\\s+for\\s+.{0,40}?credit card\\s+no\\.?\\s*[x*]*(\\d{4})\\s+is\\s+due\\s+on\\s+$DATE\\s+with\\s+minimum\\s+amount\\s+due\\s+of\\s+$AMT") { s, m ->
            cardDue(s, m.groupValues[2], m.groupValues[3], m.groupValues[1], m.groupValues[4])
        },
        Shape("minimum=", "\\bpayment\\s+for\\s+card\\s*[x*]*(\\d{4})\\s+is\\s+due\\s+on\\s+$DATE\\.?\\s*total=\\s*$AMT,?\\s*minimum=\\s*$AMT") { s, m ->
            cardDue(s, m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
        },
        Shape("smartpay scheduled", "^smartpay scheduled:\\s*$AMT\\s+for\\s+(\\S+)\\s+bill\\b.{0,80}?\\baccount\\s+[x*]*(\\d{3,}).{0,40}?\\bby\\s+$DATE") { s, m ->
            info(s, m.groupValues[1], InfoKind.DUE_REMINDER, biller(m.groupValues[2]), m.groupValues[3], AccountType.BANK)
                .copy(dueDate = day(m.groupValues[4], s))
        },
        Shape("bill paid:", "^bill paid:\\s*(\\S+)\\s+bill\\b.{0,60}?\\bof\\s+$AMT\\s+paid\\s+on\\b.{0,60}?[x*]+(\\d{3,})\\s+via\\s+smartpay") { s, m ->
            debit(s, m.groupValues[2], m.groupValues[3], biller(m.groupValues[1]), TxnMode.AUTOPAY)
        },
        Shape("payment e-mandate", "^your\\s+(.{2,40}?)\\s+merchant\\s+payment\\s+e-mandate\\b.{0,40}?\\bfor\\s+$AMT\\s+is\\s+due\\s+on\\s+$DATE\\b.{0,80}?card\\s+ending\\s+(?:with\\s+)?[x*]*(\\d{4})") { s, m ->
            info(s, m.groupValues[2], InfoKind.MANDATE, m.groupValues[1], m.groupValues[4], AccountType.CREDIT_CARD)
                .copy(mandateMerchant = m.groupValues[1], mode = TxnMode.AUTOPAY, dueDate = day(m.groupValues[3], s))
        },
        Shape("airtel", "\\bbill\\s+(?:due\\s+tomorrow:\\s*|overdue:\\s*|reminder:\\s*)?.{0,20}?\\bof\\s+$AMT\\s+for\\s+your\\s+airtel\\b.{0,40}?\\b(?:is|was)\\s+due\\s+on\\s+$DATE") { s, m ->
            info(s, m.groupValues[1], InfoKind.DUE_REMINDER, "Airtel")
                .copy(dueAmountPaise = Money.parse(m.groupValues[1]), dueDate = day(m.groupValues[2], s))
        },
        Shape("airtel", "\\b(?:overdue\\s+of\\s+|bill\\s+of\\s+)$AMT\\b.{0,80}?\\bis\\s+(?:pending|due\\s+today)\\b") { s, m ->
            info(s, m.groupValues[1], InfoKind.DUE_REMINDER, "Airtel").copy(
                dueAmountPaise = Money.parse(m.groupValues[1]),
                dueDate = if (s.body.contains("due today", ignoreCase = true)) s.timestamp else null,
            )
        },
        // A biller, shop or tax office confirming what the bank reports on its own.
        Shape("vi number", "\\bpayment\\s+of\\s+$AMT\\s+is\\s+credited\\s+to\\s+your\\s+vi\\s+number") { s, m ->
            info(s, m.groupValues[1], merchant = "Vi")
        },
        Shape("amt to be credited", "^we\\s+received\\s+payment\\s+of\\s+$AMT\\s+for\\s+\\d+\\s+by\\b") { s, m -> info(s, m.groupValues[1], merchant = "Vi") },
        // A fund house or lender saying a debit is coming.
        Shape("sip instalment", "\\bsip\\s+instalment\\s+of\\s+$AMT\\s+in\\s+(.{3,80}?)\\s+under\\s+folio\\b.{0,40}?\\bis\\s+due\\s+on\\s+$DATE") { s, m ->
            info(s, m.groupValues[1], InfoKind.DUE_REMINDER, m.groupValues[2]).copy(dueDate = day(m.groupValues[3], s))
        },
        Shape("emi+charges", "\\bemi\\+charges\\s+of\\s+$AMT\\s+is\\s+due\\s+on\\s+$DATE") { s, m ->
            info(s, m.groupValues[1], InfoKind.DUE_REMINDER, "Loan EMI")
                .copy(dueAmountPaise = Money.parse(m.groupValues[1]), dueDate = day(m.groupValues[2], s))
        },
        // Nothing moved: an unused card credit, a failed order, a broker's or game's own notice, an advert.
        Shape("reflects a credit balance", "\\bcredit\\s+balance\\s+of\\s+$AMT") { s, m -> info(s, m.groupValues[1]) },
        Shape("could not be completed", "\\bpayment\\s+of\\s+$AMT\\b.{0,80}?\\bcould\\s+not\\s+be\\s+completed\\b") { s, m -> info(s, m.groupValues[1]) },
        Shape("was not successful", "\\border\\b.{0,120}?\\bwas\\s+not\\s+successful\\b.{0,20}?\\bif\\s+the\\s+amount\\b") { s, _ -> info(s, null) },
        Shape("sms alerts will be sent", "\\btxns\\s+above\\s+$AMT") { s, m -> info(s, m.groupValues[1]) },
        Shape("in your rummy account", "\\bcan\\s+be\\s+successfully\\s+transferred\\b") { s, _ -> info(s, null) },
        Shape("first games bonus", "^$AMT\\s+has\\s+been\\s+credited\\s+into") { s, m -> info(s, m.groupValues[1]) },
        Shape("you should see the funds in your bank account", "$AMT") { s, m -> info(s, m.groupValues[1], merchant = "Zerodha") },
        Shape("could not be booked", "^$AMT\\s*\\+?.{0,80}?\\bwill\\s+be\\s+refunded\\b") { s, m -> info(s, m.groupValues[1], merchant = "IRCTC") },
        Shape("via your a/c", "^paid\\s+$AMT\\s+via\\s+your\\s+a/c\\s+[\\dx*]*?(\\d{4})\\s+to\\s+(.+?)\\s+on\\s+\\d") { s, m ->
            debit(s, m.groupValues[1], m.groupValues[2], m.groupValues[3], TxnMode.NETBANKING)
        },
        Shape("challan payment", "\\bchallan\\s+payment\\s+of\\s+$AMT\\s+against\\s+(?:pan|tan)\\b.{0,80}?\\bsuccessfully\\s+paid") { s, m ->
            info(s, m.groupValues[1], merchant = "Income Tax")
        },
        Shape("refund reference number", "\\brefund\\s+reference\\s+number\\s+for\\s+$AMT\\s+is\\b") { s, m -> info(s, m.groupValues[1]) },
        Shape("payment request of", "\\bcredit\\s+card\\s+payment\\s+request\\s+of\\s+$AMT\\s+received\\b") { s, m -> info(s, m.groupValues[1]) },
        Shape("systematic purchase", "\\bsystematic\\s+purchase\\s+in\\s+(.{3,80}?)\\s+for\\s+$AMT\\s+processed\\b") { s, m ->
            info(s, m.groupValues[2], merchant = m.groupValues[1].trim())
        },
        Shape("(code:", "\\bhas\\s+credited\\s+$AMT\\s+\\(code:") { s, m -> info(s, m.groupValues[1]) },
        Shape("gyftr", "\\bvoucher\\s*:.{1,60}?\\bvalue\\s*:\\s*$AMT") { s, m -> info(s, m.groupValues[1]) },
        Shape("fd booking request", "\\bfd\\s+booking\\s+request\\s+for\\s+$AMT") { s, m -> info(s, m.groupValues[1]) },
        // Money that is only on its way, or moved between the user's own pockets.
        Shape("has been initiated in your", "^credit\\s+of\\s+$AMT.{0,160}?\\bhas\\s+been\\s+initiated\\s+in\\s+your\\s+acc") { s, m -> info(s, m.groupValues[1]) },
        Shape("successfully scheduled", "\\bneft\\s+payment\\s+of\\s+$AMT\\s+has\\s+been\\s+successfully\\s+scheduled\\s+to\\s+(.+?)\\s+on\\s+\\d") { s, m ->
            info(s, m.groupValues[1], merchant = m.groupValues[2].trim())
        },
        Shape("deposit acct", "\\bdeposit\\s+acct\\s+[x*]*\\d+\\s+for\\s+$AMT\\s+has\\s+been\\s+opened\\b") { s, m -> info(s, m.groupValues[1]) },
        Shape("digital rupee", "\\bdigital\\s+rupee\\s+wallet\\b.{0,60}?\\bloaded\\s+with\\s+$AMT") { s, m -> info(s, m.groupValues[1]) },
        Shape("recharged on card", "^$AMT\\s+recharged\\s+on\\s+card\\b") { s, m -> info(s, m.groupValues[1]) },
        Shape("txns card", "\\btxns\\s+card\\b") { s, _ -> info(s, null) },
        Shape("statement generated", "^statement generated:\\s*for\\s+.{2,40}?credit card\\s+[x*]*(\\d{4})") { s, m ->
            info(s, null, InfoKind.STATEMENT, last4 = m.groupValues[1], accountType = AccountType.CREDIT_CARD)
        },
    )

    fun parse(sms: SmsMessage): ParsedSms? {
        val body = sms.body.trim()
        for (shape in shapes) {
            if (!body.contains(shape.gate, ignoreCase = true)) continue
            val m = shape.regex.findPart(body) ?: continue
            shape.read(sms, m)?.let { return it }
        }
        return null
    }
}
