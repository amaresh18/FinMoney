package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.bank.BankTxType
import com.example.data.bank.ParsedBankTransaction
import com.example.data.local.AppDatabase
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.TransactionType
import com.example.service.BankSyncManager
import com.example.service.BankTransactionDeduplicator
import com.example.service.TransactionParser
import com.example.service.ai.LocalDecisionGateway
import com.example.service.ai.LocalDecisionTriageResult
import com.example.service.ai.LocalLlmBackendStatus
import com.example.service.ai.LocalPromptGateway
import com.example.service.ai.OnDeviceGenAiLlmEngine
import com.example.service.ai.OnDeviceMessageSlmEngine
import com.example.service.ai.SemanticDuplicateVerdict
import com.example.service.ai.SlmIntent
import com.example.service.ai.TransactionAiClassifier
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnDeviceSlmParserTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        OnDeviceMessageSlmEngine.resetForTests()
        OnDeviceGenAiLlmEngine.resetForTests()
        OnDeviceMessageSlmEngine.init(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        OnDeviceMessageSlmEngine.resetForTests()
        OnDeviceGenAiLlmEngine.resetForTests()
        db.close()
    }

    @Test
    fun `lazy load, bounded cache cap, and low-memory trim behave safely`() {
        // Nothing allocated eagerly before first prediction
        assertFalse(OnDeviceMessageSlmEngine.isWeightsLoadedInMemory())

        // Run > 80 unique predictions to verify bounded 64-entry LRU cache
        for (i in 1..85) {
            val res = OnDeviceMessageSlmEngine.predict(
                rawText = "Rs ${100 + i}.00 debited from A/C **1234 via UPI to SWIGGY order $i",
                senderOrTitle = "HDFCBK"
            )
            assertEquals(SlmIntent.DEBIT, res.intent)
        }
        assertTrue(OnDeviceMessageSlmEngine.isWeightsLoadedInMemory())
        assertTrue(
            "Cache must stay capped at <= 64 entries, was ${OnDeviceMessageSlmEngine.cacheSizeForTests()}",
            OnDeviceMessageSlmEngine.cacheSizeForTests() <= 64
        )

        // Simulate Android OS low memory callback -> frees weights and cache cleanly
        @Suppress("DEPRECATION")
        OnDeviceMessageSlmEngine.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertFalse(OnDeviceMessageSlmEngine.isWeightsLoadedInMemory())
        assertEquals(0, OnDeviceMessageSlmEngine.cacheSizeForTests())

        // Seamless lazy reload on next prediction
        val reloadRes = OnDeviceMessageSlmEngine.predict(
            rawText = "INR 85,000 credited to A/C **9876 by NEFT salary",
            senderOrTitle = "SBIN"
        )
        assertTrue(OnDeviceMessageSlmEngine.isWeightsLoadedInMemory())
        assertEquals(SlmIntent.CREDIT, reloadRes.intent)
        assertEquals(com.example.data.model.IncomeCategory.SALARY.name, reloadRes.category)
    }

    @Test
    fun `slm classifies valid debit, third-party credit wording as debit, salary credit, and refund credit`() = runBlocking {
        // 1. Standard food delivery debit
        val swiggy = TransactionAiClassifier.classify(
            rawText = "INR 450.00 debited from A/C **1234 to SWIGGY on 09-OCT-26. Avl Bal: INR 35,420.50. Ref 44332211.",
            senderOrTitle = "AD-HDFCBK"
        )
        assertTrue(swiggy.isFinancial)
        assertEquals(TransactionType.DEBIT, swiggy.type)
        assertEquals(450.0, swiggy.amount, 0.01)
        assertEquals("OUTSIDE_FOOD", swiggy.category)
        assertEquals("ON_DEVICE_SLM", swiggy.source)

        // 2. Ambiguous SMS containing both "debited" and "credited to <payee>" MUST remain DEBIT
        val thirdPartyCreditSms = "Your A/c XX1234 is debited for Rs.120.00 on 10-12-26 and credited to MVS ENTERPROSES (UPI Ref no 887766)"
        val thirdParty = TransactionAiClassifier.classify(thirdPartyCreditSms, "VK-SBIINB")
        assertTrue(thirdParty.isFinancial)
        assertEquals(TransactionType.DEBIT, thirdParty.type)
        assertEquals(120.0, thirdParty.amount, 0.01)

        // 3. Salary credit
        val salary = TransactionAiClassifier.classify(
            rawText = "INR 92,000.00 credited to A/C **9876 by NEFT salary from ACME CORP.",
            senderOrTitle = "HDFCBK"
        )
        assertTrue(salary.isFinancial)
        assertEquals(TransactionType.CREDIT, salary.type)
        assertEquals("SALARY", salary.category)

        // 4. Settled cashback/refund credit
        val refund = TransactionAiClassifier.classify(
            rawText = "Rs 799.00 refunded and credited to your A/c XX4321 from AMAZON.",
            senderOrTitle = "ICICIB"
        )
        assertTrue(refund.isFinancial)
        assertEquals(TransactionType.CREDIT, refund.type)
        assertEquals("REFUND", refund.category)
    }

    @Test
    fun `high-recall fail-open triage retains unusual legitimate bank, card, and UPI alerts`() = runBlocking {
        val legitSamples = listOf(
            Triple("HDFCBK", "Your HDFC Card xx1234 used for Rs 450 at BLUE TOKAI on 12-OCT-26.", 450.0),
            Triple("ICICIB", "Alert: INR 899 deducted from A/C XX1234 for monthly subscription.", 899.0),
            Triple("IDFCFB", "IDFC FIRST Card XX9910 swiped for Rs. 1,250.00 at HPCL PETROL PUMP.", 1250.0),
            Triple("AXISBK", "Rs. 2,100.00 utilized on Axis Card XX8811 at APOLLO PHARMACY.", 2100.0)
        )

        for ((sender, body, expectedAmount) in legitSamples) {
            val pred = OnDeviceMessageSlmEngine.predict(rawText = body, senderOrTitle = sender)
            assertFalse("Must NOT drop legitimate bank alert '$body' (${pred.rejectReason})", pred.isInvalidEntry)
            assertEquals(SlmIntent.DEBIT, pred.intent)

            val classified = TransactionAiClassifier.classify(rawText = body, senderOrTitle = sender)
            assertTrue("Expected isFinancial=true for '$body'", classified.isFinancial)
            assertEquals(expectedAmount, classified.amount, 0.01)

            val local = TransactionParser.parse(body, sender)
            val (_, refinedTx) = TransactionAiClassifier.refineOnDevice(
                rawText = body,
                senderOrTitle = sender,
                sourcePackage = "",
                timestamp = System.currentTimeMillis(),
                local = local,
                parsed = local.toParsedBankTransaction()
            )
            assertNotNull("Expected non-null ParsedBankTransaction for '$body'", refinedTx)
        }
    }

    @Test
    fun `gemini nano gateway classifies unusual alert in foreground and skips background safely`() = runBlocking {
        var decideCalls = 0
        var promptCalls = 0

        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult {
                decideCalls++
                return LocalDecisionTriageResult(
                    isSettledTransaction = true,
                    settledProbability = 0.91f,
                    intent = SlmIntent.DEBIT,
                    intentConfidence = 0.93f,
                    nonFinancialProbability = 0.02f,
                    category = DebitCategory.OUTSIDE_FOOD.name,
                    categoryConfidence = 0.89f
                )
            }
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String {
                promptCalls++
                return """{"is_financial":true,"type":"DEBIT","amount":450.0,"merchant":"Blue Tokai","category":"OUTSIDE_FOOD","account_last4":"1234","balance":null,"reason":""}"""
            }
            override fun close() = Unit
        }

        // Backgrounded -> MUST skip AICore without wasting battery
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = false)
        val bgResult = OnDeviceGenAiLlmEngine.analyzeTransactionMessage(
            rawText = "Your HDFC Card xx1234 used for Rs 450 at BLUE TOKAI",
            senderOrTitle = "HDFCBK"
        )
        assertNull(bgResult)
        assertEquals(0, decideCalls)

        // Foregrounded -> uses real Gemini Nano Decision + Prompt path
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)
        val fgResult = TransactionAiClassifier.classify(
            rawText = "Your HDFC Card xx1234 used for Rs 450 at BLUE TOKAI",
            senderOrTitle = "HDFCBK"
        )
        assertTrue(fgResult.isFinancial)
        assertEquals("Blue Tokai", fgResult.merchant)
        assertEquals("OUTSIDE_FOOD", fgResult.category)
        assertEquals(450.0, fgResult.amount, 0.01)
        assertTrue(fgResult.source.startsWith("GEMINI_NANO"))
        assertTrue(decideCalls >= 1)
        assertTrue(promptCalls >= 1)
    }

    @Test
    fun `gemini nano gateway respects battery quota cooldown without spin retry`() = runBlocking {
        var calls = 0
        val quotaDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult? {
                calls++
                throw GenAiException(
                    RuntimeException("Battery quota exceeded"),
                    GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED,
                    Duration.ofMinutes(30)
                )
            }
            override fun close() = Unit
        }
        val unusedPrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.UNAVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf()
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String? = null
            override fun close() = Unit
        }

        OnDeviceGenAiLlmEngine.setGatewaysForTests({ quotaDecision }, { unusedPrompt }, forceForeground = true)
        val first = OnDeviceGenAiLlmEngine.analyzeTransactionMessage("Rs 500 debited from A/C XX1234", "HDFCBK")
        assertNull(first)
        assertEquals(LocalLlmBackendStatus.COOLDOWN, OnDeviceGenAiLlmEngine.status.value)
        assertTrue(OnDeviceGenAiLlmEngine.isCooldownActive())

        // Second call during cooldown MUST not hit AICore again
        val second = OnDeviceGenAiLlmEngine.analyzeTransactionMessage("Rs 700 debited from A/C XX1234", "HDFCBK")
        assertNull(second)
        assertEquals(1, calls)

        // TransactionAiClassifier still succeeds via fail-open local SLM!
        val fallbackRes = TransactionAiClassifier.classify("Rs 700 debited from A/C XX1234 to SWIGGY", "HDFCBK")
        assertTrue(fallbackRes.isFinancial)
        assertEquals(700.0, fallbackRes.amount, 0.01)
    }

    @Test
    fun `slm strictly blocks invalid messages to prevent false pending entries`() = runBlocking {
        val invalidSamples = listOf(
            "HDFCBK" to "584920 is your secret OTP for NetBanking login. Valid for 10 mins. Do not share.",
            "SWIGGY" to "Your Swiggy order of Rs. 450 is on the way! Driver is on the way.",
            "ZOMATO" to "Valet has picked up your order worth ₹320. Track your order live.",
            "BESCOM" to "Your electricity bill of Rs 1,450 is generated. Due date 28-OCT. Pay before due date to avoid late fee.",
            "HDFCBK" to "Congratulations! You are eligible for a pre-approved personal loan of Rs 5,00,000. Apply now!",
            "PhonePe" to "You won a scratch card worth up to ₹500 cashback! Tap to claim now.",
            "Airtel" to "Daily data quota exhausted! Plan expires tomorrow. Recharge with ₹299 now.",
            "Google Pay" to "Rahul Sharma has requested ₹1,200 on UPI. Tap to pay and approve request.",
            "ICICIB" to "Transaction of Rs 2,500 at Amazon failed due to insufficient funds and was declined.",
            "WhatsApp" to "Hey, can you gpay me Rs 500 bucks for yesterday dinner?",
            "Amazon" to "Festival Mega Sale! Save up to Rs 2,000 using code SAVE50. Hurry, limited time offer!"
        )

        for ((sender, body) in invalidSamples) {
            val pred = OnDeviceMessageSlmEngine.predict(rawText = body, senderOrTitle = sender)
            assertTrue("Expected INVALID_OR_PROMO veto for '$body', got ${pred.intent}", pred.isInvalidEntry)

            val classified = TransactionAiClassifier.classify(rawText = body, senderOrTitle = sender)
            assertFalse("Expected isFinancial=false for '$body'", classified.isFinancial)

            val local = TransactionParser.parse(body, sender)
            val (_, refinedTx) = TransactionAiClassifier.refineOnDevice(
                rawText = body,
                senderOrTitle = sender,
                sourcePackage = "",
                timestamp = System.currentTimeMillis(),
                local = local,
                parsed = local.toParsedBankTransaction()
            )
            assertNull("Expected null ParsedBankTransaction for invalid alert '$body'", refinedTx)
        }
    }

    @Test
    fun `slm separates balance-only alert without generating false debit or credit`() {
        val balMsg = "Available balance in A/C XX0989 as on 12-OCT-26 is Rs. 34,210.50."
        val pred = OnDeviceMessageSlmEngine.predict(rawText = balMsg, senderOrTitle = "HDFCBK")
        assertEquals(SlmIntent.BALANCE_ONLY, pred.intent)
        assertFalse(pred.isInvalidEntry)

        val local = TransactionParser.parse(balMsg, "HDFCBK")
        val (refinedParse, refinedTx) = TransactionAiClassifier.refineOnDevice(
            rawText = balMsg,
            senderOrTitle = "HDFCBK",
            sourcePackage = "",
            timestamp = System.currentTimeMillis(),
            local = local,
            parsed = null
        )
        assertNull("Balance-only alert must never produce a transaction entry", refinedTx)
        assertEquals(34210.50, refinedParse.availableBalance ?: 0.0, 0.01)
    }

    @Test
    fun `non-blocking BankSyncManager processes valid transaction and ignores invalid promo`() {
        // Invalid alert rejected before reaching Room bank_transactions
        val promoResult = BankSyncManager.processNotification(
            context = context,
            title = "PhonePe",
            text = "You won a scratch card! Win up to ₹500 cashback on your next payment. Tap to claim.",
            packageName = "com.phonepe.app",
            sbnKey = "sbn_invalid_1"
        )
        assertNull(promoResult)
    }

    @Test
    fun `slm secondary confirmation signal suppresses delayed biller duplicate alert`() {
        val primaryBankPred = OnDeviceMessageSlmEngine.predict(
            rawText = "Rs.1,450.00 debited from A/c XX4821 to BBPS Utility Ref 998877665544.",
            senderOrTitle = "HDFCBK"
        )
        assertFalse(primaryBankPred.isSecondaryConfirmation)

        val delayedBillerPred = OnDeviceMessageSlmEngine.predict(
            rawText = "BESCOM electricity bill payment successful! Payment of Rs 1,450 confirmed.",
            senderOrTitle = "BESCOM",
            sourcePackage = "com.phonepe.app"
        )
        assertTrue(delayedBillerPred.isFinancial)
        assertTrue(delayedBillerPred.isSecondaryConfirmation)

        val now = System.currentTimeMillis()
        val existingBankTx = BankTransactionRecord(
            id = 10L,
            bankName = "HDFC Bank",
            accountNumberLast4 = "4821",
            amount = 1450.0,
            type = "DEBIT",
            merchant = "BBPS Utility",
            referenceNumber = "998877665544",
            originalText = "Rs.1,450.00 debited from A/c XX4821 to BBPS Utility Ref 998877665544.",
            timestamp = now - 8 * 60_000L, // 8 minutes earlier (> 2 min burst window)
            status = "PENDING"
        )
        val billerParsed = ParsedBankTransaction(
            bankName = "PhonePe",
            accountNumberLast4 = "",
            amount = 1450.0,
            type = BankTxType.DEBIT,
            classification = "UPI",
            category = DebitCategory.ELECTRICITY.name,
            merchantOrParty = "BESCOM",
            referenceNumber = "BBPS112233",
            availableBalance = null,
            rawText = "BESCOM electricity bill payment successful! Payment of Rs 1,450 confirmed.",
            sourcePackage = "com.phonepe.app",
            timestamp = now
        )

        val dedup = BankTransactionDeduplicator.evaluate(
            newTx = billerParsed,
            existingRecords = listOf(existingBankTx),
            isSecondaryConfirmation = delayedBillerPred.isSecondaryConfirmation
        )
        assertTrue("Delayed secondary biller confirmation must be caught as duplicate", dedup.isDuplicate)
    }

    @Test
    fun `approval duplicate guard blocks approving second notification for already approved expense or income`() {
        val baseTime = 1_760_000_000_000L
        val approvedExpenseTx = BankTransactionRecord(
            id = 101L,
            bankName = "HDFC Bank",
            accountNumberLast4 = "4821",
            amount = 1450.0,
            type = "DEBIT",
            merchant = "BBPS Utility",
            referenceNumber = "445566778899",
            originalText = "Rs. 1,450 debited from A/c XX4821",
            timestamp = baseTime,
            isConfirmed = true,
            status = "APPROVED"
        )
        val secondBillerTx = BankTransactionRecord(
            id = 102L,
            bankName = "CRED",
            accountNumberLast4 = "",
            amount = 1450.0,
            type = "DEBIT",
            merchant = "BESCOM",
            referenceNumber = "",
            originalText = "Bill payment successful for BESCOM Rs 1,450",
            timestamp = baseTime + 6 * 60_000L, // 6 min later
            isConfirmed = false,
            status = "PENDING"
        )
        val savedDebit = DebitItem(
            id = 50L,
            title = "BESCOM",
            amount = 1450.0,
            category = DebitCategory.ELECTRICITY.name,
            month = 10,
            year = 2026,
            monthYear = "2026-10",
            dueDateDay = 12,
            isPaid = true,
            paidDateTimestamp = baseTime,
            notes = "Approved from HDFC Bank alert. Ref: 445566778899 bankTx:101",
            createdAt = baseTime
        )

        val debitDup = BankTransactionDeduplicator.evaluateApprovalDuplicate(
            tx = secondBillerTx,
            ledgerToken = "bankTx:102",
            existingBankTransactions = listOf(approvedExpenseTx),
            existingDebits = listOf(savedDebit),
            existingIncomeSources = emptyList(),
            isSecondaryConfirmation = true
        )
        assertTrue("Second approval for same payment must be skipped", debitDup.isDuplicate)

        val secondIncomeTx = BankTransactionRecord(
            id = 202L,
            bankName = "PhonePe",
            accountNumberLast4 = "",
            amount = 92000.0,
            type = "CREDIT",
            merchant = "ACME CORP",
            referenceNumber = "",
            originalText = "Payment received of Rs 92,000",
            timestamp = baseTime + 90_000L,
            isConfirmed = false,
            status = "PENDING"
        )
        val savedIncome = IncomeSource(
            id = "bankTx:201",
            name = "ACME CORP",
            title = "ACME CORP",
            amount = 92000.0,
            category = "SALARY",
            isReceived = true,
            receivedDateTimestamp = baseTime
        )
        val incomeDup = BankTransactionDeduplicator.evaluateApprovalDuplicate(
            tx = secondIncomeTx,
            ledgerToken = "bankTx:202",
            existingBankTransactions = emptyList(),
            existingDebits = emptyList(),
            existingIncomeSources = listOf(savedIncome),
            isSecondaryConfirmation = true
        )
        assertTrue("Second approval for same salary credit must be skipped", incomeDup.isDuplicate)
    }

    @Test
    fun `foreground gemini nano semantic duplicate check matches differently worded bill payment pair`() = runBlocking {
        var dupCalls = 0
        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult? = null
            override suspend fun decideDuplicatePair(firstText: String, secondText: String, amount: Double, type: String): SemanticDuplicateVerdict {
                dupCalls++
                return SemanticDuplicateVerdict(
                    isDuplicate = true,
                    confidence = 0.91f,
                    reason = "AI matched HDFC debit & BESCOM bill payment confirmation for ₹1,450"
                )
            }
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.UNAVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf()
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String? = null
            override fun close() = Unit
        }

        val now = System.currentTimeMillis()
        val bankDebit = BankTransactionRecord(
            id = 1L,
            bankName = "HDFC Bank",
            accountNumberLast4 = "4821",
            amount = 1450.0,
            type = "DEBIT",
            merchant = "BBPS Utility",
            originalText = "Rs.1450 debited from A/c XX4821 to BBPS",
            timestamp = now - 45 * 60_000L, // 45 mins earlier
            status = "APPROVED",
            isConfirmed = true
        )
        val delayedBiller = BankTransactionRecord(
            id = 2L,
            bankName = "BESCOM",
            accountNumberLast4 = "",
            amount = 1450.0,
            type = "DEBIT",
            merchant = "BESCOM Power",
            originalText = "Electricity bill payment of Rs 1450 received by BESCOM",
            timestamp = now,
            status = "PENDING",
            isConfirmed = false
        )

        // Background -> skips Gemini Nano cleanly
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = false)
        val bgDups = TransactionAiClassifier.findSemanticDuplicatesWithGeminiNano(listOf(delayedBiller), listOf(bankDebit))
        assertTrue(bgDups.isEmpty())
        assertEquals(0, dupCalls)

        // Foreground -> catches delayed semantic duplicate via Gemini Nano
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)
        val fgDups = TransactionAiClassifier.findSemanticDuplicatesWithGeminiNano(listOf(delayedBiller), listOf(bankDebit))
        assertEquals(1, dupCalls)
        assertTrue(fgDups.containsKey(2L))
        assertEquals(1L, fgDups[2L]?.matchedTxId)
        assertTrue(fgDups[2L]?.isDuplicate == true)
    }

    @Test
    fun `slm user feedback persists across restarts and drives learned preferences into LLM prompts`() = runBlocking {
        // 1. User corrects an ambiguous local vendor and rejects a noisy sender
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = "SHARMA TRADERS",
            correctedCategory = DebitCategory.GROCERIES.name,
            rejected = false,
            preferredTitle = "Sharma Kirana"
        )
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = "SPAMBONUS",
            correctedCategory = null,
            rejected = true
        )
        assertTrue(OnDeviceMessageSlmEngine.adaptationCountForTests() >= 2)

        // 2. Simulate full cold restart from SharedPreferences
        OnDeviceMessageSlmEngine.reloadAdaptationsFromStorageForTests()
        val (adaptedCat, adaptedTitle) = OnDeviceMessageSlmEngine.findAdaptedPreference(
            rawText = "Rs 640 debited from A/C XX1234 to SHARMA TRADERS via UPI",
            merchant = "SHARMA TRADERS",
            senderOrTitle = "HDFCBK"
        )
        assertEquals(DebitCategory.GROCERIES.name, adaptedCat)
        assertEquals("Sharma Kirana", adaptedTitle)

        val hints = OnDeviceMessageSlmEngine.getTopLearnedHintsForPrompt()
        assertTrue("Expected SHARMA TRADERS in hints, got: $hints", hints.contains("SHARMA TRADERS", ignoreCase = true))

        // 3. Verify Gemini Nano gateways receive learnedHints and cache invalidates on new feedback
        val seenDecideHints = mutableListOf<String>()
        val seenPromptHints = mutableListOf<String>()
        var promptCalls = 0

        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult? = null
            override suspend fun decideSmsTriageWithHints(
                rawText: String,
                sender: String,
                sourcePackage: String,
                learnedHints: String
            ): LocalDecisionTriageResult {
                seenDecideHints.add(learnedHints)
                return LocalDecisionTriageResult(
                    isSettledTransaction = true,
                    settledProbability = 0.94f,
                    intent = SlmIntent.DEBIT,
                    intentConfidence = 0.95f,
                    nonFinancialProbability = 0.01f,
                    category = DebitCategory.GROCERIES.name,
                    categoryConfidence = 0.92f
                )
            }
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String? = null
            override suspend fun extractTransactionJsonWithHints(
                rawText: String,
                sender: String,
                sourcePackage: String,
                learnedHints: String
            ): String {
                promptCalls++
                seenPromptHints.add(learnedHints)
                return """{"is_financial":true,"type":"DEBIT","amount":640.0,"merchant":"Sharma Kirana","category":"GROCERIES","account_last4":"1234","balance":null,"reason":""}"""
            }
            override fun close() = Unit
        }

        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)

        val sms = "Rs 640 debited from A/C XX1234 to SHARMA TRADERS via UPI"
        val first = TransactionAiClassifier.classify(rawText = sms, senderOrTitle = "HDFCBK")
        assertEquals(DebitCategory.GROCERIES.name, first.category)
        assertEquals("Sharma Kirana", first.merchant)
        assertEquals(1, promptCalls)
        assertTrue(seenDecideHints.last().contains("SHARMA TRADERS", ignoreCase = true))
        assertTrue(seenPromptHints.last().contains("SHARMA TRADERS", ignoreCase = true))

        // Feedback invalidates LLM prediction cache so next pass re-evaluates cleanly
        OnDeviceMessageSlmEngine.recordUserFeedback(
            merchantOrKey = "SHARMA TRADERS",
            correctedCategory = DebitCategory.OUTSIDE_FOOD.name,
            rejected = false
        )
        val second = TransactionAiClassifier.classify(rawText = sms, senderOrTitle = "HDFCBK")
        assertEquals(2, promptCalls)
        assertEquals(DebitCategory.OUTSIDE_FOOD.name, second.category)
    }

    @Test
    fun `foreground pending auto-refinement upgrades GENERAL and P2P alerts once without re-processing`() = runBlocking {
        val dao = db.finMoneyDao()
        val now = System.currentTimeMillis()

        val generalPendingId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "HDFC Bank",
                accountNumberLast4 = "",
                amount = 520.0,
                type = "DEBIT",
                classification = "UPI",
                category = DebitCategory.GENERAL.name,
                merchant = "UPI Payment",
                originalText = "Rs 520 debited from A/C XX4821 to rahul.sharma@okaxis via UPI",
                timestamp = now - 60_000L,
                isConfirmed = false,
                status = "PENDING"
            )
        )
        val specificDoneId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "ICICI Bank",
                accountNumberLast4 = "9910",
                amount = 350.0,
                type = "DEBIT",
                classification = "UPI",
                category = DebitCategory.OUTSIDE_FOOD.name,
                merchant = "Swiggy",
                originalText = "Rs 350 debited from A/C XX9910 to Swiggy",
                timestamp = now - 30_000L,
                isConfirmed = false,
                status = "PENDING"
            )
        )

        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult =
                LocalDecisionTriageResult(
                    isSettledTransaction = true,
                    settledProbability = 0.93f,
                    intent = SlmIntent.DEBIT,
                    intentConfidence = 0.95f,
                    nonFinancialProbability = 0.01f,
                    category = DebitCategory.PEER_TRANSFER.name,
                    categoryConfidence = 0.90f
                )
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String =
                """{"is_financial":true,"type":"DEBIT","amount":520.0,"merchant":"Rahul Sharma","category":"PEER_TRANSFER","account_last4":"4821","balance":null,"reason":""}"""
            override fun close() = Unit
        }

        val processedIds = mutableSetOf<Long>()

        // Backgrounded -> skips completely
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = false)
        val bgCount = com.example.service.gemini.GeminiNotificationClassificationService.autoRefinePendingNeedingAi(
            context = context,
            dao = dao,
            userId = "user_default",
            processedIds = processedIds
        )
        assertEquals(0, bgCount)
        assertTrue(processedIds.isEmpty())

        // Foregrounded -> upgrades GENERAL pending alert (merchant, category, account_last4)
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)
        val fgCount = com.example.service.gemini.GeminiNotificationClassificationService.autoRefinePendingNeedingAi(
            context = context,
            dao = dao,
            userId = "user_default",
            processedIds = processedIds
        )
        assertEquals(1, fgCount)
        assertTrue(processedIds.contains(generalPendingId))
        assertFalse("Specific already-classified entry should not require refinement", processedIds.contains(specificDoneId))

        val updated = dao.getBankTransactionById(generalPendingId)
        assertNotNull(updated)
        assertEquals(DebitCategory.PEER_TRANSFER.name, updated!!.category)
        assertEquals("Rahul Sharma", updated.merchant)
        assertEquals("4821", updated.accountNumberLast4)

        // Second pass with same processedIds does NOT re-run
        val secondPass = com.example.service.gemini.GeminiNotificationClassificationService.autoRefinePendingNeedingAi(
            context = context,
            dao = dao,
            userId = "user_default",
            processedIds = processedIds
        )
        assertEquals(0, secondPass)
    }

    @Test
    fun `slm and classifier block tricky bank and UPI promotional pushes with currency and bait verbs`() = runBlocking {
        val trickyPromos = listOf(
            "HDFC Bank" to "HDFC Credit Card: Flat Rs 500 off on dining! Valid till 31 Dec. T&C apply.",
            "HDFCBK" to "Congrats! Convert your spend to No Cost EMI & save Rs 2,000 with Flexipay. Know more.",
            "PhonePe" to "Get Rs 100 cashback when you pay bills via PhonePe UPI! Offer valid today.",
            "Paytm" to "Paytm: Unlock Rs 50 reward now! Pay Rs 500 on your first order. T&C.",
            "SBI Card" to "SBI Card: Enjoy 15% instant discount up to Rs 1,500 on Amazon! Shop now.",
            "ICICIB" to "ICICI Bank: Instant loan of Rs 2,00,000 credited in 5 minutes! Check eligibility & apply now.",
            "CRED" to "CRED: You have 25,000 reward points unclaimed! Use promo code CRED100 to get Rs 100 off.",
            "Axis Bank" to "Axis Bank Credit Card: Spend Rs 10,000 this month & earn 2,000 bonus points + lounge access!",
            "Bajaj Finserv" to "You are pre-qualified for a top-up loan of Rs 3,50,000 at 11.5% p.a. Avail now!",
            "Swiggy" to "Flat ₹150 off on Swiggy! Order now and get free delivery.",
            "Amazon" to "Flash Sale is live! Deals starting @ Rs 199. Grab now before it ends.",
            "Kotak" to "Kotak 811: Open account & get Rs 500 gift card! Download app & refer friends.",
            "OneCard" to "Zero markup fee on international spends + complimentary lounge access. Upgrade now!",
            "Google Pay" to "Get Rs 200 cashback credited to your wallet when you spend Rs 500 via UPI!"
        )

        for ((sender, body) in trickyPromos) {
            val slm = OnDeviceMessageSlmEngine.predict(rawText = body, senderOrTitle = sender)
            assertTrue("SLM must reject promo '$body' from '$sender' (got ${slm.intent})", slm.isInvalidEntry)

            val parsed = TransactionParser.parse(body, sender)
            val (_, refinedTx) = TransactionAiClassifier.refineOnDevice(
                rawText = body,
                senderOrTitle = sender,
                sourcePackage = "",
                timestamp = System.currentTimeMillis(),
                local = parsed,
                parsed = parsed.toParsedBankTransaction()
            )
            assertNull("refineOnDevice must drop promo '$body' from '$sender'", refinedTx)

            val gate = com.example.service.NotificationTransactionGate.evaluate(
                title = sender,
                body = body,
                parseResult = parsed,
                parsedTx = parsed.toParsedBankTransaction()
            )
            assertEquals(
                "NotificationTransactionGate must IGNORE promo '$body' from '$sender'",
                com.example.service.NotificationTransactionGate.Action.IGNORE,
                gate.action
            )

            val classified = TransactionAiClassifier.classify(rawText = body, senderOrTitle = sender)
            assertFalse("classify must mark promo non-financial: '$body'", classified.isFinancial)
        }

        // Legitimate settled cashback & card alerts MUST still pass!
        val legitSettled = listOf(
            "HDFCBK" to "Rs 150.00 cashback credited to your A/c XX1234 on 12-OCT-26. Ref 8811223344.",
            "SBICRD" to "Rs. 1,890.00 spent on SBI Card XX4321 at SWIGGY on 12-OCT-26. Avl Limit: Rs 45,000.",
            "ICICIB" to "INR 500.00 debited from A/C XX9012 via UPI to RAHUL SHARMA. UTR 556677889900."
        )
        for ((sender, body) in legitSettled) {
            val slm = OnDeviceMessageSlmEngine.predict(rawText = body, senderOrTitle = sender)
            assertFalse("Must NOT drop legit settled alert '$body' (${slm.rejectReason})", slm.isInvalidEntry)
            val classified = TransactionAiClassifier.classify(rawText = body, senderOrTitle = sender)
            assertTrue("Expected isFinancial=true for legit alert '$body'", classified.isFinancial)
        }
    }

    @Test
    fun `gemini nano promotional veto overrides lightweight slm even on disguised bank alert`() = runBlocking {
        val fakePromoDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult =
                LocalDecisionTriageResult(
                    isSettledTransaction = false,
                    settledProbability = 0.14f,
                    intent = SlmIntent.INVALID_OR_PROMO,
                    intentConfidence = 0.91f,
                    nonFinancialProbability = 0.89f,
                    category = DebitCategory.GENERAL.name,
                    categoryConfidence = 0.2f,
                    isPromotionalOrAd = true,
                    promoProbability = 0.92f
                )
            override fun close() = Unit
        }
        val fakePromoPrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String =
                """{"is_financial":false,"type":"INVALID","amount":0,"merchant":"","category":"GENERAL","account_last4":"","balance":null,"reason":"Promotional marketing message"}"""
            override fun close() = Unit
        }

        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakePromoDecision }, { fakePromoPrompt }, forceForeground = true)

        val disguisedPromo = "HDFC Bank: You paid Rs 500 via Card XX1234? Celebrate with a surprise voucher."
        val local = TransactionParser.parse(disguisedPromo, "HDFCBK")
        val (refinedParse, refinedTx) = TransactionAiClassifier.refineWithOnDeviceLlm(
            rawText = disguisedPromo,
            senderOrTitle = "HDFCBK",
            sourcePackage = "com.snapwork.hdfc",
            timestamp = System.currentTimeMillis(),
            local = local,
            parsed = local.toParsedBankTransaction()
        )
        assertFalse("Gemini Nano promo veto must mark isFinancialNotification=false", refinedParse.isFinancialNotification)
        assertNull("Gemini Nano promo veto must return null ParsedBankTransaction", refinedTx)
    }

    @Test
    fun `sweepPromotionalMessages deletes leaked promotional pending transactions from Room`() = runBlocking {
        val dao = db.finMoneyDao()
        val now = System.currentTimeMillis()
        val promoId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "HDFC Bank",
                amount = 500.0,
                type = "DEBIT",
                merchant = "HDFC Dining",
                originalText = "HDFC Credit Card: Flat Rs 500 off on dining! Valid till 31 Dec. T&C apply.",
                timestamp = now,
                status = "PENDING"
            )
        )
        val legitId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "HDFC Bank",
                accountNumberLast4 = "1234",
                amount = 450.0,
                type = "DEBIT",
                merchant = "Swiggy",
                originalText = "INR 450.00 debited from A/C XX1234 to SWIGGY on 12-OCT-26. Ref 11223344.",
                timestamp = now,
                status = "PENDING"
            )
        )

        val purged = com.example.service.gemini.GeminiNotificationClassificationService.sweepPromotionalMessages(context, dao = dao)
        assertEquals(1, purged)
        assertNull("Leaked promo record must be purged", dao.getBankTransactionById(promoId))
        assertNotNull("Legitimate transaction must remain intact", dao.getBankTransactionById(legitId))
    }

    @Test
    fun `gemini nano reconciles generic sender and card disclaimer and clears wrong debit card flag`() = runBlocking {
        val dao = db.finMoneyDao()
        val now = System.currentTimeMillis()
        val creditId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "HDFC Bank",
                accountNumberLast4 = "6789",
                amount = 15000.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "Salary Credit",
                category = "SALARY",
                originalText = "Rs 15,000.00 credited to HDFC Bank A/c XX6789 on 15-Oct-26.",
                timestamp = now - 3_600_000L,
                status = "APPROVED",
                isConfirmed = true
            )
        )
        assertTrue(creditId > 0L)

        val linkedDebitId = dao.insertDebit(
            com.example.data.model.DebitItem(
                userId = "user_default",
                title = "Tea Stall",
                amount = 40.0,
                category = DebitCategory.OUTSIDE_FOOD.name,
                isPaid = true,
                isPaidViaDebitCard = true,
                notes = "Auto-synced"
            )
        )
        val debitTxId = dao.insertBankTransaction(
            BankTransactionRecord(
                userId = "user_default",
                bankName = "PhonePe",
                accountNumberLast4 = "",
                amount = 40.0,
                type = "DEBIT",
                classification = "Debit Card",
                merchant = "Tea Stall",
                category = DebitCategory.OUTSIDE_FOOD.name,
                originalText = "Paid Rs 40 via UPI to Tea Stall. If not done by you, SMS BLOCK DC to stop your Debit Card.",
                timestamp = now,
                status = "APPROVED",
                isConfirmed = true,
                matchedDebitId = linkedDebitId
            )
        )

        var capturedHints = ""
        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult =
                LocalDecisionTriageResult(
                    isSettledTransaction = true,
                    settledProbability = 0.94f,
                    intent = SlmIntent.DEBIT,
                    intentConfidence = 0.92f,
                    nonFinancialProbability = 0.04f,
                    category = DebitCategory.OUTSIDE_FOOD.name,
                    categoryConfidence = 0.88f,
                    instrumentKind = "bank_account"
                )
            override suspend fun decideSmsTriageWithHints(
                rawText: String,
                sender: String,
                sourcePackage: String,
                learnedHints: String
            ): LocalDecisionTriageResult {
                capturedHints = learnedHints
                return decideSmsTriage(rawText, sender, sourcePackage)
            }
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String =
                """{"is_financial":true,"type":"DEBIT","amount":40,"merchant":"Tea Stall","category":"OUTSIDE_FOOD","bank_name":"HDFC Bank","instrument_type":"BANK_ACCOUNT","account_last4":"6789","balance":null,"reason":"UPI account debit with fraud disclaimer"}"""
            override fun close() = Unit
        }

        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)

        val updated = com.example.service.gemini.GeminiNotificationClassificationService.reconcileAccountsWithAi(
            context = context,
            dao = dao,
            userId = "user_default",
            processedIds = mutableSetOf(),
            maxItems = 8
        )
        assertTrue("Expected reconciliation to update transaction and linked DebitItem", updated >= 1)
        assertTrue(
            "Expected Gemini Nano to receive own_accts bank+instrument hints, got: $capturedHints",
            capturedHints.contains("HDFC Bank XX6789(BANK_ACCOUNT)")
        )

        val fixedTx = dao.getBankTransactionById(debitTxId)!!
        assertEquals("HDFC Bank", fixedTx.bankName)
        assertEquals("6789", fixedTx.accountNumberLast4)
        assertEquals("UPI", fixedTx.classification)

        val fixedDebit = dao.getDebitById(linkedDebitId)!!
        assertFalse("Erroneous isPaidViaDebitCard must be cleared for AI-confirmed bank account UPI tx", fixedDebit.isPaidViaDebitCard)

        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val overview = com.example.ui.analytics.AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = dao.getRecentBankTransactionsDirect(20, "user_default"),
            periodDebits = dao.getAllDebitsDirect("user_default"),
            incomeSources = emptyList(),
            bankBalances = emptyList(),
            month = cal.get(java.util.Calendar.MONTH) + 1,
            year = cal.get(java.util.Calendar.YEAR)
        )
        assertEquals("Debit & credit must merge into 1 HDFC Bank account", 1, overview.bankAccounts.size)
        assertEquals(15000.0, overview.bankAccounts.first().totalCredits, 0.01)
        assertEquals(40.0, overview.bankAccounts.first().totalDebits, 0.01)
        assertEquals("Must NOT duplicate bank account debit under Debit Cards", 0, overview.cards.size)
    }

    @Test
    fun `gemini nano accurately distinguishes real debit card ATM and credit card spend`() = runBlocking {
        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult {
                val kind = if (rawText.contains("Credit Card", ignoreCase = true)) "credit_card" else "debit_card"
                return LocalDecisionTriageResult(
                    isSettledTransaction = true,
                    settledProbability = 0.95f,
                    intent = SlmIntent.DEBIT,
                    intentConfidence = 0.93f,
                    nonFinancialProbability = 0.03f,
                    category = DebitCategory.SHOPPING.name,
                    categoryConfidence = 0.86f,
                    instrumentKind = kind
                )
            }
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String =
                if (rawText.contains("Credit Card", ignoreCase = true)) {
                    """{"is_financial":true,"type":"DEBIT","amount":2499,"merchant":"Amazon","category":"SHOPPING","bank_name":"Axis Bank","instrument_type":"CREDIT_CARD","account_last4":"5544","balance":null,"reason":"Credit card purchase"}"""
                } else {
                    """{"is_financial":true,"type":"DEBIT","amount":2000,"merchant":"ATM Cash","category":"GENERAL","bank_name":"ICICI Bank","instrument_type":"DEBIT_CARD","account_last4":"9910","balance":null,"reason":"ATM debit card withdrawal"}"""
                }
            override fun close() = Unit
        }
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)

        val atmMsg = "ICICI Bank Debit Card XX9910 used for ATM cash withdrawal of Rs 2,000."
        val atmLocal = TransactionParser.parse(atmMsg, "ICICIB")
        val (atmRefined, _) = TransactionAiClassifier.refineWithOnDeviceLlm(
            rawText = atmMsg,
            senderOrTitle = "ICICIB",
            sourcePackage = "com.csam.icici.bank.imobile",
            timestamp = System.currentTimeMillis(),
            local = atmLocal,
            parsed = atmLocal.toParsedBankTransaction()
        )
        assertEquals("Debit Card", atmRefined.classification)
        assertEquals("ICICI Bank", atmRefined.bankName)
        assertEquals("9910", atmRefined.accountEnding)

        val ccMsg = "Spent INR 2,499 on Axis Bank Credit Card XX5544 at Amazon."
        val ccLocal = TransactionParser.parse(ccMsg, "AXISBK")
        val (ccRefined, _) = TransactionAiClassifier.refineWithOnDeviceLlm(
            rawText = ccMsg,
            senderOrTitle = "AXISBK",
            sourcePackage = "com.axis.mobile",
            timestamp = System.currentTimeMillis(),
            local = ccLocal,
            parsed = ccLocal.toParsedBankTransaction()
        )
        assertEquals("Credit Card", ccRefined.classification)
        assertEquals("Axis Bank", ccRefined.bankName)
        assertEquals("5544", ccRefined.accountEnding)
    }

    @Test
    fun `gemini nano vetoes borderline promotional notification`() = runBlocking {
        val fakeDecision = object : LocalDecisionGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun decideSmsTriage(rawText: String, sender: String, sourcePackage: String): LocalDecisionTriageResult =
                LocalDecisionTriageResult(
                    isSettledTransaction = false,
                    settledProbability = 0.25f,
                    intent = SlmIntent.INVALID_OR_PROMO,
                    intentConfidence = 0.62f,
                    nonFinancialProbability = 0.56f,
                    category = DebitCategory.GENERAL.name,
                    categoryConfidence = 0.2f,
                    isPromotionalOrAd = true,
                    promoProbability = 0.55f
                )
            override fun close() = Unit
        }
        val fakePrompt = object : LocalPromptGateway {
            override suspend fun checkStatus(): Int = FeatureStatus.AVAILABLE
            override fun download(): Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
            override suspend fun warmup() = Unit
            override suspend fun extractTransactionJson(rawText: String, sender: String, sourcePackage: String): String = ""
            override fun close() = Unit
        }
        OnDeviceGenAiLlmEngine.setGatewaysForTests({ fakeDecision }, { fakePrompt }, forceForeground = true)

        val analysis = OnDeviceGenAiLlmEngine.analyzeTransactionMessage(
            rawText = "HDFC Bank: Enjoy Rs 500 cashback on your next spend via card XX1234!",
            senderOrTitle = "HDFCBK",
            sourcePackage = "com.snapwork.hdfc"
        )
        assertNotNull(analysis)
        assertTrue("Borderline promo (0.55, not settled) must be vetoed", analysis!!.isHardNonFinancial)
        assertFalse(analysis.isFinancial)
    }
}
