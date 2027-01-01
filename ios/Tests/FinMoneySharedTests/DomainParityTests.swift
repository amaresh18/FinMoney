import XCTest
@testable import FinMoneyShared

final class DomainParityTests: XCTestCase {

    func testLoanLedgerMathMatchesAndroidBehavior() {
        let entries: [LoanLedgerEntry] = [
            LoanLedgerEntry(id: 1, loanId: 10, kind: .additional, amount: 500, status: .mutualApproved),
            LoanLedgerEntry(id: 2, loanId: 10, kind: .clearing, amount: 300, status: .approved),
            LoanLedgerEntry(id: 3, loanId: 10, kind: .clearing, amount: 999, status: .pendingApproval)
        ]

        XCTAssertEqual(LoanLedgerMath.outstanding(principal: 1000, entries: entries), 1200.0, accuracy: 0.001)
        XCTAssertEqual(LoanLedgerMath.added(entries: entries), 500.0, accuracy: 0.001)
        XCTAssertEqual(LoanLedgerMath.cleared(entries: entries), 300.0, accuracy: 0.001)
        XCTAssertEqual(LoanLedgerMath.reservedClearing(entries: entries), 999.0, accuracy: 0.001)
        XCTAssertTrue(LoanLedgerMath.hasOpenChild(entries: entries))
        XCTAssertTrue(LoanLedgerMath.clearingFits(outstandingAfter: -0.005))
        XCTAssertFalse(LoanLedgerMath.clearingFits(outstandingAfter: -0.02))
    }

    func testValidateLoanLifecyclePreventsSelfApproval() {
        let validator = ValidateLoanLifecycle()

        XCTAssertFalse(
            validator.validateCreateLoan(creatorPhone: "+91 98765 43210", counterpartyPhone: "9876543210", amount: 500).isValid
        )
        XCTAssertTrue(
            validator.validateCreateLoan(creatorPhone: "9876543210", counterpartyPhone: "9123456789", amount: 500).isValid
        )
        XCTAssertFalse(
            validator.validateApprovalPermission(
                creatorPhone: "9876543210",
                counterpartyPhone: "9123456789",
                userPhone: "9876543210",
                creatorUserId: "u1",
                activeUserId: "u1",
                currentStatus: .pendingApproval
            ).isValid
        )
        XCTAssertTrue(
            validator.validateApprovalPermission(
                creatorPhone: "9876543210",
                counterpartyPhone: "9123456789",
                userPhone: "9123456789",
                creatorUserId: "u1",
                activeUserId: "u2",
                currentStatus: .pendingApproval
            ).isValid
        )
    }

    func testCalculateBudgetHealthMatchesAndroidFormula() {
        let calc = CalculateBudgetHealth()
        var components = DateComponents()
        components.year = 2026
        components.month = 12
        components.day = 22
        let date = Calendar(identifier: .gregorian).date(from: components)!

        let metrics = calc(income: 100000, debits: 60000, paidDebits: 40000, date: date, calendar: Calendar(identifier: .gregorian))
        XCTAssertEqual(metrics.totalYetToPay, 20000, accuracy: 0.01)
        XCTAssertEqual(metrics.flexibleCash, 40000, accuracy: 0.01)
        XCTAssertEqual(metrics.daysRemainingInMonth, 10)
        XCTAssertEqual(metrics.dailySafeSpend, 4000, accuracy: 0.01)
        XCTAssertEqual(metrics.savingsRatePercent, 40.0, accuracy: 0.01)
    }

    func testConvenienceFeeCatalogMatchesBackendAndAndroid() {
        let upi = ConvenienceFeeCatalog.calculate(baseAmount: 1000, method: .upi)
        XCTAssertTrue(upi.isFree)
        XCTAssertEqual(upi.totalFee, 0, accuracy: 0.001)

        let dc = ConvenienceFeeCatalog.calculate(baseAmount: 1000, method: .debitCard)
        XCTAssertEqual(dc.baseFee, 9.0, accuracy: 0.001)
        XCTAssertEqual(dc.gstAmount, 1.62, accuracy: 0.001)
        XCTAssertEqual(dc.totalFee, 10.62, accuracy: 0.001)

        let cc = ConvenienceFeeCatalog.calculate(baseAmount: 1000, method: .creditCard)
        XCTAssertEqual(cc.baseFee, 20.0, accuracy: 0.001)
        XCTAssertEqual(cc.gstAmount, 3.6, accuracy: 0.001)
        XCTAssertEqual(cc.totalFee, 23.6, accuracy: 0.001)

        XCTAssertTrue(ConvenienceFeeCatalog.isMethodBlocked(method: .creditCard, categoryHint: "Credit Card Bill", title: "HDFC CC"))
        XCTAssertFalse(ConvenienceFeeCatalog.isMethodBlocked(method: .creditCard, categoryHint: "Insurance", title: "LIC"))
    }

    func testSharedContractDecodingAndRemoteFeeRatesOverride() throws {
        let json = """
        {
          "schemaVersion": "1.1.0",
          "appName": "FinMoney",
          "convenienceFeeRates": {
            "UPI": { "ratePercent": 0.0, "gstPercent": 0.0, "isFree": true },
            "CREDIT_CARD": { "ratePercent": 1.75, "gstPercent": 18.0, "isFree": false }
          }
        }
        """.data(using: .utf8)!
        let contract = try JSONDecoder().decode(FinMoneySharedContract.self, from: json)
        XCTAssertEqual(contract.appName, "FinMoney")

        let overrideCc = ConvenienceFeeCatalog.calculate(
            baseAmount: 1000,
            method: .creditCard,
            remoteRates: contract.convenienceFeeRates
        )
        XCTAssertEqual(overrideCc.baseFee, 17.5, accuracy: 0.001)
        XCTAssertEqual(overrideCc.gstAmount, 3.15, accuracy: 0.001)
        XCTAssertEqual(overrideCc.totalFee, 20.65, accuracy: 0.001)
        XCTAssertEqual(overrideCc.totalPayable, 1020.65, accuracy: 0.001)
    }

