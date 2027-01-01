package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.SalaryRecord
import com.example.data.repository.FinMoneyRepository
import com.example.learning.DueItemType
import com.example.learning.DuePaymentMatchCandidate
import com.example.learning.DuePaymentMatchEngine
import com.example.learning.DuePaymentMatchPrompt
import com.example.ui.components.DuePaymentMatchPromptDialog
import com.example.ui.theme.FinMoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class DuePaymentMatchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun tsFor(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun debitMatchesRecurringChitPayment_variableAmountAndKeyword() {
        val tx = BankTransactionRecord(
            id = 42L,
            bankName = "HDFC Bank",
            merchant = "Shriram Chit Fund",
            originalText = "Rs 10,250 debited via UPI to Shriram Chits monthly payment",
            amount = 10250.0,
            type = "DEBIT",
            category = "CHIT",
            timestamp = tsFor(2026, 10, 5)
        )
        val debits = listOf(
            DebitItem(
                id = 1L,
                title = "Chit Payment",
                category = "CHIT",
                amount = 10000.0,
                month = 10,
                year = 2026,
                dueDateDay = 5,
                isPaid = false,
                isRecurring = true
            ),
            DebitItem(
                id = 2L,
                title = "Paid Old Chit",
                category = "CHIT",
                amount = 10250.0,
                month = 10,
                year = 2026,
                dueDateDay = 1,
                isPaid = true,
                isRecurring = true
            )
        )

        val candidates = DuePaymentMatchEngine.scoreAndRankDebitCandidates(
            tx = tx,
            allDebits = debits,
            allLoans = emptyList(),
            txMonth = 10,
            txYear = 2026
        )

        assertEquals(1, candidates.size)
        assertEquals("debit_1", candidates.first().id)
        assertTrue(candidates.first().isRecurring)
        assertEquals(DueItemType.DUE_EXPENSE, candidates.first().itemType)
        assertTrue(candidates.first().matchReason.contains("Chit Payment"))
    }

    @Test
    fun creditMatchesRecurringRentalIncome_excludesAlreadyReceived() {
        val tx = BankTransactionRecord(
            id = 88L,
            bankName = "ICICI Bank",
            merchant = "Ramesh Kumar",
            originalText = "INR 14,500 credited towards Oct house rent via NEFT",
            amount = 14500.0,
            type = "CREDIT",
            category = "RENT",
            timestamp = tsFor(2026, 10, 3)
        )
        val sources = listOf(
            IncomeSource(
                id = "inc_rent",
                title = "House Rent",
                name = "House Rent",
                amount = 14500.0,
                category = "RENT",
                isReceived = false,
                isRecurring = true,
                sourceMonth = 10,
                sourceYear = 2026
            ),
            IncomeSource(
                id = "inc_paid",
                title = "House Rent Advance",
                name = "House Rent Advance",
                amount = 14500.0,
                category = "RENT",
                isReceived = true,
                isRecurring = true,
                sourceMonth = 10,
                sourceYear = 2026
            )
        )
        val record = SalaryRecord(
            id = 5L,
            month = 10,
            year = 2026,
            incomeSourcesJson = FinMoneyRepository.encodeIncomeSources(sources)
        )

        val candidates = DuePaymentMatchEngine.scoreAndRankCreditCandidates(
            tx = tx,
            salaryRecords = listOf(record),
            allLoans = emptyList(),
            txMonth = 10,
            txYear = 2026
        )

        assertEquals(1, candidates.size)
        assertEquals(DueItemType.PENDING_INCOME, candidates.first().itemType)
        assertEquals("House Rent", candidates.first().title)
        assertTrue(candidates.first().isRecurring)
    }

    @Test
    fun debitRanksExactRecurringAboveNonRecurringSameAmount() {
        val tx = BankTransactionRecord(
            id = 99L,
            bankName = "HDFC Bank",
            merchant = "Landlord UPI",
            originalText = "Debited Rs 15000",
            amount = 15000.0,
            type = "DEBIT",
            category = "GENERAL",
            timestamp = tsFor(2026, 10, 2)
        )
        val debits = listOf(
            DebitItem(
                id = 10L,
                title = "One-off Furniture",
                category = "SHOPPING",
                amount = 15000.0,
                month = 10,
                year = 2026,
                isPaid = false,
                isRecurring = false
            ),
            DebitItem(
                id = 11L,
                title = "Monthly Rent",
                category = "RENT",
                amount = 15000.0,
                month = 10,
                year = 2026,
                isPaid = false,
                isRecurring = true
            )
        )

        val candidates = DuePaymentMatchEngine.scoreAndRankDebitCandidates(
            tx = tx,
            allDebits = debits,
            allLoans = emptyList(),
            txMonth = 10,
            txYear = 2026
        )

        assertEquals(2, candidates.size)
        assertEquals("debit_11", candidates[0].id)
        assertEquals("debit_10", candidates[1].id)
    }

    @Test
    fun dialogRendersRecurringQuestionAndConfirmsUserSelectedCandidate() {
        val tx = BankTransactionRecord(
            id = 77L,
            bankName = "HDFC Bank",
            merchant = "UPI Transfer",
            amount = 10000.0,
            type = "DEBIT",
            timestamp = tsFor(2026, 10, 5)
        )
        val chit = DuePaymentMatchCandidate(
            id = "debit_1",
            itemType = DueItemType.DUE_EXPENSE,
            title = "Chit Payment",
            personOrCategoryName = "Chit",
            amount = 10000.0,
            dateInfo = "Due on 05 Oct",
            isRecurring = true,
            matchReason = "Same amount as recurring bill",
            score = 125
        )
        val rent = DuePaymentMatchCandidate(
            id = "debit_2",
            itemType = DueItemType.DUE_EXPENSE,
            title = "Parking Rent",
            personOrCategoryName = "Rent",
            amount = 10000.0,
            dateInfo = "Due on 06 Oct",
            isRecurring = true,
            matchReason = "Same amount as recurring bill",
            score = 125
        )

        var confirmed: DuePaymentMatchCandidate? = null
        composeRule.setContent {
            FinMoneyTheme {
                DuePaymentMatchPromptDialog(
                    prompt = DuePaymentMatchPrompt(
                        transaction = tx,
                        candidate = chit,
                        candidates = listOf(chit, rent)
                    ),
                    currencySymbol = "₹",
                    onConfirmSettle = { confirmed = it },
                    onRejectKeepSeparate = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("due_match_question_text")
            .assertIsDisplayed()
            .assertTextContains("recurring Chit Payment", substring = true)

        composeRule.onNodeWithTag("due_match_candidate_debit_2").performClick()
        composeRule.onNodeWithTag("due_match_question_text")
            .assertTextContains("recurring Parking Rent", substring = true)
        composeRule.onNodeWithText("Mark Paid").assertIsDisplayed()

        composeRule.onNodeWithTag("due_match_confirm_settle_button").performClick()
        assertEquals("debit_2", confirmed?.id)
    }
}
