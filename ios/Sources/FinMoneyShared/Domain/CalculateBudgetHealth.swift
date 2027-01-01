import Foundation

/// Swift parity port of Android's `com.example.domain.usecase.CalculateBudgetHealthUseCase`.
public struct CalculateBudgetHealth {
    public struct BudgetMetrics: Equatable {
        public let totalIncome: Double
        public let totalDebits: Double
        public let totalPaid: Double
        public let totalYetToPay: Double
        public let flexibleCash: Double
        public let dailySafeSpend: Double
        public let daysRemainingInMonth: Int
        public let savingsRatePercent: Double
    }

    public init() {}

    public func callAsFunction(
        income: Double,
        debits: Double,
        paidDebits: Double,
        date: Date = Date(),
        calendar: Calendar = .current
    ) -> BudgetMetrics {
        let safeIncome = max(0.0, income)
        let safeDebits = max(0.0, debits)
        let safePaid = max(0.0, paidDebits)
        let yetToPay = max(0.0, safeDebits - safePaid)
        let flexibleCash = max(0.0, safeIncome - safeDebits)

        let currentDay = calendar.component(.day, from: date)
        let maxDays = calendar.range(of: .day, in: .month, for: date)?.count ?? 30
        let daysRemaining = max(1, maxDays - currentDay + 1)

        let dailySafeSpend = flexibleCash > 0 ? flexibleCash / Double(daysRemaining) : 0.0
        let savingsRate = safeIncome > 0
            ? min(100.0, max(0.0, (flexibleCash / safeIncome) * 100.0))
            : 0.0

        return BudgetMetrics(
            totalIncome: safeIncome,
            totalDebits: safeDebits,
            totalPaid: safePaid,
            totalYetToPay: yetToPay,
            flexibleCash: flexibleCash,
            dailySafeSpend: dailySafeSpend,
            daysRemainingInMonth: daysRemaining,
            savingsRatePercent: savingsRate
        )
    }
}