    func testOnDeviceSlmClassifiesValidAndBlocksInvalidEntries() async throws {
        let slm = FinMoneyOnDeviceSlm()
        await slm.resetForTests()

        let swiggy = try await slm.parseBankMessage(
            rawText: "INR 450.00 debited from A/C **1234 to SWIGGY on 09-OCT-26. Avl Bal: INR 35,420.50. Ref 44332211.",
            senderOrTitle: "AD-HDFCBK"
        )
        XCTAssertFalse(swiggy.prediction.isInvalidEntry)
        XCTAssertEqual(swiggy.prediction.intent, .debit)
        XCTAssertEqual(swiggy.prediction.category, "OUTSIDE_FOOD")
        XCTAssertEqual(swiggy.amount ?? 0.0, 450.0, accuracy: 0.01)
        XCTAssertEqual(swiggy.accountEnding, "1234")

        let thirdPartyDebit = try await slm.parseBankMessage(
            rawText: "Your A/c XX1234 is debited for Rs.120.00 on 10-12-26 and credited to MVS ENTERPROSES (UPI Ref no 887766)",
            senderOrTitle: "VK-SBIINB"
        )
        XCTAssertEqual(thirdPartyDebit.prediction.intent, .debit)
        XCTAssertNotNil(thirdPartyDebit.transactionRecord)

        let salary = try await slm.parseBankMessage(
            rawText: "INR 92,000.00 credited to A/C **9876 by NEFT salary from ACME CORP.",
            senderOrTitle: "HDFCBK"
        )
        XCTAssertEqual(salary.prediction.intent, .credit)
        XCTAssertEqual(salary.prediction.category, "SALARY")

        let invalidSamples = [
            ("HDFCBK", "584920 is your secret OTP for NetBanking login. Valid for 10 mins. Do not share."),
            ("SWIGGY", "Your Swiggy order of Rs. 450 is on the way!"),
            ("BESCOM", "Your electricity bill of Rs 1,450 is generated. Due date 28-OCT. Pay before due date."),
            ("HDFCBK", "Congratulations! Pre-approved personal loan of Rs 5,00,000. Apply now!"),
            ("Google Pay", "Rahul Sharma has requested ₹1,200 on UPI. Approve request."),
            ("HDFC Bank", "HDFC Credit Card: Flat Rs 500 off on dining! Valid till 31 Dec. T&C apply."),
            ("PhonePe", "Get Rs 100 cashback when you pay bills via PhonePe UPI! Offer valid today."),
            ("SBI Card", "SBI Card: Enjoy 15% instant discount up to Rs 1,500 on Amazon! Shop now."),
            ("HDFCBK", "Convert your spend to No Cost EMI & save Rs 2,000 with Flexipay. Know more."),
            ("Axis Bank", "Spend Rs 10,000 this month & earn 2,000 bonus points + lounge access!"),
            ("ICICIB", "Instant loan of Rs 2,00,000 credited in 5 minutes! Check eligibility & apply now."),
            ("Swiggy", "Flat ₹150 off on Swiggy! Order now and get free delivery."),
            ("Google Pay", "Get Rs 200 cashback credited to your wallet when you spend Rs 500 via UPI!")
        ]
        for (sender, body) in invalidSamples {
            let parsed = try await slm.parseBankMessage(rawText: body, senderOrTitle: sender)
            XCTAssertTrue(parsed.prediction.isInvalidEntry, "Expected invalid veto for \(body)")
            XCTAssertNil(parsed.transactionRecord)
        }

        let unusualLegit = [
            ("HDFCBK", "Your HDFC Card xx1234 used for Rs 450 at BLUE TOKAI on 12-OCT-26.", 450.0),
            ("ICICIB", "Alert: INR 899 deducted from A/C XX1234 for subscription.", 899.0),
            ("IDFCFB", "IDFC FIRST Card XX9910 swiped for Rs. 1,250.00 at HPCL.", 1250.0),
            ("HDFCBK", "Rs 150.00 cashback credited to your A/c XX1234 on 12-OCT-26. Ref 8811223344.", 150.0)
        ]
        for (sender, body, expectedAmt) in unusualLegit {
            let parsed = try await slm.parseBankMessage(rawText: body, senderOrTitle: sender)
            XCTAssertFalse(parsed.prediction.isInvalidEntry, "Must NOT drop legit alert: \(body)")
            XCTAssertEqual(parsed.amount ?? 0.0, expectedAmt, accuracy: 0.01)
            XCTAssertNotNil(parsed.transactionRecord)
        }
    }

    func testOnDeviceSlmCacheBoundedAndReleasesMemory() async throws {
        let slm = FinMoneyOnDeviceSlm()
        await slm.resetForTests()
        let beforeLoad = await slm.isWeightsLoadedInMemory()
        XCTAssertFalse(beforeLoad)

        for i in 1...80 {
            _ = try await slm.predict(rawText: "Rs \(100 + i).00 debited from A/C **1234 at SWIGGY \(i)", senderOrTitle: "HDFCBK")
        }
        let cached = await slm.cacheCount()
        XCTAssertLessThanOrEqual(cached, 64)

        await slm.releaseMemory(dropWeights: true)
        let afterRelease = await slm.isWeightsLoadedInMemory()
        let cacheAfterRelease = await slm.cacheCount()
        XCTAssertFalse(afterRelease)
        XCTAssertEqual(cacheAfterRelease, 0)
    }

