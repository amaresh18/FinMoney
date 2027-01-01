package com.example.cloud

/**
 * Shared Firestore database ID & collection constants synced 1:1 with
 * `shared/api-contract/finmoney_contract.json` and iOS `FirestorePaths.swift`.
 */
object FirestoreCollections {
    const val DATABASE_ID = "ai-studio-android-e20fef11-4f95-4b1d-be45-fa8c63567bfb"

    const val USERS = "users"
    const val ACCOUNT = "account"
    const val SALARY_RECORDS = "salary_records"
    const val DEBIT_ITEMS = "debit_items"
    const val EXPENSES = "expenses"
    const val INCOME_RECORDS = "income_records"
    const val INCOMES = "incomes"
    const val CUSTOM_CATEGORIES = "custom_categories"
    const val LOANS = "loans"
    const val LOAN_INBOX_BY_PHONE = "loan_inbox_by_phone"
    const val ITEMS = "items"
    const val NOTIFICATIONS = "notifications"
    const val CHIT_GROUPS = "chit_groups"
    const val CHITS = "chits"
    const val BANK_TRANSACTIONS = "bank_transactions"
    const val IDENTITY_REGISTRY = "identity_registry"
    const val ENTRIES = "entries"
}
