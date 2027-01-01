package com.example.ui.entry

import com.example.data.model.BankTransactionRecord
import com.example.data.model.CustomCategory
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeCategory
import com.example.data.model.IncomeSource
import com.example.data.model.getTagList
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.TransactionInstrumentType
import com.example.ui.components.CategoryMeta
import com.example.ui.components.isDueDateExpenseCategory
import com.example.ui.components.isLoanOrEmi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class CommonEntryType {
    EXPENSE,
    INCOME
}

enum class ExpensePaymentMethod {
    BANK_OR_UPI,
    CREDIT_CARD,
    DEBIT_CARD
}

data class IncomePreset(
    val label: String,
    val category: IncomeCategory,
    val defaultRecurring: Boolean = false
)

data class CommonIncomePayload(
    val title: String,
    val amount: Double,
    val category: String,
    val dateString: String,
    val month: Int,
    val year: Int,
    val isRecurring: Boolean,
    val isReceived: Boolean,
    val instrumentTag: String? = null
)

data class CommonEntryValidationErrors(
    val amountError: String? = null,
    val titleError: String? = null,
    val categoryError: String? = null,
    val emiError: String? = null
) {
    val hasErrors: Boolean
        get() = amountError != null || titleError != null || categoryError != null || emiError != null

    val firstError: String?
        get() = amountError ?: titleError ?: categoryError ?: emiError
}

data class CommonEntryFormState(
    val entryType: CommonEntryType = CommonEntryType.EXPENSE,
    val amountText: String = "",
    val titleText: String = "",
    val selectedDateMillis: Long = System.currentTimeMillis(),
    val isRecurring: Boolean = false,
    // Expense-specific fields
    val expenseCategoryKey: String = DebitCategory.GROCERIES.name,
    val customCategoryName: String = "",
    val expenseTags: List<String> = emptyList(),
    val expenseIsPaid: Boolean = true,
    val paymentMethod: ExpensePaymentMethod = ExpensePaymentMethod.BANK_OR_UPI,
    val expenseNotes: String = "",
    val principalAmountText: String = "",
    val interestRateText: String = "",
    val totalTenureMonthsText: String = "",
    val currentMonthTenureText: String = "1",
    // Income-specific fields
    val incomeCategory: IncomeCategory = IncomeCategory.SALARY,
    val incomeIsReceived: Boolean = true,
    // Linked Account / Card / Peer instrument (shared by Expense & Income)
    val instrumentType: TransactionInstrumentType? = null,
    val instrumentName: String = "",
    val instrumentLast4: String = "",
    val hasExplicitInstrument: Boolean = false
) {
    val isLoanOrEmiExpense: Boolean
        get() = entryType == CommonEntryType.EXPENSE && isLoanOrEmi(expenseCategoryKey)

    val isDueDateExpense: Boolean
        get() = entryType == CommonEntryType.EXPENSE &&
            isDueDateExpenseCategory(
                categoryKey = expenseCategoryKey,
                customCategoryName = customCategoryName,
                titleOrTag = titleText.ifBlank { expenseTags.firstOrNull().orEmpty() }
            )

    val parsedAmount: Double
        get() = amountText.trim().toDoubleOrNull() ?: 0.0
}

sealed interface CommonEntryBuildResult {
    data class ValidExpense(val item: DebitItem) : CommonEntryBuildResult
    data class ValidIncome(val payload: CommonIncomePayload) : CommonEntryBuildResult
    data class Invalid(val errors: CommonEntryValidationErrors) : CommonEntryBuildResult
}

object CommonEntryValidator {
    const val MAX_ENTRY_AMOUNT: Double = 999_999_999.0

    val defaultIncomePresets: List<IncomePreset> = listOf(
        IncomePreset("Monthly Salary", IncomeCategory.SALARY, defaultRecurring = true),
        IncomePreset("Freelance Payment", IncomeCategory.FREELANCE, defaultRecurring = false),
        IncomePreset("Business Revenue", IncomeCategory.BUSINESS, defaultRecurring = false),
        IncomePreset("Rental Income", IncomeCategory.RENT, defaultRecurring = true),
        IncomePreset("Dividend / Returns", IncomeCategory.DIVIDEND, defaultRecurring = false),
        IncomePreset("Cashback / Refund", IncomeCategory.REFUND, defaultRecurring = false),
        IncomePreset("Bonus / Gift", IncomeCategory.GIFT, defaultRecurring = false)
    )

