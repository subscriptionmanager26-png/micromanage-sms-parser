package com.hisaab.quiet.sms

import com.hisaab.quiet.parse.findPart
import com.hisaab.quiet.parse.matchesPart
import com.hisaab.quiet.parse.SmsRules

import com.hisaab.quiet.parse.ParseHelpers
import com.hisaab.quiet.parse.SmsMessage

/** Non-txn SMS that affects money, access, or service continuity — should surface to the user. */
data class OperationalAlert(
    val title: String,
    val detail: String,
)

object OperationalAlerts {
    private val serviceStop = Regex(
        "(?i)(?:will\\s+not\\s+be\\s+delivered|delivery\\s+will\\s+be\\s+stopped|" +
            "order\\s+fail|services?\\s+(?:will\\s+)?(?:be\\s+)?(?:stopped|suspended)|" +
            "insufficient\\s+balance.*(?:top-?up|restore)|wallet\\s+balance\\s+is\\s+low)",
    )
    private val autopayDebit = Regex(
        "(?i)autopay\\s+alert|will\\s+be\\s+deducted\\s+from\\s+your\\s+a/?c|" +
            "will\\s+be\\s+debited\\s+from\\s+(?:axis|hdfc|sbi|kotak|icici)",
    )
    private val cardBlocked = Regex(
        "(?i)card\\s+(?:has\\s+been\\s+)?(?:blocked|disabled|deactivated)(?!.*unblocked)",
    )
    private val reKyc = Regex("(?i)(?:re-?kyc|kyc\\s+has\\s+expired|kyc\\s+pending)")
    private val feeLevied = Regex(
        "(?i)^(?:consolidated\\s+charges|service\\s+charges\\s+for\\s+a/c)|" +
            "(?i)charges\\s+of\\s+rs[^.\\n]{0,60}(?:levied|debited)",
    )

    fun infer(sms: SmsMessage): OperationalAlert? {
        val body = sms.body.trim()
        if (body.isBlank()) return null

        when {
            ParseHelpers.isConsolidatedBankCharges(body) || feeLevied.matchesPart(body) -> {
                val amt = SmsRules.regex("(?i)rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)").findPart(body)?.groupValues?.get(1)
                return OperationalAlert(
                    title = "Bank charges",
                    detail = amt?.let { "₹$it · see SMS" } ?: body.lineSequence().first().take(72),
                )
            }
            ParseHelpers.isUpiSmsAlertPolicyNotice(body) -> {
                return OperationalAlert(
                    title = "UPI SMS alert change",
                    detail = body.lineSequence().first().take(80),
                )
            }
            ParseHelpers.isBankTransferLimitNotice(body) -> {
                return OperationalAlert(
                    title = "Transfer limit updated",
                    detail = body.lineSequence().first().take(80),
                )
            }
            ParseHelpers.isCreditLimitChangeNotice(body) &&
                SmsRules.regex("(?i)decreased|reduced|revised\\s+to\\s+inr").matchesPart(body) -> {
                return OperationalAlert(
                    title = "Credit limit changed",
                    detail = body.lineSequence().first().take(80),
                )
            }
            ParseHelpers.isFdMaturityNotice(body) -> {
                return OperationalAlert(
                    title = "FD maturing",
                    detail = body.lineSequence().first().take(80),
                )
            }
            ParseHelpers.isMandateCancelled(body) -> {
                return OperationalAlert(
                    title = "Autopay cancelled",
                    detail = body.lineSequence().first().take(80),
                )
            }
            autopayDebit.matchesPart(body) &&
                SmsRules.regex("(?i)total\\s+(?:amt|amount)|rs\\.?\\s*[\\d,]+").matchesPart(body) -> {
                val amt = SmsRules.regex("(?i)rs\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)").findPart(body)?.groupValues?.get(1)
                val whenLine = SmsRules.regex("(?i)on\\s+(\\d{1,2}[/\\-]\\w+[/\\-]\\d{2,4})").findPart(body)?.groupValues?.get(1)
                return OperationalAlert(
                    title = "AutoPay scheduled",
                    detail = listOfNotNull(amt?.let { "₹$it" }, whenLine?.let { "on $it" }).joinToString(" · ")
                        .ifBlank { body.lineSequence().first().take(72) },
                )
            }
            serviceStop.matchesPart(body) -> {
                return OperationalAlert(
                    title = "Service at risk",
                    detail = body.lineSequence().first().take(96),
                )
            }
            cardBlocked.matchesPart(body) -> {
                return OperationalAlert(
                    title = "Card blocked",
                    detail = body.lineSequence().first().take(80),
                )
            }
            reKyc.matchesPart(body) && !SmsRules.regex("(?i)\\botp\\b").matchesPart(body) -> {
                return OperationalAlert(
                    title = "KYC action needed",
                    detail = body.lineSequence().first().take(80),
                )
            }
        }
        return null
    }
}