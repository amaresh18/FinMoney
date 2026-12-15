package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TransactionRecord
import com.example.merchant247.Merchant247TxStatus
import com.example.ui.components.BankTransactionCard
import com.example.ui.screens.CreditItemCard
import com.example.ui.screens.DebitItemCard
import com.example.ui.screens.PendingTransactionCard
import com.example.ui.screens.merchant247.Merchant247TransactionCard
import com.example.ui.theme.FinMoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SleekTransactionCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun debitItemCard_paidExpense_preservesAllMetadataTagsAndEditClick() {
        var edited = false
        val item = DebitItem(
            id = 101L,
            category = "EMI",
            title = "Electricity Bill Payment",
            amount = 2450.0,
            month = 10,
            year = 2026,
            dueDateDay = 12,
            isPaid = true,
            isRecurring = true,
            isPaidViaCreditCard = true,
            currentMonthTenure = 4,
            totalTenureMonths = 12,
            tags = "home,utility"
        )

        composeRule.setContent {
            FinMoneyTheme {
                DebitItemCard(
                    item = item,
                    currencySymbol = "₹",
                    onTogglePaid = {},
                    onToggleCreditCard = {},
                    onEdit = { edited = true }
                )
            }
        }

        composeRule.onNodeWithTag("debit_card_item_101").assertIsDisplayed()
        composeRule.onNodeWithText("Electricity Bill Payment").assertIsDisplayed()
        composeRule.onNodeWithText("EMI 4/12", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("CC", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Recurring", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Paid on", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("₹2,450").assertIsDisplayed()
        composeRule.onNodeWithText("PAID").assertIsDisplayed()

        composeRule.onNodeWithTag("debit_card_item_101").performClick()
        assertTrue("Clicking sleek debit card must still open edit flow", edited)
    }

    @Test
    fun debitItemCard_unpaidExpenseWithBlankTitle_showsPendingPillAndFallback() {
        val item = DebitItem(
            id = 102L,
            category = "GROCERIES",
            title = "",
            amount = 850.0,
            month = 10,
            year = 2026,
            dueDateDay = 18,
            isPaid = false
        )

        composeRule.setContent {
            FinMoneyTheme {
                DebitItemCard(
                    item = item,
                    currencySymbol = "₹",
                    onTogglePaid = {},
                    onToggleCreditCard = {},
                    onEdit = {}
                )
            }
        }

        composeRule.onNodeWithTag("debit_card_item_102").assertIsDisplayed()
        composeRule.onNodeWithText("Due on", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("₹850").assertIsDisplayed()
        composeRule.onNodeWithText("PENDING").assertIsDisplayed()
    }

    @Test
    fun creditItemCard_receivedAndPendingIncome_renderUnifiedDesignAndCallbacks() {
        var editedId = ""
        val received = IncomeSource(
            id = "inc_201",
            name = "Monthly Salary",
            title = "Acme Corp Salary",
            category = "SALARY",
            amount = 85000.0,
            isReceived = true,
            isRecurring = true,
            sourceMonth = 10,
            sourceYear = 2026
        )
        val pending = IncomeSource(
            id = "inc_202",
            name = "",
            title = "",
            category = "",
            amount = 12000.0,
            isReceived = false,
            sourceMonth = 10,
            sourceYear = 2026
        )

        composeRule.setContent {
            FinMoneyTheme {
                androidx.compose.foundation.layout.Column {
                    CreditItemCard(
                        item = received,
                        currencySymbol = "₹",
                        onToggleReceived = {},
                        onEdit = { editedId = received.id }
                    )
                    CreditItemCard(
                        item = pending,
                        currencySymbol = "₹",
                        onToggleReceived = {},
                        onEdit = { editedId = pending.id }
                    )
                }
            }
        }

        composeRule.onNodeWithText("Acme Corp Salary").assertIsDisplayed()
        composeRule.onNodeWithText("Recurring", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Credited on", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("+ ₹85,000").assertIsDisplayed()
        composeRule.onNodeWithText("CREDITED").assertIsDisplayed()

        composeRule.onNodeWithText("Credit Transaction").assertIsDisplayed()
        composeRule.onNodeWithText("Expected on", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("+ ₹12,000").assertIsDisplayed()
        composeRule.onNodeWithText("PENDING").assertIsDisplayed()

        composeRule.onNodeWithTag("credit_card_item_inc_201").performClick()
        assertEquals("inc_201", editedId)
    }

    @Test
    fun merchant247TransactionCard_successAndLoadingNegativeState_workCleanly() {
        var polled = false
        val successTx = Merchant247TransactionRecord(
            id = "tx_bbps_1",
            serviceType = Merchant247ServiceType.BBPS,
            title = "Electricity Bill Payment",
            subtitle = "BBPS_9921",
            amount = 2450.0,
            status = Merchant247TxStatus.SUCCESS,
            message = "Confirmed with biller"
        )
        val failedTx = Merchant247TransactionRecord(
            id = "tx_rch_2",
            serviceType = Merchant247ServiceType.MOBILE_RECHARGE,
            title = "Mobile Recharge",
            subtitle = "",
            partnerReference = "RCH_4412",
            amount = 399.0,
            status = Merchant247TxStatus.FAILED
        )

        composeRule.setContent {
            FinMoneyTheme {
                androidx.compose.foundation.layout.Column {
                    Merchant247TransactionCard(
                        record = successTx,
                        isLoading = false,
                        onCheckStatus = { polled = true }
                    )
                    Merchant247TransactionCard(
                        record = failedTx,
                        isLoading = true,
                        onCheckStatus = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("m247_tx_tx_bbps_1").assertIsDisplayed()
        composeRule.onNodeWithText("Electricity Bill Payment").assertIsDisplayed()
        composeRule.onNodeWithText("BBPS_9921").assertIsDisplayed()
        composeRule.onNodeWithText("₹2450.00").assertIsDisplayed()
        composeRule.onNodeWithText("SUCCESS").assertIsDisplayed()
        composeRule.onNodeWithText("Confirmed with biller").assertIsDisplayed()

        composeRule.onNodeWithTag("m247_check_status_tx_bbps_1").performClick()
        assertTrue(polled)

        // Negative: blank subtitle falls back to partnerReference & loading disables Check Status button
        composeRule.onNodeWithText("RCH_4412").assertIsDisplayed()
        composeRule.onNodeWithText("FAILED").assertIsDisplayed()
        composeRule.onNodeWithTag("m247_check_status_tx_rch_2").assertIsNotEnabled()
    }

    @Test
    fun bankTransactionCard_creditAndDebit_preserveAllFieldsAndActions() {
        var editClicked = false
        var deleteClicked = false
        val creditTx = BankTransactionRecord(
            id = 301L,
            bankName = "HDFC Bank",
            merchant = "Salary Credit",
            type = "CREDIT",
            amount = 45000.0,
            availableBalance = 125430.50,
            accountNumberLast4 = "4321",
            classification = "Bank",
            timestamp = 1760000000000L
        )
        val debitTx = BankTransactionRecord(
            id = 302L,
            bankName = "ICICI Bank",
            merchant = "Swiggy",
            type = "DEBIT",
            amount = 640.0,
            accountNumberLast4 = "9876",
            classification = "Credit Card",
            timestamp = 1760000000000L
        )

        composeRule.setContent {
            FinMoneyTheme {
                androidx.compose.foundation.layout.Column {
                    BankTransactionCard(
                        tx = creditTx,
                        onEdit = { editClicked = true },
                        onDelete = {}
                    )
                    BankTransactionCard(
                        tx = debitTx,
                        onEdit = null,
                        onDelete = { deleteClicked = true }
                    )
                }
            }
        }

        composeRule.onNodeWithText("Salary Credit").assertIsDisplayed()
        composeRule.onNodeWithText("••4321").assertIsDisplayed()
        composeRule.onNodeWithText("Updated Balance: ₹125,430.50").assertIsDisplayed()
        composeRule.onNodeWithText("+ ₹45,000.00").assertIsDisplayed()
        composeRule.onNodeWithText("CREDITED").assertIsDisplayed()

        composeRule.onNodeWithText("Swiggy").assertIsDisplayed()
        composeRule.onNodeWithText("- ₹640.00").assertIsDisplayed()
        composeRule.onNodeWithText("DEBITED").assertIsDisplayed()

        composeRule.onNodeWithTag("edit_bank_tx_301").performClick()
        composeRule.onNodeWithTag("delete_bank_tx_302").performClick()
        assertTrue(editClicked)
        assertTrue(deleteClicked)
    }

    @Test
    fun pendingTransactionCard_duplicateAndNormal_preserveApprovalControls() {
        var approved = false
        var rejected = false
        val dupTx = BankTransactionRecord(
            id = 401L,
            bankName = "SBI",
            merchant = "Amazon Pay",
            type = "DEBIT",
            amount = 1499.0,
            accountNumberLast4 = "1122",
            isDuplicate = true,
            duplicateReason = "Matches existing order today",
            referenceNumber = "UTR99887766"
        )

        composeRule.setContent {
            FinMoneyTheme {
                PendingTransactionCard(
                    transaction = dupTx,
                    currencySymbol = "₹",
                    dateFormatted = "15 Oct, 10:15 AM",
                    onApprove = { approved = true },
                    onReject = { rejected = true }
                )
            }
        }

        composeRule.onNodeWithTag("pending_tx_card_401").assertIsDisplayed()
        composeRule.onNodeWithText("DUPLICATE").assertIsDisplayed()
        composeRule.onNodeWithText("-₹1,499.00").assertIsDisplayed()
        composeRule.onNodeWithText("Ref/UTR: UTR99887766").assertIsDisplayed()
        composeRule.onNodeWithText("Matches existing order today").assertIsDisplayed()

        composeRule.onNodeWithTag("approve_tx_401").performClick()
        composeRule.onNodeWithTag("reject_tx_401").performClick()
        assertTrue(approved)
        assertTrue(rejected)
    }
}
