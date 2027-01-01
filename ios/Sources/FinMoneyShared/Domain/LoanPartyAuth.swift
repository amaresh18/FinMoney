import Foundation

/// Swift parity port of Android's `com.example.domain.usecase.LoanPartyAuth`.
public enum LoanPartyAuth {
    public static func phone10(_ raw: String) -> String {
        let digits = raw.filter { $0.isNumber }
        if digits.count >= 10 {
            return String(digits.suffix(10))
        }
        return digits
    }

    public static func phonesMatch(_ lhs: String, _ rhs: String) -> Bool {
        let a = phone10(lhs)
        let b = phone10(rhs)
        return a.count == 10 && a == b
    }

    public static func isCreator(
        creatorPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String
    ) -> Bool {
        if !creatorPhone.isEmpty, !userPhone.isEmpty, phonesMatch(creatorPhone, userPhone) {
            return true
        }
        return !creatorUserId.isEmpty && creatorUserId == activeUserId
    }

    public static func isCounterparty(
        counterpartyPhone: String,
        userPhone: String,
        creatorPhone: String
    ) -> Bool {
        guard !counterpartyPhone.isEmpty, !userPhone.isEmpty else { return false }
        if !creatorPhone.isEmpty, phonesMatch(creatorPhone, userPhone) { return false }
        return phonesMatch(counterpartyPhone, userPhone)
    }

    public static func isParticipant(
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ) -> Bool {
        let cPhone = loan.creatorPhone
        let cpPhone = loan.counterpartyContact.isEmpty ? loan.personContact : loan.counterpartyContact
        return isCreator(creatorPhone: cPhone, userPhone: userPhone, creatorUserId: loan.userId, activeUserId: activeUserId)
            || isCounterparty(counterpartyPhone: cpPhone, userPhone: userPhone, creatorPhone: cPhone)
    }

    public static func isEntryProposer(
        entry: LoanLedgerEntry,
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ) -> Bool {
        if !entry.proposerPhone.isEmpty, !userPhone.isEmpty {
            return phonesMatch(entry.proposerPhone, userPhone)
        }
        let userIsCreator = isCreator(
            creatorPhone: loan.creatorPhone,
            userPhone: userPhone,
            creatorUserId: loan.userId,
            activeUserId: activeUserId
        )
        return entry.proposerIsCreator == userIsCreator
    }
}