    fun standardExpenseCategories(customCategories: List<CustomCategory> = emptyList()): List<CategoryMeta> {
        val standard = listOf(
            CategoryMeta(DebitCategory.GROCERIES.name, "Groceries", "#059669", "DAILY"),
            CategoryMeta(DebitCategory.OUTSIDE_FOOD.name, "Dining & Food", "#F59E0B", "DAILY"),
            CategoryMeta(DebitCategory.FUEL.name, "Fuel & Petrol", "#EA580C", "DAILY"),
            CategoryMeta(DebitCategory.MILK.name, "Milk & Dairy", "#0284C7", "ESSENTIALS"),
            CategoryMeta(DebitCategory.MAID.name, "Maid & Cook", "#D97706", "ESSENTIALS"),
            CategoryMeta(DebitCategory.RENT.name, "Rent / Housing", "#0066FF", "ESSENTIALS"),
            CategoryMeta(DebitCategory.EMI.name, "Loan / EMI", "#F43F5E", "ESSENTIALS"),
            CategoryMeta(DebitCategory.CHIT.name, "Chit Payments", "#6D28D9", "ESSENTIALS"),
            CategoryMeta(DebitCategory.ELECTRICITY.name, "Electricity & Water", "#F59E0B", "BILLS"),
            CategoryMeta(DebitCategory.INTERNET.name, "Internet & WiFi", "#0284C7", "BILLS"),
            CategoryMeta(DebitCategory.RECHARGE.name, "Recharge / Mobile", "#0284C7", "BILLS"),
            CategoryMeta(DebitCategory.MAINTENANCE.name, "Maintenance", "#64748B", "BILLS"),
            CategoryMeta(DebitCategory.NEWSPAPER.name, "Newspaper", "#64748B", "BILLS"),
            CategoryMeta(DebitCategory.SHOPPING.name, "Shopping", "#DB2777", "LIFESTYLE"),
            CategoryMeta(DebitCategory.TRAVEL.name, "Travel & Commute", "#F97316", "LIFESTYLE"),
            CategoryMeta(DebitCategory.TOURS.name, "Tours & Vacation", "#06B6D4", "LIFESTYLE"),
            CategoryMeta(DebitCategory.OTT.name, "OTT Subscriptions", "#8B5CF6", "LIFESTYLE"),
            CategoryMeta(DebitCategory.PHARMACY.name, "Pharmacy & Health", "#14B8A6", "ESSENTIALS"),
            CategoryMeta(DebitCategory.INSURANCE.name, "Insurance", "#3B82F6", "ESSENTIALS"),
            CategoryMeta(DebitCategory.SCHOOL_FEES.name, "School Fees", "#6366F1", "ESSENTIALS"),
            CategoryMeta(DebitCategory.HOSTEL_FEES.name, "Hostel Fees", "#4F46E5", "ESSENTIALS"),
            CategoryMeta(DebitCategory.INVESTMENT.name, "Investment / SIP", "#00B377", "LIFESTYLE"),
            CategoryMeta(DebitCategory.SAVING.name, "Saving / RD", "#0F766E", "LIFESTYLE"),
            CategoryMeta(DebitCategory.DEBT_REPAY.name, "Clearing Debt", "#EF4444", "ESSENTIALS"),
            CategoryMeta(DebitCategory.LENDING.name, "Lending", "#F97316", "ESSENTIALS"),
            CategoryMeta(DebitCategory.DONATION.name, "Donation", "#EC4899", "LIFESTYLE"),
            CategoryMeta(DebitCategory.SELF_TRANSFER.name, "Self Transfer", "#0369A1", "TRANSFERS"),
            CategoryMeta(DebitCategory.PEER_TRANSFER.name, "Peer Transfer", "#6D28D9", "TRANSFERS"),
            CategoryMeta(DebitCategory.GENERAL.name, "General", "#64748B", "DAILY")
        )
        val custom = customCategories.map {
            CategoryMeta(
                key = DebitCategory.CUSTOM.name,
                displayName = it.name,
                colorHex = it.colorHex,
                group = "CUSTOM",
                isCustom = true,
                customName = it.name,
                iconName = it.iconName
            )
        }
        return standard + custom
    }

