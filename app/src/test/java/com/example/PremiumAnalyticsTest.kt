package com.example

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.model.CategorySummary
import com.example.data.model.DebitItem
import com.example.data.model.MonthlyFinanceSummary
import com.example.ui.analytics.AnalyticsExecutiveHeroCard
import com.example.ui.analytics.AnalyticsExecutiveInsightsGrid
import com.example.ui.analytics.AnalyticsMetricsEngine
import com.example.ui.analytics.AnalyticsSectionFilter
import com.example.ui.analytics.AnalyticsSectionFilterBar
import com.example.ui.analytics.MonthlySpendPoint
import com.example.ui.analytics.RankedCategoryRowCard
import com.example.ui.analytics.SavingsHealthTier
import com.example.ui.analytics.SixMonthSpendingTrendCard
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

        assertEquals(
            listOf(
                AnalyticsSectionFilter.CASH_FLOW,
                AnalyticsSectionFilter.CALENDAR,
                AnalyticsSectionFilter.CATEGORIES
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
}
