package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.data.model.CustomCategory
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeCategory
import com.example.data.model.IncomeSource
import com.example.data.model.LearnedTransactionRule
import com.example.ui.entry.CommonEntryBuildResult
import com.example.ui.entry.CommonEntryFormState
import com.example.ui.entry.CommonEntryType
import com.example.ui.entry.CommonEntryValidator
import com.example.ui.entry.CommonIncomePayload
import com.example.ui.entry.ExpensePaymentMethod
import com.example.ui.screens.CommonEntryScreen
import com.example.ui.theme.FinMoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommonEntryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun dateMillis(year: Int, month: Int, day: Int): Long {
        return Calendar.getInstance().apply {
            set(year, month - 1, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // ---------------------------------------------------------
    // UNIT TESTS: POSITIVE SCENARIOS
    // ---------------------------------------------------------

    @Test
    fun buildExpense_validStandardCreditCardPaid_succeedsWithExactFields() {
        val selectedMillis = dateMillis(2026, 7, 15)
        val state = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "1450.75",
            titleText = "Reliance Fresh",
            selectedDateMillis = selectedMillis,
            isRecurring = false,
            expenseCategoryKey = DebitCategory.GROCERIES.name,
            expenseTags = listOf("Supermarket", "Vegetables"),
            expenseIsPaid = true,
            paymentMethod = ExpensePaymentMethod.CREDIT_CARD,
            expenseNotes = "Monthly household stock"
        )

        val result = CommonEntryValidator.validateAndBuild(state, nowMillis = 999L)
        assertTrue(result is CommonEntryBuildResult.ValidExpense)
        val item = (result as CommonEntryBuildResult.ValidExpense).item

        assertEquals(1450.75, item.amount, 0.001)
        assertEquals("Reliance Fresh", item.title)
        assertEquals(DebitCategory.GROCERIES.name, item.category)
        assertEquals("Supermarket,Vegetables", item.tags)
        assertEquals(7, item.month)
        assertEquals(2026, item.year)
        assertEquals("2026-07", item.monthYear)
        assertEquals(15, item.dueDateDay)
        assertTrue(item.isPaid)
        assertTrue(item.isPaidViaCreditCard)
        assertFalse(item.isPaidViaDebitCard)
        assertEquals(selectedMillis, item.paidDateTimestamp)
        assertEquals("Monthly household stock", item.notes)
        assertFalse(item.isRecurring)
    }

    @Test
    fun buildExpense_blankTitle_fallsBackToFirstTagOrCategoryDisplayName() {
        val withTag = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "320",
            titleText = "   ",
            expenseCategoryKey = DebitCategory.OUTSIDE_FOOD.name,
            expenseTags = listOf("Dinner"),
            expenseIsPaid = false,
            paymentMethod = ExpensePaymentMethod.DEBIT_CARD
        )
        val resTag = CommonEntryValidator.validateAndBuild(withTag) as CommonEntryBuildResult.ValidExpense
        assertEquals("Dinner", resTag.item.title)
        assertFalse(resTag.item.isPaid)
        assertNull(resTag.item.paidDateTimestamp)
        assertTrue(resTag.item.isPaidViaDebitCard)
        assertFalse(resTag.item.isPaidViaCreditCard)

        val withoutTag = withTag.copy(expenseTags = emptyList())
        val resCat = CommonEntryValidator.validateAndBuild(withoutTag) as CommonEntryBuildResult.ValidExpense
        assertEquals("Dining & Food", resCat.item.title)
    }

    @Test
    fun buildExpense_loanEmiCategory_capturesLoanFieldsAndAutoRecurs() {
        val state = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "24500",
            titleText = "HDFC Home Loan",
            expenseCategoryKey = DebitCategory.EMI.name,
            isRecurring = false, // EMI should auto-recur
            principalAmountText = "3500000",
            interestRateText = "8.75",
            totalTenureMonthsText = "240",
            currentMonthTenureText = "18"
        )
        assertTrue(state.isLoanOrEmiExpense)
        assertTrue(state.isDueDateExpense)

        val result = CommonEntryValidator.validateAndBuild(state) as CommonEntryBuildResult.ValidExpense
        assertEquals(3500000.0, result.item.principalAmount, 0.001)
        assertEquals(8.75, result.item.interestRate, 0.001)
        assertEquals(8.75, result.item.interestRatePercent, 0.001)
        assertEquals(240, result.item.totalTenureMonths)
        assertEquals(18, result.item.currentMonthTenure)
        assertTrue(result.item.isRecurring)
    }

    @Test
    fun buildExpense_customCategory_usesCustomCategoryName() {
        val state = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "900",
            titleText = "",
            expenseCategoryKey = DebitCategory.CUSTOM.name,
            customCategoryName = "Pet Care"
        )
        val result = CommonEntryValidator.validateAndBuild(state) as CommonEntryBuildResult.ValidExpense
        assertEquals(DebitCategory.CUSTOM.name, result.item.category)
        assertEquals("Pet Care", result.item.customCategoryName)
        assertEquals("Pet Care", result.item.title)
    }

    @Test
    fun buildIncome_validSalaryWithSpecificDate_derivesExactMonthYearAndIsoDate() {
        val selectedMillis = dateMillis(2026, 11, 1)
        val state = CommonEntryFormState(
            entryType = CommonEntryType.INCOME,
            amountText = "125000",
            titleText = "Monthly Salary",
            selectedDateMillis = selectedMillis,
            isRecurring = true,
            incomeCategory = IncomeCategory.SALARY,
            incomeIsReceived = true
        )

        val result = CommonEntryValidator.validateAndBuild(state)
        assertTrue(result is CommonEntryBuildResult.ValidIncome)
        val payload = (result as CommonEntryBuildResult.ValidIncome).payload

        assertEquals("Monthly Salary", payload.title)
        assertEquals(125000.0, payload.amount, 0.001)
        assertEquals(IncomeCategory.SALARY.name, payload.category)
        assertEquals("2026-11-01", payload.dateString)
        assertEquals(11, payload.month)
        assertEquals(2026, payload.year)
        assertTrue(payload.isRecurring)
        assertTrue(payload.isReceived)
    }

    @Test
    fun switchEntryType_preservesAmountAndDateCleanly() {
        val millis = dateMillis(2026, 8, 20)
        val expenseState = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "5000",
            selectedDateMillis = millis,
            expenseCategoryKey = DebitCategory.EMI.name
        )
        val switchedToIncome = CommonEntryValidator.switchEntryType(expenseState, CommonEntryType.INCOME)
        assertEquals(CommonEntryType.INCOME, switchedToIncome.entryType)
        assertEquals("5000", switchedToIncome.amountText)
        assertEquals(millis, switchedToIncome.selectedDateMillis)
        assertFalse(switchedToIncome.isLoanOrEmiExpense)
    }

    @Test
    fun sanitizers_stripInvalidCharactersAndCapDecimals() {
        assertEquals("1234.56", CommonEntryValidator.sanitizeDecimalInput("₹1,234.5678.9"))
        assertEquals("99", CommonEntryValidator.sanitizeIntegerInput("9a9b", maxDigits = 3))
    }

    // ---------------------------------------------------------
    // UNIT TESTS: NEGATIVE SCENARIOS
    // ---------------------------------------------------------

    @Test
    fun validate_blankZeroNegativeOverflowOrNonNumericAmount_fails() {
        listOf("", "   ", "0", "0.00", "-250", "abc", "1000000000").forEach { badAmount ->
            val expRes = CommonEntryValidator.validateAndBuild(
                CommonEntryFormState(entryType = CommonEntryType.EXPENSE, amountText = badAmount)
            )
            assertTrue("Expected invalid expense for amount '$badAmount'", expRes is CommonEntryBuildResult.Invalid)
            assertNotNull((expRes as CommonEntryBuildResult.Invalid).errors.amountError)

            val incRes = CommonEntryValidator.validateAndBuild(
                CommonEntryFormState(
                    entryType = CommonEntryType.INCOME,
                    amountText = badAmount,
                    titleText = "Bonus"
                )
            )
            assertTrue("Expected invalid income for amount '$badAmount'", incRes is CommonEntryBuildResult.Invalid)
            assertNotNull((incRes as CommonEntryBuildResult.Invalid).errors.amountError)
        }
    }

    @Test
    fun validate_incomeBlankTitle_failsWithTitleError() {
        val result = CommonEntryValidator.validateAndBuild(
            CommonEntryFormState(
                entryType = CommonEntryType.INCOME,
                amountText = "15000",
                titleText = "   "
            )
        )
        assertTrue(result is CommonEntryBuildResult.Invalid)
        val errors = (result as CommonEntryBuildResult.Invalid).errors
        assertNull(errors.amountError)
        assertNotNull(errors.titleError)
    }

    @Test
    fun validate_expenseBlankCategoryOrBlankCustomCategoryName_fails() {
        val blankCat = CommonEntryValidator.validateAndBuild(
            CommonEntryFormState(
                entryType = CommonEntryType.EXPENSE,
                amountText = "200",
                expenseCategoryKey = ""
            )
        )
        assertTrue(blankCat is CommonEntryBuildResult.Invalid)
        assertNotNull((blankCat as CommonEntryBuildResult.Invalid).errors.categoryError)

        val blankCustom = CommonEntryValidator.validateAndBuild(
            CommonEntryFormState(
                entryType = CommonEntryType.EXPENSE,
                amountText = "200",
                expenseCategoryKey = DebitCategory.CUSTOM.name,
                customCategoryName = "   "
            )
        )
        assertTrue(blankCustom is CommonEntryBuildResult.Invalid)
        assertNotNull((blankCustom as CommonEntryBuildResult.Invalid).errors.categoryError)
    }

    @Test
    fun validate_emiInvalidFields_blocksOnlyWhenEmiCategoryIsActive() {
        val badRate = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "10000",
            expenseCategoryKey = DebitCategory.EMI.name,
            interestRateText = "120"
        )
        assertTrue(CommonEntryValidator.validateAndBuild(badRate) is CommonEntryBuildResult.Invalid)

        val badTenureOrder = CommonEntryFormState(
            entryType = CommonEntryType.EXPENSE,
            amountText = "10000",
            expenseCategoryKey = DebitCategory.EMI.name,
            totalTenureMonthsText = "12",
            currentMonthTenureText = "15"
        )
        val tenureRes = CommonEntryValidator.validateAndBuild(badTenureOrder)
        assertTrue(tenureRes is CommonEntryBuildResult.Invalid)
        assertNotNull((tenureRes as CommonEntryBuildResult.Invalid).errors.emiError)

        // Switching away from EMI to Income should NOT fail on stale EMI inputs
        val switchedToIncome = badTenureOrder.copy(
            entryType = CommonEntryType.INCOME,
            titleText = "Consulting Fee"
        )
        assertTrue(CommonEntryValidator.validateAndBuild(switchedToIncome) is CommonEntryBuildResult.ValidIncome)
    }

    // ---------------------------------------------------------
    // COMPOSE ROBOLECTRIC UI TESTS (POSITIVE & NEGATIVE)
    // ---------------------------------------------------------

    @Test
    fun ui_switchesDynamicallyBetweenExpenseAndIncomeFieldsAndSavesBoth() {
        val savedExpenses = mutableListOf<DebitItem>()
        val savedIncomes = mutableListOf<CommonIncomePayload>()
        var closedCount = 0

        composeTestRule.setContent {
            FinMoneyTheme {
                CommonEntryScreen(
                    currencySymbol = "₹",
                    month = 10,
                    year = 2026,
                    initialEntryType = CommonEntryType.EXPENSE,
                    customCategories = listOf(CustomCategory(id = 1L, name = "Pet Care", colorHex = "#059669")),
                    onSaveExpense = { savedExpenses.add(it) },
                    onSaveIncome = { savedIncomes.add(it) },
                    onClose = { closedCount++ }
                )
            }
        }

        // 1. Starts on Expense: Expense fields visible, Income fields absent
        composeTestRule.onNodeWithTag("common_entry_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_payment_method_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_date_button").performScrollTo().assertTextContains("Transaction Date", substring = true)
        composeTestRule.onNodeWithTag("income_quick_presets_row").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_loan_section").assertDoesNotExist()

        // 2. Negative UI case: Save with blank amount shows error banner and does NOT save
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()
        composeTestRule.onNodeWithTag("common_entry_error_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, savedExpenses.size)
        assertEquals(0, closedCount)

        // 3. Selecting EMI reveals Loan/EMI details and changes date label to Due Date
        composeTestRule.onNodeWithTag("expense_category_EMI").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("common_entry_loan_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_date_button").performScrollTo().assertTextContains("Due Date", substring = true)

        // 4. Fill valid EMI expense & tap "Save & Add Another"
        composeTestRule.onNodeWithTag("common_entry_amount_input").performScrollTo().performTextInput("18500")
        composeTestRule.onNodeWithTag("common_entry_title_input").performScrollTo().performTextInput("Car Loan EMI")
        composeTestRule.onNodeWithTag("emi_principal_input").performScrollTo().performTextInput("600000")
        composeTestRule.onNodeWithTag("emi_interest_rate_input").performScrollTo().performTextInput("9.2")
        composeTestRule.onNodeWithTag("emi_total_tenure_input").performScrollTo().performTextInput("48")
        composeTestRule.onNodeWithTag("payment_method_credit_card").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("common_entry_save_another_button").performClick()

        assertEquals(1, savedExpenses.size)
        assertEquals("Car Loan EMI", savedExpenses[0].title)
        assertEquals(18500.0, savedExpenses[0].amount, 0.001)
        assertEquals(DebitCategory.EMI.name, savedExpenses[0].category)
        assertTrue(savedExpenses[0].isPaidViaCreditCard)
        assertEquals(600000.0, savedExpenses[0].principalAmount, 0.001)
        assertEquals(48, savedExpenses[0].totalTenureMonths)
        assertEquals(0, closedCount) // Stays open after "Save & Add Another"
        composeTestRule.onNodeWithTag("common_entry_saved_banner").performScrollTo().assertIsDisplayed()

        // 5. Switch to Income tab: Expense-only sections vanish, Income sections appear
        composeTestRule.onNodeWithTag("entry_type_income_tab").performClick()
        composeTestRule.onNodeWithTag("expense_payment_method_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_loan_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_notes_input").assertDoesNotExist()
        composeTestRule.onNodeWithTag("income_quick_presets_row").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_date_button").performScrollTo().assertTextContains("Received Date", substring = true)

        // 6. Toggle Pending -> Date label adapts to Expected Date
        composeTestRule.onNodeWithTag("income_status_pending").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("common_entry_date_button").performScrollTo().assertTextContains("Expected Date", substring = true)

        // 7. Negative Income UI case: enter amount but blank title -> blocked
        composeTestRule.onNodeWithTag("common_entry_amount_input").performScrollTo().performTextInput("85000")
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()
        assertEquals(0, savedIncomes.size)
        assertEquals(0, closedCount)

        // 8. Tap Income Quick Preset ("Monthly Salary") and Save Income -> succeeds and closes
        composeTestRule.onNodeWithTag("income_preset_SALARY").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()

        assertEquals(1, savedIncomes.size)
        assertEquals("Monthly Salary", savedIncomes[0].title)
        assertEquals(85000.0, savedIncomes[0].amount, 0.001)
        assertEquals(IncomeCategory.SALARY.name, savedIncomes[0].category)
        assertFalse(savedIncomes[0].isReceived)
        assertTrue(savedIncomes[0].isRecurring)
        assertEquals(1, closedCount)
    }

    @Test
    fun editMode_expensePrefillsAllFieldsAndPreservesIdentity() {
        val original = DebitItem(
            id = 42L,
            userId = "uid_123",
            cloudId = "cloud_456",
            month = 12,
            year = 2026,
            monthYear = "2026-12",
            category = DebitCategory.GENERAL.name,
            title = "UNIVERSE BAKES AND CAKES",
            tags = "UNIVERSE BAKES AND CAKES",
            amount = 60.0,
            dueDateDay = 26,
            dueDate = dateMillis(2026, 12, 26),
            isPaid = true,
            isPaidViaCreditCard = true,
            notes = "Approved from HDFC Bank alert.",
            isRecurring = false,
            createdAt = 123456789L
        )

        val prefilled = CommonEntryValidator.fromDebitItem(original)
        assertEquals(CommonEntryType.EXPENSE, prefilled.entryType)
        assertEquals("60", prefilled.amountText)
        assertEquals("UNIVERSE BAKES AND CAKES", prefilled.titleText)
        assertEquals(ExpensePaymentMethod.CREDIT_CARD, prefilled.paymentMethod)
        assertTrue(prefilled.expenseIsPaid)
        assertEquals(listOf("UNIVERSE BAKES AND CAKES"), prefilled.expenseTags)
        assertEquals("Approved from HDFC Bank alert.", prefilled.expenseNotes)

        val updated = CommonEntryValidator.validateAndBuild(
            prefilled.copy(amountText = "120", expenseNotes = "Updated note"),
            editingDebit = original
        ) as CommonEntryBuildResult.ValidExpense
        assertEquals(42L, updated.item.id)
        assertEquals("uid_123", updated.item.userId)
        assertEquals("cloud_456", updated.item.cloudId)
        assertEquals(123456789L, updated.item.createdAt)
        assertEquals(120.0, updated.item.amount, 0.001)
        assertEquals("Updated note", updated.item.notes)

        val savedExpenses = mutableListOf<DebitItem>()
        var closedCount = 0
        composeTestRule.setContent {
            FinMoneyTheme {
                CommonEntryScreen(
                    currencySymbol = "₹",
                    month = 12,
                    year = 2026,
                    editingDebit = original,
                    onSaveExpense = { savedExpenses.add(it) },
                    onSaveIncome = {},
                    onDeleteExpense = {},
                    onClose = { closedCount++ }
                )
            }
        }

        composeTestRule.onNodeWithText("Edit Expense").assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_delete_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("entry_type_income_tab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_save_another_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Save Changes").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_tag_chip_UNIVERSE BAKES AND CAKES").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("common_entry_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("common_entry_amount_input").performTextInput("95")
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()

        assertEquals(1, savedExpenses.size)
        assertEquals(42L, savedExpenses[0].id)
        assertEquals(95.0, savedExpenses[0].amount, 0.001)
        assertEquals("UNIVERSE BAKES AND CAKES", savedExpenses[0].title)
        assertEquals(1, closedCount)
    }

    @Test
    fun editMode_incomePrefillsFieldsAndCallsUpdateIncome() {
        val original = IncomeSource(
            id = "inc_99",
            title = "Naveen CC Purchase",
            name = "Naveen CC Purchase",
            amount = 27500.0,
            category = IncomeCategory.OTHER.name,
            isReceived = true,
            isRecurring = false,
            receivedDateTimestamp = dateMillis(2026, 12, 24),
            sourceMonth = 12,
            sourceYear = 2026
        )

        val prefilled = CommonEntryValidator.fromIncomeSource(original, fallbackMonth = 12, fallbackYear = 2026)
        assertEquals(CommonEntryType.INCOME, prefilled.entryType)
        assertEquals("27500", prefilled.amountText)
        assertEquals("Naveen CC Purchase", prefilled.titleText)
        assertEquals(IncomeCategory.OTHER, prefilled.incomeCategory)
        assertTrue(prefilled.incomeIsReceived)

        var updatedId: String? = null
        var updatedPayload: CommonIncomePayload? = null
        var closedCount = 0

        composeTestRule.setContent {
            FinMoneyTheme {
                CommonEntryScreen(
                    currencySymbol = "₹",
                    month = 12,
                    year = 2026,
                    editingIncome = original,
                    onSaveExpense = {},
                    onSaveIncome = {},
                    onUpdateIncome = { id, payload ->
                        updatedId = id
                        updatedPayload = payload
                    },
                    onDeleteIncome = {},
                    onClose = { closedCount++ }
                )
            }
        }

        composeTestRule.onNodeWithText("Edit Income").assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_delete_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("entry_type_expense_tab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_save_another_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("common_entry_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Update Income").assertIsDisplayed()

        composeTestRule.onNodeWithTag("common_entry_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("common_entry_amount_input").performTextInput("28000")
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()

        assertEquals("inc_99", updatedId)
        assertNotNull(updatedPayload)
        assertEquals(28000.0, updatedPayload!!.amount, 0.001)
        assertEquals("Naveen CC Purchase", updatedPayload!!.title)
        assertEquals(IncomeCategory.OTHER.name, updatedPayload!!.category)
        assertEquals(1, closedCount)
    }

    @Test
    fun createMode_autoIdentifiesCategoryFromLearnedRuleWhenTypingTitle() {
        val savedExpenses = mutableListOf<DebitItem>()
        val learnedRule = LearnedTransactionRule(
            id = 7L,
            patternKey = "city fuel station",
            merchantDisplayName = "City Fuel Station",
            learnedCategory = DebitCategory.FUEL.name,
            learnedTitle = "City Fuel Station",
            learnedTags = "Petrol,Commute",
            editCount = 1,
            approveCount = 1
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                CommonEntryScreen(
                    currencySymbol = "₹",
                    month = 12,
                    year = 2026,
                    initialEntryType = CommonEntryType.EXPENSE,
                    learnedRules = listOf(learnedRule),
                    onSaveExpense = { savedExpenses.add(it) },
                    onSaveIncome = {},
                    onClose = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("common_entry_amount_input").performScrollTo().performTextInput("1200")
        composeTestRule.onNodeWithTag("common_entry_title_input").performScrollTo().performTextInput("City Fuel Station")

        composeTestRule.onNodeWithTag("common_entry_auto_category_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("common_entry_save_button").performClick()

        assertEquals(1, savedExpenses.size)
        assertEquals(DebitCategory.FUEL.name, savedExpenses[0].category)
        assertTrue(savedExpenses[0].tags.contains("Petrol"))
    }

    @Test
    fun expenseInstrumentLink_roundTripsCardAndAccountTags() {
        val originalDebit = DebitItem(
            id = 42L,
            month = 12,
            year = 2026,
            category = DebitCategory.SHOPPING.name,
            title = "Amazon Order",
            amount = 2499.0,
            isPaid = true,
            isPaidViaCreditCard = false,
            notes = "Order #123 [inst:BANK_ACCOUNT|HDFC Bank|0989]"
        )

        val form = CommonEntryValidator.fromDebitItem(originalDebit)
        assertEquals(com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT, form.instrumentType)
        assertEquals("HDFC Bank", form.instrumentName)
        assertEquals("0989", form.instrumentLast4)
        assertTrue(form.hasExplicitInstrument)

        val changed = form.copy(
            instrumentType = com.example.ui.analytics.TransactionInstrumentType.CREDIT_CARD,
            instrumentName = "ICICI Bank",
            instrumentLast4 = "4321",
            hasExplicitInstrument = true,
            paymentMethod = ExpensePaymentMethod.CREDIT_CARD
        )
        val built = (CommonEntryValidator.validateAndBuild(changed, editingDebit = originalDebit) as CommonEntryBuildResult.ValidExpense).item
        assertTrue(built.isPaidViaCreditCard)
        assertFalse(built.isPaidViaDebitCard)
        assertTrue(built.notes.contains("[inst:CREDIT_CARD|ICICI Bank|4321]"))
        assertTrue(built.notes.contains("Order #123"))
    }

    @Test
    fun incomeInstrumentLink_roundTripsAccountAndPeerTags() {
        val originalIncome = IncomeSource(
            id = "inc_banktx:77",
            title = "Refund from Rahul",
            name = "Refund from Rahul",
            amount = 5000.0,
            category = IncomeCategory.REFUND.name,
            isReceived = true,
            sourceMonth = 12,
            sourceYear = 2026,
            instrumentTag = "[inst:BANK_ACCOUNT|HDFC Bank|0989]"
        )

        val form = CommonEntryValidator.fromIncomeSource(originalIncome, 12, 2026)
        assertEquals(com.example.ui.analytics.TransactionInstrumentType.BANK_ACCOUNT, form.instrumentType)
        assertEquals("HDFC Bank", form.instrumentName)
        assertEquals("0989", form.instrumentLast4)
        assertTrue(form.hasExplicitInstrument)

        val switchedToPeer = form.copy(
            instrumentType = com.example.ui.analytics.TransactionInstrumentType.PEER_TRANSFER,
            instrumentName = "Rahul Verma",
            instrumentLast4 = "",
            hasExplicitInstrument = true
        )
        val payload = (CommonEntryValidator.validateAndBuild(switchedToPeer) as CommonEntryBuildResult.ValidIncome).payload
        assertEquals("[inst:PEER_TRANSFER|Rahul Verma|]", payload.instrumentTag)
    }
}
