package com.hisaab.quiet.parse

import com.hisaab.quiet.parse.AccountType
import com.hisaab.quiet.parse.Categories
import com.hisaab.quiet.parse.Direction
import com.hisaab.quiet.parse.TxnMode
import com.hisaab.quiet.parse.Money
import com.hisaab.quiet.parse.SmsMessage
import com.hisaab.quiet.parse.InfoKind
import com.hisaab.quiet.parse.ParsedSms
import com.hisaab.quiet.parse.SmsClassifier

object BuiltInParseEngine {
    private val DECLINED = TxnLexicon.DECLINED
    private val REFUND = Regex("(?i)\\b(refund(?:ed)?|reversed|reversal|credit\\s+back)\\b")
    private val CARD_PAYMENT_RECEIVED = Regex(
        "(?i)(payment\\s+of\\s+(?:rs\\.?|inr).*received\\s+towards|" +
            "payment\\s+received|bill\\s+payment|credit\\s+card\\s+payment|cc\\s+payment\\s+received|" +
            "(?:online\\s+)?payment\\s+of\\s+(?:rs\\.?|inr).*credited\\s+to\\s+your\\s+(?:credit\\s+)?card|" +
            "credited\\s+to\\s+your\\s+(?:credit\\s+)?card\\s+ending|" +
            "dear\\s+cardmember,\\s+payment\\s+of\\s+(?:rs\\.?|inr).*received\\s+towards\\s+your\\s+credit\\s+card)",
    )
    private val BALANCE_ONLY = Regex(
        "(?is)^(?!.*\\b(debited|credited|spent|withdrawn|sent|deducted)\\b).*" +
            "(?:avail\\.?\\s*bal|avl\\.?\\s*bal|avbl\\.?\\s*bal|available\\s*bal|balance\\s+is\\s+(?:rs\\.?|inr)|" +
            "has\\s+(?:a\\s+)?balance\\s+of\\s+(?:rs\\.?|inr)|(?<!min\\s)(?<!low\\s)\\bbal(?:ance)?\\s+(?:in|for)\\s+(?:your\\s+)?(?:a/c|account|[a-z]+\\s+bank)|\\bbal\\s*:\\s*(?:rs\\.?|inr))",
    )

    /** Wallet top-up / balance notes ("wallet recharge … current balance is Rs X") are not bank balances. */
    private fun WALLET_WITHOUT_ACCOUNT(body: String): Boolean =
        SmsRules.contains("(?i)\\bwallet\\b", body) &&
            !SmsRules.contains("(?i)\\b(?:a/c|acct|account)\\b", body)

    fun parse(sms: SmsMessage): ParsedSms? {
        val body = sms.body
        val key = SmsClassifier.senderKey(sms.sender)
        val institution = ParseHelpers.institutionForBody(body, key)
        if (ParseHelpers.isPersonalLoanMarketing(body) ||
            ParseHelpers.isMerchantWalletBillNotice(body)
        ) {
            return parseMarketingInfo(sms, body, institution)
        }

        val parsed = parseDeclined(sms, body, institution)
            ?: parsePostedCashbackInfo(sms, body, institution)
            ?: parseSliceCardTxn(sms, body, institution)
            ?: parseHubbleSavings(sms, body, institution)
            ?: parseConsolidatedBankCharges(sms, body, institution)
            ?: parseInfoOnly(sms, body, institution)
            ?: parseCardExcessToBank(sms, body, institution)
            ?: parseRefund(sms, body, institution)
            ?: parseMandateCancelled(sms, body, institution)
            ?: parseMandateSetup(sms, body, institution)
            ?: parseUpcomingOrReminder(sms, body, institution)
            ?: parseStatementOrDue(sms, body, institution)
            ?: parseMandateRegistration(sms, body, institution)
            ?: parseNonBankConfirmations(sms, body, institution)
            ?: parseCardPaymentReceived(sms, body, institution)
            ?: parseCardBillAutopay(sms, body, institution)
            ?: parseMandateExecuted(sms, body, institution)
            ?: if (BALANCE_ONLY.matchesPart(body) && ParseHelpers.detectDirection(body) == null &&
                !WALLET_WITHOUT_ACCOUNT(body)
            ) {
                parseBalance(sms, body, institution)
            } else {
                null
            }
            ?: if (ParseHelpers.isMutualFundConfirmation(body) || ParseHelpers.isNonBankWalletCredit(body)) {
                parseNonBankConfirmations(sms, body, institution)
            } else {
                null
            }
            ?: parseTransaction(sms, body, institution)
        return parsed?.let {
            ParseHelpers.attachForeign(
                body,
                ParseHelpers.finalizeBillParse(body, sms.timestamp, it),
            )
        }
    }

