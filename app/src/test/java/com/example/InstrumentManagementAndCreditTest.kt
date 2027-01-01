package com.example

import com.example.data.model.BankBalanceItem
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.TransactionInstrumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class InstrumentManagementAndCreditTest {

    @Test
    fun isCreditBankTransaction_detectsIncomingNeftCreditEvenWhenTypeIsMisclassified() {
        val neftSms = "AD-HDFCBK-S\nHDFC Bank : NEFT money transfer Txn No HDFCH01511595819 for Rs INR 15,000.00 has been credited to G AMARESH on 01-01-2027 at 00:00:00"
        val creditTx = BankTransactionRecord(
            id = 1L,
            merchant = "G Amaresh",
            bankName = "HDFC Bank",
            amount = 15000.0,
            type = "CREDIT",
            originalText = neftSms,
            timestamp = 1798761600000L
        )
        assertTrue(AnalyticsAccountIntelligenceEngine.isCreditBankTransaction(creditTx))

        val mistypedCreditTx = creditTx.copy(type = "DEBIT")
        assertTrue(AnalyticsAccountIntelligenceEngine.isCreditBankTransaction(mistypedCreditTx))

        val debitTx = BankTransactionRecord(
            id = 2L,
            merchant = "Swiggy",
            bankName = "HDFC Bank",
            amount = 450.0,
            type = "DEBIT",
            originalText = "Rs.450.00 has been debited from your HDFC Bank A/c XX0989",
            timestamp = 1798761600000L
        )
        assertFalse(AnalyticsAccountIntelligenceEngine.isCreditBankTransaction(debitTx))
    }

    @Test
    fun analyze_includeAllPeriods_surfacesOlderAccountsCardsAndPeers() {
        val oldCal = Calendar.getInstance().apply { set(2026, Calendar.AUGUST, 10, 12, 0, 0) }
        val currCal = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 2, 12, 0, 0) }

        val txs = listOf(
            BankTransactionRecord(
                id = 10L,
                merchant = "Amazon",
                bankName = "ICICI Bank",
                accountNumberLast4 = "4321",
                amount = 2500.0,
                type = "DEBIT",
                classification = "Credit Card",
                originalText = "Spent INR 2,500 on ICICI Bank Credit Card XX4321 at Amazon",
                timestamp = oldCal.timeInMillis
            ),
            BankTransactionRecord(
                id = 11L,
                merchant = "BigBasket",
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 800.0,
                type = "DEBIT",
                classification = "Bank",
                originalText = "Debited Rs.800 from HDFC Bank A/c XX0989",
                timestamp = currCal.timeInMillis
            )
        )
        val oldDebit = DebitItem(
            id = 20L,
            title = "Hotel",
            amount = 3000.0,
            category = "TRAVEL",
            month = 8,
            year = 2026,
            isPaidViaDebitCard = true,
            notes = "[inst:DEBIT_CARD|Axis Bank|8899]"
        )

        val monthOnly = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = txs,
            periodDebits = emptyList(),
            month = 1,
            year = 2027,
            includeAllPeriods = false
        )
        val allTime = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = txs,
            periodDebits = listOf(oldDebit),
            bankBalances = listOf(
                BankBalanceItem(
                    id = "sbi_1111",
                    bankName = "SBI",
                    accountNumberLast4 = "1111",
                    availableBalance = 5000.0
                )
            ),
            month = 1,
            year = 2027,
            includeAllPeriods = true
        )

        assertTrue(monthOnly.cards.none { it.last4 == "8899" })
        assertTrue(allTime.cards.any { it.issuerBank.equals("ICICI Bank", true) && it.last4 == "4321" })
        assertTrue(allTime.cards.any { it.issuerBank.equals("Axis Bank", true) && it.last4 == "8899" })
        assertTrue(allTime.bankAccounts.any { it.bankName.equals("HDFC Bank", true) && it.last4 == "0989" })
        assertTrue(allTime.bankAccounts.any { it.bankName.equals("SBI", true) && it.last4 == "1111" })
    }

    @Test
    fun analyze_excludedInstrumentKeys_hidesRemovedIncorrectAccount() {
        val currCal = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 2, 12, 0, 0) }
        val txs = listOf(
            BankTransactionRecord(
                id = 30L,
                merchant = "Cred",
                bankName = "Cred",
                amount = 14500.0,
                type = "CREDIT",
                classification = "Bank",
                originalText = "Rs 14500 credited",
                timestamp = currCal.timeInMillis
            ),
            BankTransactionRecord(
                id = 31L,
                merchant = "Salary",
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 15000.0,
                type = "CREDIT",
                classification = "Bank",
                originalText = "Rs 15000 credited to HDFC Bank XX0989",
                timestamp = currCal.timeInMillis
            )
        )

        val excludedKey = AnalyticsAccountIntelligenceEngine.hiddenEntityKey(
            TransactionInstrumentType.BANK_ACCOUNT,
            "Cred",
            ""
        )
        val filtered = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = txs,
            periodDebits = emptyList(),
            month = 1,
            year = 2027,
            includeAllPeriods = true,
            excludedInstrumentKeys = setOf(excludedKey)
        )

        assertTrue(filtered.bankAccounts.none { it.bankName.equals("Cred", true) })
        assertEquals(1, filtered.bankAccounts.count { it.bankName.equals("HDFC Bank", true) })
    }
}
