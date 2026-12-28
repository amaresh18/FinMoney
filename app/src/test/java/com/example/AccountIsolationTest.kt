package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DebitItem
import com.example.data.model.LearnedTransactionRule
import com.example.data.model.SalaryRecord
import com.example.gmail.GmailBillType
import com.example.gmail.GmailDetectedBill
import com.example.gmail.SharedPrefsGmailStatementStore
import com.example.merchant247.Merchant247Config
import com.example.merchant247.Merchant247Repository
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TransactionRecord
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247ViewModel
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import com.example.merchant247.SharedPrefsMerchant247SavedBillerStore
import com.example.merchant247.SharedPrefsMerchant247TransactionStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccountIsolationTest {

    @Test
    fun sharedPrefsStores_strictlyIsolateBillersTransactionsAndGmailPerUserAndIgnoreLegacyKeys() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        // Seed legacy unscoped keys (from older app versions)
        context.getSharedPreferences("finmoney_merchant247_saved_billers", Context.MODE_PRIVATE)
            .edit().putString("saved_billers_v1", """[{"id":"legacy","accountNumber":"9999999999","brand":"ELECTRICITY","verifiedFromApi":true}]""").commit()
        context.getSharedPreferences("finmoney_merchant247_tx", Context.MODE_PRIVATE)
            .edit().putString("transactions_v1", """[{"id":"legacy_tx","title":"Old Tx"}]""").commit()
        context.getSharedPreferences("finmoney_gmail_statements", Context.MODE_PRIVATE)
            .edit().putBoolean("gmail_connected", true).putString("gmail_email", "old@example.com").commit()

        var activeUid = "uid_user_a"
        val billerStore = SharedPrefsMerchant247SavedBillerStore(context) { activeUid }
        val txStore = SharedPrefsMerchant247TransactionStore(context) { activeUid }
        val gmailStore = SharedPrefsGmailStatementStore(context) { activeUid }

        // Legacy unscoped records must NEVER leak to signed-in users
        assertTrue(billerStore.billers.value.isEmpty())
        assertTrue(txStore.transactions.value.isEmpty())
        assertEquals("", gmailStore.state.value.connectedEmail)

        // Save data for User A
        billerStore.upsert(
            SavedBillerRecord(
                id = "biller_a",
                nickname = "Home EB",
                categoryLabel = "Electricity",
                accountNumber = "11112222",
                brand = SavedBillerBrand.ELECTRICITY,
                billerId = "BESCOM01",
                verifiedFromApi = true
            )
        )
        txStore.upsert(
            Merchant247TransactionRecord(
                id = "tx_a",
                serviceType = Merchant247ServiceType.BBPS,
                title = "User A Electricity",
                subtitle = "11112222",
                amount = 1450.0,
                status = Merchant247TxStatus.SUCCESS
            )
        )
        gmailStore.saveSynced(
            connectedEmail = "usera@gmail.com",
            bills = listOf(
                GmailDetectedBill(
                    id = "g_a",
                    billType = GmailBillType.CREDIT_CARD,
                    issuerName = "HDFC",
                    maskedAccount = "XX4321",
                    categoryLabel = "Credit Card",
                    bbpsCategoryHint = "Credit Card",
                    brand = SavedBillerBrand.CREDIT_CARD,
                    totalAmountDue = 12000.0
                )
            ),
            scannedCount = 10,
            syncedAtMs = 1000L
        )
        assertEquals(1, billerStore.billers.value.size)
        assertEquals(1, txStore.transactions.value.size)
        assertEquals("usera@gmail.com", gmailStore.state.value.connectedEmail)

        // Switch to User B (+91 9876500001 test account) -> must see ZERO User A data
        activeUid = "uid_phone_test_user"
        billerStore.reloadForUser(activeUid)
        txStore.reloadForUser(activeUid)
        gmailStore.reloadForUser(activeUid)
        assertTrue(billerStore.billers.value.isEmpty())
        assertTrue(txStore.transactions.value.isEmpty())
        assertTrue(gmailStore.state.value.bills.isEmpty())
        assertEquals("", gmailStore.state.value.connectedEmail)

        // Signed-out state must also stay completely empty
        activeUid = ""
        billerStore.reloadForUser(activeUid)
        txStore.reloadForUser(activeUid)
        gmailStore.reloadForUser(activeUid)
        assertTrue(billerStore.billers.value.isEmpty())
        assertTrue(txStore.transactions.value.isEmpty())
        assertTrue(gmailStore.state.value.bills.isEmpty())

        // Switching back to User A restores ONLY User A's data
        activeUid = "uid_user_a"
        billerStore.reloadForUser(activeUid)
        txStore.reloadForUser(activeUid)
        gmailStore.reloadForUser(activeUid)
        assertEquals(listOf("biller_a"), billerStore.billers.value.map { it.id })
        assertEquals(listOf("tx_a"), txStore.transactions.value.map { it.id })
        assertEquals(listOf("g_a"), gmailStore.state.value.bills.map { it.id })
    }

    @Test
    fun merchant247ViewModel_switchToUserClearsPreviousUserContextAndStores() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var activeUid = "uid_alpha"
        val billerStore = SharedPrefsMerchant247SavedBillerStore(app) { activeUid }
        val txStore = SharedPrefsMerchant247TransactionStore(app) { activeUid }
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = ""),
            transactionStore = txStore
        )
        val vm = Merchant247ViewModel(app, repo, billerStore)

        vm.syncUserContextAndHistory("9876543210", "User Alpha", emptyList())
        billerStore.upsert(
            SavedBillerRecord(
                id = "alpha_biller",
                nickname = "Alpha Fiber",
                categoryLabel = "Broadband",
                accountNumber = "FIB001",
                brand = SavedBillerBrand.BROADBAND,
                billerId = "ACT01",
                verifiedFromApi = true
            )
        )
        assertEquals("9876543210", vm.uiState.value.userDefaultMobile)
        assertEquals(1, vm.savedBillers.value.size)

        // Switch to test phone account
        activeUid = "uid_beta"
        vm.switchToUser("uid_beta")
        assertEquals("", vm.uiState.value.userDefaultMobile)
        assertEquals("", vm.uiState.value.userDefaultName)
        assertTrue(vm.savedBillers.value.isEmpty())
        assertTrue(vm.trackedTransactions.value.isEmpty())
    }

    @Test
    fun roomDao_authenticatedUserDoesNotSeeOtherBlankOrDefaultRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.finMoneyDao()
            dao.insertOrUpdateSalary(SalaryRecord(userId = "uid_a", baseSalary = 90000.0, month = 12, year = 2026))
            dao.insertOrUpdateSalary(SalaryRecord(userId = "user_default", baseSalary = 50000.0, month = 12, year = 2026))
            dao.insertOrUpdateSalary(SalaryRecord(userId = "", baseSalary = 40000.0, month = 12, year = 2026))

            dao.insertDebit(DebitItem(userId = "uid_a", title = "A Rent", category = "Home", amount = 25000.0, dueDateDay = 5, month = 12, year = 2026))
            dao.insertDebit(DebitItem(userId = "user_default", title = "Default Bill", category = "Bills", amount = 1000.0, dueDateDay = 5, month = 12, year = 2026))
            dao.insertDebit(DebitItem(userId = "", title = "Orphan Bill", category = "Bills", amount = 500.0, dueDateDay = 5, month = 12, year = 2026))

            dao.insertOrUpdateLearnedRule(LearnedTransactionRule(userId = "uid_a", patternKey = "bescom", merchantDisplayName = "BESCOM", learnedCategory = "Bills"))
            dao.insertOrUpdateLearnedRule(LearnedTransactionRule(userId = "", patternKey = "legacy", merchantDisplayName = "Legacy", learnedCategory = "Other"))

            // Authenticated User B must see NONE of User A, default, or blank-UID records
            assertNull(dao.getSalaryRecordDirect(12, 2026, "uid_b"))
            assertTrue(dao.getDebitsForMonthDirect(12, 2026, "uid_b").isEmpty())
            assertEquals(0, dao.getDebitsCount("uid_b"))
            assertTrue(dao.getAllLearnedRulesDirect("uid_b").isEmpty())

            // Authenticated User A sees ONLY User A's records
            assertEquals(90000.0, dao.getSalaryRecordDirect(12, 2026, "uid_a")!!.baseSalary, 0.01)
            assertEquals(listOf("A Rent"), dao.getDebitsForMonthDirect(12, 2026, "uid_a").map { it.title })
            assertEquals(1, dao.getDebitsCount("uid_a"))
            assertEquals(listOf("bescom"), dao.getAllLearnedRulesDirect("uid_a").map { it.patternKey })
        } finally {
            db.close()
        }
    }
}
