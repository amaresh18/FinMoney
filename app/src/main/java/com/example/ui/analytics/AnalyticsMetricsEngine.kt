package com.example.ui.analytics

import com.example.data.model.DebitItem
import com.example.data.model.MonthlyFinanceSummary
import java.util.Calendar
import kotlin.math.abs

enum class AnalyticsSectionFilter(val label: String) {
    ALL("Overview"),
    CASH_FLOW("Cash Flow"),
    CALENDAR("Calendar"),
    CATEGORIES("Categories"),
    ACCOUNTS("Accounts")
}

enum class SavingsHealthTier(val label: String) {
    EXCELLENT("Excellent"),
    HEALTHY("Healthy"),
    TIGHT("Tight"),
    DEFICIT("Overspent"),
    NO_DATA("No Activity")
}

data class MonthlySpendPoint(
    val month: Int,
    val year: Int,
    val shortLabel: String,
    val totalSpent: Double,
    val isSelected: Boolean
)

data class AnalyticsExecutiveMetrics(
    val totalIncome: Double,
    val totalOutflow: Double,
    val netSavings: Double,
    val savingsRatePercent: Double?,
    val healthTier: SavingsHealthTier,
    val paidAmount: Double,
    val pendingAmount: Double,
    val paidRatio: Float,
    val bankDebits: Double,
    val creditCardDebits: Double,
    val creditCardSharePercent: Double,
    val previousMonthSpend: Double,
    val previousMonthLabel: String,
    val monthOverMonthDeltaPercent: Double?,
    val dailyAverageSpend: Double,
    val topCategoryName: String?,
    val topCategoryAmount: Double,
    val topCategorySharePercent: Double,
    val sixMonthTrend: List<MonthlySpendPoint>
)

object AnalyticsMetricsEngine {
    private val SHORT_MONTHS = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    private fun safeAmount(value: Double): Double =
        if (value.isNaN() || value.isInfinite()) 0.0 else value

    fun shortMonthName(month: Int): String =
        SHORT_MONTHS[(month - 1).coerceIn(0, 11)]

    fun shiftMonthYear(month: Int, year: Int, deltaMonths: Int): Pair<Int, Int> {
        val totalMonths = (year * 12 + (month - 1)) + deltaMonths
        val newYear = Math.floorDiv(totalMonths, 12)
        val newMonth = Math.floorMod(totalMonths, 12) + 1
        return newMonth to newYear
    }

    fun formatCompactCurrency(amount: Double, currencySymbol: String): String {
        val safe = safeAmount(amount)
        val sign = if (safe < 0) "-" else ""
        val mag = abs(safe)
        return when {
            mag >= 10_000_000.0 -> "$sign$currencySymbol${"%.2f".format(mag / 10_000_000.0)}Cr"
            mag >= 100_000.0 -> "$sign$currencySymbol${"%.1f".format(mag / 100_000.0)}L"
            mag >= 10_000.0 -> "$sign$currencySymbol${"%.1f".format(mag / 1_000.0)}K"
            else -> "$sign$currencySymbol${"%,.0f".format(mag)}"
        }
    }

    fun formatFullCurrency(amount: Double, currencySymbol: String): String {
        val safe = safeAmount(amount)
        val sign = if (safe < 0) "-" else ""
        return "$sign$currencySymbol${"%,.0f".format(abs(safe))}"
    }

