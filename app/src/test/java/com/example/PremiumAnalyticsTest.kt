package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.model.BankBalanceItem
import com.example.data.model.BankTransactionRecord
import com.example.data.model.CategorySummary
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.MonthlyFinanceSummary
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import com.example.ui.analytics.AnalyticsAccountsAndP2pSectionCard
import com.example.ui.analytics.AnalyticsExecutiveHeroCard
import com.example.ui.analytics.AnalyticsExecutiveInsightsGrid
import com.example.ui.analytics.AnalyticsMetricsEngine
import com.example.ui.analytics.AnalyticsSectionFilter
import com.example.ui.analytics.AnalyticsSectionFilterBar
import com.example.ui.analytics.CardNetwork
import com.example.ui.analytics.MonthlySpendPoint
import com.example.ui.analytics.PaymentInstrumentKind
import com.example.ui.analytics.RankedCategoryRowCard
import com.example.ui.analytics.SavingsHealthTier
import com.example.ui.analytics.SixMonthSpendingTrendCard
import com.example.ui.analytics.TransactionInstrumentType
import com.example.ui.screens.AnimatedIncomeVsExpenseAnalyticsCard
import com.example.ui.theme.FinMoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PremiumAnalyticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleCategory(
        key: String,
        name: String,
        total: Double,
        paid: Double = total,
        pending: Double = 0.0,
        items: Int = 3,
        paidCount: Int = items,
        colorHex: String = "#1D4ED8"
    ) = CategorySummary(
        categoryKey = key,
        categoryName = name,
        iconKey = "Category",
        colorHex = colorHex,
        totalAmount = total,
        paidAmount = paid,
        yetToPayAmount = pending,
        itemCount = items,
        paidCount = paidCount
    )

    private fun sampleDebit(
        id: Long,
        amount: Double,
        month: Int,
        year: Int,
        day: Int = 10
    ) = DebitItem(
        id = id,
        title = "Expense $id",
        amount = amount,
        category = "GROCERY",
        month = month,
        year = year,
        dueDateDay = day
    )

    // -------------------------------------------------------------------------
    // POSITIVE UNIT TESTS: AnalyticsMetricsEngine
    // -------------------------------------------------------------------------

    @Test
    fun compute_excellentSavingsAndBreakdown_calculatesExactMetrics() {
        val summary = MonthlyFinanceSummary(
            totalIncome = 100_000.0,
            totalDebits = 60_000.0,
            totalBankDebits = 45_000.0,
            totalCcDebits = 15_000.0,
            totalPaid = 48_000.0,
            totalYetToPay = 12_000.0,
            netFlexibleSpending = 40_000.0,
            categoryBreakdown = listOf(
                sampleCategory("RENT", "Housing & Rent", 30_000.0, 30_000.0, 0.0),
                sampleCategory("GROCERY", "Groceries", 18_000.0, 12_000.0, 6_000.0),
                sampleCategory("DINING", "Dining", 12_000.0, 6_000.0, 6_000.0)
            )
        )
        val debits = listOf(
            sampleDebit(1, 50_000.0, month = 2, year = 2026),
            sampleDebit(2, 60_000.0, month = 3, year = 2026)
        )
        val fixedNow = Calendar.getInstance().apply {
            set(2026, Calendar.MARCH, 20, 12, 0, 0)
        }.timeInMillis

        val metrics = AnalyticsMetricsEngine.compute(
            summary = summary,
            allDebits = debits,
            month = 3,
            year = 2026,
            nowMillis = fixedNow
        )

        assertEquals(SavingsHealthTier.EXCELLENT, metrics.healthTier)
        assertEquals(40.0, metrics.savingsRatePercent!!, 0.01)
        assertEquals(0.8f, metrics.paidRatio, 0.001f)
        assertEquals(25.0, metrics.creditCardSharePercent, 0.01)
        assertEquals(20.0, metrics.monthOverMonthDeltaPercent!!, 0.01)
        assertEquals("Feb", metrics.previousMonthLabel)
        assertEquals(3_000.0, metrics.dailyAverageSpend, 0.01) // 60,000 / 20 elapsed days
        assertEquals("Housing & Rent", metrics.topCategoryName)
        assertEquals(50.0, metrics.topCategorySharePercent, 0.01)
        assertEquals(6, metrics.sixMonthTrend.size)
        assertTrue(metrics.sixMonthTrend.last().isSelected)
    }

    @Test
    fun compute_healthyAndTightTiers_classifyCorrectly() {
        val healthy = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 100_000.0,
                totalDebits = 80_000.0,
                netFlexibleSpending = 20_000.0
            ),
            allDebits = emptyList(),
            month = 4,
            year = 2026
        )
        assertEquals(SavingsHealthTier.HEALTHY, healthy.healthTier)

        val tight = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 100_000.0,
                totalDebits = 92_000.0,
                netFlexibleSpending = 8_000.0
            ),
            allDebits = emptyList(),
            month = 4,
            year = 2026
        )
        assertEquals(SavingsHealthTier.TIGHT, tight.healthTier)
    }

    @Test
    fun compute_sixMonthTrendCrossesYearBoundary_andComputesMomDelta() {
        val debits = listOf(
            sampleDebit(1, 10_000.0, month = 9, year = 2025),
            sampleDebit(2, 20_000.0, month = 12, year = 2025),
            sampleDebit(3, 15_000.0, month = 1, year = 2026),
            sampleDebit(4, 12_000.0, month = 2, year = 2026)
        )
        val summary = MonthlyFinanceSummary(
            totalIncome = 50_000.0,
            totalDebits = 12_000.0,
            netFlexibleSpending = 38_000.0
        )

        val metrics = AnalyticsMetricsEngine.compute(
            summary = summary,
            allDebits = debits,
            month = 2,
            year = 2026
        )

        assertEquals(listOf("Sep", "Oct", "Nov", "Dec", "Jan", "Feb"), metrics.sixMonthTrend.map { it.shortLabel })
        assertEquals(listOf(2025, 2025, 2025, 2025, 2026, 2026), metrics.sixMonthTrend.map { it.year })
        assertEquals(15_000.0, metrics.previousMonthSpend, 0.01)
        assertEquals(-20.0, metrics.monthOverMonthDeltaPercent!!, 0.01)
    }

    // -------------------------------------------------------------------------
    // NEGATIVE UNIT TESTS: Zero State, Deficit & Non-Finite Values
    // -------------------------------------------------------------------------

    @Test
    fun compute_zeroIncomeAndZeroDebits_returnsNoDataWithoutDivisionByZero() {
        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(),
            allDebits = emptyList(),
            month = 1,
            year = 2026
        )

        assertEquals(SavingsHealthTier.NO_DATA, metrics.healthTier)
        assertNull(metrics.savingsRatePercent)
        assertEquals(0f, metrics.paidRatio, 0.001f)
        assertEquals(0.0, metrics.creditCardSharePercent, 0.001)
        assertNull(metrics.monthOverMonthDeltaPercent)
        assertEquals(0.0, metrics.dailyAverageSpend, 0.001)
        assertNull(metrics.topCategoryName)
    }

    @Test
    fun compute_deficitOverspending_returnsDeficitAndCleanNegativeFormatting() {
        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 40_000.0,
                totalDebits = 52_500.0,
                netFlexibleSpending = -12_500.0
            ),
            allDebits = emptyList(),
            month = 5,
            year = 2026
        )

        assertEquals(SavingsHealthTier.DEFICIT, metrics.healthTier)
        assertTrue(metrics.savingsRatePercent!! < 0.0)
        assertEquals("-₹12,500", AnalyticsMetricsEngine.formatFullCurrency(metrics.netSavings, "₹"))
        assertEquals("-₹12.5K", AnalyticsMetricsEngine.formatCompactCurrency(metrics.netSavings, "₹"))
    }

    @Test
    fun compute_nonFiniteValues_sanitizedSafelyWithoutNaNOrCrash() {
        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = Double.NaN,
                totalDebits = Double.POSITIVE_INFINITY,
                totalPaid = Double.NaN,
                totalYetToPay = Double.NEGATIVE_INFINITY,
                netFlexibleSpending = Double.NaN
            ),
            allDebits = listOf(sampleDebit(1, Double.NaN, month = 4, year = 2026)),
            month = 4,
            year = 2026
        )

        assertFalse(metrics.totalIncome.isNaN())
        assertFalse(metrics.totalOutflow.isNaN())
        assertFalse(metrics.netSavings.isNaN())
        assertEquals(SavingsHealthTier.NO_DATA, metrics.healthTier)
        assertEquals("₹0", AnalyticsMetricsEngine.formatFullCurrency(Double.NaN, "₹"))
    }

    // -------------------------------------------------------------------------
    // ROBOLECTRIC COMPOSE UI TESTS (Positive & Negative UI Flows)
    // -------------------------------------------------------------------------

    @Test
    fun executiveHero_rendersMetricsAndTriggersAllActionCallbacks() {
        var backClicks = 0
        var pickerClicks = 0
        var prevClicks = 0
        var nextClicks = 0
        var privacyClicks = 0
        var incomeClicks = 0

        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 120_000.0,
                totalDebits = 60_000.0,
                netFlexibleSpending = 60_000.0
            ),
            allDebits = emptyList(),
            month = 6,
            year = 2026
        )

        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsExecutiveHeroCard(
                    periodLabel = "Jun 2026",
                    currencySymbol = "₹",
                    metrics = metrics,
                    isPrivacyVisible = true,
                    onBack = { backClicks++ },
                    onOpenPeriodPicker = { pickerClicks++ },
                    onPreviousMonth = { prevClicks++ },
                    onNextMonth = { nextClicks++ },
                    onTogglePrivacy = { privacyClicks++ },
                    onOpenIncomeBreakdown = { incomeClicks++ },
                    fullBleed = false
                )
            }
        }

        composeRule.onNodeWithTag("analytics_health_badge").assertTextContains("Excellent", substring = true)
        composeRule.onNodeWithTag("analytics_net_savings_value").assertTextContains("₹60,000", substring = true)

        composeRule.onNodeWithTag("analytics_back_button").performClick()
        composeRule.onNodeWithTag("analytics_period_picker_button").performClick()
        composeRule.onNodeWithTag("analytics_prev_month_button").performClick()
        composeRule.onNodeWithTag("analytics_next_month_button").performClick()
        composeRule.onNodeWithTag("analytics_privacy_toggle").performClick()
        composeRule.onNodeWithTag("analytics_income_breakdown_trigger").performClick()

        assertEquals(1, backClicks)
        assertEquals(1, pickerClicks)
        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, privacyClicks)
        assertEquals(1, incomeClicks)
    }

    @Test
    fun executiveHero_privacyHidden_masksSensitiveAmounts() {
        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 95_000.0,
                totalDebits = 42_000.0,
                netFlexibleSpending = 53_000.0
            ),
            allDebits = emptyList(),
            month = 6,
            year = 2026
        )

        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsExecutiveHeroCard(
                    periodLabel = "Jun 2026",
                    currencySymbol = "₹",
                    metrics = metrics,
                    isPrivacyVisible = false,
                    onBack = {},
                    onOpenPeriodPicker = {},
                    onPreviousMonth = {},
                    onNextMonth = {},
                    onTogglePrivacy = {},
                    onOpenIncomeBreakdown = {},
                    fullBleed = false
                )
            }
        }

        composeRule.onNodeWithTag("analytics_net_savings_value").assertTextContains("₹••••••")
        composeRule.onNodeWithText("₹53,000").assertDoesNotExist()
    }

    @Test
    fun sectionFilterBar_selectsEachAnalyticsSection() {
        val selections = mutableListOf<AnalyticsSectionFilter>()
        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsSectionFilterBar(
                    selected = AnalyticsSectionFilter.ALL,
                    onSelect = { selections.add(it) }
                )
            }
        }

        composeRule.onNodeWithTag("analytics_filter_CASH_FLOW").performClick()
        composeRule.onNodeWithTag("analytics_filter_CALENDAR").performClick()
        composeRule.onNodeWithTag("analytics_filter_CATEGORIES").performClick()
        composeRule.onNodeWithTag("analytics_filter_ACCOUNTS").performClick()

        assertEquals(
            listOf(
                AnalyticsSectionFilter.CASH_FLOW,
                AnalyticsSectionFilter.CALENDAR,
                AnalyticsSectionFilter.CATEGORIES,
                AnalyticsSectionFilter.ACCOUNTS
            ),
            selections
        )
    }

    @Test
    fun sixMonthTrendCard_tappingMonthBarJumpsToThatMonth() {
        var selectedPair: Pair<Int, Int>? = null
        val points = listOf(
            MonthlySpendPoint(10, 2025, "Oct", 18_000.0, false),
            MonthlySpendPoint(11, 2025, "Nov", 24_000.0, false),
            MonthlySpendPoint(12, 2025, "Dec", 32_000.0, false),
            MonthlySpendPoint(1, 2026, "Jan", 21_000.0, false),
            MonthlySpendPoint(2, 2026, "Feb", 19_000.0, false),
            MonthlySpendPoint(3, 2026, "Mar", 27_000.0, true)
        )

        composeRule.setContent {
            FinMoneyTheme {
                SixMonthSpendingTrendCard(
                    points = points,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onSelectMonthYear = { m, y -> selectedPair = m to y }
                )
            }
        }

        composeRule.onNodeWithTag("analytics_month_bar_2").performClick()
        assertEquals(12 to 2025, selectedPair)
    }

    @Test
    fun sixMonthTrendCard_zeroSpend_displaysEmptyStateMessage() {
        val emptyPoints = listOf(
            MonthlySpendPoint(1, 2026, "Jan", 0.0, false),
            MonthlySpendPoint(2, 2026, "Feb", 0.0, true)
        )

        composeRule.setContent {
            FinMoneyTheme {
                SixMonthSpendingTrendCard(
                    points = emptyPoints,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onSelectMonthYear = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Monthly spending bars will appear as you record expenses.")
            .assertIsDisplayed()
    }

    @Test
    fun insightsGrid_rendersAllFourBentoCardsAndTriggersTopCategoryDrillDown() {
        var inspectedTop = false
        val metrics = AnalyticsMetricsEngine.compute(
            summary = MonthlyFinanceSummary(
                totalIncome = 100_000.0,
                totalDebits = 40_000.0,
                totalPaid = 30_000.0,
                totalYetToPay = 10_000.0,
                totalBankDebits = 28_000.0,
                totalCcDebits = 12_000.0,
                netFlexibleSpending = 60_000.0,
                categoryBreakdown = listOf(sampleCategory("RENT", "Rent", 25_000.0))
            ),
            allDebits = listOf(sampleDebit(1, 50_000.0, month = 5, year = 2026)),
            month = 6,
            year = 2026
        )

        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsExecutiveInsightsGrid(
                    metrics = metrics,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onInspectTopCategory = { inspectedTop = true }
                )
            }
        }

        composeRule.onNodeWithTag("analytics_settlement_card").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_payment_mix_card").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_mom_velocity_card").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_top_category_card").assertIsDisplayed().performClick()

        assertTrue(inspectedTop)
    }

    @Test
    fun rankedCategoryCard_invalidHexColor_rendersSafelyAndTriggersClick() {
        var clicked = false
        val badColorCategory = sampleCategory(
            key = "CUSTOM_BAD",
            name = "Subscriptions",
            total = 2_499.0,
            paid = 1_499.0,
            pending = 1_000.0,
            colorHex = "not-a-valid-hex"
        )

        composeRule.setContent {
            FinMoneyTheme {
                RankedCategoryRowCard(
                    rank = 1,
                    category = badColorCategory,
                    shareRatio = 0.25f,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onClick = { clicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("analytics_category_row_CUSTOM_BAD")
            .assertIsDisplayed()
            .performClick()
        assertTrue(clicked)
    }

    @Test
    fun animatedIncomeVsExpenseCard_rendersSurplusAndTriggersSourcesCallback() {
        var sourcesOpened = false
        val summary = MonthlyFinanceSummary(
            totalIncome = 80_000.0,
            totalDebits = 50_000.0,
            netFlexibleSpending = 30_000.0
        )

        composeRule.setContent {
            FinMoneyTheme {
                AnimatedIncomeVsExpenseAnalyticsCard(
                    summary = summary,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onOpenIncomeBreakdown = { sourcesOpened = true }
                )
            }
        }

        composeRule.onNodeWithTag("analytics_income_vs_expense_card").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly Surplus").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_cashflow_income_pill").performClick()
        assertTrue(sourcesOpened)
    }

    @Test
    fun accountIntelligence_discoversCardsBankAccountsAndP2pWithoutDoubleCounting() {
        val periodTs = Calendar.getInstance().apply {
            set(2026, Calendar.MARCH, 15, 11, 0, 0)
        }.timeInMillis

        val bankTxs = listOf(
            // HDFC Savings debit approved into DebitItem via bankTx:101
            BankTransactionRecord(
                id = 101L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "4821",
                amount = 1_500.0,
                availableBalance = 42_500.0,
                type = "DEBIT",
                classification = "UPI",
                category = DebitCategory.PEER_TRANSFER.name,
                merchant = "Rahul Sharma",
                originalText = "Rs 1,500 debited from A/c XX4821 to rahul.sharma@okaxis",
                timestamp = periodTs,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // HDFC Savings credit received back from same P2P person
            BankTransactionRecord(
                id = 102L,
                bankName = "HDFCBK",
                accountNumberLast4 = "4821",
                amount = 600.0,
                availableBalance = 43_100.0,
                type = "CREDIT",
                classification = "UPI",
                category = DebitCategory.PEER_TRANSFER.name,
                merchant = "Rahul Sharma",
                originalText = "Rs 600 credited to A/c XX4821 from rahul.sharma@okaxis",
                timestamp = periodTs + 60_000L,
                isConfirmed = false,
                status = "PENDING"
            ),
            // HDFC Credit Card spend
            BankTransactionRecord(
                id = 103L,
                bankName = "HDFC Credit Card",
                accountNumberLast4 = "7788",
                amount = 2_400.0,
                type = "DEBIT",
                classification = "Credit Card",
                category = DebitCategory.OUTSIDE_FOOD.name,
                merchant = "Blue Tokai",
                originalText = "HDFC Credit Card xx7788 spent Rs 2,400 at Blue Tokai",
                timestamp = periodTs + 120_000L,
                isConfirmed = false,
                status = "PENDING"
            ),
            // ICICI Debit Card ATM withdrawal (counts under Debit Cards AND ICICI Bank Account)
            BankTransactionRecord(
                id = 104L,
                bankName = "ICICI Bank",
                accountNumberLast4 = "9910",
                amount = 3_000.0,
                availableBalance = 18_000.0,
                type = "DEBIT",
                classification = "Debit Card",
                category = DebitCategory.GENERAL.name,
                merchant = "ATM Cash",
                originalText = "ICICI Debit Card XX9910 used at ATM for Rs 3,000",
                timestamp = periodTs + 180_000L,
                isConfirmed = false,
                status = "PENDING"
            ),
            // Rejected item MUST be excluded
            BankTransactionRecord(
                id = 105L,
                bankName = "Axis Bank",
                accountNumberLast4 = "3322",
                amount = 9_999.0,
                type = "DEBIT",
                classification = "UPI",
                category = DebitCategory.PEER_TRANSFER.name,
                merchant = "Ignored Peer",
                originalText = "Rejected txn",
                timestamp = periodTs + 240_000L,
                status = "REJECTED"
            )
        )

        val debits = listOf(
            // Linked to bankTx:101 -> MUST NOT double count ₹1,500!
            DebitItem(
                id = 1L,
                title = "Rahul Sharma",
                amount = 1_500.0,
                category = DebitCategory.PEER_TRANSFER.name,
                month = 3,
                year = 2026,
                dueDateDay = 15,
                isPaid = true,
                notes = "Approved from HDFC Bank alert. bankTx:101"
            ),
            // Manual Credit Card expense (distinct from alert)
            DebitItem(
                id = 2L,
                title = "Amazon Prime",
                amount = 1_499.0,
                category = DebitCategory.SUBSCRIPTION.name,
                month = 3,
                year = 2026,
                dueDateDay = 16,
                isPaid = true,
                isPaidViaCreditCard = true,
                notes = "Axis Credit Card xx5544"
            )
        )

        val balances = listOf(
            BankBalanceItem(
                id = "b1",
                bankName = "SBI",
                accountNumberLast4 = "1122",
                startingBalance = 25_000.0,
                availableBalance = 25_000.0
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = debits,
            incomeSources = emptyList<IncomeSource>(),
            bankBalances = balances,
            month = 3,
            year = 2026
        )

        // Bank accounts: HDFC Bank (4821 merged with HDFCBK), SBI (1122 from balance) — ICICI Debit Card stays strictly under Cards, Axis rejected excluded
        assertEquals(2, overview.bankAccounts.size)
        val hdfcBank = overview.bankAccounts.first { it.bankName == "HDFC Bank" && it.last4 == "4821" }
        assertEquals(1_500.0, hdfcBank.totalDebits, 0.01) // No double count with DebitItem!
        assertEquals(600.0, hdfcBank.totalCredits, 0.01)
        assertEquals(43_100.0, hdfcBank.latestBalance!!, 0.01)

        // Cards: HDFC Credit Card xx7788, Axis Credit Card xx5544, ICICI Debit Card xx9910
        assertEquals(3, overview.cards.size)
        assertEquals(6_899.0, overview.totalCardSpend, 0.01)
        assertTrue(overview.cards.any { it.issuerBank == "HDFC Bank" && it.last4 == "7788" && it.kind == PaymentInstrumentKind.CREDIT_CARD })
        assertTrue(overview.cards.any { it.issuerBank == "Axis Bank" && it.last4 == "5544" && it.kind == PaymentInstrumentKind.CREDIT_CARD })
        assertTrue(overview.cards.any { it.issuerBank == "ICICI Bank" && it.last4 == "9910" && it.kind == PaymentInstrumentKind.DEBIT_CARD })

        // P2P: Rahul Sharma merged across sent + received via same handle & name
        assertEquals(1, overview.p2pTransfers.size)
        val rahul = overview.p2pTransfers.first()
        assertEquals("Rahul Sharma", rahul.displayName)
        assertEquals("rahul.sharma@okaxis", rahul.upiHandle)
        assertEquals(1_500.0, rahul.totalSent, 0.01)
        assertEquals(600.0, rahul.totalReceived, 0.01)
        assertEquals(-900.0, rahul.netFlow, 0.01)
    }

    @Test
    fun accountsAndP2pSectionCard_switchesTabsMasksPrivacyAndOpensDrillDown() {
        val periodTs = System.currentTimeMillis()
        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = listOf(
                BankTransactionRecord(
                    id = 1L,
                    bankName = "HDFC Bank",
                    accountNumberLast4 = "4821",
                    amount = 2_000.0,
                    availableBalance = 50_000.0,
                    type = "DEBIT",
                    classification = "UPI",
                    category = DebitCategory.PEER_TRANSFER.name,
                    merchant = "Ananya Verma",
                    originalText = "Rs 2,000 paid to ananya@okicici from A/c XX4821",
                    timestamp = periodTs,
                    status = "PENDING"
                ),
                BankTransactionRecord(
                    id = 2L,
                    bankName = "ICICI Credit Card",
                    accountNumberLast4 = "8899",
                    amount = 3_500.0,
                    type = "DEBIT",
                    classification = "Credit Card",
                    category = DebitCategory.SHOPPING.name,
                    merchant = "Amazon",
                    originalText = "ICICI Credit Card XX8899 spent Rs 3,500 at Amazon",
                    timestamp = periodTs,
                    status = "PENDING"
                )
            ),
            periodDebits = emptyList(),
            month = Calendar.getInstance().get(Calendar.MONTH) + 1,
            year = Calendar.getInstance().get(Calendar.YEAR)
        )

        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsAccountsAndP2pSectionCard(
                    overview = overview,
                    currencySymbol = "₹",
                    isPrivacyVisible = true
                )
            }
        }

        composeRule.onNodeWithTag("analytics_accounts_p2p_card").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_account_row_0").assertIsDisplayed()

        // Switch to Cards tab & tap card row to open drill-down dialog
        composeRule.onNodeWithTag("analytics_subtab_CARDS").performClick()
        composeRule.onNodeWithTag("analytics_card_row_0").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("analytics_instrument_drilldown_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_instrument_drilldown_close").performClick()
        composeRule.onNodeWithTag("analytics_instrument_drilldown_dialog").assertDoesNotExist()

        // Switch to P2P tab & verify counterparty row renders
        composeRule.onNodeWithTag("analytics_subtab_P2P").performClick()
        composeRule.onNodeWithTag("analytics_p2p_row_0").assertIsDisplayed()
        composeRule.onNodeWithText("Ananya Verma", substring = true).assertIsDisplayed()
    }

    @Test
    fun accountIntelligence_detectsCardNetworksAndRendersCredStyleCardLogos() {
        val periodTs = System.currentTimeMillis()
        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = listOf(
                BankTransactionRecord(
                    id = 10L,
                    bankName = "HDFC Bank",
                    accountNumberLast4 = "4210",
                    amount = 2_400.0,
                    type = "DEBIT",
                    classification = "Credit Card",
                    category = DebitCategory.OUTSIDE_FOOD.name,
                    merchant = "Zomato",
                    originalText = "Rs 2,400 spent on HDFC Visa Credit Card XX4210 at Zomato",
                    timestamp = periodTs,
                    status = "APPROVED"
                ),
                BankTransactionRecord(
                    id = 11L,
                    bankName = "SBI Card",
                    accountNumberLast4 = "6123",
                    amount = 850.0,
                    type = "DEBIT",
                    classification = "Credit Card",
                    category = DebitCategory.GROCERIES.name,
                    merchant = "Blinkit",
                    originalText = "Rs 850 spent via RuPay SBI Credit Card XX6123 on UPI",
                    timestamp = periodTs,
                    status = "APPROVED"
                ),
                BankTransactionRecord(
                    id = 12L,
                    bankName = "Amex",
                    accountNumberLast4 = "9001",
                    amount = 4_100.0,
                    type = "DEBIT",
                    classification = "Credit Card",
                    category = DebitCategory.TRAVEL.name,
                    merchant = "Uber",
                    originalText = "Amex card XX9001 charged Rs 4,100 at Uber",
                    timestamp = periodTs,
                    status = "APPROVED"
                )
            ),
            periodDebits = emptyList(),
            month = Calendar.getInstance().get(Calendar.MONTH) + 1,
            year = Calendar.getInstance().get(Calendar.YEAR)
        )

        val hdfcVisa = overview.cards.first { it.last4 == "4210" }
        val sbiRupay = overview.cards.first { it.last4 == "6123" }
        val amex = overview.cards.first { it.last4 == "9001" }

        assertEquals(CardNetwork.VISA, hdfcVisa.cardNetwork)
        assertEquals(CardNetwork.RUPAY, sbiRupay.cardNetwork)
        assertEquals(CardNetwork.AMEX, amex.cardNetwork)

        composeRule.setContent {
            FinMoneyTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    AnalyticsAccountsAndP2pSectionCard(
                        overview = overview,
                        currencySymbol = "₹",
                        isPrivacyVisible = true
                    )
                }
            }
        }

        composeRule.onNodeWithTag("analytics_subtab_CARDS").performClick()
        composeRule.onNodeWithTag("analytics_card_row_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Amex", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("AMEX", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("VISA", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RuPay", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun accountIntelligence_mergesDebitAndCreditAcrossGenericSender_showsBothAndNeverDuplicatesDebitCard() {
        val periodTs = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 10, 14, 0, 0)
        }.timeInMillis

        val bankTxs = listOf(
            // Rs 40 UPI debit via generic sender with "block debit card" disclaimer tail
            BankTransactionRecord(
                id = 201L,
                bankName = "PhonePe",
                accountNumberLast4 = "",
                amount = 40.0,
                type = "DEBIT",
                classification = "UPI",
                category = DebitCategory.OUTSIDE_FOOD.name,
                merchant = "Chai Point",
                originalText = "Rs 40.00 debited from A/c XX6789 via UPI to Chai Point. Not you? Call to block Debit Card.",
                timestamp = periodTs,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // Rs 15,000 credit into same account from HDFC Bank
            BankTransactionRecord(
                id = 202L,
                bankName = "HDFCBK",
                accountNumberLast4 = "6789",
                amount = 15_000.0,
                type = "CREDIT",
                classification = "Bank",
                category = "SALARY",
                merchant = "Employer Credit",
                originalText = "INR 15,000.00 credited to your A/c XX6789 via NEFT.",
                timestamp = periodTs + 60_000L,
                isConfirmed = true,
                status = "APPROVED"
            )
        )

        // Legacy approved DebitItem wrongly marked isPaidViaDebitCard = true by old BankSyncManager
        val debits = listOf(
            DebitItem(
                id = 50L,
                title = "Chai Point",
                amount = 40.0,
                category = DebitCategory.OUTSIDE_FOOD.name,
                month = 5,
                year = 2026,
                dueDateDay = 10,
                isPaid = true,
                isPaidViaDebitCard = true,
                notes = "Approved from PhonePe alert. bankTx:201"
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = debits,
            incomeSources = emptyList(),
            bankBalances = emptyList(),
            month = 5,
            year = 2026
        )

        // Must unify into ONE single HDFC Bank XX6789 account with BOTH Rs 40 debit and Rs 15,000 credit
        assertEquals(1, overview.bankAccounts.size)
        val acc = overview.bankAccounts.first()
        assertEquals("HDFC Bank", acc.bankName)
        assertEquals("6789", acc.last4)
        assertEquals(40.0, acc.totalDebits, 0.01)
        assertEquals(15_000.0, acc.totalCredits, 0.01)
        assertEquals(2, acc.txCount)
        assertEquals(15_000.0, overview.totalAccountCredits, 0.01)
        assertEquals(40.0, overview.totalAccountDebits, 0.01)

        // Must NOT create any duplicate Debit Card entry!
        assertTrue("Account/UPI transaction must not duplicate under Cards", overview.cards.isEmpty())

        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsAccountsAndP2pSectionCard(
                    overview = overview,
                    currencySymbol = "₹",
                    isPrivacyVisible = true
                )
            }
        }

        // Both ₹15,000 credit and ₹40 debit must be visibly displayed on the account row
        composeRule.onNodeWithText("+₹15,000", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("-₹40", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cards (0)", substring = true).assertIsDisplayed()
    }

    @Test
    fun accountIntelligence_separatesPeerAccountAndCardProperly() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 15, 11, 0, 0) }
        val ts = cal.timeInMillis

        val bankTxs = listOf(
            // Screenshot case 1: HDFC account debit with legacy wrong isPaidViaDebitCard = true
            BankTransactionRecord(
                id = 101L,
                cloudId = "hdfc_0989_1",
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 122_971.0,
                type = "DEBIT",
                classification = "Debit Card",
                merchant = "SON OF FARMER SUGAR CANE",
                category = "OUTSIDE_FOOD",
                timestamp = ts,
                originalText = "Sent Rs 122971.00 from HDFC Bank A/c 0989 to SON OF FARMER SUGAR CANE on 15/12/26. Not you? SMS BLOCK DC.",
                status = "APPROVED",
                isConfirmed = true
            ),
            // Screenshot case 2: Peer transfer formatted as repeated sender title with wrong Debit Card flag
            BankTransactionRecord(
                id = 102L,
                cloudId = "peer_pradheep",
                bankName = "Pradheep Adars: Pradheep Adars",
                accountNumberLast4 = "",
                amount = 50_000.0,
                type = "DEBIT",
                classification = "Debit Card",
                merchant = "you pradheep adars",
                category = "GENERAL",
                timestamp = ts + 1_000L,
                originalText = "You paid Pradheep Adars ₹50,000",
                status = "APPROVED",
                isConfirmed = true
            ),
            // Screenshot case 3: Real ICICI Credit Card
            BankTransactionRecord(
                id = 103L,
                cloudId = "icici_cc_9005",
                bankName = "ICICI Bank",
                accountNumberLast4 = "9005",
                amount = 45_775.0,
                type = "DEBIT",
                classification = "Credit Card",
                merchant = "Flipkart",
                category = "SHOPPING",
                timestamp = ts + 2_000L,
                originalText = "INR 45,775.00 spent on ICICI Bank Credit Card XX9005 at Flipkart",
                status = "APPROVED",
                isConfirmed = true
            ),
            // Screenshot case 4: Peer transfer Naveen Adp N8 with wrong Debit Card flag
            BankTransactionRecord(
                id = 104L,
                cloudId = "peer_naveen",
                bankName = "Naveen Adp N8: Naveen Adp N8",
                accountNumberLast4 = "",
                amount = 27_500.0,
                type = "DEBIT",
                classification = "Debit Card",
                merchant = "you Naveen Adp N8",
                category = "GENERAL",
                timestamp = ts + 3_000L,
                originalText = "You paid Naveen Adp N8 ₹27,500",
                status = "APPROVED",
                isConfirmed = true
            ),
            // Real Debit Card ATM withdrawal MUST stay under Cards
            BankTransactionRecord(
                id = 105L,
                cloudId = "icici_dc_9910",
                bankName = "ICICI Bank",
                accountNumberLast4 = "9910",
                amount = 2_000.0,
                type = "DEBIT",
                classification = "Debit Card",
                merchant = "ATM Cash",
                category = "GENERAL",
                timestamp = ts + 4_000L,
                originalText = "ICICI Bank Debit Card XX9910 used for ATM cash withdrawal of Rs 2,000.",
                status = "APPROVED",
                isConfirmed = true
            )
        )

        val debits = listOf(
            DebitItem(
                id = 1L, month = 12, year = 2026, dueDateDay = 15,
                category = "OUTSIDE_FOOD", title = "SON OF FARMER SUGAR CANE", amount = 122_971.0,
                isPaid = true, isPaidViaDebitCard = true,
                notes = "Approved from HDFC Bank alert. bankTx:hdfc_0989_1"
            ),
            DebitItem(
                id = 2L, month = 12, year = 2026, dueDateDay = 15,
                category = "GENERAL", title = "you pradheep adars", amount = 50_000.0,
                isPaid = true, isPaidViaDebitCard = true,
                notes = "Approved from Pradheep Adars: Pradheep Adars alert. bankTx:peer_pradheep"
            ),
            DebitItem(
                id = 3L, month = 12, year = 2026, dueDateDay = 15,
                category = "GENERAL", title = "you Naveen Adp N8", amount = 27_500.0,
                isPaid = true, isPaidViaDebitCard = true,
                notes = "Approved from Naveen Adp N8: Naveen Adp N8 alert. bankTx:peer_naveen"
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = debits,
            incomeSources = emptyList(),
            bankBalances = emptyList(),
            month = 12,
            year = 2026
        )

        // Only the real ICICI Credit Card 9005 and real ICICI Debit Card 9910 should appear under Cards
        assertEquals(2, overview.cards.size)
        assertTrue(overview.cards.any { it.issuerBank == "ICICI Bank" && it.last4 == "9005" && it.kind == PaymentInstrumentKind.CREDIT_CARD })
        assertTrue(overview.cards.any { it.issuerBank == "ICICI Bank" && it.last4 == "9910" && it.kind == PaymentInstrumentKind.DEBIT_CARD })
        assertTrue("Peers must NEVER appear under Cards", overview.cards.none { it.issuerBank.contains("Pradheep", true) || it.issuerBank.contains("Naveen", true) })
        assertTrue("HDFC account debit must NOT appear under Cards", overview.cards.none { it.issuerBank.contains("HDFC", true) })

        // Only real HDFC Bank 0989 account should appear under Accounts (no fake person banks!)
        assertEquals(1, overview.bankAccounts.size)
        assertEquals("HDFC Bank", overview.bankAccounts.first().bankName)
        assertEquals("0989", overview.bankAccounts.first().last4)
        assertEquals(122_971.0, overview.bankAccounts.first().totalDebits, 0.01)

        // Both peers MUST appear cleanly under P2P Transfers with clean names
        assertEquals(2, overview.p2pTransfers.size)
        assertTrue(overview.p2pTransfers.any { it.displayName == "Pradheep Adars" && it.totalSent == 50_000.0 })
        assertTrue(overview.p2pTransfers.any { it.displayName == "Naveen Adp N8" && it.totalSent == 27_500.0 })
    }

    @Test
    fun accountIntelligence_honorsExplicitInstrumentOverridesAndShowsCreditsAndDebitsEverywhere() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.JUNE, 10, 12, 0, 0) }
        val ts = cal.timeInMillis

        // Round-trip codec check
        val encoded = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
            TransactionInstrumentType.CREDIT_CARD, "ICICI Bank", "9005"
        )
        val parsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag("note text $encoded")
        assertEquals(TransactionInstrumentType.CREDIT_CARD, parsed?.type)
        assertEquals("ICICI Bank", parsed?.name)
        assertEquals("9005", parsed?.last4)
        assertTrue(parsed?.isExplicitOverride == true)

        val updatedNotes = AnalyticsAccountIntelligenceEngine.upsertInstrumentTagInNotes(
            "Approved bankTx:10 $encoded",
            TransactionInstrumentType.PEER_TRANSFER,
            "Kiran Kumar",
            ""
        )
        val reparsed = AnalyticsAccountIntelligenceEngine.parseInstrumentTag(updatedNotes)
        assertEquals(TransactionInstrumentType.PEER_TRANSFER, reparsed?.type)
        assertEquals("Kiran Kumar", reparsed?.name)
        assertTrue(updatedNotes.contains("bankTx:10"))

        val bankTxs = listOf(
            // HDFC Bank debit + HDFC Bank credit -> same account has BOTH debit & credit
            BankTransactionRecord(
                id = 501L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "1234",
                amount = 1_200.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Grocery Store",
                category = DebitCategory.GROCERIES.name,
                originalText = "Rs 1,200 debited from HDFC A/c 1234",
                timestamp = ts,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 502L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "1234",
                amount = 5_000.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "Bonus Credit",
                category = "SALARY",
                originalText = "Rs 5,000 credited to HDFC A/c 1234",
                timestamp = ts + 1_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // User manually reassigned this alert to ICICI Credit Card 9005
            BankTransactionRecord(
                id = 503L,
                bankName = "PhonePe",
                accountNumberLast4 = "",
                amount = 2_400.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Flipkart Order",
                category = DebitCategory.SHOPPING.name,
                originalText = "Paid Rs 2,400 to Flipkart " +
                    AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                        TransactionInstrumentType.CREDIT_CARD, "ICICI Bank", "9005"
                    ),
                timestamp = ts + 2_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // User manually reassigned this alert to Peer Kiran Kumar
            BankTransactionRecord(
                id = 504L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "1234",
                amount = 700.0,
                type = "DEBIT",
                classification = "Bank",
                merchant = "Kiran Split",
                category = DebitCategory.GENERAL.name,
                originalText = "Sent Rs 700 to Kiran " +
                    AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                        TransactionInstrumentType.PEER_TRANSFER, "Kiran Kumar", ""
                    ),
                timestamp = ts + 3_000L,
                isConfirmed = true,
                status = "APPROVED"
            )
        )

        val incomes = listOf(
            // Refund credit assigned to ICICI Credit Card 9005
            IncomeSource(
                id = "inc_refund_1",
                title = "Flipkart Refund",
                amount = 400.0,
                category = "REFUND",
                isReceived = true,
                sourceMonth = 6,
                sourceYear = 2026,
                instrumentTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    TransactionInstrumentType.CREDIT_CARD, "ICICI Bank", "9005"
                )
            ),
            // Peer received credit assigned to Kiran Kumar
            IncomeSource(
                id = "inc_peer_1",
                title = "Kiran Repaid",
                amount = 350.0,
                category = "PEER_TRANSFER",
                isReceived = true,
                sourceMonth = 6,
                sourceYear = 2026,
                instrumentTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    TransactionInstrumentType.PEER_TRANSFER, "Kiran Kumar", ""
                )
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = emptyList(),
            incomeSources = incomes,
            bankBalances = emptyList(),
            month = 6,
            year = 2026
        )

        // Bank account HDFC 1234 has BOTH debit (1200) and credit (5000); reassigned 700 is NOT inside HDFC
        val hdfc = overview.bankAccounts.first { it.bankName == "HDFC Bank" && it.last4 == "1234" }
        assertEquals(1_200.0, hdfc.totalDebits, 0.01)
        assertEquals(5_000.0, hdfc.totalCredits, 0.01)
        assertTrue(hdfc.transactions.any { it.isCredit && it.bankTxId == 502L })
        assertTrue(hdfc.transactions.any { !it.isCredit && it.bankTxId == 501L })

        // Card ICICI 9005 has BOTH debit (2400) and credit/refund (400)
        val icici = overview.cards.first { it.issuerBank == "ICICI Bank" && it.last4 == "9005" }
        assertEquals(2_400.0, icici.totalSpent, 0.01)
        assertEquals(400.0, icici.creditRefundAmount, 0.01)
        assertTrue(icici.transactions.any { !it.isCredit && it.bankTxId == 503L })
        assertTrue(icici.transactions.any { it.isCredit && it.incomeId == "inc_refund_1" })

        // Peer Kiran Kumar has BOTH sent/debit (700) and received/credit (350)
        val kiran = overview.p2pTransfers.first { it.displayName == "Kiran Kumar" }
        assertEquals(700.0, kiran.totalSent, 0.01)
        assertEquals(350.0, kiran.totalReceived, 0.01)
        assertTrue(kiran.transactions.any { !it.isCredit && it.bankTxId == 504L })
        assertTrue(kiran.transactions.any { it.isCredit && it.incomeId == "inc_peer_1" })
    }

    @Test
    fun accountIntelligence_mapsCredCreditToHdfcAndNpsOverStaleAirtelAndKeepsRealAirtel() {
        val cal = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 1, 12, 30, 0) }
        val ts = cal.timeInMillis

        val bankTxs = listOf(
            // Real HDFC Bank ••0989 credit & debit
            BankTransactionRecord(
                id = 701L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 15_000.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "Salary",
                category = "SALARY",
                originalText = "Rs 15,000 credited to HDFC Bank A/c XX0989",
                timestamp = ts,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 702L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 40.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Tea",
                category = DebitCategory.OUTSIDE_FOOD.name,
                originalText = "Rs 40 debited from HDFC Bank A/c XX0989 via UPI",
                timestamp = ts + 1_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // Legacy row: Rs 14,500 received via PhonePe mistakenly saved with bankName="CRED" due to "credited"
            BankTransactionRecord(
                id = 703L,
                bankName = "CRED",
                accountNumberLast4 = "",
                amount = 14_500.0,
                type = "CREDIT",
                classification = "UPI",
                merchant = "PhonePe Credit",
                category = "OTHER",
                originalText = "Rs 14,500 credited via PhonePe to your account",
                timestamp = ts + 2_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // Legacy row: Rs 10,841 NPS contribution mistakenly saved under "Airtel Payments Bank" from dual-SIM carrier title
            BankTransactionRecord(
                id = 704L,
                bankName = "Airtel Payments Bank",
                accountNumberLast4 = "6474",
                amount = 10_841.0,
                availableBalance = 2_232.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "NPS Contribution",
                category = "INVESTMENT",
                originalText = "Contribution of Rs 10,841 credited to NPS PRAN XX6474. Avl Bal Rs 2,232.",
                timestamp = ts + 3_000L,
                isConfirmed = true,
                status = "APPROVED"
            )
        )

        // Stale balance seed from the old wrong Airtel parse sharing ••6474 must merge cleanly into NPS Account ••6474
        val staleBalances = listOf(
            BankBalanceItem(
                bankName = "Airtel Payments Bank",
                accountNumberLast4 = "6474",
                availableBalance = 2_232.0,
                lastUpdatedTimestamp = ts + 3_000L
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = emptyList(),
            incomeSources = emptyList(),
            bankBalances = staleBalances,
            month = 1,
            year = 2027
        )

        // Must have exactly TWO accounts: HDFC Bank ••0989 and NPS Account ••6474 (NO Cred, NO Airtel Payments Bank!)
        assertEquals(2, overview.bankAccounts.size)
        assertTrue(overview.bankAccounts.none { it.bankName.equals("Cred", ignoreCase = true) })
        assertTrue(overview.bankAccounts.none { it.bankName.contains("Airtel", ignoreCase = true) })

        val hdfc = overview.bankAccounts.first { it.bankName == "HDFC Bank" && it.last4 == "0989" }
        assertEquals(3, hdfc.txCount)
        assertEquals(29_500.0, hdfc.totalCredits, 0.01)
        assertEquals(40.0, hdfc.totalDebits, 0.01)

        val nps = overview.bankAccounts.first { it.bankName == "NPS Account" && it.last4 == "6474" }
        assertEquals(1, nps.txCount)
        assertEquals(10_841.0, nps.totalCredits, 0.01)
        assertEquals(2_232.0, nps.latestBalance ?: 0.0, 0.01)

        // Genuine Airtel Payments Bank SMS MUST still resolve to Airtel Payments Bank
        val realAirtelOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = listOf(
                BankTransactionRecord(
                    id = 801L,
                    bankName = "Airtel Payments Bank",
                    accountNumberLast4 = "4321",
                    amount = 500.0,
                    type = "CREDIT",
                    classification = "Bank",
                    merchant = "Cash Deposit",
                    category = "OTHER",
                    originalText = "Rs 500 credited to your Airtel Payments Bank A/c XX4321",
                    timestamp = ts,
                    isConfirmed = true,
                    status = "APPROVED"
                )
            ),
            periodDebits = emptyList(),
            incomeSources = emptyList(),
            bankBalances = emptyList(),
            month = 1,
            year = 2027
        )
        assertEquals("Airtel Payments Bank", realAirtelOverview.bankAccounts.first().bankName)
    }

    @Test
    fun accountIntelligence_reconcilesAccountsCardsAndP2pWithAutoAndManualStartingBalance() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.AUGUST, 10, 10, 0, 0) }
        val ts = cal.timeInMillis

        val bankTxs = listOf(
            // HDFC Bank: +15,000 credit, -2,000 debit, alert balance 23,000 -> inferred start = 10,000
            BankTransactionRecord(
                id = 901L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "4821",
                amount = 15_000.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "Salary",
                category = "SALARY",
                availableBalance = 25_000.0,
                originalText = "Rs 15,000 credited to HDFC A/c XX4821. Avl Bal Rs 25,000.",
                timestamp = ts,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 902L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "4821",
                amount = 2_000.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Groceries",
                category = DebitCategory.GROCERIES.name,
                availableBalance = 23_000.0,
                originalText = "Rs 2,000 debited from HDFC A/c XX4821. Avl Bal Rs 23,000.",
                timestamp = ts + 60_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // ICICI Credit Card: 5,000 spend, 1,000 refund
            BankTransactionRecord(
                id = 903L,
                bankName = "ICICI Bank",
                accountNumberLast4 = "9005",
                amount = 5_000.0,
                type = "DEBIT",
                classification = "Credit Card",
                merchant = "Amazon",
                category = DebitCategory.SHOPPING.name,
                originalText = "INR 5,000 spent on ICICI Credit Card XX9005 at Amazon",
                timestamp = ts + 120_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            // P2P peer: sent 1,200 to Rahul
            BankTransactionRecord(
                id = 904L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "4821",
                amount = 1_200.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Rahul Verma",
                category = DebitCategory.PEER_TRANSFER.name,
                originalText = "Paid Rs 1,200 to rahul.verma@okaxis from HDFC A/c XX4821",
                timestamp = ts + 180_000L,
                isConfirmed = true,
                status = "APPROVED"
            )
        )

        val incomes = listOf(
            IncomeSource(
                id = "inc_cc_ref",
                title = "Amazon Refund",
                amount = 1_000.0,
                category = "REFUND",
                isReceived = true,
                sourceMonth = 8,
                sourceYear = 2026,
                instrumentTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    TransactionInstrumentType.CREDIT_CARD, "ICICI Bank", "9005"
                )
            ),
            IncomeSource(
                id = "inc_p2p_in",
                title = "Rahul Repaid",
                amount = 500.0,
                category = "PEER_TRANSFER",
                isReceived = true,
                sourceMonth = 8,
                sourceYear = 2026,
                instrumentTag = AnalyticsAccountIntelligenceEngine.encodeInstrumentTag(
                    TransactionInstrumentType.PEER_TRANSFER, "Rahul Verma", ""
                )
            )
        )

        // 1) Auto-inferred starting balance on HDFC when no manual override exists
        val autoOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = emptyList(),
            incomeSources = incomes,
            bankBalances = emptyList(),
            month = 8,
            year = 2026
        )
        val autoHdfc = autoOverview.bankAccounts.first { it.bankName == "HDFC Bank" }
        assertTrue(autoHdfc.isStartingBalanceInferred)
        assertFalse(autoHdfc.isStartingBalanceManual)
        // Credits = 15,000, Debits = 2,000 + 1,200 = 3,200, Alert = 23,000 => Start = 23,000 - 15,000 + 3,200 = 11,200
        assertEquals(11_200.0, autoHdfc.startingBalance, 0.01)
        assertEquals(23_000.0, autoHdfc.endingBalance, 0.01)
        assertEquals(0.0, autoHdfc.reconciliationDiff ?: 999.0, 0.01)

        // 2) Manual overrides for Bank (explicit 0.0!), Credit Card (opening due 3,000), and P2P (opening +400)
        //    Prefixed CC:/P2P: entries must NEVER create fake bank accounts!
        val manualBalances = listOf(
            BankBalanceItem(
                id = "bank:hdfc bank:4821",
                bankName = "HDFC Bank",
                accountNumberLast4 = "4821",
                startingBalance = 0.0,
                availableBalance = 23_000.0,
                notes = AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER,
                lastUpdatedTimestamp = ts + 500_000L
            ),
            BankBalanceItem(
                id = "card:credit:credit_card|icici bank|9005",
                bankName = AnalyticsAccountIntelligenceEngine.balanceStorageName(TransactionInstrumentType.CREDIT_CARD, "ICICI Bank"),
                accountNumberLast4 = "9005",
                startingBalance = 3_000.0,
                notes = AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER,
                lastUpdatedTimestamp = ts + 500_000L
            ),
            BankBalanceItem(
                id = "p2p:rahul verma",
                bankName = AnalyticsAccountIntelligenceEngine.balanceStorageName(TransactionInstrumentType.PEER_TRANSFER, "Rahul Verma"),
                accountNumberLast4 = "",
                startingBalance = 400.0,
                notes = AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER,
                lastUpdatedTimestamp = ts + 500_000L
            )
        )

        val manualOverview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = emptyList(),
            incomeSources = incomes,
            bankBalances = manualBalances,
            month = 8,
            year = 2026
        )

        // Only HDFC Bank should be in bankAccounts (no CC: or P2P: leak!)
        assertEquals(1, manualOverview.bankAccounts.size)
        val manHdfc = manualOverview.bankAccounts.first()
        assertTrue(manHdfc.isStartingBalanceManual)
        assertFalse(manHdfc.isStartingBalanceInferred)
        assertEquals(0.0, manHdfc.startingBalance, 0.01)
        assertEquals(11_800.0, manHdfc.endingBalance, 0.01) // 0 + 15,000 - 3,200
        assertEquals(11_200.0, manHdfc.reconciliationDiff ?: 0.0, 0.01) // 23,000 - 11,800

        // Credit Card: Opening Due 3,000 + Spend 5,000 - Refund 1,000 = Closing Due 7,000
        val manCard = manualOverview.cards.first { it.issuerBank == "ICICI Bank" && it.last4 == "9005" }
        assertTrue(manCard.isStartingBalanceManual)
        assertEquals(3_000.0, manCard.startingBalance, 0.01)
        assertEquals(7_000.0, manCard.endingBalance, 0.01)

        // P2P: Opening +400 + Received 500 - Sent 1,200 = Ending -300
        val manPeer = manualOverview.p2pTransfers.first { it.displayName == "Rahul Verma" }
        assertTrue(manPeer.isStartingBalanceManual)
        assertEquals(400.0, manPeer.startingBalance, 0.01)
        assertEquals(-300.0, manPeer.endingBalance, 0.01)
    }

    @Test
    fun accountIntelligence_dropsStaleUnverifiedAirtelSeedAndMergesCredIntoActiveHdfc() {
        val cal = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 1, 10, 0, 0) }
        val ts = cal.timeInMillis

        val bankTxs = listOf(
            BankTransactionRecord(
                id = 901L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 15_000.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "Salary Credit",
                category = "SALARY",
                originalText = "Rs 15,000 credited to HDFC Bank A/c XX0989",
                timestamp = ts,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 902L,
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                amount = 40.0,
                type = "DEBIT",
                classification = "UPI",
                merchant = "Tea Shop",
                category = DebitCategory.OUTSIDE_FOOD.name,
                originalText = "Rs 40 debited from HDFC Bank A/c XX0989",
                timestamp = ts + 1_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 903L,
                bankName = "Cred",
                accountNumberLast4 = "",
                amount = 14_500.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "PhonePe Credit",
                category = "GENERAL",
                originalText = "You received Rs 14,500",
                timestamp = ts + 2_000L,
                isConfirmed = true,
                status = "APPROVED"
            ),
            BankTransactionRecord(
                id = 904L,
                bankName = "NPS Account",
                accountNumberLast4 = "6474",
                amount = 10_841.0,
                type = "CREDIT",
                classification = "Bank",
                merchant = "NPS Trust Contribution",
                category = DebitCategory.INVESTMENT.name,
                originalText = "Rs 10,841 credited to NPS Account XX6474 PRAN",
                timestamp = ts + 3_000L,
                isConfirmed = true,
                status = "APPROVED"
            )
        )

        // Legacy unverified Airtel Payments Bank balance seed (0 matching txns, no MANUAL_START)
        val staleBalances = listOf(
            BankBalanceItem(
                id = "airtel_legacy",
                bankName = "Airtel Payments Bank",
                accountNumberLast4 = "",
                availableBalance = 2_232.0,
                endingBalance = 2_232.0,
                lastUpdatedTimestamp = ts
            )
        )

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = bankTxs,
            periodDebits = emptyList(),
            incomeSources = emptyList(),
            bankBalances = staleBalances,
            month = 1,
            year = 2027
        )

        // Expect ONLY HDFC Bank ••0989 and NPS Account ••6474 (no Cred, no stale Airtel Payments Bank!)
        assertEquals(2, overview.bankAccounts.size)
        assertFalse(overview.bankAccounts.any { it.bankName.equals("Cred", ignoreCase = true) })
        assertFalse(overview.bankAccounts.any { it.bankName.contains("Airtel", ignoreCase = true) })

        val hdfc = overview.bankAccounts.first { it.bankName == "HDFC Bank" && it.last4 == "0989" }
        assertEquals(3, hdfc.txCount)
        assertEquals(29_500.0, hdfc.totalCredits, 0.01) // 15,000 + 14,500
        assertEquals(40.0, hdfc.totalDebits, 0.01)
        assertTrue(hdfc.transactions.all { it.instrumentName == "HDFC Bank" && it.instrumentLast4 == "0989" })

        val nps = overview.bankAccounts.first { it.bankName == "NPS Account" && it.last4 == "6474" }
        assertEquals(1, nps.txCount)
        assertEquals(10_841.0, nps.totalCredits, 0.01)
        assertEquals(40_341.0, overview.totalAccountCredits, 0.01)
        assertEquals(40.0, overview.totalAccountDebits, 0.01)
    }

    @Test
    fun cleanupAndReconcile_prunesStaleUnverifiedPaymentsBalancesAndPreservesManualAndNonBankEntries() {
        val ts = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 1, 12, 0, 0) }.timeInMillis

        val staleAirtelNpsTx = BankTransactionRecord(
            id = 1001L,
            bankName = "Airtel Payments Bank",
            accountNumberLast4 = "6474",
            amount = 10_841.0,
            type = "CREDIT",
            classification = "Bank",
            merchant = "NPS Contribution",
            originalText = "Rs 10,841 credited to NPS Account XX6474 PRAN",
            timestamp = ts,
            isConfirmed = true,
            status = "APPROVED"
        )
        val validHdfcTx = BankTransactionRecord(
            id = 1002L,
            bankName = "HDFC Bank",
            accountNumberLast4 = "0989",
            amount = 15_000.0,
            type = "CREDIT",
            classification = "Bank",
            merchant = "Salary",
            originalText = "Rs 15,000 credited to HDFC Bank A/c XX0989",
            timestamp = ts,
            isConfirmed = true,
            status = "APPROVED"
        )

        assertTrue(
            com.example.service.gemini.GeminiNotificationClassificationService.isStalePaymentsBankOrRetirementMismatch(staleAirtelNpsTx)
        )
        assertFalse(
            com.example.service.gemini.GeminiNotificationClassificationService.isStalePaymentsBankOrRetirementMismatch(validHdfcTx)
        )

        val balances = listOf(
            BankBalanceItem(
                id = "stale_airtel",
                bankName = "Airtel Payments Bank",
                availableBalance = 2_232.0,
                endingBalance = 2_232.0
            ),
            BankBalanceItem(
                id = "manual_paytm",
                bankName = "Paytm Payments Bank",
                startingBalance = 500.0,
                availableBalance = 500.0,
                notes = AnalyticsAccountIntelligenceEngine.MANUAL_START_MARKER
            ),
            BankBalanceItem(
                id = "real_hdfc",
                bankName = "HDFC Bank",
                accountNumberLast4 = "0989",
                availableBalance = 25_000.0
            ),
            BankBalanceItem(
                id = "cc_icici",
                bankName = "CC:ICICI Bank",
                accountNumberLast4 = "9005",
                startingBalance = 3_000.0,
                availableBalance = 3_000.0
            ),
            BankBalanceItem(
                id = "p2p_rahul",
                bankName = "P2P:Rahul",
                startingBalance = 200.0,
                availableBalance = 200.0
            )
        )

        val (kept, removed) =
            com.example.service.gemini.GeminiNotificationClassificationService.filterOutStaleUnverifiedPaymentsBalances(
                balances = balances,
                verifiedTransactions = listOf(staleAirtelNpsTx, validHdfcTx)
            )

        assertEquals(1, removed)
        assertEquals(4, kept.size)
        assertFalse(kept.any { it.id == "stale_airtel" })
        assertTrue(kept.any { it.id == "manual_paytm" })
        assertTrue(kept.any { it.id == "real_hdfc" })
        assertTrue(kept.any { it.id == "cc_icici" })
        assertTrue(kept.any { it.id == "p2p_rahul" })
    }

    @Test
    fun accountsAndP2pSectionCard_showsFullDateTimeAndInvokesOpenTransactionOnTap() {
        val ts = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 14, 18, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val expectedDateText = java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.getDefault())
            .format(java.util.Date(ts))

        val overview = AnalyticsAccountIntelligenceEngine.analyze(
            bankTransactions = listOf(
                BankTransactionRecord(
                    id = 777L,
                    bankName = "HDFC Bank",
                    accountNumberLast4 = "0989",
                    amount = 15_000.0,
                    type = "CREDIT",
                    classification = "Bank",
                    category = "EMI",
                    merchant = "G AMARESH",
                    originalText = "Rs 15,000 credited to HDFC Bank A/c XX0989",
                    timestamp = ts,
                    isConfirmed = true,
                    status = "APPROVED"
                )
            ),
            periodDebits = emptyList(),
            month = 1,
            year = 2027
        )

        var openedTx: com.example.ui.analytics.InstrumentTxItem? = null
        composeRule.setContent {
            FinMoneyTheme {
                AnalyticsAccountsAndP2pSectionCard(
                    overview = overview,
                    currencySymbol = "₹",
                    isPrivacyVisible = true,
                    onOpenTransaction = { tx -> openedTx = tx }
                )
            }
        }

        // Open HDFC Bank drill-down
        composeRule.onNodeWithTag("analytics_account_row_0").performClick()
        composeRule.onNodeWithTag("analytics_instrument_drilldown_dialog").assertIsDisplayed()

        // Verify full un-truncated date & time appears on transaction row
        composeRule.onNodeWithText(expectedDateText, substring = false).assertIsDisplayed()

        // Tap transaction row and verify callback receives exact transaction item and dialog closes
        composeRule.onNodeWithTag("drilldown_tx_row_tx_bank_777").performClick()
        assertEquals(777L, openedTx?.bankTxId)
        assertEquals(15_000.0, openedTx?.amount ?: 0.0, 0.01)
        composeRule.onNodeWithTag("analytics_instrument_drilldown_dialog").assertDoesNotExist()
    }
}


