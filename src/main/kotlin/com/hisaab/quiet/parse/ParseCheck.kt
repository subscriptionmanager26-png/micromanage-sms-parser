package com.hisaab.quiet.parse

/**
 * The parser checking its own reading of a message, so misreadings show up without anyone reading the SMS.
 * Each flag is a reason to look, not proof: a message can be flagged and still be right.
 * Flags travel with shared messages (only when the user turned on Share to improve) and as counts per bank.
 */
object ParseCheck {
    /** Bump when the checks change: messages already shared are looked at again, and the flagged ones sent with their flags. */
    const val VERSION = 1

    /** The amount read is the card or account's last digits ("Card no. XX4321 / INR 384" read as ₹4,321). */
    const val AMOUNT_IS_ACCOUNT = "amount_is_account"
    /**
     * The balance moved by another amount the message itself prints: the wrong number was taken as the amount.
     * (A balance that moved by an amount the message doesn't print is a message the bank never sent, not a misreading.)
     */
    const val WRONG_AMOUNT = "wrong_amount"
    /** Reads like money moving, but nothing was taken from it. */
    const val SKIPPED_MONEY = "skipped_money"
    /** The message names an account or card ("XX1234") and the reading has none. */
    const val NO_ACCOUNT = "no_account"
    /** Read as money in when it went out, or the other way round: by its wording, or by which way the balance moved. */
    const val WRONG_WAY = "wrong_way"
    /** A bill or statement that mentions a due day, read without one. */
    const val BILL_NO_DATE = "bill_no_date"

    /** Where an account's balance last stood. */
    data class Balance(val paise: Long, val atMs: Long)

    private val masked = Regex("""(?i)(?:[x*]{2,}|\.{3}|ending(?:\s+with)?\s+|card\s*\(\s*)[x*]*(\d{4})(?!\d)""")
    private val moneyWord = Regex("""(?i)\b(?:debited|credited|spent|withdrawn|deducted|received\s+rs|paid\s+rs)\b""")
    private val currencyAmount = Regex("""(?i)(?:\brs\.?|\binr\b|₹)\s*\d""")
    private val notMoney = Regex(
        """(?i)\b(?:will\s+be\s+(?:debited|credited)|is\s+due|due\s+on|request(?:ed)?\s+(?:for|of)|failed|declined|unsuccessful|""" +
            """not\s+successful|could\s+not|reversed\s+back|cashback\s+of|win|offer|loan\s+(?:of|up\s+to)|pre-?approved|eligible|""" +
            """beneficiary|membership\s+year|in\s+\d+\s+months)\b""",
    )
    private val credited = Regex("""(?i)\b(?:credited|deposited|has\s+credit\s+for)\b""")
    private val debited = Regex("""(?i)\b(?:debited|spent|withdrawn|deducted)\b""")
    private val printed = Regex("""(?i)(?:\brs\.?|\binr\b|₹)\s*([\d,]+(?:\.\d{1,2})?)""")
    private fun amounts(body: String): List<Long> = printed.findAll(body).mapNotNull { Money.parse("Rs " + it.groupValues[1]) }.toList()
    private val dueWords = Regex("""(?i)\b(?:due\s+(?:on|by|date|for\s+renewal)|pay\s+by)\b""")
    private val noDue = Regex("""(?i)\b(?:due\s+by|pay\s+by)\s*:?\s*nil\b""")

    /**
     * Flags for one message's reading. [kind] is the classifier's verdict; [parsed] what the parser took from it.
     * [before] is the last balance seen on the same account, from the message before this one.
     */
    fun flags(body: String, kind: SmsKind, parsed: ParsedSms?, before: Balance?): List<String> {
        val out = ArrayList<String>(2)
        val endings = masked.findAll(body).map { it.groupValues[1] }.toSet()
        if (parsed == null || !parsed.isTransaction) {
            if (kind != SmsKind.IGNORE && parsed?.infoKind.let { it == null || it == InfoKind.NONE } &&
                moneyWord.containsMatchIn(body) && currencyAmount.containsMatchIn(body) && endings.isNotEmpty() &&
                !notMoney.containsMatchIn(body)
            ) out += SKIPPED_MONEY
            if (parsed != null && parsed.dueDate == null && parsed.infoKind in setOf(InfoKind.DUE_REMINDER, InfoKind.STATEMENT) &&
                dueWords.containsMatchIn(body) && !noDue.containsMatchIn(body)
            ) out += BILL_NO_DATE
            return out
        }
        val amount = parsed.amountPaise
        if (amount != null && amount % 100 == 0L && (amount / 100).toString() in endings) out += AMOUNT_IS_ACCOUNT
        if (parsed.last4 == null && endings.isNotEmpty()) out += NO_ACCOUNT
        val saysCredit = credited.containsMatchIn(body)
        val saysDebit = debited.containsMatchIn(body)
        if (saysCredit != saysDebit) {
            val said = if (saysCredit) Direction.CREDIT else Direction.DEBIT
            if (parsed.direction != null && parsed.direction != said) out += WRONG_WAY
        }
        val bal = parsed.balancePaise
        if (before != null && bal != null && amount != null && parsed.direction != null && parsed.accountType == AccountType.BANK &&
            saysCredit == saysDebit
        ) {
            // Only when the wording doesn't settle the direction: a bank's late second message moves the balance out of order.
            val moved = bal - before.paise
            val read = if (parsed.direction == Direction.CREDIT) amount else -amount
            // A rupee either way: some banks round the balance they print.
            fun near(a: Long, b: Long) = kotlin.math.abs(a - b) <= 100
            when {
                moved == 0L || near(moved, read) -> Unit
                near(moved, -read) -> out += WRONG_WAY
                amounts(body).any { near(it, kotlin.math.abs(moved)) } -> out += WRONG_AMOUNT
            }
        }
        return out
    }

    /** The bank account a transaction belongs to, or null when the message doesn't say which. */
    fun account(parsed: ParsedSms?): String? {
        if (parsed == null || !parsed.isTransaction || parsed.accountType != AccountType.BANK) return null
        val last4 = parsed.last4?.takeIf { it.length == 4 && it.all(Char::isDigit) } ?: return null
        return "${parsed.institution.orEmpty().lowercase()}|$last4"
    }

    /**
     * Where the account stands after [parsed]. A movement that doesn't print a balance leaves it unknown, so the next
     * balance isn't checked against one from before that movement (some banks send a second, later message for it).
     */
    fun after(parsed: ParsedSms, atMs: Long): Balance? = parsed.balancePaise?.let { Balance(it, atMs) }

    /**
     * Flags for each message in [messages], read in the order they arrived. [balances] carries each account's last
     * balance from one batch to the next and is updated. [read] is how the app classifies and parses a message.
     */
    fun all(
        messages: List<SmsMessage>,
        balances: MutableMap<String, Balance>,
        read: (SmsMessage) -> Pair<SmsKind, ParsedSms?>,
    ): Map<Long, List<String>> {
        val out = HashMap<Long, List<String>>()
        for (m in messages.sortedWith(compareBy({ it.timestamp }, { it.id }))) {
            val (kind, parsed) = read(m)
            val acct = account(parsed)
            val flags = flags(m.body, kind, parsed, acct?.let { balances[it] })
            if (acct != null) after(parsed!!, m.timestamp)?.let { balances[acct] = it } ?: balances.remove(acct)
            if (flags.isNotEmpty()) out[m.id] = flags
        }
        return out
    }
}
