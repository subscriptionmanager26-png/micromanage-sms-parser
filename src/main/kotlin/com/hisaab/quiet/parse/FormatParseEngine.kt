package com.hisaab.quiet.parse

/**
 * Second parser for Indian bank SMS families the builtin engine does not cover
 * (SBI INB/CBS/Yono, SBI Card, Airtel Payments Bank).
 *
 * Never edit [BuiltInParseEngine] from here. [BuiltInParsers] calls this only as
 * fallback / payee enrichment.
 */
object FormatParseEngine {
    private val OTP_APPROVE = Regex(
        "(?i)\\botp\\s+to\\s+approve|\\bis\\s+otp\\s+(?:to|for)\\b|\\botp\\s+for\\s+your\\b|" +
            "(?i)\\bis\\s+your\\s+otp\\b|one[-\\s]?time\\s+password",
    )
    private val LAST4_AC = Regex("(?i)(?<![A-Za-z])\\b(?:A/?c|Ac|account)\\s*(?:no\\.?\\s*)?[xX]+(\\d{4,})")
    private val LAST4_ENDING = Regex("(?i)(?:card\\s+)?ending\\s+(\\d{4})")
    private val LAST4_X = Regex("(?i)\\bx{2,}(\\d{4,})\\b")
    private val TID = Regex("(?i)\\btid\\s*:\\s*(\\w+)")
    private val MASKED_AC = "[xX]+(\\d{4,})(?!\\d)"