    fun incomeCategoryLabel(category: IncomeCategory): String = when (category) {
        IncomeCategory.SALARY -> "Salary"
        IncomeCategory.FREELANCE -> "Freelance"
        IncomeCategory.BUSINESS -> "Business"
        IncomeCategory.RENT -> "Rent"
        IncomeCategory.INVESTMENT -> "Investment"
        IncomeCategory.DIVIDEND -> "Dividend"
        IncomeCategory.REFUND -> "Refund"
        IncomeCategory.GIFT -> "Gift / Bonus"
        IncomeCategory.OTHER -> "Other"
    }

    /**
     * Restricts amount/decimal inputs to digits and at most one decimal point with up to 2 decimal places.
     */
    fun sanitizeDecimalInput(raw: String, maxDecimals: Int = 2): String {
        val cleaned = raw.filter { it.isDigit() || it == '.' }
        val firstDot = cleaned.indexOf('.')
        if (firstDot == -1) return cleaned.take(10)
        val intPart = cleaned.substring(0, firstDot).take(10)
        val decPart = cleaned.substring(firstDot + 1).replace(".", "").take(maxDecimals)
        return "$intPart.$decPart"
    }

    /**
     * Restricts integer fields (like tenure months) to digits only.
     */
    fun sanitizeIntegerInput(raw: String, maxDigits: Int = 4): String {
        return raw.filter { it.isDigit() }.take(maxDigits)
    }

