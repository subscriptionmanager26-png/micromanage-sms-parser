package com.hisaab.quiet.parse

data class SmsMessage(
    val id: Long,
    val sender: String,
    val body: String,
    val timestamp: Long,
)

enum class SmsKind { IGNORE, FINANCIAL }

object InfoKind {
    const val NONE = "NONE"
    const val DUE_REMINDER = "DUE_REMINDER"
    const val STATEMENT = "STATEMENT"
    const val MANDATE = "MANDATE"
    const val BALANCE = "BALANCE"
    const val DECLINED = "DECLINED"
}

data class ParsedSms(
    val smsId: Long,
    val timestamp: Long,
    val isTransaction: Boolean,
    val direction: String? = null,
    val amountPaise: Long? = null,
    val mode: String? = null,
    val institution: String? = null,
    val accountType: String? = null,
    val last4: String? = null,
    val merchantRaw: String? = null,
    val counterpartyName: String? = null,
    val counterpartyVpa: String? = null,
    val balancePaise: Long? = null,
    val referenceId: String? = null,
    val isTransfer: Boolean = false,
    val isRefund: Boolean = false,
    val category: String? = null,
    val infoKind: String = InfoKind.NONE,
    val dueAmountPaise: Long? = null,
    val minDuePaise: Long? = null,
    val dueDate: Long? = null,
    val mandateMerchant: String? = null,
    val mandateCadence: String? = null,
    val templateId: Long? = null,
    val source: String = "BUILTIN",
    val foreignCurrency: String? = null,
    val foreignAmountMinor: Long? = null,
)

object Direction {
    const val DEBIT = "DEBIT"
    const val CREDIT = "CREDIT"
}

object TxnMode {
    const val UPI = "UPI"
    const val CARD = "CARD"
    const val NETBANKING = "NETBANKING"
    const val NEFT_IMPS = "NEFT_IMPS"
    const val ATM = "ATM"
    const val AUTOPAY = "AUTOPAY"
    const val EMI = "EMI"
    const val WALLET = "WALLET"
    const val CASH = "CASH"
    const val OTHER = "OTHER"
}

object AccountType {
    const val BANK = "BANK"
    const val CREDIT_CARD = "CREDIT_CARD"
    const val WALLET = "WALLET"
    const val LOAN = "LOAN"
}

object Cadence {
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"
    const val QUARTERLY = "QUARTERLY"
    const val YEARLY = "YEARLY"
}

object SmsClassifier {
    fun classify(sender: String, body: String): SmsKind = Classifier.classify(sender, body)
    fun senderKey(sender: String): String = Classifier.senderKey(sender)
}

object BuiltInParsers {
    fun parse(sms: SmsMessage): ParsedSms? {
        ExactFormats.parse(sms)?.let { return it }
        val builtin = BuiltInParseEngine.parse(sms)?.let { ParseHelpers.tidyParties(it, sms.body) }
        val extra = FormatParseEngine.parse(sms)?.let { ParseHelpers.tidyParties(it, sms.body) }
        val senderInst = ParseHelpers.institutionFromSender(sms.sender)
        fun withSenderAndLast4(parsed: ParsedSms): ParsedSms {
            var out = parsed
            if (out.institution == null && senderInst != null) {
                out = out.copy(institution = senderInst)
            }
            if (out.last4 == null) {
                ParseHelpers.last4(sms.body)?.let { out = out.copy(last4 = it) }
            }
            // The format engine names the parties and leaves the balance out.
            if (out.isTransaction && out.balancePaise == null && out.accountType == AccountType.BANK) {
                ParseHelpers.balancePaise(sms.body)?.let { out = out.copy(balancePaise = it) }
            }
            out.last4?.let { l4 ->
                val norm = l4.replace('*', 'X')
                if (norm != l4) out = out.copy(last4 = norm)
            }
            return out
        }
        return when {
            extra == null -> builtin?.let(::withSenderAndLast4)
            builtin == null -> withSenderAndLast4(extra)
            extra.isTransaction && !builtin.isTransaction ->
                withSenderAndLast4(FormatParseEngine.enrich(extra, builtin))
            else -> withSenderAndLast4(FormatParseEngine.enrich(builtin, extra))
        }
    }
}
