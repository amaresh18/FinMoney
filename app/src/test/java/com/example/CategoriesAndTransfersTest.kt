package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.bank.BankTxType
import com.example.data.bank.TransferClassifier
import com.example.data.bank.TransferKind
import com.example.data.local.AppDatabase
import com.example.data.local.Converters
import com.example.data.model.BankTransactionRecord
import com.example.data.model.CategoryFallbackResolver
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.LearnedTransactionRule
import com.example.ui.components.debitCategoryDisplayLabel
import com.example.ui.components.debitCategoryFilterKey
import androidx.compose.material.icons.filled.Category
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CategoriesAndTransfersTest {

    @Test
    fun builtInCategoriesRemainDistinct_andUnknownCategoriesFallBackToGeneral() {
        val converters = Converters()

        assertEquals(DebitCategory.UTILITIES, CategoryFallbackResolver.resolveCategory("UTILITIES"))
        assertEquals(DebitCategory.DINING, CategoryFallbackResolver.resolveCategory("DINING"))
        assertEquals(DebitCategory.SUBSCRIPTION, CategoryFallbackResolver.resolveCategory("SUBSCRIPTION"))
        assertEquals(DebitCategory.NEWSPAPER, CategoryFallbackResolver.resolveCategory("NEWSPAPER"))
        assertEquals(DebitCategory.LOAN, CategoryFallbackResolver.resolveCategory("LOAN"))
        assertEquals(DebitCategory.DEBT_REPAY, CategoryFallbackResolver.resolveCategory("DEBT_REPAY"))
        assertEquals(DebitCategory.TRANSPORT, CategoryFallbackResolver.resolveCategory("TRANSPORT"))
        assertEquals(DebitCategory.TOURS, CategoryFallbackResolver.resolveCategory("TOURS"))
        assertEquals(DebitCategory.HOSPITAL, CategoryFallbackResolver.resolveCategory("HOSPITAL"))
        assertEquals(DebitCategory.MILK, CategoryFallbackResolver.resolveCategory("MILK"))
        assertEquals(DebitCategory.HOSTEL_FEES, CategoryFallbackResolver.resolveCategory("HOSTEL_FEES"))
        assertEquals(DebitCategory.SAVING, CategoryFallbackResolver.resolveCategory("SAVING"))
        assertEquals(DebitCategory.LENDING, CategoryFallbackResolver.resolveCategory("LENDING"))
        assertTrue(CategoryFallbackResolver.LEGACY_CATEGORY_SQL_MAP.isEmpty())

        // Unknown / blank values always safely fall back to GENERAL
        assertEquals(DebitCategory.GENERAL, CategoryFallbackResolver.resolveCategory("COMPLETELY_REMOVED_CAT"))
        assertEquals(DebitCategory.GENERAL, CategoryFallbackResolver.resolveCategory(""))
        assertEquals(DebitCategory.GENERAL, converters.toDebitCategory("NON_EXISTENT_ENUM"))

        // Helper functions preserve MILK as its own active category
        val milkItem = DebitItem(category = "MILK", title = "Daily Milk", amount = 60.0)
        assertEquals(DebitCategory.MILK.name, debitCategoryFilterKey(milkItem))
        assertEquals("Milk & Dairy", debitCategoryDisplayLabel(milkItem))

        // Custom category key is preserved while active
        val customItem = DebitItem(category = DebitCategory.CUSTOM.name, customCategoryName = "Pets", amount = 500.0)
        assertEquals("CUSTOM:Pets", debitCategoryFilterKey(customItem))
        assertEquals("Pets", debitCategoryDisplayLabel(customItem))
    }

    @Test
    fun roomDao_keepsBuiltInCategoriesIntactAndFallsBackDeletedCustomCategoriesSafely() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.finMoneyDao()
            val uid = "uid_cat_test"

            dao.insertDebit(DebitItem(userId = uid, title = "Daily Milk", category = "MILK", amount = 45.0, month = 12, year = 2026))
            dao.insertDebit(DebitItem(userId = uid, title = "Vet Visit", category = DebitCategory.CUSTOM.name, customCategoryName = "Pets", amount = 900.0, month = 12, year = 2026))
            dao.insertOrUpdateLearnedRule(
                LearnedTransactionRule(
                    userId = uid,
                    patternKey = "vet clinic",
                    learnedCategory = DebitCategory.CUSTOM.name,
                    learnedCustomCategoryName = "Pets"
                )
            )

            // No automatic merge happens for built-in categories
            CategoryFallbackResolver.LEGACY_CATEGORY_SQL_MAP.forEach { (legacy, target) ->
                dao.migrateLegacyDebitCategory(legacy, target)
            }
            val currentDebits = dao.getDebitsForMonthDirect(12, 2026, uid)
            assertEquals(DebitCategory.MILK.name, currentDebits.first { it.title == "Daily Milk" }.category)

            // Delete custom category "Pets" -> fallback to GENERAL on debits & learned rules
            val moved = dao.fallbackCustomCategoryOnDebits("Pets", DebitCategory.GENERAL.name, uid)
            dao.fallbackCustomCategoryOnLearnedRules("Pets", DebitCategory.GENERAL.name, uid)

            assertEquals(1, moved)
            val updatedPetDebit = dao.getDebitsForMonthDirect(12, 2026, uid).first { it.title == "Vet Visit" }
            assertEquals(DebitCategory.GENERAL.name, updatedPetDebit.category)
            assertEquals("", updatedPetDebit.customCategoryName)

            val updatedRule = dao.getAllLearnedRulesDirect(uid).first { it.patternKey == "vet clinic" }
            assertEquals(DebitCategory.GENERAL.name, updatedRule.learnedCategory)
            assertEquals("", updatedRule.learnedCustomCategoryName)
        } finally {
            db.close()
        }
    }

    @Test
    fun transferClassifier_detectsSelfTransfersAndPeerTransfersAccurately() {
        val now = 1_760_000_000_000L

        // 1. Explicit self-transfer keyword
        val explicitSelf = TransferClassifier.classify(
            rawText = "Rs 15,000 debited from A/c XX1234 transfer to self via IMPS Ref 112233",
            merchantOrParty = "Self",
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            amount = 15000.0,
            type = BankTxType.DEBIT,
            timestamp = now
        )
        assertEquals(TransferKind.SELF_TRANSFER, explicitSelf.kind)
        assertEquals(DebitCategory.SELF_TRANSFER.name, explicitSelf.suggestedCategory)

        // 2. Destination account matches user's other tracked account
        val ownAccountMatch = TransferClassifier.classify(
            rawText = "INR 5,000.00 debited from A/c XX1234 and credited to A/c XX5678 on 27-12-26",
            merchantOrParty = "",
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            amount = 5000.0,
            type = BankTxType.DEBIT,
            timestamp = now,
            ownedAccountLast4s = setOf("1234", "5678")
        )
        assertEquals(TransferKind.SELF_TRANSFER, ownAccountMatch.kind)
        assertEquals("5678", ownAccountMatch.matchedOwnAccountLast4)

        // 3. Paired debit + credit across two different accounts within 30 minutes
        val priorDebit = BankTransactionRecord(
            id = 42L,
            bankName = "HDFC Bank",
            accountNumberLast4 = "1234",
            amount = 10000.0,
            type = "DEBIT",
            status = "PENDING",
            timestamp = now - 60_000L
        )
        val pairedCredit = TransferClassifier.classify(
            rawText = "Rs 10,000 credited to your SBI A/c XX9988 via IMPS",
            merchantOrParty = "",
            bankName = "State Bank of India",
            accountLast4 = "9988",
            amount = 10000.0,
            type = BankTxType.CREDIT,
            timestamp = now,
            recentTransactions = listOf(priorDebit)
        )
        assertEquals(TransferKind.SELF_TRANSFER, pairedCredit.kind)
        assertEquals(42L, pairedCredit.matchedCounterpartId)

        // 4. Credit card bill payment treated as internal transfer
        val ccBill = TransferClassifier.classify(
            rawText = "Rs 8,400 debited from A/c XX1234 towards credit card bill payment",
            merchantOrParty = "",
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            amount = 8400.0,
            type = BankTxType.DEBIT,
            timestamp = now
        )
        assertEquals(TransferKind.SELF_TRANSFER, ccBill.kind)

        // 5. Personal UPI VPA -> Peer Transfer (P2P)
        val p2pVpa = TransferClassifier.classify(
            rawText = "Rs 750 debited via UPI to rahul.k@okaxis Ref 9988776655",
            merchantOrParty = "rahul.k@okaxis",
            bankName = "ICICI Bank",
            accountLast4 = "4321",
            amount = 750.0,
            type = BankTxType.DEBIT,
            timestamp = now
        )
        assertEquals(TransferKind.PEER_TRANSFER, p2pVpa.kind)
        assertEquals(DebitCategory.PEER_TRANSFER.name, p2pVpa.suggestedCategory)

        // 6. Phone-number UPI handle -> Peer Transfer (P2P)
        val p2pPhone = TransferClassifier.classify(
            rawText = "Paid Rs 500 to 9876543210@ybl via UPI",
            merchantOrParty = "9876543210@ybl",
            bankName = "Axis Bank",
            accountLast4 = "3344",
            amount = 500.0,
            type = BankTxType.DEBIT,
            timestamp = now
        )
        assertEquals(TransferKind.PEER_TRANSFER, p2pPhone.kind)

        // 7. Verified merchant must NOT be reclassified as P2P transfer
        val merchantTx = TransferClassifier.classify(
            rawText = "Rs 420 debited via UPI to swiggy.payu@icici",
            merchantOrParty = "Swiggy",
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            amount = 420.0,
            type = BankTxType.DEBIT,
            timestamp = now,
            currentCategory = DebitCategory.OUTSIDE_FOOD.name
        )
        assertEquals(TransferKind.NONE, merchantTx.kind)

        // 8. Corporate/enterprise name must NOT be treated as person-to-person transfer
        val enterpriseTx = TransferClassifier.classify(
            rawText = "Rs 100 debited via UPI to MVS ENTERPRISES",
            merchantOrParty = "MVS ENTERPRISES",
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            amount = 100.0,
            type = BankTxType.DEBIT,
            timestamp = now
        )
        assertEquals(TransferKind.NONE, enterpriseTx.kind)

        assertNotNull(DebitCategory.SELF_TRANSFER)
        assertTrue(CategoryFallbackResolver.isSelfTransferCategory("SELF_TRANSFER"))
        assertTrue(CategoryFallbackResolver.isPeerTransferCategory("PEER_TRANSFER"))
    }

    @Test
    fun transactionCategoryIcons_mapEveryDebitIncomeDisplayLabelAndCustomChoice() {
        val fallbackGeneric = androidx.compose.material.icons.Icons.Filled.Category

        // Every built-in DebitCategory enum key AND its display label must map to a non-generic icon
        DebitCategory.entries
            .filter { it != DebitCategory.CUSTOM }
            .forEach { cat ->
                val byEnum = com.example.ui.components.getCategoryIcon(cat.name)
                val displayLabel = CategoryFallbackResolver.displayLabel(cat.name)
                val byLabel = com.example.ui.components.getCategoryIcon(displayLabel)
                assertNotEquals("Expected specific icon for ${cat.name}", fallbackGeneric, byEnum)
                assertEquals("Expected displayLabel '$displayLabel' icon to match ${cat.name}", byEnum, byLabel)
            }

        // Every CommonEntryValidator expense category display name must map cleanly
        com.example.ui.entry.CommonEntryValidator.standardExpenseCategories().forEach { meta ->
            val byKey = com.example.ui.components.getCategoryIcon(meta.key)
            val byDisplay = com.example.ui.components.getCategoryIcon(meta.displayName)
            assertNotEquals("Expected specific icon for ${meta.key}", fallbackGeneric, byKey)
            assertNotEquals("Expected specific icon for ${meta.displayName}", fallbackGeneric, byDisplay)
        }

        // Every IncomeCategory enum key & label must map to a non-generic icon
        com.example.data.model.IncomeCategory.entries.forEach { inc ->
            val label = com.example.ui.entry.CommonEntryValidator.incomeCategoryLabel(inc)
            assertNotEquals("Expected specific icon for income ${inc.name}", fallbackGeneric, com.example.ui.components.getCategoryIcon(inc.name))
            assertNotEquals("Expected specific icon for income label $label", fallbackGeneric, com.example.ui.components.getCategoryIcon(label))
        }
        assertNotEquals(fallbackGeneric, com.example.ui.components.getCategoryIcon("Others"))
        assertNotEquals(fallbackGeneric, com.example.ui.components.getCategoryIcon("Income"))

        // Semantic distinctness between closely related categories
        assertNotEquals(
            com.example.ui.components.getCategoryIcon(DebitCategory.PHARMACY.name),
            com.example.ui.components.getCategoryIcon(DebitCategory.HOSPITAL.name)
        )
        assertNotEquals(
            com.example.ui.components.getCategoryIcon(DebitCategory.CHIT.name),
            com.example.ui.components.getCategoryIcon(DebitCategory.SAVING.name)
        )
        assertNotEquals(
            com.example.ui.components.getCategoryIcon(DebitCategory.EMI.name),
            com.example.ui.components.getCategoryIcon("credit_card")
        )
        assertNotEquals(
            com.example.ui.components.getCategoryIcon(DebitCategory.OTT.name),
            com.example.ui.components.getCategoryIcon(DebitCategory.SUBSCRIPTION.name)
        )

        // Every customCategoryIconChoices entry (except intentional General "Category") must round-trip cleanly
        com.example.ui.components.customCategoryIconChoices.forEach { choice ->
            val resolved = com.example.ui.components.categoryIconFromStoredName(choice.iconName)
            assertEquals("Mismatch for stored icon ${choice.iconName}", choice.icon, resolved)
        }
    }
}
