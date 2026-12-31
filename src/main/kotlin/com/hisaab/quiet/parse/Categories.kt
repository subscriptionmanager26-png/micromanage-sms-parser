package com.hisaab.quiet.parse

/** Fixed category set. Use these exact strings everywhere (DB, AI prompts, UI). */
object Categories {
    const val FOOD = "Food & Dining"
    const val GROCERIES = "Groceries"
    const val TRAVEL = "Travel & Transport"
    const val SHOPPING = "Shopping"
    const val BILLS = "Bills & Utilities"
    const val RENT = "Rent & Housing"
    const val ENTERTAINMENT = "Entertainment"
    const val SUBSCRIPTIONS = "Subscriptions"
    const val HEALTH = "Health"
    const val EDUCATION = "Education"
    const val FUEL = "Fuel"
    const val INVESTMENTS = "Investments"
    const val EMI_LOANS = "EMI & Loans"
    const val PEOPLE = "Sent to People"
    const val CASH = "Cash Withdrawal"
    const val INCOME = "Income"
    const val TRANSFER = "Transfer"
    const val OTHER = "Other"
    const val UNCATEGORIZED = "Uncategorized"

    val ALL = listOf(
        FOOD, GROCERIES, TRAVEL, SHOPPING, BILLS, RENT, ENTERTAINMENT, SUBSCRIPTIONS, HEALTH,
        EDUCATION, FUEL, INVESTMENTS, EMI_LOANS, PEOPLE, CASH, INCOME, TRANSFER, OTHER, UNCATEGORIZED,
    )

    /** Categories that are not "spending" for budgets/insights. */
    val NON_SPEND = setOf(INCOME, TRANSFER, INVESTMENTS, EMI_LOANS, BILLS)
}