    func testOnDeviceSlmDetectsSecondaryConfirmationAndSemanticDuplicate() async throws {
        let slm = FinMoneyOnDeviceSlm()
        await slm.resetForTests()

        let bankPred = try await slm.predict(
            rawText: "Rs.1,450.00 debited from A/c XX4821 to BBPS Utility Ref 998877665544.",
            senderOrTitle: "HDFCBK"
        )
        XCTAssertFalse(bankPred.isSecondaryConfirmation)

        let billerPred = try await slm.predict(
            rawText: "BESCOM bill payment successful! Payment of Rs 1,450 confirmed.",
            senderOrTitle: "BESCOM",
            sourcePackage: "com.phonepe.app"
        )
        XCTAssertTrue(billerPred.isFinancial)
        XCTAssertTrue(billerPred.isSecondaryConfirmation)

        let verdict = await slm.judgeSemanticDuplicate(
            firstText: "Rs.1,450.00 debited from A/c XX4821 to BBPS Utility",
            secondText: "BESCOM bill payment successful! Payment of Rs 1,450 confirmed.",
            firstSender: "HDFCBK",
            secondSender: "BESCOM",
            amount: 1450.0,
            type: "DEBIT",
            timeDiffSeconds: 480
        )
        XCTAssertTrue(verdict.isDuplicate)
    }

    func testCardNetworkDetectionAndAccountIntelligenceNoDoubleCounting() {
        XCTAssertEqual(AnalyticsAccountIntelligenceEngine.detectCardNetwork(issuerBank: "HDFC Bank", texts: ["Regalia Gold Visa"]), .visa)
        XCTAssertEqual(AnalyticsAccountIntelligenceEngine.detectCardNetwork(issuerBank: "Axis Bank", texts: ["Mastercard Credit"]), .mastercard)
        XCTAssertEqual(AnalyticsAccountIntelligenceEngine.detectCardNetwork(issuerBank: "SBI", texts: ["RuPay Select"]), .rupay)
        XCTAssertEqual(AnalyticsAccountIntelligenceEngine.detectCardNetwork(issuerBank: "Amex", texts: ["American Express"]), .amex)

        var comps = DateComponents()
        comps.year = 2026
        comps.month = 12
        comps.day = 15
        let tsMs = Int64(Calendar(identifier: .gregorian).date(from: comps)!.timeIntervalSince1970 * 1000)

        let cardTx = BankTransactionRecord(
            id: 1,
            cloudId: "cc_1",
            bankName: "HDFC Bank",
            accountNumberLast4: "4821",
            amount: 1200,
            merchant: "Swiggy",
            type: "DEBIT",
            classification: "Credit Card",
            category: "OUTSIDE_FOOD",
            timestamp: tsMs,
            originalText: "INR 1200 spent on HDFC Visa Credit Card XX4821 at SWIGGY",
            status: "APPROVED",
            isConfirmed: true
        )
        let linkedDebit = DebitItem(
            id: 10,
            month: 12,
            year: 2026,
            category: "OUTSIDE_FOOD",
            title: "Swiggy",
            amount: 1200,
            isPaid: true,
            isPaidViaCreditCard: true,
            notes: "Approved from HDFC Bank alert. bankTx:cc_1",
            createdAt: tsMs
        )
        let p2pTx = BankTransactionRecord(
            id: 2,
            cloudId: "p2p_1",
            bankName: "ICICI Bank",
            accountNumberLast4: "9012",
            amount: 500,
            merchant: "Rohan Sharma",
            type: "DEBIT",
            classification: "UPI",
            category: "PEER_TRANSFER",
            timestamp: tsMs,
            originalText: "Rs 500 paid to rohan.sharma@okaxis via UPI",
            status: "APPROVED",
            isConfirmed: true
        )

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: [cardTx, p2pTx],
            periodDebits: [linkedDebit],
            incomeSources: [],
            bankBalances: [BankBalanceItem(bankName: "ICICI Bank", accountNumberLast4: "9012", availableBalance: 25000, lastUpdatedTimestamp: tsMs)],
            month: 12,
            year: 2026
        )