    fun compute(
        summary: MonthlyFinanceSummary,
        allDebits: List<DebitItem>,
        month: Int,
        year: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): AnalyticsExecutiveMetrics {
        val income = safeAmount(summary.totalIncome).coerceAtLeast(0.0)
        val outflow = safeAmount(summary.totalDebits).coerceAtLeast(0.0)
        val net = safeAmount(summary.netFlexibleSpending)

        val savingsRate: Double? = if (income > 0.0) {
            ((net / income) * 100.0).coerceIn(-999.0, 100.0)
        } else null

        val healthTier = when {
            income <= 0.0 && outflow <= 0.0 -> SavingsHealthTier.NO_DATA
            net < 0.0 -> SavingsHealthTier.DEFICIT
            savingsRate == null -> SavingsHealthTier.TIGHT
            savingsRate >= 30.0 -> SavingsHealthTier.EXCELLENT
            savingsRate >= 15.0 -> SavingsHealthTier.HEALTHY
            else -> SavingsHealthTier.TIGHT
        }

        val paid = safeAmount(summary.totalPaid).coerceAtLeast(0.0)
        val pending = safeAmount(summary.totalYetToPay).coerceAtLeast(0.0)
        val paidDenom = (paid + pending).takeIf { it > 0.0 } ?: outflow
        val paidRatio = if (paidDenom > 0.0) (paid / paidDenom).toFloat().coerceIn(0f, 1f) else 0f

        val bankDebits = safeAmount(summary.totalBankDebits).coerceAtLeast(0.0)
        val ccDebits = safeAmount(summary.totalCcDebits).coerceAtLeast(0.0)
        val payDenom = (bankDebits + ccDebits).takeIf { it > 0.0 } ?: outflow
        val ccShare = if (payDenom > 0.0) ((ccDebits / payDenom) * 100.0).coerceIn(0.0, 100.0) else 0.0

        // 6-month trend window ending at (month, year)
        val debitsByMonthYear = allDebits.groupBy { it.year * 100 + it.month }
        val sixMonthTrend = (-5..0).map { offset ->
            val (m, y) = shiftMonthYear(month, year, offset)
            val total = if (offset == 0 && outflow > 0.0) {
                outflow
            } else {
                debitsByMonthYear[y * 100 + m]?.sumOf { safeAmount(it.amount).coerceAtLeast(0.0) } ?: 0.0
            }
            MonthlySpendPoint(
                month = m,
                year = y,
                shortLabel = shortMonthName(m),
                totalSpent = total,
                isSelected = offset == 0
            )
        }

        val prevPoint = sixMonthTrend.getOrNull(4)
        val prevSpend = prevPoint?.totalSpent ?: 0.0
        val prevLabel = prevPoint?.shortLabel ?: shortMonthName(shiftMonthYear(month, year, -1).first)
        val momDelta: Double? = if (prevSpend > 0.0) {
            (((outflow - prevSpend) / prevSpend) * 100.0).coerceIn(-100.0, 999.0)
        } else null

        // Elapsed days in selected month for realistic daily burn rate
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val daysInSelectedMonth = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH).coerceAtLeast(1)

        val elapsedDays = when {
            year == nowCal.get(Calendar.YEAR) && month == nowCal.get(Calendar.MONTH) + 1 ->
                nowCal.get(Calendar.DAY_OF_MONTH).coerceIn(1, daysInSelectedMonth)
            else -> daysInSelectedMonth
        }
        val dailyAvg = if (outflow > 0.0) outflow / elapsedDays else 0.0

        val topCat = summary.categoryBreakdown.maxByOrNull { safeAmount(it.totalAmount) }
        val topCatAmt = safeAmount(topCat?.totalAmount ?: 0.0).coerceAtLeast(0.0)
        val topCatShare = if (outflow > 0.0 && topCatAmt > 0.0) {
            ((topCatAmt / outflow) * 100.0).coerceIn(0.0, 100.0)
        } else 0.0

        return AnalyticsExecutiveMetrics(
            totalIncome = income,
            totalOutflow = outflow,
            netSavings = net,
            savingsRatePercent = savingsRate,
            healthTier = healthTier,
            paidAmount = paid,
            pendingAmount = pending,
            paidRatio = paidRatio,
            bankDebits = bankDebits,
            creditCardDebits = ccDebits,
            creditCardSharePercent = ccShare,
            previousMonthSpend = prevSpend,
            previousMonthLabel = prevLabel,
            monthOverMonthDeltaPercent = momDelta,
            dailyAverageSpend = dailyAvg,
            topCategoryName = topCat?.categoryName?.takeIf { it.isNotBlank() },
            topCategoryAmount = topCatAmt,
            topCategorySharePercent = topCatShare,
            sixMonthTrend = sixMonthTrend
        )
    }
}