    private fun base(sms: SmsMessage, institution: String?) = ParsedSms(
        smsId = sms.id,
        timestamp = sms.timestamp,
        isTransaction = true,
        institution = institution,
    )

    private fun parseSliceCardTxn(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isSliceCardTxnSuccess(body)) return null
        val sliceAmt = SmsRules.regex("(?i)transaction of rs\\.?\\s*([\\d,]+(?:\\.\\d+)?)")
            .findPart(body)?.groupValues?.get(1)?.replace(",", "")
        val amount = sliceAmt?.toDoubleOrNull()?.let { (it * 100).toLong() } ?: return null
        return base(sms, institution).copy(
            direction = Direction.DEBIT,
            amountPaise = amount,
            accountType = AccountType.CREDIT_CARD,
            merchantRaw = ParseHelpers.extractMerchant(body) ?: "slice",
        )
    }

    private fun parsePostedCashbackInfo(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isPostedCardCashbackInfo(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.NONE,
            amountPaise = amount,
            accountType = ParseHelpers.accountType(body, cardFirst = true),
            last4 = ParseHelpers.last4(body, cardFirst = true),
        )
    }

    private fun parseConsolidatedBankCharges(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isConsolidatedBankCharges(body)) return null
        val totalAmt = SmsRules.regex("(?i)\\bTotal:\\s*(?:Rs\\.?|INR)\\s*([\\d,]+(?:\\.\\d{1,2})?)")
            .findPart(body)?.groupValues?.get(1)
        val amount = totalAmt?.let { Money.parse(it) }
            ?: ParseHelpers.primaryTxnAmount(body, Direction.DEBIT)
            ?: return null
        return base(sms, institution).copy(
            direction = Direction.DEBIT,
            amountPaise = amount,
            merchantRaw = "Bank charges",
            category = Categories.OTHER,
            accountType = AccountType.BANK,
            last4 = ParseHelpers.last4(body, cardFirst = false),
        )
    }

    private fun parseHubbleSavings(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val merchant = ParseHelpers.hubbleSavingsPlanName(body)
        return when {
            ParseHelpers.isHubbleSavingsDeposit(body) -> {
                val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
                base(sms, institution).copy(
                    direction = Direction.CREDIT,
                    amountPaise = amount,
                    merchantRaw = merchant ?: "Hubble savings",
                    accountType = AccountType.WALLET,
                )
            }
            ParseHelpers.isHubbleSavingsDepositFailed(body) -> {
                val amount = ParseHelpers.primaryTxnAmount(body, null) ?: return null
                base(sms, institution).copy(
                    isTransaction = false,
                    infoKind = InfoKind.DECLINED,
                    amountPaise = amount,
                    merchantRaw = merchant,
                    accountType = AccountType.WALLET,
                )
            }
            else -> null
        }
    }

    private fun parseDeclined(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (ParseHelpers.isHubbleSavingsDepositFailed(body)) return null
        if (!DECLINED.matchesPart(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, null)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.DECLINED,
            amountPaise = amount,
            mode = ParseHelpers.detectMode(body),
            accountType = ParseHelpers.accountType(body),
            last4 = ParseHelpers.last4(body),
            referenceId = ParseHelpers.referenceId(body),
        )
    }

    private fun parseMarketingInfo(sms: SmsMessage, body: String, institution: String?): ParsedSms =
        base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.NONE,
            amountPaise = null,
            merchantRaw = ParseHelpers.walletCreditMerchantLabel(body),
            accountType = if (ParseHelpers.isMerchantWalletBillNotice(body)) AccountType.WALLET else null,
        )

    private fun parseInfoOnly(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val kind = when {
            ParseHelpers.isMerchantWalletBillNotice(body) -> InfoKind.NONE
            ParseHelpers.isMerchantRefundNotice(body) -> InfoKind.NONE
            ParseHelpers.isBillerPaymentReceipt(body) -> InfoKind.NONE
            ParseHelpers.isSubscriptionBillInfo(body) -> InfoKind.NONE
            ParseHelpers.isCdslShareDebitInfo(body) -> InfoKind.NONE
            ParseHelpers.isBankRefundInitiated(body) -> InfoKind.NONE
            ParseHelpers.isEpfPassbookStatement(body) -> InfoKind.NONE
            ParseHelpers.isPersonalLoanMarketing(body) -> InfoKind.NONE
            ParseHelpers.isCreditLimitChangeNotice(body) -> InfoKind.NONE
            ParseHelpers.isFdMaturityNotice(body) -> InfoKind.NONE
            ParseHelpers.isPostedCardCashbackInfo(body) -> InfoKind.NONE
            ParseHelpers.isPaytmUtilityBillReady(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isGoogleAuthVerificationCancel(body) -> InfoKind.DECLINED
            ParseHelpers.isCardAuthorizationRequest(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isBankTransferLimitNotice(body) -> InfoKind.NONE
            ParseHelpers.isUpiSmsAlertPolicyNotice(body) -> InfoKind.NONE
            ParseHelpers.isPaymentProcessingNotice(body) -> InfoKind.NONE
            ParseHelpers.isTravelBookingAck(body) -> InfoKind.NONE
            ParseHelpers.isPaymentInitiatedNotice(body) -> InfoKind.NONE
            ParseHelpers.isCardCreditBalanceNotice(body) -> InfoKind.BALANCE
            ParseHelpers.isCardSuspiciousTxnBlocked(body) -> InfoKind.DECLINED
            ParseHelpers.isUpiMandateCollectRequest(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isAutopayMandateCreated(body) -> InfoKind.MANDATE
            ParseHelpers.isSmsChargePolicyNotice(body) -> InfoKind.NONE
            ParseHelpers.isIndigoPaymentInitiated(body) -> InfoKind.NONE
            ParseHelpers.isHubbleDepositReminder(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isHubbleWithdrawalRefundInitiated(body) -> InfoKind.NONE
            ParseHelpers.isCredPaymentRequest(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isSliceRepaymentDue(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isGoogleAuthVerificationCancel(body) -> InfoKind.DECLINED
            ParseHelpers.isIpoDebitInstruction(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isIpoApplicationReceived(body) -> InfoKind.DUE_REMINDER
            ParseHelpers.isCars24TestDriveBooking(body) -> InfoKind.NONE
            ParseHelpers.isNobrokerRentPaymentNotice(body) -> InfoKind.NONE
            ParseHelpers.isWalletMarketingCredit(body) -> InfoKind.NONE
            ParseHelpers.isSbmPassiveBankCredit(body) -> InfoKind.NONE
            ParseHelpers.isPayoutNotice(body) -> InfoKind.NONE
            ParseHelpers.isMerchantReceipt(body) -> InfoKind.NONE
            ParseHelpers.isIncorrectCvvDecline(body) -> InfoKind.DECLINED
            SmsRules.contains("(?i)to confirm txn of inr", body) -> InfoKind.DUE_REMINDER
            SmsRules.contains("(?i)we wish to confirm the receipt of your payment for rs", body) -> InfoKind.NONE
            SmsRules.contains("(?i)indiGo: dear flyer, your flight", body) -> InfoKind.NONE
            SmsRules.contains("(?i)we have initiated the payment of inr.*booking id", body) -> InfoKind.NONE
            SmsRules.contains("(?i)auto pay \\(ach mandate\\) success:", body) -> InfoKind.MANDATE
            SmsRules.contains("(?i)hdfc credit card points worth inr.*expired", body) -> InfoKind.NONE
            else -> return null
        }
        val suppressAmount = ParseHelpers.isPersonalLoanMarketing(body) ||
            ParseHelpers.isInsuranceInvestmentPromo(body) ||
            ParseHelpers.isMerchantWalletBillNotice(body)
        val amount = if (suppressAmount) null else ParseHelpers.primaryTxnAmount(body, null)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = kind,
            amountPaise = amount,
            last4 = ParseHelpers.last4(body),
            accountType = ParseHelpers.accountType(body),
        )
    }

    /** A card's extra credit sent back to the bank account: it leaves the card (the account gets its own SMS). */
    private fun parseCardExcessToBank(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isCardExcessToBank(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
        return base(sms, institution).copy(
            direction = Direction.DEBIT,
            amountPaise = amount,
            isTransfer = true,
            mode = TxnMode.OTHER,
            accountType = AccountType.CREDIT_CARD,
            last4 = ParseHelpers.last4(body, cardFirst = true),
            merchantRaw = "Sent to bank account",
        )
    }

    private fun parseRefund(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (ParseHelpers.isBankRefundInitiated(body)) return null
        if (ParseHelpers.isCardCreditBalanceNotice(body)) return null
        if (!REFUND.matchesPart(body) || DECLINED.matchesPart(body)) return null
        if (ParseHelpers.isMerchantRefundNotice(body)) return null
        if (ParseHelpers.isMutualFundConfirmation(body)) return null
        if (SmsRules.contains("(?i)credited to your\\s+[^.\\n]+bank", body) &&
            SmsRules.contains("(?i)reversal of", body) &&
            !SmsRules.contains("(?i)\\btowards\\s+the\\s+reversal\\b", body)
        ) {
            return null
        }
        if (SmsRules.contains("(?i)credit\\s+alert", body)) return null
        if (ParseHelpers.isNonBankWalletCredit(body)) return null
        if (SmsRules.contains("(?i)\\btowards\\s+the\\s+reversal\\b", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.CREDIT,
                amountPaise = amount,
                isRefund = true,
                mode = ParseHelpers.detectMode(body),
                accountType = ParseHelpers.accountType(body),
                last4 = ParseHelpers.last4(body),
                merchantRaw = "Bank reversal",
                balancePaise = ParseHelpers.balancePaise(body),
                referenceId = ParseHelpers.referenceId(body),
            )
        }
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
        val cardCtx = ParseHelpers.isCardPrimaryContext(body) ||
            SmsRules.contains("(?i)\\b(?:CREDIT\\s+Card|Credit\\s+Card)\\b", body)
        return base(sms, institution).copy(
            direction = Direction.CREDIT,
            amountPaise = amount,
            isRefund = true,
            mode = ParseHelpers.detectMode(body),
            accountType = ParseHelpers.accountType(body, cardFirst = cardCtx),
            last4 = ParseHelpers.last4(body, cardFirst = cardCtx),
            merchantRaw = ParseHelpers.extractMerchant(body),
            counterpartyVpa = ParseHelpers.vpa(body),
            balancePaise = ParseHelpers.balancePaise(body),
            referenceId = ParseHelpers.referenceId(body),
        )
    }

    private fun parseUpcomingOrReminder(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isUpcomingOrReminder(body)) return null
        val (stmtTotal, minDue) = ParseHelpers.parseCardBillAmounts(body)
        val amount = stmtTotal
            ?: ParseHelpers.upcomingScheduledDebitAmount(body)
            ?: ParseHelpers.primaryTxnAmount(body, null)
        val isMandate = SmsRules.contains("(?i)^E-Mandate!|mandate", body) ||
            (SmsRules.contains("(?i)will be debited", body) &&
                SmsRules.contains("(?i)\\bbank\\s+card\\b|\\bcredit\\s+card\\b", body))
        val merchant = if (isMandate) ParseHelpers.mandateMerchant(body) else null
        val cardCtx = ParseHelpers.isCardPrimaryContext(body)
        val senderKey = SmsClassifier.senderKey(sms.sender)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = if (isMandate) InfoKind.MANDATE else InfoKind.DUE_REMINDER,
            amountPaise = amount,
            dueAmountPaise = stmtTotal,
            minDuePaise = minDue,
            mandateMerchant = merchant,
            mode = if (isMandate) TxnMode.AUTOPAY else null,
            accountType = ParseHelpers.accountType(body, cardFirst = cardCtx),
            last4 = ParseHelpers.last4(body, cardFirst = cardCtx),
            dueDate = ParseHelpers.parseDueDate(body, sms.timestamp),
            merchantRaw = ParseHelpers.billerMerchantFromBody(body, senderKey)
                ?: merchant,
        )
    }

    private fun parseStatementOrDue(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isStatementOrBillDue(body)) return null
        val (total, minDue) = ParseHelpers.parseCardBillAmounts(body)
        val infoKind = if (SmsRules.contains("(?i)\\bstatement\\b", body)) {
            InfoKind.STATEMENT
        } else {
            InfoKind.DUE_REMINDER
        }
        val cardCtx = ParseHelpers.isCardPrimaryContext(body)
        val amountDueOnly = SmsRules.regex("(?i)^Amount Due\\b").matchesPart(body.trim())
        val senderKey = SmsClassifier.senderKey(sms.sender)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = if (amountDueOnly) InfoKind.DUE_REMINDER else infoKind,
            amountPaise = total,
            dueAmountPaise = total,
            minDuePaise = minDue,
            dueDate = ParseHelpers.parseDueDate(body, sms.timestamp),
            accountType = ParseHelpers.accountType(body, cardFirst = cardCtx),
            last4 = ParseHelpers.last4(body, cardFirst = cardCtx),
            merchantRaw = ParseHelpers.billerMerchantFromBody(body, senderKey)
                ?: ParseHelpers.institutionFromBody(body),
        )
    }

    private fun parseMandateSetup(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isMandateSetup(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, null)
        val cardCtx = ParseHelpers.isCardPrimaryContext(body) ||
            SmsRules.contains("(?i)\\b(?:bank\\s+)?card\\s+no", body)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.MANDATE,
            amountPaise = amount,
            mode = TxnMode.AUTOPAY,
            mandateMerchant = ParseHelpers.mandateMerchant(body),
            accountType = ParseHelpers.accountType(body, cardFirst = cardCtx),
            last4 = ParseHelpers.last4(body, cardFirst = cardCtx),
        )
    }

    private fun parseMandateCancelled(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isMandateCancelled(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, null)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.MANDATE,
            amountPaise = amount,
            mode = TxnMode.AUTOPAY,
            mandateMerchant = ParseHelpers.mandateMerchant(body),
            accountType = AccountType.BANK,
            last4 = ParseHelpers.last4(body, cardFirst = false),
        )
    }

    private fun parseMandateRegistration(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isMandateRegistration(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, null)
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.MANDATE,
            amountPaise = amount,
            mode = TxnMode.AUTOPAY,
            mandateMerchant = ParseHelpers.mandateMerchant(body),
            mandateCadence = ParseHelpers.mandateCadence(body),
            merchantRaw = ParseHelpers.mandateMerchant(body),
            last4 = ParseHelpers.last4(body, cardFirst = false),
        )
    }

    private fun parseNonBankConfirmations(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isMutualFundConfirmation(body) && !ParseHelpers.isNonBankWalletCredit(body)) {
            return null
        }
        var amount = ParseHelpers.walletInfoCreditAmount(body)
            ?: ParseHelpers.primaryTxnAmount(body, null)
        if (amount != null && ParseHelpers.balancePaise(body) == amount) {
            amount = null
        }
        val walletMerchant = ParseHelpers.walletCreditMerchantLabel(body)
        val walletTopup = ParseHelpers.isPrepaidWalletTopupTxn(body) && amount != null
        val walletInst = ParseHelpers.walletDebitInstitution(body)
        val infoWallet = ParseHelpers.isNonBankWalletCredit(body)
        return base(sms, walletInst ?: institution).copy(
            isTransaction = walletTopup,
            infoKind = InfoKind.NONE,
            amountPaise = amount,
            merchantRaw = walletMerchant
                ?: if (infoWallet) ParseHelpers.extractMerchant(body) else ParseHelpers.fundName(body),
            direction = when {
                walletTopup -> Direction.CREDIT
                amount != null && (walletMerchant != null || infoWallet) -> Direction.CREDIT
                else -> null
            },
            accountType = if (walletTopup || walletMerchant != null || infoWallet) {
                AccountType.WALLET
            } else {
                null
            },
            last4 = if (walletTopup) ParseHelpers.last4(body, cardFirst = false) else null,
            mode = if (walletTopup) TxnMode.WALLET else null,
        )
    }

    private fun parseCardPaymentReceived(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (ParseHelpers.isMutualFundConfirmation(body)) return null
        if (SmsRules.contains("(?i)debited from", body) &&
            SmsRules.contains("(?i)\\bA/?c\\b", body) &&
            !SmsRules.contains("(?i)credited\\s+to\\s+your\\s+(?:credit\\s+)?card", body)
        ) {
            return null
        }
        val bbps = ParseHelpers.isBbpsCardBillPayment(body)
        if (!CARD_PAYMENT_RECEIVED.matchesPart(body) && !bbps) return null
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
        val inst = ParseHelpers.institutionForBody(body, SmsClassifier.senderKey(sms.sender)) ?: institution
        val merchant = ParseHelpers.cardBillPaymentMerchant(body)
            ?: ParseHelpers.extractMerchant(body)
            ?: inst
            ?: "Credit card payment"
        return base(sms, inst).copy(
            direction = Direction.CREDIT,
            amountPaise = amount,
            isTransfer = true,
            mode = ParseHelpers.detectMode(body),
            accountType = ParseHelpers.accountType(body, cardFirst = true),
            last4 = ParseHelpers.last4(body, cardFirst = true),
            balancePaise = ParseHelpers.balancePaise(body),
            referenceId = ParseHelpers.referenceId(body),
            merchantRaw = merchant,
        )
    }

    private fun parseCardBillAutopay(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (!ParseHelpers.isCardBillAutopayTransfer(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
        return base(sms, institution).copy(
            direction = Direction.DEBIT,
            amountPaise = amount,
            isTransfer = true,
            mode = TxnMode.AUTOPAY,
            accountType = AccountType.BANK,
            last4 = ParseHelpers.last4(body, cardFirst = false),
            balancePaise = ParseHelpers.balancePaise(body),
        )
    }

    private fun parseMandateExecuted(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val hasMandate = SmsRules.contains("(?i)\\b(mandate|autopay|e-mandate)\\b", body)
        if (!hasMandate || !ParseHelpers.isMandateExecuted(body)) return null
        val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
        val merchant = ParseHelpers.mandateMerchant(body)
        return base(sms, institution).copy(
            isTransaction = true,
            infoKind = InfoKind.MANDATE,
            direction = Direction.DEBIT,
            amountPaise = amount,
            mode = TxnMode.AUTOPAY,
            mandateMerchant = merchant,
            mandateCadence = ParseHelpers.mandateCadence(body),
            merchantRaw = merchant,
            counterpartyVpa = ParseHelpers.vpa(body),
            accountType = ParseHelpers.accountType(body),
            last4 = ParseHelpers.last4(body),
            referenceId = ParseHelpers.referenceId(body),
        )
    }

    private fun parseBalance(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        val bal = ParseHelpers.balancePaise(body) ?: return null
        return base(sms, institution).copy(
            isTransaction = false,
            infoKind = InfoKind.BALANCE,
            balancePaise = bal,
            accountType = ParseHelpers.accountType(body),
            last4 = ParseHelpers.last4(body),
        )
    }

    private fun parseTransaction(sms: SmsMessage, body: String, institution: String?): ParsedSms? {
        if (ParseHelpers.isPersonalLoanMarketingSpam(body)) return null
        if (ParseHelpers.isPersonalLoanMarketing(body)) {
            return parseInfoOnly(sms, body, institution)
        }
        if (ParseHelpers.isPpblFdRedemptionCredit(body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.CREDIT,
                amountPaise = amount,
                isTransfer = true,
                accountType = AccountType.WALLET,
                merchantRaw = "FD redemption",
            )
        }
        if (SmsRules.contains("(?i)payment for your .+ trip.*is successful", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT)
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body),
            )
        }
        if (ParseHelpers.isPpfOrSsyTransferCredit(body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                isTransfer = true,
                accountType = AccountType.BANK,
                last4 = ParseHelpers.last4(body),
            )
        }
        if (ParseHelpers.isEmployerWalletTopup(body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.CREDIT,
                amountPaise = amount,
                accountType = AccountType.WALLET,
                mode = TxnMode.WALLET,
            )
        }
        if (ParseHelpers.isSliceCardTxnSuccess(body)) {
            val sliceAmt = SmsRules.regex("(?i)transaction of rs\\.?\\s*([\\d,]+(?:\\.\\d+)?)")
                .findPart(body)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
            val amount = sliceAmt?.let { (it * 100).toLong() }
                ?: ParseHelpers.primaryTxnAmount(body, Direction.DEBIT)
                ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                accountType = AccountType.CREDIT_CARD,
                merchantRaw = ParseHelpers.extractMerchant(body),
            )
        }
        if (SmsRules.regex("(?i)^hi, payment of rs.*done via credit card has been processed").matchesPart(body.trim())) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.CARD,
            )
        }
        if (SmsRules.contains("(?i)payment of rs.*using zomato gift card balance is successful", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = "Zomato",
            )
        }
        if (SmsRules.regex("(?i)^ur \\d+(?:st|nd|rd|th) upi txn of rs.*is successful").matchesPart(body.trim())) {
            val amount = ParseHelpers.primaryTxnAmount(body, null) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.UPI,
                last4 = ParseHelpers.last4(body),
            )
        }
        if (SmsRules.contains("(?i)thank you for payment of rs.*towards your .+ subscription", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body),
            )
        }
        if (SmsRules.contains("(?i)thanks for payment of rs.*at .+\\. view bill", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body),
            )
        }
        if (SmsRules.contains("(?i)transaction of rs.*using icici bank credit card.*has been", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                accountType = AccountType.CREDIT_CARD,
                last4 = ParseHelpers.last4(body, cardFirst = true),
            )
        }
        if (SmsRules.contains("(?i)payment of rs.*using olamoney postpaid", body) &&
            SmsRules.contains("(?i)is succes", body)
        ) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = "OlaCabs",
            )
        }
        if (SmsRules.contains("(?i)recharge of rs.*successful for your shiprocket wallet", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.CREDIT,
                amountPaise = amount,
                accountType = AccountType.WALLET,
                merchantRaw = "Shiprocket",
            )
        }
        if (SmsRules.contains("(?i)from your nykaa gift card ending", body) &&
            SmsRules.contains("(?i)were used to place an order", body)
        ) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = "Nykaa",
            )
        }
        if (SmsRules.contains("(?i)free funds have been transferred from your equity a/c", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.CREDIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.CREDIT,
                amountPaise = amount,
                isTransfer = true,
                merchantRaw = "Zerodha",
            )
        }
        if (SmsRules.contains("(?i)your contribution payment of rs.*is successfully compl", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                isTransfer = true,
                merchantRaw = "CAMS NPS",
            )
        }
        if (SmsRules.contains("(?i)payment of rs.*using zepto gift card is successful", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = "Zepto",
            )
        }
        if (ParseHelpers.isAmazonPayOrderProcessed(body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
            )
        }
        if (ParseHelpers.isSubscriptionMerchantPayment(body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body),
            )
        }
        if (SmsRules.regex("(?i)your payment of rs.*is successful.*transaction id")
            .matchesPart(body)
        ) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body) ?: "TIMESPRIME",
            )
        }
        if (SmsRules.regex("(?i)^payment of rs.*done via airtel thanks").matchesPart(body.trim())) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = "Airtel Thanks",
            )
        }
        if (ParseHelpers.isWalletLedgerMovement(body)) {
            val direction = when {
                SmsRules.contains("(?i)\\b(?:credited|added|disbursed|received)\\b", body) -> Direction.CREDIT
                SmsRules.contains("(?i)\\b(?:debited|spent|paid|charged|redeemed)\\b", body) -> Direction.DEBIT
                else -> ParseHelpers.detectDirection(body) ?: Direction.DEBIT
            }
            val amount = ParseHelpers.primaryTxnAmount(body, direction)
                ?: ParseHelpers.walletInfoCreditAmount(body)
                ?: return null
            val merchant = ParseHelpers.walletPaymentMerchant(body) ?: ParseHelpers.extractMerchant(body)
            val walletInst = ParseHelpers.walletDebitInstitution(body)
            val acct = ParseHelpers.accountType(body)
            return base(sms, walletInst ?: institution).copy(
                direction = direction,
                amountPaise = amount,
                mode = TxnMode.WALLET,
                merchantRaw = merchant,
                institution = walletInst ?: institution,
                accountType = acct,
                last4 = ParseHelpers.last4(body, cardFirst = false),
                balancePaise = ParseHelpers.balancePaise(body),
            )
        }
        if (SmsRules.contains("(?i)\\b(?:auto\\s+debit|sip\\s+(?:debit|of))\\b", body)) {
            val amount = ParseHelpers.primaryTxnAmount(body, Direction.DEBIT) ?: return null
            return base(sms, institution).copy(
                direction = Direction.DEBIT,
                amountPaise = amount,
                merchantRaw = ParseHelpers.extractMerchant(body),
                accountType = ParseHelpers.accountType(body, cardFirst = false),
                last4 = ParseHelpers.last4(body, cardFirst = false),
                mode = ParseHelpers.detectMode(body),
            )
        }
        val direction = ParseHelpers.detectDirection(body) ?: return null
        val amount = ParseHelpers.primaryTxnAmount(body, direction) ?: return null
        if (ParseHelpers.isMutualFundConfirmation(body)) {
            return parseNonBankConfirmations(sms, body, institution)
        }
        if (ParseHelpers.isNonBankWalletCredit(body)) {
            return parseNonBankConfirmations(sms, body, institution)
        }
        var merchant = ParseHelpers.extractMerchant(body)
        ParseHelpers.axisFixedDepositMerchant(body)?.let { merchant = it }
        val vpa = ParseHelpers.vpa(body)
        val cpName = ParseHelpers.resolveCounterpartyForTxn(body, direction, merchant, vpa)
        val isTransfer = ParseHelpers.isCredCardBillPayment(body) ||
            (
                direction == Direction.DEBIT &&
                    SmsRules.contains("(?i)debited from", body) &&
                    SmsRules.contains("(?i)(?:billpay|bill\\s+pay|credit\\s+card\\s+payment|towards.*credit\\s+card)", body)
                )
        return base(sms, institution).copy(
            direction = direction,
            amountPaise = amount,
            isTransfer = isTransfer,
            mode = ParseHelpers.detectMode(body),
            accountType = ParseHelpers.accountType(body),
            last4 = ParseHelpers.last4(body),
            merchantRaw = merchant,
            counterpartyName = cpName,
            counterpartyVpa = vpa,
            balancePaise = ParseHelpers.balancePaise(body),
            referenceId = ParseHelpers.referenceId(body),
        )
    }
}