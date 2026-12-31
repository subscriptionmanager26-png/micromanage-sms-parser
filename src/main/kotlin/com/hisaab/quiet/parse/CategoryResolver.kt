package com.hisaab.quiet.parse

import com.hisaab.quiet.parse.Categories
import com.hisaab.quiet.parse.Direction
import com.hisaab.quiet.parse.TxnMode

object CategoryResolver {
    private val keywordMap = listOf(
        listOf(
            "restaurant", "cafe", "food", "pizza", "burger", "biryani", "dining", "nation", "kitchen",
            "dhaba", "foods", "bakery", "bakers", "sweets", "coffee", "espresso", "juice", "confection", "bhavan", "chai", "tea", "haldiram", "barbeque",
        ) to Categories.FOOD,
        listOf(
            "grocer", "supermarket", "super market", "hypermarket", "departmental store", "general store", "kirana", "dairy", "fruits", "veg", "paneer", "bhandar", "mother dairy",
        ) to Categories.GROCERIES,
        listOf(
            "petrol", "diesel", "fuel", "filling station", "hp ", "ioc ", "bharat petroleum",
        ) to Categories.FUEL,
        listOf(
            "metro", "toll", "parking", "cab", "taxi", "rail", "flight", "airline", "station", "hotel",
        ) to Categories.TRAVEL,
        listOf(
            "hospital", "clinic", "pharma", "medical", "medicos", "doctor", "chemist", "pharmacy",
        ) to Categories.HEALTH,
        listOf("salon", "studio", "fitness", "gym", "laundry", "dryclean") to Categories.OTHER,
        listOf("bank charges", "card charges", "annual charges") to Categories.OTHER,
        listOf("mutual fund") to Categories.INVESTMENTS,
        listOf("insurance", "assurance", "power corporation") to Categories.BILLS,
        listOf("gyftr", "gift card", "vouchagram", "liquor", "jewel", "fashion", "garments", "electronics") to Categories.SHOPPING,
        listOf("creditcard payment", "brn-card payment", "cc bill") to Categories.TRANSFER,
        listOf("play store", "playstore") to Categories.SUBSCRIPTIONS,
        listOf("electric", "gas", "water bill", "broadband", "recharge", "postpaid", "prepaid") to Categories.BILLS,
        listOf("emi", "loan", "finance") to Categories.EMI_LOANS,
        listOf("atm", "cash withdrawal", "withdrawn at") to Categories.CASH,
        listOf("netflix", "spotify", "subscription") to Categories.SUBSCRIPTIONS,
        listOf("school", "college", "course", "tuition") to Categories.EDUCATION,
        listOf("rent", "housing", "society") to Categories.RENT,
        listOf("salary", "payroll", "stipend") to Categories.INCOME,
    )

    private val brokerAmcMarkers = listOf(
        "zerodha", "groww", "iccl", "upstox", "kuvera", "mutual fund", "broking",
        "indian clearing", "angel one", "paytm money",
    )

    private val companySuffixes = listOf("llp", " pvt", " ltd", "limited", "services")

    fun resolve(
        normalizedCategory: String?,
        aiCategory: String?,
        merchantRaw: String?,
        direction: String?,
        isTransfer: Boolean,
        isRefund: Boolean,
        counterpartyName: String? = null,
        counterpartyVpa: String? = null,
        mode: String? = null,
    ): String {
        if (isTransfer) return Categories.TRANSFER

        val hay = buildCreditHaystack(merchantRaw, counterpartyName, counterpartyVpa)

        if (direction == Direction.DEBIT && debitOnlyOpaqueIdentifier(merchantRaw, counterpartyVpa, counterpartyName)) {
            return Categories.UNCATEGORIZED
        }

        if (direction == Direction.CREDIT) {
            return resolveCredit(
                normalizedCategory,
                aiCategory,
                hay,
                isRefund,
                counterpartyName,
                counterpartyVpa,
                mode,
            )
        }

        return resolveDebitCategory(normalizedCategory, aiCategory, hay)
    }

    private fun resolveCredit(
        normalizedCategory: String?,
        aiCategory: String?,
        hay: String,
        isRefund: Boolean,
        counterpartyName: String?,
        counterpartyVpa: String?,
        mode: String?,
    ): String {
        if (isRefund) {
            val fromMerchant = validCategory(normalizedCategory) ?: validCategory(aiCategory)
            return fromMerchant ?: Categories.OTHER
        }

        if (looksLikeInterest(hay)) return Categories.INCOME
        if (looksLikeSalary(hay)) return Categories.INCOME
        if (looksLikeBrokerPayout(hay)) return Categories.INVESTMENTS
        if (creditFromPerson(counterpartyName, counterpartyVpa)) return Categories.INCOME
        if (bankTransferFromCompany(mode, hay)) return Categories.INCOME

        val fromRules = resolveDebitCategory(normalizedCategory, aiCategory, hay)
        return when (fromRules) {
            Categories.UNCATEGORIZED, Categories.PEOPLE -> Categories.INCOME
            else -> fromRules
        }
    }

    private fun resolveDebitCategory(
        normalizedCategory: String?,
        aiCategory: String?,
        hay: String,
    ): String {
        validCategory(normalizedCategory)?.let { return it }
        validCategory(aiCategory)?.let { return it }
        for ((keys, cat) in keywordMap) {
            if (keys.any { hay.contains(it) }) return cat
        }
        return Categories.UNCATEGORIZED
    }

    private fun validCategory(cat: String?): String? {
        if (cat.isNullOrBlank() || cat !in Categories.ALL || cat == Categories.UNCATEGORIZED) return null
        return cat
    }

    private fun buildCreditHaystack(
        merchantRaw: String?,
        counterpartyName: String?,
        counterpartyVpa: String?,
    ): String = listOfNotNull(merchantRaw, counterpartyName, counterpartyVpa)
        .joinToString(" ") { it.trim().lowercase() }

    private fun looksLikeSalary(hay: String): Boolean =
        hay.contains("salary") || hay.contains("payroll") || SmsRules.regex("""\bsal\b""").matchesPart(hay)

    private fun looksLikeInterest(hay: String): Boolean =
        hay.contains("interest") || hay.contains("int.pd") || hay.contains("int pd")

    private fun looksLikeBrokerPayout(hay: String): Boolean =
        brokerAmcMarkers.any { hay.contains(it) }

    private fun creditFromPerson(counterpartyName: String?, counterpartyVpa: String?): Boolean {
        val name = rejectJunkMerchantName(counterpartyName?.trim())
        if (!name.isNullOrBlank() && counterpartyNameLooksLikePerson(name)) return true
        return vpaLooksLikePerson(counterpartyVpa)
    }

    private fun bankTransferFromCompany(mode: String?, hay: String): Boolean {
        val transferish = mode == TxnMode.NEFT_IMPS ||
            hay.contains("rtgs") || hay.contains("neft") || hay.contains(" imps")
        if (!transferish) return false
        return companySuffixes.any { hay.contains(it) }
    }
}