    fun formatDateDisplay(millis: Long): String {
        return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(millis))
    }

    fun formatIsoDate(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
    }

    fun defaultDateMillisForMonthYear(month: Int, year: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val currentMonth = nowCal.get(Calendar.MONTH) + 1
        val currentYear = nowCal.get(Calendar.YEAR)
        if (month == currentMonth && year == currentYear) {
            return nowMillis
        }
        val targetCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            val maxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
            val safeDay = nowCal.get(Calendar.DAY_OF_MONTH).coerceIn(1, maxDay)
            set(Calendar.DAY_OF_MONTH, safeDay)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return targetCal.timeInMillis
    }

    fun formatAmountInput(value: Double): String {
        if (value <= 0.0 || value.isNaN() || value.isInfinite()) return ""
        return if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            "%.2f".format(Locale.US, value).trimEnd('0').trimEnd('.')
        }
    }

    fun fromDebitItem(
        item: DebitItem,
        linkedBankTx: BankTransactionRecord? = null
    ): CommonEntryFormState {
        val isCustom = item.category.equals(DebitCategory.CUSTOM.name, ignoreCase = true)
        val categoryKey = when {
            isCustom -> DebitCategory.CUSTOM.name
            item.category.isNotBlank() -> item.category
            else -> DebitCategory.GENERAL.name
        }
        val customName = if (isCustom) item.customCategoryName else ""
        val fallbackLabel = if (isCustom) customName.ifBlank { "Custom" } else categoryKey
        val itemMillis = item.dueDate?.takeIf { it > 0L }
            ?: item.paidDateTimestamp?.takeIf { it > 0L }
            ?: item.createdAt.takeIf { it > 0L }
            ?: Calendar.getInstance().apply {
                set(Calendar.YEAR, item.year)
                set(Calendar.MONTH, (item.month - 1).coerceIn(0, 11))
                val maxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
                set(Calendar.DAY_OF_MONTH, item.dueDateDay.coerceIn(1, maxDay))
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        val paymentMethod = when {
            item.isPaidViaCreditCard -> ExpensePaymentMethod.CREDIT_CARD
            item.isPaidViaDebitCard -> ExpensePaymentMethod.DEBIT_CARD
            else -> ExpensePaymentMethod.BANK_OR_UPI
        }
        val interestVal = if (item.interestRate > 0.0) item.interestRate else item.interestRatePercent

        val resolvedTitle = item.title.trim().takeUnless {
            it.isBlank() || it.equals(fallbackLabel, ignoreCase = true) && customName.isBlank() && item.category.equals(DebitCategory.GENERAL.name, ignoreCase = true)
        } ?: item.title

        val resolvedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForDebit(
            debit = item,
            linkedBankTx = linkedBankTx
        )
        val hasRealInstrument = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(item.notes) != null ||
            linkedBankTx != null ||
            !resolvedInstrument.name.equals("Bank", ignoreCase = true) ||
            resolvedInstrument.last4.isNotBlank() ||
            resolvedInstrument.type != TransactionInstrumentType.BANK_ACCOUNT

        return CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = formatAmountInput(item.amount),
            titleText = resolvedTitle,
            selectedDateMillis = itemMillis,
            isRecurring = item.isRecurring,
            expenseCategoryKey = categoryKey,
            customCategoryName = customName,
            expenseTags = item.getTagList(),
            expenseIsPaid = item.isPaid,
            paymentMethod = paymentMethod,
            expenseNotes = item.notes,
            principalAmountText = formatAmountInput(item.principalAmount),
            interestRateText = formatAmountInput(interestVal),
            totalTenureMonthsText = if (item.totalTenureMonths > 0) item.totalTenureMonths.toString() else "",
            currentMonthTenureText = if (item.currentMonthTenure > 0) item.currentMonthTenure.toString() else "1",
            instrumentType = resolvedInstrument.type,
            instrumentName = resolvedInstrument.name,
            instrumentLast4 = resolvedInstrument.last4,
            hasExplicitInstrument = hasRealInstrument && AnalyticsAccountIntelligenceEngine.parseInstrumentTag(item.notes) != null
        )
    }

    fun fromIncomeSource(
        source: IncomeSource,
        fallbackMonth: Int,
        fallbackYear: Int,
        nowMillis: Long = System.currentTimeMillis(),
        linkedBankTx: BankTransactionRecord? = null
    ): CommonEntryFormState {
        val targetMonth = source.sourceMonth.takeIf { it in 1..12 } ?: fallbackMonth
        val targetYear = source.sourceYear.takeIf { it > 0 } ?: fallbackYear
        val itemMillis = source.receivedDateTimestamp?.takeIf { it > 0L }
            ?: defaultDateMillisForMonthYear(targetMonth, targetYear, nowMillis)
        val matchedCategory = IncomeCategory.entries.find {
            it.name.equals(source.category.trim(), ignoreCase = true)
        } ?: IncomeCategory.OTHER

        val resolvedInstrument = AnalyticsAccountIntelligenceEngine.resolveInstrumentForIncome(
            income = source,
            linkedBankTx = linkedBankTx
        )

        return CommonEntryFormState(
            entryType = CommonEntryType.INCOME,
            amountText = formatAmountInput(source.amount),
            titleText = source.title.ifBlank { source.name },
            selectedDateMillis = itemMillis,
            isRecurring = source.isRecurring,
            incomeCategory = matchedCategory,
            incomeIsReceived = source.isReceived,
            instrumentType = resolvedInstrument.type,
            instrumentName = resolvedInstrument.name,
            instrumentLast4 = resolvedInstrument.last4,
            hasExplicitInstrument = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(source.instrumentTag) != null
        )
    }

    fun switchEntryType(state: CommonEntryFormState, newType: CommonEntryType): CommonEntryFormState {
        if (state.entryType == newType) return state
        return state.copy(entryType = newType)
    }

    fun resetAfterSaveKeepContext(state: CommonEntryFormState): CommonEntryFormState {
        return state.copy(
            amountText = "",
            titleText = "",
            expenseTags = emptyList(),
            expenseNotes = "",
            principalAmountText = "",
            interestRateText = "",
            totalTenureMonthsText = "",
            currentMonthTenureText = "1",
            instrumentType = null,
            instrumentName = "",
            instrumentLast4 = "",
            hasExplicitInstrument = false
        )
    }

    fun validate(state: CommonEntryFormState): CommonEntryValidationErrors {
        val trimmedAmount = state.amountText.trim()
        val parsedAmount = trimmedAmount.toDoubleOrNull()
        val amountError = when {
            trimmedAmount.isBlank() -> "Enter an amount to continue."
            parsedAmount == null || parsedAmount.isNaN() || parsedAmount.isInfinite() ->
                "Enter a valid numeric amount."
            parsedAmount <= 0.0 -> "Amount must be greater than zero."
            parsedAmount > MAX_ENTRY_AMOUNT -> "Amount exceeds the supported limit."
            else -> null
        }

        if (state.entryType == CommonEntryType.INCOME) {
            val titleError = if (state.titleText.trim().isBlank()) {
                "Enter an income source name (e.g., Monthly Salary)."
            } else null

            return CommonEntryValidationErrors(
                amountError = amountError,
                titleError = titleError
            )
        }

        // Expense validation
        val categoryKey = state.expenseCategoryKey.trim()
        val categoryError = when {
            categoryKey.isBlank() -> "Select an expense category."
            categoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true) &&
                state.customCategoryName.trim().isBlank() ->
                "Select or create a custom category name."
            else -> null
        }

        var emiError: String? = null
        if (state.isLoanOrEmiExpense) {
            val principalStr = state.principalAmountText.trim()
            val rateStr = state.interestRateText.trim()
            val totalTenureStr = state.totalTenureMonthsText.trim()
            val currentTenureStr = state.currentMonthTenureText.trim()

            val principal = if (principalStr.isNotBlank()) principalStr.toDoubleOrNull() else null
            val rate = if (rateStr.isNotBlank()) rateStr.toDoubleOrNull() else null
            val totalTenure = if (totalTenureStr.isNotBlank()) totalTenureStr.toIntOrNull() else null
            val currentTenure = if (currentTenureStr.isNotBlank()) currentTenureStr.toIntOrNull() else null

            emiError = when {
                principalStr.isNotBlank() && (principal == null || principal < 0.0) ->
                    "Principal amount must be a valid positive number."
                rateStr.isNotBlank() && (rate == null || rate < 0.0 || rate > 100.0) ->
                    "Interest rate must be between 0% and 100%."
                totalTenureStr.isNotBlank() && (totalTenure == null || totalTenure <= 0) ->
                    "Total tenure must be at least 1 month."
                currentTenureStr.isNotBlank() && (currentTenure == null || currentTenure <= 0) ->
                    "Current EMI month must be at least 1."
                totalTenure != null && currentTenure != null && currentTenure > totalTenure ->
                    "Current EMI month cannot exceed total tenure ($totalTenure months)."
                else -> null
            }
        }

        return CommonEntryValidationErrors(
            amountError = amountError,
            categoryError = categoryError,
            emiError = emiError
        )
    }

    fun validateAndBuild(
        state: CommonEntryFormState,
        nowMillis: Long = System.currentTimeMillis(),
        editingDebit: DebitItem? = null
    ): CommonEntryBuildResult {
        val errors = validate(state)
        if (errors.hasErrors) {
            return CommonEntryBuildResult.Invalid(errors)
        }

        val amount = state.amountText.trim().toDouble()
        val cal = Calendar.getInstance().apply { timeInMillis = state.selectedDateMillis }
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = cal.get(Calendar.MONTH) + 1
        val year = cal.get(Calendar.YEAR)

        if (state.entryType == CommonEntryType.INCOME) {
            val encodedTag = if (state.hasExplicitInstrument && state.instrumentType != null) {
                AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    type = state.instrumentType,
                    name = state.instrumentName.trim().ifBlank { state.instrumentType.label },
                    last4 = state.instrumentLast4
                )
            } else null
            val payload = CommonIncomePayload(
                title = state.titleText.trim(),
                amount = amount,
                category = state.incomeCategory.name,
                dateString = formatIsoDate(state.selectedDateMillis),
                month = month,
                year = year,
                isRecurring = state.isRecurring,
                isReceived = state.incomeIsReceived,
                instrumentTag = encodedTag
            )
            return CommonEntryBuildResult.ValidIncome(payload)
        }

        val isCustom = state.expenseCategoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true)
        val cleanedCustomName = if (isCustom) state.customCategoryName.trim() else ""
        val cleanedTags = state.expenseTags
            .map { it.removePrefix("#").trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val displayCategoryFallback = if (isCustom) {
            cleanedCustomName
        } else {
            standardExpenseCategories().find { !it.isCustom && it.key == state.expenseCategoryKey }?.displayName
                ?: state.expenseCategoryKey
        }

        val resolvedTitle = when {
            state.titleText.trim().isNotBlank() -> state.titleText.trim()
            cleanedTags.isNotEmpty() -> cleanedTags.first()
            else -> displayCategoryFallback
        }

        val isChit = state.expenseCategoryKey.equals(DebitCategory.CHIT.name, ignoreCase = true) ||
            resolvedTitle.contains("CHIT", ignoreCase = true)
        val isLoan = state.isLoanOrEmiExpense
        val rateValue = if (isLoan) (state.interestRateText.trim().toDoubleOrNull() ?: 0.0) else 0.0

        val explicitInstType = if (state.hasExplicitInstrument) state.instrumentType else null
        val finalNotes = if (explicitInstType != null) {
            AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
                notes = state.expenseNotes.trim(),
                type = explicitInstType,
                name = state.instrumentName.trim().ifBlank {
                    if (explicitInstType == TransactionInstrumentType.PEER_TRANSFER) resolvedTitle else explicitInstType.label
                },
                last4 = state.instrumentLast4
            )
        } else {
            state.expenseNotes.trim()
        }
        val finalIsCreditCard = when (explicitInstType) {
            TransactionInstrumentType.CREDIT_CARD -> true
            TransactionInstrumentType.DEBIT_CARD,
            TransactionInstrumentType.BANK_ACCOUNT,
            TransactionInstrumentType.PEER_TRANSFER -> false
            null -> state.paymentMethod == ExpensePaymentMethod.CREDIT_CARD
        }
        val finalIsDebitCard = when (explicitInstType) {
            TransactionInstrumentType.DEBIT_CARD -> true
            TransactionInstrumentType.CREDIT_CARD,
            TransactionInstrumentType.BANK_ACCOUNT,
            TransactionInstrumentType.PEER_TRANSFER -> false
            null -> state.paymentMethod == ExpensePaymentMethod.DEBIT_CARD
        }

        val item = DebitItem(
            id = editingDebit?.id ?: 0L,
            userId = editingDebit?.userId ?: "",
            cloudId = editingDebit?.cloudId ?: "",
            month = month,
            year = year,
            monthYear = "$year-${if (month < 10) "0$month" else "$month"}",
            category = state.expenseCategoryKey.trim(),
            customCategoryName = cleanedCustomName,
            title = resolvedTitle,
            tags = cleanedTags.joinToString(","),
            amount = amount,
            dueDateDay = day,
            dueDate = state.selectedDateMillis,
            isPaid = state.expenseIsPaid,
            isPaidViaCreditCard = finalIsCreditCard,
            isPaidViaDebitCard = finalIsDebitCard,
            paidDateTimestamp = if (state.expenseIsPaid) state.selectedDateMillis else null,
            paidDate = if (state.expenseIsPaid) state.selectedDateMillis else null,
            notes = finalNotes,
            principalAmount = if (isLoan) (state.principalAmountText.trim().toDoubleOrNull() ?: 0.0) else 0.0,
            interestRate = rateValue,
            interestRatePercent = rateValue,
            totalTenureMonths = if (isLoan) (state.totalTenureMonthsText.trim().toIntOrNull() ?: 0) else 0,
            currentMonthTenure = if (isLoan) (state.currentMonthTenureText.trim().toIntOrNull() ?: 1) else 0,
            isRecurring = state.isRecurring || isChit || isLoan,
            createdAt = editingDebit?.createdAt ?: nowMillis
        )
        return CommonEntryBuildResult.ValidExpense(item)
    }
}
