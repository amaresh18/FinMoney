import Foundation

/// Exact Swift parity port of Android's `com.example.domain.usecase.LoanLedgerMath`.
public enum LoanLedgerMath {
    public static let eps: Double = 0.009

    public static func money(_ value: Double) -> Double {
        (value * 100.0).rounded() / 100.0
    }

    public static func countsTowardBalance(_ status: LoanApprovalStatus) -> Bool {
        status == .mutualApproved || status == .approved
    }

    public static func isPending(_ status: LoanApprovalStatus) -> Bool {
        status == .pending || status == .pendingApproval
    }

    public static func sign(_ kind: LoanLedgerKind) -> Int {
        kind == .additional ? 1 : -1
    }

    /// Agreed principal plus approved additions, minus approved repayments. Pending rows are ignored.
    public static func outstanding(principal: Double, entries: [LoanLedgerEntry]) -> Double {
        let delta = entries
            .filter { countsTowardBalance($0.status) }
            .reduce(0.0) { $0 + Double(sign($1.kind)) * $1.amount }
        return money(principal + delta)
    }

    public static func cleared(entries: [LoanLedgerEntry]) -> Double {
        money(
            entries
                .filter { countsTowardBalance($0.status) && $0.kind == .clearing }
                .reduce(0.0) { $0 + $1.amount }
        )
    }

    public static func added(entries: [LoanLedgerEntry]) -> Double {
        money(
            entries
                .filter { countsTowardBalance($0.status) && $0.kind == .additional }
                .reduce(0.0) { $0 + $1.amount }
        )
    }

    public static func outstandingAfter(
        principal: Double,
        entries: [LoanLedgerEntry],
        replacingId: Int64?,
        kind: LoanLedgerKind,
        newAmount: Double
    ) -> Double {
        let delta = entries
            .filter { countsTowardBalance($0.status) && $0.id != replacingId }
            .reduce(0.0) { $0 + Double(sign($1.kind)) * $1.amount }
        return money(principal + delta + Double(sign(kind)) * newAmount)
    }

    public static func clearingFits(outstandingAfter: Double) -> Bool {
        outstandingAfter >= -eps
    }

    public static func hasOpenChild(entries: [LoanLedgerEntry]) -> Bool {
        entries.contains { isPending($0.status) || $0.amendmentPending }
    }

    public static func reservedClearing(entries: [LoanLedgerEntry], exceptId: Int64? = nil) -> Double {
        money(
            entries
                .filter { $0.id != exceptId && isPending($0.status) && $0.kind == .clearing }
                .reduce(0.0) { $0 + $1.amount }
        )
    }
}