        XCTAssertEqual(overview.cards.count, 1)
        XCTAssertEqual(overview.cards.first?.cardNetwork, .visa)
        XCTAssertEqual(overview.cards.first?.totalSpent ?? 0.0, 1200.0, accuracy: 0.01)
        XCTAssertEqual(overview.bankAccounts.count, 1)
        XCTAssertEqual(overview.bankAccounts.first?.bankName, "ICICI Bank")
        XCTAssertEqual(overview.bankAccounts.first?.latestBalance ?? 0.0, 25000.0, accuracy: 0.01)
        XCTAssertEqual(overview.p2pTransfers.count, 1)
        XCTAssertEqual(overview.p2pTransfers.first?.upiHandle, "rohan.sharma@okaxis")
    }

    func testAdaptiveLearningEditPropagatesToNewTransactionsAndGuardsPoisonedRules() {
        FinMoneyOnDeviceSlm.AdaptationStore.shared.resetForTests()
        var rules: [LearnedTransactionRule] = [
            LearnedTransactionRule(id: 99, patternKey: "vi", merchantDisplayName: "Swiggy", learnedCategory: "OUTSIDE_FOOD", learnedTitle: "Swiggy"),
            LearnedTransactionRule(id: 100, patternKey: "hdfcbank", merchantDisplayName: "HDFC Bank", learnedCategory: "GROCERIES", learnedTitle: "HDFC Bank")
        ]

        let oldDebit = DebitItem(id: 1, userId: "u1", category: "GENERAL", title: "MVS ENTERPROSES", amount: 150)
        let editedDebit = DebitItem(id: 1, userId: "u1", category: "GROCERIES", title: "Corner Kirana", amount: 150, tags: "daily")
        AdaptiveLearningEngine.learnFromDebitEdit(rules: &rules, oldItem: oldDebit, newItem: editedDebit)

        // Poisoned rules must be purged automatically
        XCTAssertFalse(rules.contains { $0.patternKey == "vi" })
        XCTAssertFalse(rules.contains { $0.patternKey == "hdfcbank" })

        // New transaction with original payee OR renamed alias auto-identifies category and tags
        let newOriginal = DebitItem(id: 2, userId: "u1", category: "GENERAL", title: "MVS ENTERPROSES", amount: 220)
        let appliedOriginal = AdaptiveLearningEngine.applyLearnedCategoryToNewDebit(newOriginal, learnedRules: rules, historicalDebits: [])
        XCTAssertEqual(appliedOriginal.category, "GROCERIES")
        XCTAssertEqual(appliedOriginal.tags, "daily")

        let aliasSuggestion = AdaptiveLearningEngine.suggestCategoryForTitleInput(
            title: "Corner Kirana",
            learnedRules: rules,
            historicalDebits: []
        )
        XCTAssertEqual(aliasSuggestion?.categoryKey, "GROCERIES")
        XCTAssertEqual(aliasSuggestion?.sourceLabel, "Learned rule")

        // Credit direction guard: expense rule must NOT overwrite an incoming CREDIT refund
        let refundTx = BankTransactionRecord(id: 3, merchant: "MVS ENTERPROSES", type: "CREDIT", category: "REFUND", amount: 150)
        let eval = AdaptiveLearningEngine.evaluateAndApply(rules: rules, parsedTx: refundTx, rawText: "Refund of Rs 150 from MVS ENTERPROSES", sender: "HDFCBK")
        XCTAssertEqual(eval.enhancedTx?.category, "REFUND")

        // Income modification learning -> new income auto-categorization
        AdaptiveLearningEngine.learnFromIncomeModification(title: "Acme Payroll", category: "SALARY")
        let inferredIncome = AdaptiveLearningEngine.inferLearnedIncomeCategory(title: "Acme Payroll", currentCategory: "OTHER")
        XCTAssertEqual(inferredIncome, "SALARY")
    }

    func testAccountIntelligenceMergesDebitAndCreditWithoutDebitCardDuplication() {
        var comps = DateComponents()
        comps.year = 2026
        comps.month = 5
        comps.day = 10
        comps.hour = 14
        let tsMs = Int64((Calendar.current.date(from: comps) ?? Date()).timeIntervalSince1970 * 1000)

        let debitTx = BankTransactionRecord(
            id: 201,
            bankName: "PhonePe",
            accountNumberLast4: "",
            amount: 40,
            merchant: "Chai Point",
            type: "DEBIT",
            classification: "UPI",
            category: "OUTSIDE_FOOD",
            timestamp: tsMs,
            originalText: "Rs 40.00 debited from A/c XX6789 via UPI to Chai Point. Not you? Call to block Debit Card.",
            status: "APPROVED",
            isConfirmed: true
        )
        let creditTx = BankTransactionRecord(
            id: 202,
            bankName: "HDFCBK",
            accountNumberLast4: "6789",
            amount: 15000,
            merchant: "Employer Credit",
            type: "CREDIT",
            classification: "Bank",
            category: "SALARY",
            timestamp: tsMs + 60000,
            originalText: "INR 15,000.00 credited to your A/c XX6789 via NEFT.",
            status: "APPROVED",
            isConfirmed: true
        )
        let legacyDebit = DebitItem(
            id: 50,
            month: 5,
            year: 2026,
            category: "OUTSIDE_FOOD",
            title: "Chai Point",
            amount: 40,
            isPaid: true,
            isPaidViaDebitCard: true,
            notes: "Approved from PhonePe alert. bankTx:201",
            createdAt: tsMs
        )

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: [debitTx, creditTx],
            periodDebits: [legacyDebit],
            incomeSources: [],
            bankBalances: [],
            month: 5,
            year: 2026
        )

        XCTAssertEqual(overview.bankAccounts.count, 1)
        XCTAssertEqual(overview.bankAccounts.first?.bankName, "HDFC Bank")
        XCTAssertEqual(overview.bankAccounts.first?.last4, "6789")
        XCTAssertEqual(overview.bankAccounts.first?.totalDebits ?? 0.0, 40.0, accuracy: 0.01)
        XCTAssertEqual(overview.bankAccounts.first?.totalCredits ?? 0.0, 15000.0, accuracy: 0.01)
        XCTAssertEqual(overview.cards.count, 0)
    }

    func testAccountIntelligenceSeparatesPeerAccountAndCardProperly() {
        var comps = DateComponents()
        comps.year = 2026
        comps.month = 12
        comps.day = 15
        comps.hour = 11
        comps.minute = 0
        let tsDate = Calendar.current.date(from: comps) ?? Date()
        let tsMs = Int64(tsDate.timeIntervalSince1970 * 1000)

        let bankTxs: [BankTransactionRecord] = [
            // Screenshot case 1: HDFC account debit with legacy wrong Debit Card classification
            BankTransactionRecord(
                id: 101,
                bankName: "HDFC Bank",
                accountNumberLast4: "0989",
                amount: 122_971,
                merchant: "SON OF FARMER SUGAR CANE",
                type: "DEBIT",
                classification: "Debit Card",
                category: "OUTSIDE_FOOD",
                timestamp: tsMs,
                originalText: "Sent Rs 122971.00 from HDFC Bank A/c 0989 to SON OF FARMER SUGAR CANE on 15/12/26. Not you? SMS BLOCK DC.",
                status: "APPROVED",
                isConfirmed: true
            ),
            // Screenshot case 2: Peer transfer with repeated sender title and wrong Debit Card flag
            BankTransactionRecord(
                id: 102,
                bankName: "Pradheep Adars: Pradheep Adars",
                accountNumberLast4: "",
                amount: 50_000,
                merchant: "you pradheep adars",
                type: "DEBIT",
                classification: "Debit Card",
                category: "GENERAL",
                timestamp: tsMs + 1_000,
                originalText: "You paid Pradheep Adars ₹50,000",
                status: "APPROVED",
                isConfirmed: true
            ),
            // Screenshot case 3: Real ICICI Credit Card
            BankTransactionRecord(
                id: 103,
                bankName: "ICICI Bank",
                accountNumberLast4: "9005",
                amount: 45_775,
                merchant: "Flipkart",
                type: "DEBIT",
                classification: "Credit Card",
                category: "SHOPPING",
                timestamp: tsMs + 2_000,
                originalText: "INR 45,775.00 spent on ICICI Bank Credit Card XX9005 at Flipkart",
                status: "APPROVED",
                isConfirmed: true
            ),
            // Screenshot case 4: Peer transfer Naveen Adp N8 with wrong Debit Card flag
            BankTransactionRecord(
                id: 104,
                bankName: "Naveen Adp N8: Naveen Adp N8",
                accountNumberLast4: "",
                amount: 27_500,
                merchant: "you Naveen Adp N8",
                type: "DEBIT",
                classification: "Debit Card",
                category: "GENERAL",
                timestamp: tsMs + 3_000,
                originalText: "You paid Naveen Adp N8 ₹27,500",
                status: "APPROVED",
                isConfirmed: true
            ),
            // Real Debit Card ATM withdrawal MUST stay under Cards
            BankTransactionRecord(
                id: 105,
                bankName: "ICICI Bank",
                accountNumberLast4: "9910",
                amount: 2_000,
                merchant: "ATM Cash",
                type: "DEBIT",
                classification: "Debit Card",
                category: "GENERAL",
                timestamp: tsMs + 4_000,
                originalText: "ICICI Bank Debit Card XX9910 used for ATM cash withdrawal of Rs 2,000.",
                status: "APPROVED",
                isConfirmed: true
            )
        ]

        let debits: [DebitItem] = [
            DebitItem(
                id: 1,
                month: 12,
                year: 2026,
                category: "OUTSIDE_FOOD",
                title: "SON OF FARMER SUGAR CANE",
                amount: 122_971,
                isPaid: true,
                isPaidViaDebitCard: true,
                notes: "Approved from HDFC Bank alert. bankTx:101",
                createdAt: tsMs
            ),
            DebitItem(
                id: 2,
                month: 12,
                year: 2026,
                category: "GENERAL",
                title: "you pradheep adars",
                amount: 50_000,
                isPaid: true,
                isPaidViaDebitCard: true,
                notes: "Approved from Pradheep Adars: Pradheep Adars alert. bankTx:102",
                createdAt: tsMs + 1_000
            ),
            DebitItem(
                id: 3,
                month: 12,
                year: 2026,
                category: "GENERAL",
                title: "you Naveen Adp N8",
                amount: 27_500,
                isPaid: true,
                isPaidViaDebitCard: true,
                notes: "Approved from Naveen Adp N8: Naveen Adp N8 alert. bankTx:104",
                createdAt: tsMs + 3_000
            )
        ]

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: debits,
            incomeSources: [],
            bankBalances: [],
            month: 12,
            year: 2026
        )

        XCTAssertEqual(overview.cards.count, 2)
        XCTAssertTrue(overview.cards.contains { $0.issuerBank == "ICICI Bank" && $0.last4 == "9005" && $0.kind == .creditCard })
        XCTAssertTrue(overview.cards.contains { $0.issuerBank == "ICICI Bank" && $0.last4 == "9910" && $0.kind == .debitCard })
        XCTAssertFalse(overview.cards.contains { $0.issuerBank.localizedCaseInsensitiveContains("Pradheep") || $0.issuerBank.localizedCaseInsensitiveContains("Naveen") })
        XCTAssertFalse(overview.cards.contains { $0.issuerBank.localizedCaseInsensitiveContains("HDFC") })

        XCTAssertEqual(overview.bankAccounts.count, 1)
        XCTAssertEqual(overview.bankAccounts.first?.bankName, "HDFC Bank")
        XCTAssertEqual(overview.bankAccounts.first?.last4, "0989")
        XCTAssertEqual(overview.bankAccounts.first?.totalDebits ?? 0.0, 122_971.0, accuracy: 0.01)

        XCTAssertEqual(overview.p2pTransfers.count, 2)
        XCTAssertTrue(overview.p2pTransfers.contains { $0.displayName == "Pradheep Adars" && abs($0.totalSent - 50_000.0) < 0.01 })
        XCTAssertTrue(overview.p2pTransfers.contains { $0.displayName == "Naveen Adp N8" && abs($0.totalSent - 27_500.0) < 0.01 })
    }

    func testAccountIntelligenceHonorsExplicitInstrumentOverridesAndCreditsDebitsEverywhere() {
        var comps = DateComponents()
        comps.year = 2026
        comps.month = 6
        comps.day = 10
        comps.hour = 12
        let tsDate = Calendar.current.date(from: comps) ?? Date()
        let tsMs = Int64(tsDate.timeIntervalSince1970 * 1000)

        let ccTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: .creditCard, name: "ICICI Bank", last4: "9005")
        let parsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag("note \(ccTag)")
        XCTAssertEqual(parsed?.type, .creditCard)
        XCTAssertEqual(parsed?.name, "ICICI Bank")
        XCTAssertEqual(parsed?.last4, "9005")
        XCTAssertEqual(parsed?.isExplicitOverride, true)

        let updatedNotes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
            "Approved bankTx:10 \(ccTag)",
            type: .peerTransfer,
            name: "Kiran Kumar",
            last4: ""
        )
        let reparsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(updatedNotes)
        XCTAssertEqual(reparsed?.type, .peerTransfer)
        XCTAssertEqual(reparsed?.name, "Kiran Kumar")
        XCTAssertTrue(updatedNotes.contains("bankTx:10"))

        let bankTxs: [BankTransactionRecord] = [
            BankTransactionRecord(
                id: 501, bankName: "HDFC Bank", accountNumberLast4: "1234",
                amount: 1200, merchant: "Grocery Store", type: "DEBIT",
                classification: "UPI", category: "GROCERIES", timestamp: tsMs,
                originalText: "Rs 1,200 debited from HDFC A/c 1234", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 502, bankName: "HDFC Bank", accountNumberLast4: "1234",
                amount: 5000, merchant: "Bonus Credit", type: "CREDIT",
                classification: "Bank", category: "SALARY", timestamp: tsMs + 1000,
                originalText: "Rs 5,000 credited to HDFC A/c 1234", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 503, bankName: "PhonePe", accountNumberLast4: "",
                amount: 2400, merchant: "Flipkart Order", type: "DEBIT",
                classification: "UPI", category: "SHOPPING", timestamp: tsMs + 2000,
                originalText: "Paid Rs 2,400 to Flipkart \(ccTag)", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 504, bankName: "HDFC Bank", accountNumberLast4: "1234",
                amount: 700, merchant: "Kiran Split", type: "DEBIT",
                classification: "Bank", category: "GENERAL", timestamp: tsMs + 3000,
                originalText: "Sent Rs 700 to Kiran \(AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: .peerTransfer, name: "Kiran Kumar", last4: ""))",
                status: "APPROVED", isConfirmed: true
            )
        ]

        let incomes: [IncomeSource] = [
            IncomeSource(
                id: "inc_refund_1", title: "Flipkart Refund", amount: 400,
                category: "REFUND", isReceived: true, sourceMonth: 6, sourceYear: 2026,
                instrumentTag: ccTag
            ),
            IncomeSource(
                id: "inc_peer_1", title: "Kiran Repaid", amount: 350,
                category: "PEER_TRANSFER", isReceived: true, sourceMonth: 6, sourceYear: 2026,
                instrumentTag: AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: .peerTransfer, name: "Kiran Kumar", last4: "")
            )
        ]

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: [],
            incomeSources: incomes,
            bankBalances: [],
            month: 6,
            year: 2026
        )

        let hdfc = overview.bankAccounts.first { $0.bankName == "HDFC Bank" && $0.last4 == "1234" }
        XCTAssertNotNil(hdfc)
        XCTAssertEqual(hdfc?.totalDebits ?? 0.0, 1200.0, accuracy: 0.01)
        XCTAssertEqual(hdfc?.totalCredits ?? 0.0, 5000.0, accuracy: 0.01)
        XCTAssertTrue(hdfc?.transactions.contains { $0.isCredit && $0.bankTxId == 502 } ?? false)
        XCTAssertTrue(hdfc?.transactions.contains { !$0.isCredit && $0.bankTxId == 501 } ?? false)

        let icici = overview.cards.first { $0.issuerBank == "ICICI Bank" && $0.last4 == "9005" }
        XCTAssertNotNil(icici)
        XCTAssertEqual(icici?.totalSpent ?? 0.0, 2400.0, accuracy: 0.01)
        XCTAssertEqual(icici?.creditRefundAmount ?? 0.0, 400.0, accuracy: 0.01)
        XCTAssertTrue(icici?.transactions.contains { !$0.isCredit && $0.bankTxId == 503 } ?? false)
        XCTAssertTrue(icici?.transactions.contains { $0.isCredit && $0.incomeId == "inc_refund_1" } ?? false)

        let kiran = overview.p2pTransfers.first { $0.displayName == "Kiran Kumar" }
        XCTAssertNotNil(kiran)
        XCTAssertEqual(kiran?.totalSent ?? 0.0, 700.0, accuracy: 0.01)
        XCTAssertEqual(kiran?.totalReceived ?? 0.0, 350.0, accuracy: 0.01)
        XCTAssertTrue(kiran?.transactions.contains { !$0.isCredit && $0.bankTxId == 504 } ?? false)
        XCTAssertTrue(kiran?.transactions.contains { $0.isCredit && $0.incomeId == "inc_peer_1" } ?? false)
    }

    func testAccountIntelligenceMapsCredCreditToHdfcAndNpsOverStaleAirtel() {
        var comps = DateComponents()
        comps.year = 2027
        comps.month = 1
        comps.day = 1
        comps.hour = 12
        let tsDate = Calendar.current.date(from: comps) ?? Date()
        let tsMs = Int64(tsDate.timeIntervalSince1970 * 1000)

        let bankTxs: [BankTransactionRecord] = [
            BankTransactionRecord(
                id: 701, bankName: "HDFC Bank", accountNumberLast4: "0989",
                amount: 15_000, merchant: "Salary", type: "CREDIT",
                classification: "Bank", category: "SALARY", timestamp: tsMs,
                originalText: "Rs 15,000 credited to HDFC Bank A/c XX0989", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 702, bankName: "HDFC Bank", accountNumberLast4: "0989",
                amount: 40, merchant: "Tea", type: "DEBIT",
                classification: "UPI", category: "OUTSIDE_FOOD", timestamp: tsMs + 1000,
                originalText: "Rs 40 debited from HDFC Bank A/c XX0989 via UPI", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 703, bankName: "CRED", accountNumberLast4: "",
                amount: 14_500, merchant: "PhonePe Credit", type: "CREDIT",
                classification: "UPI", category: "OTHER", timestamp: tsMs + 2000,
                originalText: "Rs 14,500 credited via PhonePe to your account", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 704, bankName: "Airtel Payments Bank", accountNumberLast4: "6474",
                amount: 10_841, merchant: "NPS Contribution", type: "CREDIT",
                classification: "Bank", category: "INVESTMENT", availableBalance: 2_232, timestamp: tsMs + 3000,
                originalText: "Contribution of Rs 10,841 credited to NPS PRAN XX6474. Avl Bal Rs 2,232.", status: "APPROVED", isConfirmed: true
            )
        ]

        let staleBalances: [BankBalanceItem] = [
            BankBalanceItem(
                bankName: "Airtel Payments Bank",
                accountNumberLast4: "6474",
                availableBalance: 2_232,
                lastUpdatedTimestamp: tsMs + 3000
            )
        ]

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: [],
            incomeSources: [],
            bankBalances: staleBalances,
            month: 1,
            year: 2027
        )

        XCTAssertEqual(overview.bankAccounts.count, 2)
        XCTAssertFalse(overview.bankAccounts.contains { $0.bankName.caseInsensitiveCompare("Cred") == .orderedSame })
        XCTAssertFalse(overview.bankAccounts.contains { $0.bankName.localizedCaseInsensitiveContains("Airtel") })

        let hdfc = overview.bankAccounts.first { $0.bankName == "HDFC Bank" && $0.last4 == "0989" }
        XCTAssertEqual(hdfc?.txCount, 3)
        XCTAssertEqual(hdfc?.totalCredits ?? 0.0, 29_500.0, accuracy: 0.01)
        XCTAssertEqual(hdfc?.totalDebits ?? 0.0, 40.0, accuracy: 0.01)

        let nps = overview.bankAccounts.first { $0.bankName == "NPS Account" && $0.last4 == "6474" }
        XCTAssertEqual(nps?.txCount, 1)
        XCTAssertEqual(nps?.totalCredits ?? 0.0, 10_841.0, accuracy: 0.01)
        XCTAssertEqual(nps?.latestBalance ?? 0.0, 2_232.0, accuracy: 0.01)

        let realAirtelOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: [
                BankTransactionRecord(
                    id: 801, bankName: "Airtel Payments Bank", accountNumberLast4: "4321",
                    amount: 500, merchant: "Cash Deposit", type: "CREDIT",
                    classification: "Bank", category: "OTHER", timestamp: tsMs,
                    originalText: "Rs 500 credited to your Airtel Payments Bank A/c XX4321", status: "APPROVED", isConfirmed: true
                )
            ],
            periodDebits: [],
            incomeSources: [],
            bankBalances: [],
            month: 1,
            year: 2027
        )
        XCTAssertEqual(realAirtelOverview.bankAccounts.first?.bankName, "Airtel Payments Bank")
    }

    func testAccountIntelligenceReconcilesAccountsCardsAndP2p() {
        var comps = DateComponents()
        comps.year = 2026
        comps.month = 8
        comps.day = 10
        comps.hour = 10
        let tsDate = Calendar.current.date(from: comps) ?? Date()
        let tsMs = Int64(tsDate.timeIntervalSince1970 * 1000)

        let bankTxs: [BankTransactionRecord] = [
            BankTransactionRecord(
                id: 901, bankName: "HDFC Bank", accountNumberLast4: "4821",
                amount: 15_000, merchant: "Salary", type: "CREDIT",
                classification: "Bank", category: "SALARY", availableBalance: 25_000, timestamp: tsMs,
                originalText: "Rs 15,000 credited to HDFC A/c XX4821. Avl Bal Rs 25,000.", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 902, bankName: "HDFC Bank", accountNumberLast4: "4821",
                amount: 2_000, merchant: "Groceries", type: "DEBIT",
                classification: "UPI", category: "GROCERIES", availableBalance: 23_000, timestamp: tsMs + 60_000,
                originalText: "Rs 2,000 debited from HDFC A/c XX4821. Avl Bal Rs 23,000.", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 903, bankName: "ICICI Bank", accountNumberLast4: "9005",
                amount: 5_000, merchant: "Amazon", type: "DEBIT",
                classification: "Credit Card", category: "SHOPPING", timestamp: tsMs + 120_000,
                originalText: "INR 5,000 spent on ICICI Credit Card XX9005 at Amazon", status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 904, bankName: "HDFC Bank", accountNumberLast4: "4821",
                amount: 1_200, merchant: "Rahul Verma", type: "DEBIT",
                classification: "UPI", category: "PEER_TRANSFER", timestamp: tsMs + 180_000,
                originalText: "Paid Rs 1,200 to rahul.verma@okaxis from HDFC A/c XX4821", status: "APPROVED", isConfirmed: true
            )
        ]

        let incomes: [IncomeSource] = [
            IncomeSource(
                id: "inc_cc_ref", title: "Amazon Refund", amount: 1_000,
                category: "REFUND", isReceived: true, sourceMonth: 8, sourceYear: 2026,
                instrumentTag: AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: .creditCard, name: "ICICI Bank", last4: "9005")
            ),
            IncomeSource(
                id: "inc_p2p_in", title: "Rahul Repaid", amount: 500,
                category: "PEER_TRANSFER", isReceived: true, sourceMonth: 8, sourceYear: 2026,
                instrumentTag: AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(type: .peerTransfer, name: "Rahul Verma", last4: "")
            )
        ]

        let autoOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: [],
            incomeSources: incomes,
            bankBalances: [],
            month: 8,
            year: 2026
        )
        let autoHdfc = autoOverview.bankAccounts.first { $0.bankName == "HDFC Bank" }
        XCTAssertEqual(autoHdfc?.isStartingBalanceInferred, true)
        XCTAssertEqual(autoHdfc?.isStartingBalanceManual, false)
        XCTAssertEqual(autoHdfc?.startingBalance ?? 0.0, 11_200.0, accuracy: 0.01)
        XCTAssertEqual(autoHdfc?.endingBalance ?? 0.0, 23_000.0, accuracy: 0.01)
        XCTAssertEqual(autoHdfc?.reconciliationDiff ?? 999.0, 0.0, accuracy: 0.01)

        let manualBalances: [BankBalanceItem] = [
            BankBalanceItem(
                bankName: "HDFC Bank",
                accountNumberLast4: "4821",
                startingBalance: 0.0,
                availableBalance: 23_000.0,
                notes: AnalyticsAccountIntelligenceEngine.manualStartMarker,
                lastUpdatedTimestamp: tsMs + 500_000
            ),
            BankBalanceItem(
                bankName: AnalyticsAccountIntelligenceEngine.balanceStorageName(type: .creditCard, name: "ICICI Bank"),
                accountNumberLast4: "9005",
                startingBalance: 3_000.0,
                notes: AnalyticsAccountIntelligenceEngine.manualStartMarker,
                lastUpdatedTimestamp: tsMs + 500_000
            ),
            BankBalanceItem(
                bankName: AnalyticsAccountIntelligenceEngine.balanceStorageName(type: .peerTransfer, name: "Rahul Verma"),
                accountNumberLast4: "",
                startingBalance: 400.0,
                notes: AnalyticsAccountIntelligenceEngine.manualStartMarker,
                lastUpdatedTimestamp: tsMs + 500_000
            )
        ]

        let manualOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: [],
            incomeSources: incomes,
            bankBalances: manualBalances,
            month: 8,
            year: 2026
        )

        XCTAssertEqual(manualOverview.bankAccounts.count, 1)
        let manHdfc = manualOverview.bankAccounts.first
        XCTAssertEqual(manHdfc?.isStartingBalanceManual, true)
        XCTAssertEqual(manHdfc?.isStartingBalanceInferred, false)
        XCTAssertEqual(manHdfc?.startingBalance ?? 999.0, 0.0, accuracy: 0.01)
        XCTAssertEqual(manHdfc?.endingBalance ?? 0.0, 11_800.0, accuracy: 0.01)
        XCTAssertEqual(manHdfc?.reconciliationDiff ?? 0.0, 11_200.0, accuracy: 0.01)

        let manCard = manualOverview.cards.first { $0.issuerBank == "ICICI Bank" && $0.last4 == "9005" }
        XCTAssertEqual(manCard?.isStartingBalanceManual, true)
        XCTAssertEqual(manCard?.startingBalance ?? 0.0, 3_000.0, accuracy: 0.01)
        XCTAssertEqual(manCard?.endingBalance ?? 0.0, 7_000.0, accuracy: 0.01)

        let manPeer = manualOverview.p2pTransfers.first { $0.displayName == "Rahul Verma" }
        XCTAssertEqual(manPeer?.isStartingBalanceManual, true)
        XCTAssertEqual(manPeer?.startingBalance ?? 0.0, 400.0, accuracy: 0.01)
        XCTAssertEqual(manPeer?.endingBalance ?? 0.0, -300.0, accuracy: 0.01)
    }

    func testAccountIntelligenceDropsStaleUnverifiedAirtelSeedAndMergesCredIntoActiveHdfc() {
        var comps = DateComponents()
        comps.year = 2027
        comps.month = 1
        comps.day = 1
        comps.hour = 10
        let tsDate = Calendar.current.date(from: comps) ?? Date()
        let tsMs = Int64(tsDate.timeIntervalSince1970 * 1000)

        let bankTxs: [BankTransactionRecord] = [
            BankTransactionRecord(
                id: 901, bankName: "HDFC Bank", accountNumberLast4: "0989",
                amount: 15_000, merchant: "Salary Credit", type: "CREDIT",
                classification: "Bank", category: "SALARY", timestamp: tsMs,
                originalText: "Rs 15,000 credited to HDFC Bank A/c XX0989",
                status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 902, bankName: "HDFC Bank", accountNumberLast4: "0989",
                amount: 40, merchant: "Tea Shop", type: "DEBIT",
                classification: "UPI", category: "OUTSIDE_FOOD", timestamp: tsMs + 1000,
                originalText: "Rs 40 debited from HDFC Bank A/c XX0989",
                status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 903, bankName: "Cred", accountNumberLast4: "",
                amount: 14_500, merchant: "PhonePe Credit", type: "CREDIT",
                classification: "Bank", category: "GENERAL", timestamp: tsMs + 2000,
                originalText: "You received Rs 14,500",
                status: "APPROVED", isConfirmed: true
            ),
            BankTransactionRecord(
                id: 904, bankName: "NPS Account", accountNumberLast4: "6474",
                amount: 10_841, merchant: "NPS Trust Contribution", type: "CREDIT",
                classification: "Bank", category: "INVESTMENT", timestamp: tsMs + 3000,
                originalText: "Rs 10,841 credited to NPS Account XX6474 PRAN",
                status: "APPROVED", isConfirmed: true
            )
        ]

        let staleBalances: [BankBalanceItem] = [
            BankBalanceItem(
                id: "airtel_legacy",
                bankName: "Airtel Payments Bank",
                accountNumberLast4: "",
                availableBalance: 2_232,
                endingBalance: 2_232,
                lastUpdatedTimestamp: tsMs
            )
        ]

        let overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions: bankTxs,
            periodDebits: [],
            incomeSources: [],
            bankBalances: staleBalances,
            month: 1,
            year: 2027
        )

        XCTAssertEqual(overview.bankAccounts.count, 2)
        XCTAssertFalse(overview.bankAccounts.contains { $0.bankName.caseInsensitiveCompare("Cred") == .orderedSame })
        XCTAssertFalse(overview.bankAccounts.contains { $0.bankName.localizedCaseInsensitiveContains("Airtel") })

        let hdfc = overview.bankAccounts.first { $0.bankName == "HDFC Bank" && $0.last4 == "0989" }
        XCTAssertEqual(hdfc?.txCount, 3)
        XCTAssertEqual(hdfc?.totalCredits ?? 0.0, 29_500.0, accuracy: 0.01)
        XCTAssertEqual(hdfc?.totalDebits ?? 0.0, 40.0, accuracy: 0.01)
        XCTAssertTrue(hdfc?.transactions.allSatisfy { $0.instrumentName == "HDFC Bank" && $0.instrumentLast4 == "0989" } == true)

        let nps = overview.bankAccounts.first { $0.bankName == "NPS Account" && $0.last4 == "6474" }
        XCTAssertEqual(nps?.txCount, 1)
        XCTAssertEqual(nps?.totalCredits ?? 0.0, 10_841.0, accuracy: 0.01)
        XCTAssertEqual(overview.totalAccountCredits, 40_341.0, accuracy: 0.01)
        XCTAssertEqual(overview.totalAccountDebits, 40.0, accuracy: 0.01)
    }
}


