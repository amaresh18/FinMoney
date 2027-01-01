package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.bank.BankTransactionParser
import com.example.data.bank.BankTxType
import com.example.data.bank.MerchantEnrichmentEngine
import com.example.data.local.AppDatabase
import com.example.data.local.FinMoneyDao
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.LearnedTransactionRule
import com.example.learning.AdaptiveLearningEngine
import com.example.learning.SimilarTransactionsManager
import com.example.service.TransactionParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoExpenseIdentificationTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: FinMoneyDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.finMoneyDao()
        AdaptiveLearningEngine.resetSessionCacheForTests()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // =========================================================================
    // POSITIVE SCENARIOS
    // =========================================================================

    @Test
    fun `positive - exact user scenario MVS ENTERPROSES edited to Groceries and Diary auto-categorizes and renames future payments ONLY for MVS ENTERPROSES`() = runBlocking {
        val userId = "user_123"
        val firstSms = "Rs. 100.00 debited from A/c XX1234 via UPI TO MVS ENTERPROSES on 08-12-26. Avl Bal: Rs. 12,450.00. Ref 432198765."

        // 1. Parse initial incoming SMS
        val parsedFirst = BankTransactionParser.parse(firstSms, "AD-HDFCBK")
        assertNotNull(parsedFirst)
        assertEquals(BankTxType.DEBIT, parsedFirst!!.type)
        assertEquals(100.0, parsedFirst.amount, 0.01)

        val extractedKey = AdaptiveLearningEngine.extractPatternKey(
            merchant = parsedFirst.merchantOrParty,
            rawText = firstSms,
            sender = "AD-HDFCBK"
        )
        assertEquals("mvs enterproses", extractedKey)

        // 2. Save as pending tx and user edits it to GROCERIES + "Diary"
        val pendingTx = BankTransactionRecord(
            userId = userId,
            cloudId = "tx_mvs_1",
            bankName = parsedFirst.bankName,
            amount = parsedFirst.amount,
            type = "DEBIT",
            category = parsedFirst.category,
            merchant = parsedFirst.merchantOrParty,
            originalText = firstSms,
            status = "PENDING"
        )
        val savedRule = AdaptiveLearningEngine.learnFromPendingEditSync(
            dao = dao,
            originalTx = pendingTx,
            newCategory = DebitCategory.GROCERIES.name,
            newTitle = "Diary"
        )
        assertNotNull(savedRule)
        assertEquals("mvs enterproses", savedRule!!.patternKey)
        assertEquals(DebitCategory.GROCERIES.name, savedRule.learnedCategory)
        assertEquals("Diary", savedRule.learnedTitle)

        // 3. Future payment TO MVS ENTERPROSES (even via different bank / amount) -> auto-categorized & auto-renamed!
        val futureMvsSms = "Dear UPI user A/C X5678 debited by Rs. 250.00 on 09-12-26 trf to MVS ENTERPROSES Refno 9988776655."
        val parsedFutureMvs = BankTransactionParser.parse(futureMvsSms, "VK-SBIINB")
        assertNotNull(parsedFutureMvs)

        val evalMvs = AdaptiveLearningEngine.evaluateAndApply(
            dao = dao,
            parsedTx = parsedFutureMvs,
            rawText = futureMvsSms,
            sender = "VK-SBIINB",
            userId = userId
        )
        assertFalse(evalMvs.isSuppressed)
        assertNotNull(evalMvs.matchedRule)
        assertEquals(DebitCategory.GROCERIES.name, evalMvs.enhancedTx!!.category)
        assertEquals("Diary", evalMvs.enhancedTx!!.merchantOrParty)

        // 4. NEGATIVE CHECK: Unrelated outgoing UPI payment from the SAME bank containing "via UPI" MUST NOT become Groceries/Diary!
        val unrelatedSms = "Rs. 500.00 debited from A/c XX1234 via UPI TO RAHUL SHARMA on 09-12-26. Avl Bal: Rs. 11,950.00. Ref 556677889."
        val parsedUnrelated = BankTransactionParser.parse(unrelatedSms, "AD-HDFCBK")
        assertNotNull(parsedUnrelated)

        val evalUnrelated = AdaptiveLearningEngine.evaluateAndApply(
            dao = dao,
            parsedTx = parsedUnrelated,
            rawText = unrelatedSms,
            sender = "AD-HDFCBK",
            userId = userId
        )
        assertFalse(evalUnrelated.isSuppressed)
        assertNull("Unrelated outgoing payment MUST NOT match MVS ENTERPROSES rule", evalUnrelated.matchedRule)
        assertNotEquals("Diary", evalUnrelated.enhancedTx!!.merchantOrParty)
        assertNotEquals(DebitCategory.GROCERIES.name, evalUnrelated.enhancedTx!!.category)
    }

    @Test
    fun `positive - editing an approved DebitItem recovers original counterparty from linked BankTransactionRecord and supports double renames`() = runBlocking {
        val userId = "user_456"
        val rawSms = "Sent Rs.100.00 From HDFC Bank A/C *1234 To MVS ENTERPROSES On 08/12/26 Ref 123456789"
        val txCloudId = "cloud_tx_mvs_99"

        dao.insertBankTransaction(
            BankTransactionRecord(
                userId = userId,
                cloudId = txCloudId,
                bankName = "HDFC Bank",
                amount = 100.0,
                type = "DEBIT",
                category = DebitCategory.GENERAL.name,
                merchant = "Mvs Enterproses",
                originalText = rawSms,
                status = "APPROVED",
                isConfirmed = true
            )
        )

        val originalDebit = DebitItem(
            id = 10L,
            userId = userId,
            title = "Mvs Enterproses",
            category = DebitCategory.GENERAL.name,
            amount = 100.0,
            notes = "Approved from HDFC Bank alert. To: MVS ENTERPROSES. Ref: 123456789 bankTx:$txCloudId"
        )

        // First edit: rename to "Diary" in GROCERIES
        val firstEdit = originalDebit.copy(title = "Diary", category = DebitCategory.GROCERIES.name)
        val rule1 = AdaptiveLearningEngine.learnFromDebitEditSync(dao, originalDebit, firstEdit)
        assertNotNull(rule1)
        assertEquals("mvs enterproses", rule1!!.patternKey)
        assertEquals("Diary", rule1.learnedTitle)
        assertEquals(DebitCategory.GROCERIES.name, rule1.learnedCategory)

        // Second edit (double rename): rename "Diary" -> "Milk & Dairy" in MILK
        val secondEdit = firstEdit.copy(title = "Milk & Dairy", category = DebitCategory.MILK.name)
        val rule2 = AdaptiveLearningEngine.learnFromDebitEditSync(dao, firstEdit, secondEdit)
        assertNotNull(rule2)
        assertEquals("mvs enterproses", rule2!!.patternKey)
        assertEquals("Milk & Dairy", rule2.learnedTitle)
        assertEquals(DebitCategory.MILK.name, rule2.learnedCategory)

        // Verify next incoming SMS to MVS ENTERPROSES picks up the latest edit
        val nextSms = "Your A/c XX1234 is debited for Rs.120.00 on 10-12-26 and credited to MVS ENTERPROSES (UPI Ref no 887766)"
        val parsedNext = BankTransactionParser.parse(nextSms, "VK-SBIINB")!!
        assertEquals(BankTxType.DEBIT, parsedNext.type)

        val eval = AdaptiveLearningEngine.evaluateAndApply(dao, parsedNext, nextSms, "VK-SBIINB", userId)
        assertEquals("Milk & Dairy", eval.enhancedTx!!.merchantOrParty)
        assertEquals(DebitCategory.MILK.name, eval.enhancedTx!!.category)
    }

    @Test
    fun `positive - various Indian bank and UPI SMS templates extract MVS ENTERPROSES consistently`() {
        val smsTemplates = listOf(
            "100rs payment TO MVS ENTERPROSES",
            "Rs. 100.00 debited from A/c XX1234 via UPI to MVS ENTERPROSES on 08-12-26. Ref 123456",
            "Sent Rs.100.00\nFrom HDFC Bank A/C *1234\nTo MVS ENTERPROSES\nOn 08/12/26",
            "A/C XX9012 debited by Rs 100.00 Info: UPI/DR/43434343/MVS ENTERPROSES/YESB/mvs@ybl",
            "INR 100.00 debited towards VPA ******8732@ybl (MVS ENTERPROSES) on 08-12-26",
            "Your A/c XX1234 is debited for Rs.100.00 on 08-12-26 and credited to MVS ENTERPROSES (UPI Ref no 123456)",
            "INR 100.00 spent on HDFC Bank Credit Card XX1234 at MVS ENTERPROSES on 08-12-26"
        )

        for (sms in smsTemplates) {
            val extracted = BankTransactionParser.extractCounterpartyFromTransactionBody(sms)
            assertEquals("Failed counterparty extraction for: $sms", "MVS ENTERPROSES", extracted.uppercase())
            val key = AdaptiveLearningEngine.extractPatternKey(merchant = "", rawText = sms, sender = "HDFC Bank")
            assertEquals("Failed pattern key for: $sms", "mvs enterproses", key)
        }
    }

    @Test
    fun `positive - legitimate known brands CRED, Vi recharge, Ola, Swiggy, VPA still extract accurately`() {
        assertEquals(
            "cred",
            AdaptiveLearningEngine.extractPatternKey("CRED", "Rs 15000 paid to CRED via UPI")
        )
        assertEquals(
            "vi",
            AdaptiveLearningEngine.extractPatternKey("Vi", "Rs 299 debited for Vi prepaid recharge")
        )
        assertEquals(
            "ola",
            AdaptiveLearningEngine.extractPatternKey("OLA CABS", "Rs 240 paid to OLA on 08-12-26")
        )
        assertEquals(
            "swiggy",
            AdaptiveLearningEngine.extractPatternKey("SWIGGY BANGALORE", "Spent Rs 290 at SWIGGY")
        )
        assertEquals(
            "rakesh.kumar@okhdfcbank",
            AdaptiveLearningEngine.extractPatternKey("", "Paid Rs 150 to rakesh.kumar@okhdfcbank using UPI")
        )
    }

    // =========================================================================
    // NEGATIVE SCENARIOS (MUST NOT FALSELY MATCH OR POLLUTE RULES)
    // =========================================================================

    @Test
    fun `negative - words containing vi, cred, ola substrings never match Vi, CRED, or Ola`() {
        // "via", "service", "savings" must NOT extract "vi"
        val viaSms = "Rs 300 debited from Savings A/c XX1234 via UPI to KAMLESH MEDICALS for service on 08-12-26"
        assertEquals("kamlesh medicals", AdaptiveLearningEngine.extractPatternKey("", viaSms, "AD-HDFCBK"))

        // "Credit Card" / "credited" must NOT extract "cred" or enrich as "CRED"
        val ccSms = "Alert: INR 2,500.00 spent on your HDFC Bank Credit Card ending 9821 at APOLLO PHARMACY. Available Limit: INR 1,45,000.00."
        val parsedCc = BankTransactionParser.parse(ccSms, "AD-HDFCCC")!!
        assertEquals("Apollo Pharmacy", parsedCc.merchantOrParty)
        assertNotEquals("CRED", parsedCc.merchantOrParty)
        assertEquals("apollo pharmacy", AdaptiveLearningEngine.extractPatternKey(parsedCc.merchantOrParty, ccSms, "AD-HDFCCC"))

        // "SOLAR" / "KOLAR" must NOT match "ola"
        val solarSms = "Rs 400 paid to SOLAR ENERGY TRADERS via UPI on 08-12-26"
        assertEquals("solar energy traders", AdaptiveLearningEngine.extractPatternKey("", solarSms, "AD-HDFCBK"))
        val enrichedSolar = MerchantEnrichmentEngine.enrich("SOLAR ENERGY TRADERS", solarSms, "AD-HDFCBK")
        assertNotEquals("Ola Cabs", enrichedSolar.cleanName)
    }

    @Test
    fun `negative - generic outgoing debit without identifiable payee produces empty key and never creates bank-wide rule`() = runBlocking {
        val genericSms = "Dear Customer, INR 500.00 debited from HDFC Bank A/c XX1234 on 08-12-26. Avl Bal: INR 20,000.00."
        val key = AdaptiveLearningEngine.extractPatternKey(
            merchant = "Bank Transaction",
            rawText = genericSms,
            sender = "AD-HDFCBK"
        )
        assertEquals("Generic debit without payee must return empty pattern key", "", key)

        // Even if user edits this generic debit, NO rule should be saved for "hdfc" or "bank transaction"
        val genericTx = BankTransactionRecord(
            userId = "user_1",
            bankName = "HDFC Bank",
            amount = 500.0,
            type = "DEBIT",
            merchant = "Bank Transaction",
            category = "GENERAL",
            originalText = genericSms
        )
        val rule = AdaptiveLearningEngine.learnFromPendingEditSync(
            dao = dao,
            originalTx = genericTx,
            newCategory = DebitCategory.GROCERIES.name,
            newTitle = "Diary"
        )
        assertNull("Should NOT create a learned rule when SMS has no identifiable payee", rule)
        assertTrue(dao.getAllLearnedRulesDirect("user_1").isEmpty())
    }

    @Test
    fun `negative - legacy poisoned rules in DB (vi, hdfcbank, upi, bank transaction) are auto-purged and never applied`() = runBlocking {
        val userId = "user_legacy"

        // Simulate legacy poisoned rules already sitting in user's Room DB from older build
        dao.insertOrUpdateLearnedRule(
            LearnedTransactionRule(
                userId = userId,
                patternKey = "vi",
                merchantDisplayName = "Diary",
                learnedCategory = DebitCategory.GROCERIES.name,
                learnedTitle = "Diary"
            )
        )
        dao.insertOrUpdateLearnedRule(
            LearnedTransactionRule(
                userId = userId,
                patternKey = "hdfcbank",
                merchantDisplayName = "HDFC Bank",
                learnedCategory = DebitCategory.GROCERIES.name,
                learnedTitle = "Diary"
            )
        )
        dao.insertOrUpdateLearnedRule(
            LearnedTransactionRule(
                userId = userId,
                patternKey = "bank transaction",
                merchantDisplayName = "Bank Transaction",
                learnedCategory = DebitCategory.GROCERIES.name,
                learnedTitle = "Diary"
            )
        )
        // Plus one valid legitimate rule that MUST survive cleanup
        dao.insertOrUpdateLearnedRule(
            LearnedTransactionRule(
                userId = userId,
                patternKey = "mvs enterproses",
                merchantDisplayName = "MVS ENTERPROSES",
                learnedCategory = DebitCategory.GROCERIES.name,
                learnedTitle = "Diary"
            )
        )

        val outgoingSms = "Rs. 750.00 debited from HDFC Bank A/c XX1234 via UPI to ANITA ELECTRONICS on 09-12-26."
        val parsed = BankTransactionParser.parse(outgoingSms, "AD-HDFCBK")!!

        val result = AdaptiveLearningEngine.evaluateAndApply(dao, parsed, outgoingSms, "AD-HDFCBK", userId)
        assertNull("Poisoned legacy rules must NOT match unrelated outgoing payment", result.matchedRule)
        assertNotEquals("Diary", result.enhancedTx!!.merchantOrParty)

        // Confirm poisoned rules were purged while legitimate MVS rule survived
        val remainingRules = dao.getAllLearnedRulesDirect(userId)
        assertEquals(1, remainingRules.size)
        assertEquals("mvs enterproses", remainingRules.first().patternKey)
    }

    @Test
    fun `negative - incoming CREDIT refund from same payee does not get overwritten by DEBIT expense category`() = runBlocking {
        val userId = "user_credit"
        dao.insertOrUpdateLearnedRule(
            LearnedTransactionRule(
                userId = userId,
                patternKey = "mvs enterproses",
                merchantDisplayName = "MVS ENTERPROSES",
                learnedCategory = DebitCategory.GROCERIES.name,
                learnedTitle = "Diary"
            )
        )

        val refundSms = "Rs. 100.00 credited to your A/c XX1234 from MVS ENTERPROSES as refund on 10-12-26."
        val parsed = BankTransactionParser.parse(refundSms, "AD-HDFCBK")!!
        assertEquals(BankTxType.CREDIT, parsed.type)

        val eval = AdaptiveLearningEngine.evaluateAndApply(dao, parsed, refundSms, "AD-HDFCBK", userId)
        assertNull("Debit expense rule should not override incoming CREDIT transaction", eval.matchedRule)
        assertNotEquals(DebitCategory.GROCERIES.name, eval.enhancedTx!!.category)
    }

    @Test
    fun `negative - dual SIM carrier notification title Airtel does not override payee MVS ENTERPROSES`() {
        val sms = "Rs. 100.00 debited from A/c XX1234 via UPI to MVS ENTERPROSES on 08-12-26."
        val parsed = TransactionParser.parse(rawText = sms, senderOrTitle = "Airtel")
        assertNotEquals("Airtel", parsed.merchantName)
        assertEquals(
            "mvs enterproses",
            AdaptiveLearningEngine.extractPatternKey(parsed.merchantName, sms, "Airtel")
        )
    }

    @Test
    fun `negative - SimilarTransactionsManager only groups same counterparty and never matches unrelated via UPI transactions`() {
        val mvs1 = BankTransactionRecord(
            id = 1L,
            bankName = "HDFC Bank",
            merchant = "Mvs Enterproses",
            amount = 100.0,
            category = "GENERAL",
            originalText = "Rs 100 debited from A/c XX1234 via UPI to MVS ENTERPROSES on 08-12-26"
        )
        val mvs2 = BankTransactionRecord(
            id = 2L,
            bankName = "HDFC Bank",
            merchant = "Mvs Enterproses",
            amount = 200.0,
            category = "GENERAL",
            originalText = "Rs 200 debited from A/c XX1234 via UPI to MVS ENTERPROSES on 09-12-26"
        )
        val rahul = BankTransactionRecord(
            id = 3L,
            bankName = "HDFC Bank",
            merchant = "Rahul Sharma",
            amount = 500.0,
            category = "GENERAL",
            originalText = "Rs 500 debited from A/c XX1234 via UPI to RAHUL SHARMA on 09-12-26"
        )
        val genericDebit = BankTransactionRecord(
            id = 4L,
            bankName = "HDFC Bank",
            merchant = "Bank Transaction",
            amount = 300.0,
            category = "GENERAL",
            originalText = "Rs 300 debited from A/c XX1234 on 09-12-26. Avl Bal Rs 5000."
        )

        val prompt = SimilarTransactionsManager.findSimilarForPendingTx(
            editedTx = mvs1,
            newCategory = DebitCategory.GROCERIES.name,
            newTitle = "Diary",
            pendingList = listOf(mvs1, mvs2, rahul, genericDebit),
            debitList = emptyList()
        )

        assertNotNull(prompt)
        assertEquals("mvs enterproses", prompt!!.patternKey)
        assertEquals("Only the other MVS ENTERPROSES transaction should match", 1, prompt.candidates.size)
        assertEquals("tx_2", prompt.candidates.first().id)
    }

    @Test
    fun `positive - modifying existing debit teaches category and alias for newly created transactions`() = runBlocking {
        val userId = "user_mod_learn"
        val oldItem = DebitItem(
            id = 55L,
            userId = userId,
            title = "Payee 99812",
            category = DebitCategory.GENERAL.name,
            amount = 450.0,
            month = 12,
            year = 2026,
            notes = "Paid via UPI"
        )
        val modifiedItem = oldItem.copy(
            title = "Sharma Kirana",
            category = DebitCategory.GROCERIES.name,
            tags = "Monthly Ration,Staples"
        )

        val learnedRule = AdaptiveLearningEngine.learnFromDebitEditSync(
            dao = dao,
            oldItem = oldItem,
            newItem = modifiedItem
        )
        assertNotNull(learnedRule)

        // New manual DebitItem created later with default/GENERAL category using either renamed or original title
        val newByRenamedTitle = DebitItem(
            userId = userId,
            title = "Sharma Kirana",
            category = DebitCategory.GENERAL.name,
            amount = 320.0,
            month = 12,
            year = 2026
        )
        val categorizedRenamed = AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(dao, newByRenamedTitle)
        assertEquals(DebitCategory.GROCERIES.name, categorizedRenamed.category)
        assertEquals("Monthly Ration,Staples", categorizedRenamed.tags)

        val newByOriginalTitle = DebitItem(
            userId = userId,
            title = "Payee 99812",
            category = "",
            amount = 180.0,
            month = 12,
            year = 2026
        )
        val categorizedOriginal = AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(dao, newByOriginalTitle)
        assertEquals(DebitCategory.GROCERIES.name, categorizedOriginal.category)
    }

    @Test
    fun `positive - income modification learns category for newly created income sources without polluting debits`() = runBlocking {
        val userId = "user_inc_learn"
        AdaptiveLearningEngine.learnFromIncomeModification(
            title = "Acme Software Pvt Ltd",
            oldTitle = "NEFT Inward",
            category = "SALARY"
        )

        // Subsequent income source starting as OTHER resolves to SALARY
        val inferredIncomeCat = AdaptiveLearningEngine.inferLearnedIncomeCategory(
            title = "Acme Software Pvt Ltd",
            currentCategory = "OTHER"
        )
        assertEquals("SALARY", inferredIncomeCat)

        // Negative guard: expense suggestion must never assign pure income category SALARY to a new expense
        val expenseSuggestion = AdaptiveLearningEngine.suggestCategoryForTitleInput(
            title = "Acme Software Pvt Ltd",
            learnedRules = emptyList(),
            historicalDebits = emptyList()
        )
        assertNotEquals("SALARY", expenseSuggestion?.categoryKey)

        // Manual DebitItem safety check
        val newDebit = AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(
            dao,
            DebitItem(userId = userId, title = "Acme Software Pvt Ltd", category = DebitCategory.GENERAL.name, amount = 100.0)
        )
        assertNotEquals("SALARY", newDebit.category)
    }

    @Test
    fun `identifyBank never maps CREDITED to CRED and maps NPS PRAN on Airtel SIM to NPS Account`() {
        val creditBank = BankTransactionParser.identifyBank(
            senderOrTitle = "Alerts",
            text = "Rs 14,500 credited to your account"
        )
        assertNotEquals("CRED", creditBank)
        assertFalse("CREDITED must not match CRED", creditBank.equals("CRED", ignoreCase = true))

        val hdfcCredit = BankTransactionParser.identifyBank(
            senderOrTitle = "PhonePe",
            text = "Rs 14,500 credited to HDFC Bank A/c XX0989 via PhonePe"
        )
        assertEquals("HDFC Bank", hdfcCredit)

        val npsCredit = BankTransactionParser.identifyBank(
            senderOrTitle = "Airtel",
            text = "Contribution of Rs 10,841 credited to NPS PRAN XX6474 Avl Bal Rs 2,232"
        )
        assertEquals("NPS Account", npsCredit)

        val realAirtel = BankTransactionParser.identifyBank(
            senderOrTitle = "Airtel Payments Bank",
            text = "Rs 500 credited to your Airtel Payments Bank A/c XX4321"
        )
        assertEquals("Airtel Payments Bank", realAirtel)
    }
}
