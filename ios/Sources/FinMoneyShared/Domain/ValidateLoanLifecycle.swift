import Foundation

/// Swift parity port of Android's `com.example.domain.usecase.ValidateLoanLifecycleUseCase`.
public struct ValidateLoanLifecycle {
    public enum ValidationResult: Equatable {
        case valid
        case denied(reason: String)

        public var isValid: Bool {
            if case .valid = self { return true }
            return false
        }
    }

    public init() {}

    public func isPendingApproval(_ status: LoanApprovalStatus) -> Bool {
        status == .pending || status == .pendingApproval
    }

    public func isMutuallyAgreed(_ status: LoanApprovalStatus) -> Bool {
        status == .mutualApproved || status == .approved
    }

    public func validateCreateLoan(creatorPhone: String, counterpartyPhone: String, amount: Double) -> ValidationResult {
        if amount <= 0.0 {
            return .denied(reason: "Amount must be greater than zero.")
        }
        let cleanCounterparty = LoanPartyAuth.phone10(counterpartyPhone)
        if cleanCounterparty.count == 10 && LoanPartyAuth.phonesMatch(creatorPhone, cleanCounterparty) {
            return .denied(reason: "You cannot create a lend/borrow record with your own phone number.")
        }
        return .valid
    }

    public func validateApprovalPermission(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus
    ) -> ValidationResult {
        if LoanPartyAuth.phone10(userPhone).count != 10 {
            return .denied(reason: "Add your verified mobile number in profile before approving records.")
        }
        if !isPendingApproval(currentStatus) {
            return .denied(reason: "Record is already \(currentStatus.rawValue). Cannot approve again.")
        }
        if LoanPartyAuth.isCreator(creatorPhone: creatorPhone, userPhone: userPhone, creatorUserId: creatorUserId, activeUserId: activeUserId) {
            return .denied(reason: "You created this record. Only the other party can approve it.")
        }
        if !LoanPartyAuth.isCounterparty(counterpartyPhone: counterpartyPhone, userPhone: userPhone, creatorPhone: creatorPhone) {
            return .denied(reason: "Only the invited party (\(LoanPartyAuth.phone10(counterpartyPhone))) can approve this request.")
        }
        return .valid
    }

    public func validatePartialPaymentProposal(
        loan: LoanTransaction,
        existingEntries: [LoanLedgerEntry],
        kind: LoanLedgerKind,
        amount: Double,
        userPhone: String,
        activeUserId: String
    ) -> ValidationResult {
        if !isMutuallyAgreed(loan.status) {
            return .denied(reason: "Partial payments are allowed only after the record is Mutually Agreed.")
        }
        if loan.amendmentPending {
            return .denied(reason: "Wait for the pending amount change to be decided before adding a payment.")
        }
        if !LoanPartyAuth.isParticipant(loan: loan, userPhone: userPhone, activeUserId: activeUserId) {
            return .denied(reason: "Only participants can add partial payments to this record.")
        }
        if amount <= 0.0 {
            return .denied(reason: "Enter a payment amount greater than zero.")
        }
        if kind == .clearing {
            let currentOutstanding = LoanLedgerMath.outstanding(principal: loan.totalAmount, entries: existingEntries)
            let reserved = LoanLedgerMath.reservedClearing(entries: existingEntries)
            let available = LoanLedgerMath.money(currentOutstanding - reserved)
            if amount > available + LoanLedgerMath.eps {
                return .denied(reason: "Payment exceeds the remaining pending amount.")
            }
        }
        return .valid
    }

    public func calculateTotalPayable(principal: Double, interestPercent: Double, tenureMonths: Int) -> Double {
        if principal <= 0.0 { return 0.0 }
        if interestPercent <= 0.0 || tenureMonths <= 0 { return principal }
        let interest = max(0.0, principal * (interestPercent / 100.0) * (Double(tenureMonths) / 12.0))
        return principal + interest
    }
}