    private val SI_EXECUTED = Regex(
        "(?i)standing\\s+instruction\\s+has\\s+been\\s+successfully\\s+executed\\s+for\\s+" +
            "(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+from\\s+(?:your\\s+)?a/?c\\s+no\\.?\\s*$MASKED_AC",
    )
    private val INB_TXN = Regex(
        "(?i)thx\\s+for\\s+inb\\s+txn\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)" +
            "\\s+frm\\s+a/?c\\s+(?:no\\.?\\s*)?(?:$MASKED_AC|x(\\d{4})|xx(\\d{4}))(?:\\s+to\\s+(.+?))?" +
            "(?:\\s+ref[#\\s]|\\s+ref#|\\s+on\\s+\\d)",
    )
    private val SBI_CARD_ATM = Regex(
        "(?i)(?:transaction number|tx#)\\s*\\d+ for (?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+" +
            "by\\s+sbi(?:\\s+debit\\s+card|\\s*drcard|\\s+dr\\s*card|\\s+card)\\s+X?(\\d{4})",
    )
    private val CITI_PAYMENT = Regex(
        "(?i)citi has effected the payment to your a/c x(\\d{4}).*inr\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val SBICAP_RELEASE = Regex(
        "(?i)settled your a/c and (?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+is released",
    )
    private val BAJAJ_PREMIUM_PAID = Regex(
        "(?i)thank you for your premium of (?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val NEFT_RTGS_DONE = Regex(
        "(?i)(neft|rtgs)\\s+trf\\s+to\\s+(.+?)\\s+for\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+completed",
    )
    private val UPI_FUND_TRF = Regex(
        "(?i)upi\\s+fund\\s+trf\\s+to\\s+(?:a/?c\\s+)?x*(\\d{2,4})\\s+for\\s+" +
            "(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+on\\s+.+?processed",
    )
    private val SBI_CARD_PAYMENT = Regex(
        "(?i)payment\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+" +
            "for\\s+your\\s+sbi\\s+credit\\s+card\\s+has\\s+been\\s+successfully\\s+processed",
    )
    private val LOAN_DISBURSED_TO_AC = Regex(
        "(?i)loan\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+disbursed\\s+from\\s+" +
            "loan\\s+a/?c\\s+no\\s+$MASKED_AC\\s+and\\s+credit\\s+to\\s+a/?c\\s+no\\s+$MASKED_AC",
    )
    private val LOAN_DISBURSED = Regex(
        "(?i)(?:amount\\s+of\\s+)?(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+disbursed\\s+from\\s+" +
            "(?:sbi\\s+)?loan\\s+a/?c\\s+no\\s+$MASKED_AC",
    )
    private val HOLD_CREATED = Regex(
        "(?i)hold\\s+for\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+created\\s+in\\s+deposit\\s+ac\\s+$MASKED_AC",
    )
    private val INTEREST_EARNED = Regex(
        "(?i)earned\\s+an\\s+interest\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val FASTAG_RECHARGE = Regex(
        "(?i)fastag\\s+wallet\\s+a/?c\\.?\\s*\\d+.+successfully\\s+recharged\\s+with\\s+" +
            "(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val CARD_PIN_DECLINED = Regex(
        "(?i)trxn\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+done\\s+at\\s+(.+?)\\s+" +
            "on\\s+your\\s+sbi\\s+card\\s+ending\\s+(\\d{4})\\s+could\\s+not\\s+be\\s+authorized",
    )
    private val YONO_AC_DEBIT = Regex(
        "(?i)your\\s+ac\\s+$MASKED_AC\\s+debited\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    /** YONO: "debited Rs.25,000.00 for transfer to ravi Ac Xx1234 dt 21.11.26". */
    private val YONO_TRANSFER_TO = Regex("(?i)for\\s+transfer\\s+to\\s+(.+?)\\s+(?:a/?c|ac)\\s*[xX*]+\\d+")
    private val CBS_DEBIT = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+debited\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)" +
            ".{0,80}?transferred\\s+to\\s+(.+?)\\.\\s*avl",
    )
    private val CBS_CREDIT = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+credited\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)" +
            ".{0,80}?deposit\\s+by\\s+transfer\\s+from\\s+(.+?)\\.\\s*avl",
    )
    private val CHEQUE_CLEARING = Regex(
        "(?i)chq\\s+\\d+\\s+for\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+" +
            "recd\\s+in\\s+clearing\\s+debited\\s+from\\s+ac\\s+$MASKED_AC",
    )
    private val CBS_NARRATION = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+(credited|debited)\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)" +
            "\\s+on\\s+[\\d/]+\\s+-\\s*(.+?)\\.\\s*avl",
    )
    private val TD_CLOSURE = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+credited\\.?\\s+(?:inr|rs\\.?|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)" +
            ".{0,40}closure\\s+of\\s+td",
    )
    private val TAX_REFUND = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+has\\s+credit\\s+for\\s+(.+?)\\s+of\\s+(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val HDFC_MF_BROKERAGE = Regex(
        "(?i)brokerage under your code .+ amounting to (?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)\\s+" +
            "for the month of .+ remitted via neft",
    )
    private val RAZORPAY_POS = Regex(
        "(?i)razorpay pos receipt:.+?inr\\s*([\\d,]+(?:\\.\\d{1,2})?).{0,200}?card:\\*(\\d{4})",
    )
    private val GENERIC_AC_CREDIT = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+credited\\s+with\\s+inr\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val GENERIC_AMT_CREDIT = Regex(
        "(?i)amount of inr\\s*([\\d,]+(?:\\.\\d{1,2})?).{0,40}credited to\\s+$MASKED_AC",
    )
    private val GENERIC_AMT_DEBIT = Regex(
        "(?i)amount of inr\\s*([\\d,]+(?:\\.\\d{1,2})?).{0,60}debited to your account\\s+$MASKED_AC",
    )
    private val GENERIC_AC_CREDIT_IS = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+is\\s+credited\\s+with\\s+inr\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )
    private val GENERIC_AC_DEBIT_IS = Regex(
        "(?i)your\\s+a/?c\\s+$MASKED_AC\\s+is\\s+debited\\s+with\\s+inr\\s*([\\d,]+(?:\\.\\d{1,2})?)",
    )

    /** Dumped inbox TSV often stores bodies with literal newlines; fold for pattern matching. */
    private fun normalizeBody(raw: String): String =
        raw.replace('\n', ' ').replacePart(SmsRules.regex("\\s+"), " ").trim()

    fun parse(sms: SmsMessage): ParsedSms? {
        val body = normalizeBody(sms.body)
        if (SmsRules.regex("(?i)^razorpay pos receipt:").matchesPart(body)) {
            return parseRazorpayPos(sms, body, institutionFor(SmsClassifier.senderKey(sms.sender), body))
        }
        if (OTP_APPROVE.matchesPart(body)) return null
        val key = SmsClassifier.senderKey(sms.sender)
        val institution = institutionFor(key, body)
        return parseSi(sms, body, institution)
            ?: parseInb(sms, body, institution)
            ?: parseNeftRtgs(sms, body, institution)
            ?: parseUpiFund(sms, body, institution)
            ?: parseSbiCardPayment(sms, body, institution)
            ?: parseLoanDisbursed(sms, body, institution)
            ?: parseHold(sms, body, institution)
            ?: parseInterest(sms, body, institution)
            ?: parseFastag(sms, body, institution)
            ?: parsePinDeclined(sms, body, institution)
            ?: parseCbsMovement(sms, body, institution)
            // Narration ("Debited INR 45 on 08/08/23 -Service Charge…. Avl Bal") before the broader YONO
            // debit shape, which would drop the payee; after CBS transfers, which name the other party.
            ?: parseCbsNarration(sms, body, institution)
            ?: parseYonoAcDebit(sms, body, institution)
            ?: parseTdClosure(sms, body, institution)
            ?: parseTaxRefund(sms, body, institution)
            ?: parseChequeClearing(sms, body, institution)
            ?: parseHdfcMfBrokerage(sms, body, institution)
            ?: parseRazorpayPos(sms, body, institution)
            ?: parseGenericBankMovement(sms, body, institution)
            ?: parseSbiCardAtm(sms, body, institution)
            ?: parseSbicapRelease(sms, body, institution)
            ?: parseBajajPremiumPaid(sms, body, institution)
            ?: parseCitiPayment(sms, body, institution)
    }

    private fun parseCitiPayment(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = CITI_PAYMENT.findPart(body) ?: return null
        val counterparty = SmsRules.regex("(?i),\\s*([A-Z][A-Z0-9 &]+),\\s*INR").findPart(body)?.groupValues?.get(1)
        return txn(
            sms, institution ?: "Citi", Direction.CREDIT, Money.parse(m.groupValues[2]),
            last4 = m.groupValues[1],
            merchant = counterparty?.trim(),
            transfer = true,
            mode = TxnMode.NEFT_IMPS,
        )
    }

    private fun parseSbiCardAtm(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = SBI_CARD_ATM.findPart(body) ?: return null
        return txn(
            sms, institution ?: "SBI", Direction.DEBIT, Money.parse(m.groupValues[1]),
            last4 = m.groupValues[2],
            accountType = AccountType.BANK,
            mode = TxnMode.ATM,
        )
    }

    private fun parseSbicapRelease(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = SBICAP_RELEASE.findPart(body) ?: return null
        return txn(
            sms, institution ?: "SBI", Direction.CREDIT, Money.parse(m.groupValues[1]),
            merchant = "SBICAP settlement",
            transfer = true,
        )
    }

    private fun parseBajajPremiumPaid(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = BAJAJ_PREMIUM_PAID.findPart(body) ?: return null
        return txn(
            sms, "Bajaj Allianz", Direction.DEBIT, Money.parse(m.groupValues[1]),
            merchant = "Insurance premium",
            accountType = AccountType.BANK,
            transfer = true,
        )
    }

    fun enrich(base: ParsedSms, extra: ParsedSms): ParsedSms = base.copy(
        merchantRaw = base.merchantRaw ?: extra.merchantRaw,
        counterpartyName = base.counterpartyName ?: extra.counterpartyName,
        counterpartyVpa = base.counterpartyVpa ?: extra.counterpartyVpa,
        institution = base.institution ?: extra.institution,
        // Extra knows SBI XXXXX + 6-digit masks; builtin often keeps the first four.
        last4 = extra.last4 ?: base.last4,
        isTransfer = base.isTransfer || extra.isTransfer,
        accountType = base.accountType ?: extra.accountType,
        mode = base.mode ?: extra.mode,
    )

    private fun txn(
        sms: SmsMessage,
        institution: String?,
        direction: String,
        amount: Long?,
        last4: String? = null,
        merchant: String? = null,
        counterparty: String? = null,
        accountType: String? = AccountType.BANK,
        mode: String? = null,
        transfer: Boolean = false,
        refund: Boolean = false,
    ): ParsedSms? {
        if (amount == null) return null
        return ParsedSms(
            smsId = sms.id,
            timestamp = sms.timestamp,
            isTransaction = true,
            direction = direction,
            amountPaise = amount,
            mode = mode,
            institution = institution,
            accountType = accountType,
            last4 = last4,
            merchantRaw = merchant,
            counterpartyName = counterparty,
            isTransfer = transfer,
            isRefund = refund,
            source = "FORMAT",
        )
    }

    private fun info(
        sms: SmsMessage,
        institution: String?,
        kind: String,
        amount: Long? = null,
        last4: String? = null,
        merchant: String? = null,
        accountType: String? = null,
    ) = ParsedSms(
        smsId = sms.id,
        timestamp = sms.timestamp,
        isTransaction = false,
        amountPaise = amount,
        institution = institution,
        accountType = accountType,
        last4 = last4,
        merchantRaw = merchant,
        infoKind = kind,
        source = "FORMAT",
    )

    private fun parseSi(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = SI_EXECUTED.findPart(body) ?: return null
        val toLoan = SmsRules.regex("(?i)to\\s+loan\\s+a/?c").matchesPart(body)
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[1]),
            last4 = maskLast4(m.groupValues[2]),
            merchant = if (toLoan) "Loan EMI" else "Account transfer",
            accountType = AccountType.BANK,
            mode = TxnMode.AUTOPAY,
            transfer = true,
        )
    }

    private fun parseInb(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = INB_TXN.findPart(body) ?: return null
        val last4Digits = m.groupValues[2].ifBlank { m.groupValues[3] }.ifBlank { m.groupValues[4] }
        val payee = cleanParty(m.groupValues.getOrNull(5).orEmpty())
        val person = payee != null && looksPerson(payee)
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[1]),
            last4 = last4Digits.takeLast(4),
            merchant = when {
                person -> null
                !payee.isNullOrBlank() -> payee
                else -> "INB transfer"
            },
            counterparty = if (person) payee else null,
            mode = TxnMode.NETBANKING,
            // Paying a business (insurer, telco, tax department) is spending. Card bills, people and own
            // accounts move money between pockets.
            transfer = payee.isNullOrBlank() || person ||
                SmsRules.regex("(?i)\\bcard\\b|sbicard|\\bself\\b|within\\s+sbi").matchesPart(payee),
        )
    }

    private fun parseNeftRtgs(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = NEFT_RTGS_DONE.findPart(body) ?: return null
        val rail = m.groupValues[1].uppercase()
        val payee = cleanParty(m.groupValues[2]) ?: return null
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[3]),
            last4 = last4(body),
            counterparty = payee,
            mode = TxnMode.NEFT_IMPS,
            transfer = true,
        )?.copy(referenceId = TID.findPart(body)?.groupValues?.get(1) ?: rail)
    }

    private fun parseUpiFund(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = UPI_FUND_TRF.findPart(body) ?: return null
        val dest = m.groupValues[1]
        val last4Dest = if (dest.length >= 4) dest.takeLast(4) else null
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[2]),
            last4 = last4(body) ?: last4Dest,
            merchant = "UPI transfer",
            mode = TxnMode.UPI,
            transfer = true,
        )?.copy(referenceId = TID.findPart(body)?.groupValues?.get(1))
    }

    private fun parseSbiCardPayment(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = SBI_CARD_PAYMENT.findPart(body) ?: return null
        return txn(
            sms, institution ?: "SBI Card", Direction.CREDIT, Money.parse(m.groupValues[1]),
            last4 = LAST4_ENDING.findPart(body)?.groupValues?.get(1),
            merchant = "Credit card payment",
            accountType = AccountType.CREDIT_CARD,
            transfer = true,
        )
    }

    private fun parseLoanDisbursed(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        LOAN_DISBURSED_TO_AC.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.CREDIT, Money.parse(m.groupValues[1]),
                last4 = maskLast4(m.groupValues[3]),
                merchant = "Loan disbursement",
                accountType = AccountType.BANK,
                transfer = true,
            )
        }
        val m = LOAN_DISBURSED.findPart(body) ?: return null
        if (SmsRules.regex("(?i)credit\\s+to\\s+a/?c").matchesPart(body)) return null
        return txn(
            sms, institution, Direction.CREDIT, Money.parse(m.groupValues[1]),
            last4 = maskLast4(m.groupValues[2]),
            merchant = "Loan disbursement",
            accountType = AccountType.LOAN,
            transfer = true,
        )
    }

    private fun parseHold(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = HOLD_CREATED.findPart(body) ?: return null
        return info(
            sms, institution, InfoKind.NONE,
            amount = Money.parse(m.groupValues[1]),
            last4 = maskLast4(m.groupValues[2]),
            merchant = "Deposit hold",
            accountType = AccountType.BANK,
        )
    }

    private fun parseInterest(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = INTEREST_EARNED.findPart(body) ?: return null
        return txn(
            sms, institution, Direction.CREDIT, Money.parse(m.groupValues[1]),
            last4 = last4(body),
            merchant = "Interest",
            accountType = if (SmsRules.regex("(?i)wallet").matchesPart(body)) AccountType.WALLET else AccountType.BANK,
        )
    }

    private fun parseFastag(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = FASTAG_RECHARGE.findPart(body) ?: return null
        return txn(
            sms, institution ?: "FASTag", Direction.CREDIT, Money.parse(m.groupValues[1]),
            merchant = "FASTag",
            accountType = AccountType.WALLET,
            mode = TxnMode.WALLET,
        )
    }

    private fun parsePinDeclined(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = CARD_PIN_DECLINED.findPart(body) ?: return null
        return info(
            sms, institution ?: "SBI Card", InfoKind.DECLINED,
            amount = Money.parse(m.groupValues[1]),
            last4 = m.groupValues[3],
            merchant = cleanParty(m.groupValues[2]),
            accountType = AccountType.CREDIT_CARD,
        )
    }

    private fun parseYonoAcDebit(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = YONO_AC_DEBIT.findPart(body) ?: return null
        val payee = YONO_TRANSFER_TO.findPart(body)?.groupValues?.get(1)?.let(::honorificParty)
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[2]),
            last4 = maskLast4(m.groupValues[1]),
            merchant = payee?.takeUnless { it.person }?.name,
            counterparty = payee?.takeIf { it.person }?.name,
            mode = if (payee != null) TxnMode.NEFT_IMPS else TxnMode.OTHER,
        )
    }

    private fun parseCbsMovement(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        CBS_DEBIT.findPart(body)?.let { m ->
            val party = honorificParty(m.groupValues[3])
            return txn(
                sms, institution, Direction.DEBIT, Money.parse(m.groupValues[2]),
                last4 = maskLast4(m.groupValues[1]),
                merchant = if (party.person) null else party.name,
                counterparty = if (party.person) party.name else null,
                transfer = true,
            )
        }
        CBS_CREDIT.findPart(body)?.let { m ->
            val party = honorificParty(m.groupValues[3])
            return txn(
                sms, institution, Direction.CREDIT, Money.parse(m.groupValues[2]),
                last4 = maskLast4(m.groupValues[1]),
                merchant = if (party.person) null else party.name,
                counterparty = if (party.person) party.name else null,
                transfer = true,
            )
        }
        return null
    }

    private fun parseTdClosure(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = TD_CLOSURE.findPart(body) ?: return null
        return txn(
            sms, institution, Direction.CREDIT, Money.parse(m.groupValues[2]),
            last4 = maskLast4(m.groupValues[1]),
            merchant = "TD closure",
            transfer = true,
        )
    }

    private fun parseTaxRefund(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = TAX_REFUND.findPart(body) ?: return null
        // "has credit for PENSION FOR NOV 2026 / SALARY FOR MAY, 2024 / ITDTAX REFUND …": money paid to the
        // holder by an employer, pension office or the tax department — income, never a self-transfer.
        val label = m.groupValues[2]
            .replacePart(SmsRules.regex("(?i)\\s+for\\s+[a-z]+,?\\s*\\d{4}\\s*$"), "")
        return txn(
            sms, institution, Direction.CREDIT, Money.parse(m.groupValues[3]),
            last4 = maskLast4(m.groupValues[1]),
            merchant = cleanParty(label) ?: "Tax refund",
            refund = SmsRules.regex("(?i)\\brefund\\b").matchesPart(label),
        )
    }

    private fun parseCbsNarration(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = CBS_NARRATION.findPart(body) ?: return null
        val direction = if (m.groupValues[2].equals("credited", ignoreCase = true)) Direction.CREDIT else Direction.DEBIT
        val narration = cleanParty(m.groupValues[4]) ?: return null
        val refund = SmsRules.regex("(?i)reverse|reversal|refund").matchesPart(narration)
        return txn(
            sms, institution, direction, Money.parse(m.groupValues[3]),
            last4 = maskLast4(m.groupValues[1]),
            merchant = narration,
            transfer = true,
            refund = refund && direction == Direction.CREDIT,
        )
    }

    private fun parseHdfcMfBrokerage(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = HDFC_MF_BROKERAGE.findPart(body) ?: return null
        // The fund house only says it remitted the money; the bank's credit SMS is the transaction.
        // Counting this too doubled the income.
        return info(sms, institution ?: "HDFC MF", InfoKind.NONE, amount = Money.parse(m.groupValues[1]))
    }

    /** Plain "credited to / debited from A/c" movements. Own transfers are paired later by the projector, not assumed here. */
    private fun parseGenericBankMovement(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        GENERIC_AC_CREDIT.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.CREDIT, Money.parse(m.groupValues[2]),
                last4 = maskLast4(m.groupValues[1]),
            )
        }
        GENERIC_AMT_CREDIT.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.CREDIT, Money.parse(m.groupValues[1]),
                last4 = maskLast4(m.groupValues[2]),
            )
        }
        GENERIC_AMT_DEBIT.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.DEBIT, Money.parse(m.groupValues[1]),
                last4 = maskLast4(m.groupValues[2]),
            )
        }
        GENERIC_AC_CREDIT_IS.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.CREDIT, Money.parse(m.groupValues[2]),
                last4 = maskLast4(m.groupValues[1]),
            )
        }
        GENERIC_AC_DEBIT_IS.findPart(body)?.let { m ->
            return txn(
                sms, institution, Direction.DEBIT, Money.parse(m.groupValues[2]),
                last4 = maskLast4(m.groupValues[1]),
                accountType = AccountType.BANK,
            )
        }
        // Biller confirmations ("Payment of Rs 499 received for your Airtel …") are not new transactions: the
        // bank's own debit SMS already is. Counting both would double the spend.
        return null
    }

    private fun parseRazorpayPos(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = RAZORPAY_POS.findPart(body) ?: return null
        val merchant = SmsRules.regex("(?i)/\\s+([A-Za-z][A-Za-z0-9 &.'-]{1,40})\\s+inr").findPart(body)?.groupValues?.get(1)?.trim()
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[1]),
            last4 = m.groupValues[2],
            merchant = merchant,
            accountType = AccountType.CREDIT_CARD,
            mode = TxnMode.CARD,
        )
    }

    private fun parseChequeClearing(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val m = CHEQUE_CLEARING.findPart(body) ?: return null
        return txn(
            sms, institution, Direction.DEBIT, Money.parse(m.groupValues[1]),
            last4 = maskLast4(m.groupValues[2]),
            merchant = "Cheque clearing",
            mode = TxnMode.OTHER,
            transfer = true,
        )
    }

    private fun institutionFor(key: String, body: String): String? = when {
        SmsRules.regex("(?i)sbi\\s+credit\\s+card|sbi\\s+card").matchesPart(body) -> "SBI Card"
        SmsRules.regex("(?i)airtel\\s+payments\\s+bank").matchesPart(body) -> "Airtel Payments Bank"
        key in setOf("CBSSBI", "SBIINB", "SBGMBS", "SBIBNK", "SBIPSG", "SBIUPI", "ATMSBI", "SBIRWZ", "SBYONO") -> "SBI"
        key == "SBICRD" -> "SBI Card"
        key == "AIRBNK" -> "Airtel Payments Bank"
        else -> ParseHelpers.institutionForBody(body, key)
    }

    private fun last4(body: String): String? =
        ParseHelpers.last4(body, cardFirst = false)
            ?: LAST4_AC.findPart(body)?.groupValues?.get(1)?.let(::maskLast4)
            ?: LAST4_ENDING.findPart(body)?.groupValues?.get(1)
            ?: LAST4_X.findPart(body)?.groupValues?.get(1)?.let(::maskLast4)

    private fun maskLast4(digits: String): String = digits.takeLast(4)

    private data class Party(val name: String?, val person: Boolean)

    private fun honorificParty(raw: String): Party {
        val stripped = raw.trim().replacePart(SmsRules.regex("(?i)^(mr\\.?|mrs\\.?|ms\\.?|smt\\.?|shri)\\s+"), "")
        val name = cleanParty(stripped)
        val person = SmsRules.regex("(?i)^(mr\\.?|mrs\\.?|ms\\.?|smt\\.?|shri)\\s+").matchesPart(raw) ||
            (name != null && looksPerson(name))
        return Party(name, person)
    }

    private fun looksPerson(name: String): Boolean {
        val words = name.split(SmsRules.regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size !in 2..4) return false
        val business = SmsRules.regex(
            "(?i)card|vodafone|idea|securities|insurance|fund|corp|company|limited|" +
                "\\bpvt\\b|\\bltd\\b|bank|telecom|mobile|housing|mart|online|booking|" +
                "tax|board|digit|life|hospital|energy|power|gas",
        )
        return !business.matchesPart(name)
    }

    private fun cleanParty(raw: String): String? {
        var s = raw.trim().replacePart(SmsRules.regex("\\s+"), " ").trimEnd('.', ',', '-', ' ')
        s = s.replacePart(SmsRules.regex("(?i)\\s+ref[#\\s].*"), "")
        s = s.replacePart(SmsRules.regex("\\.{2,}$"), "").trim()
        if (s.length < 2) return null
        if (s.equals("NA", ignoreCase = true)) return null
        return s.split(' ').joinToString(" ") { w ->
            if (w.any { it.isLowerCase() }) w
            else w.lowercase().replaceFirstChar { it.titlecase() }
        }
    }
}
