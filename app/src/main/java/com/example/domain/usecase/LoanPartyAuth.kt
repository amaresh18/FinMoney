package com.example.domain.usecase

import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType

object LoanPartyAuth {
    fun phone10(raw: String): String = raw.filter { it.isDigit() }.takeLast(10)

    fun phonesMatch(a: String, b: String): Boolean {
        val pa = phone10(a)
        val pb = phone10(b)
        return pa.length == 10 && pb.length == 10 && pa == pb
    }

    /**
     * Canonical creator check across devices.
     * IMPORTANT: On the counterparty's device, Room stores the mirrored loan with `loan.userId = counterpartyUid`
     * so local queries return it. Therefore whenever `creatorPhone` is a valid 10-digit number, phone identity
     * MUST be authoritative and we must NOT treat `creatorUserId == activeUserId` as creator!
     */
    fun isCreator(
        creatorPhone: String,
        userPhone: String,
        creatorUserId: String = "",
        activeUserId: String = ""
    ): Boolean {
        val cleanCreator = phone10(creatorPhone)
        if (cleanCreator.length == 10) {
            return phonesMatch(cleanCreator, userPhone)
        }
        return creatorUserId.isNotBlank() && activeUserId.isNotBlank() && creatorUserId == activeUserId
    }

    /**
     * Canonical counterparty check. A user is the counterparty iff their phone matches
     * the invited counterparty's phone and does NOT match the creator's phone.
     */
    fun isCounterparty(
        counterpartyPhone: String,
        userPhone: String,
        creatorPhone: String = ""
    ): Boolean {
        if (creatorPhone.isNotBlank() && phonesMatch(creatorPhone, userPhone)) return false
        return phonesMatch(counterpartyPhone, userPhone)
    }

    fun isCreator(loan: LoanTransaction, userPhone: String, activeUserId: String): Boolean =
        isCreator(loan.creatorPhone, userPhone, loan.userId, activeUserId)

    fun canonicalCounterpartyPhone(loan: LoanTransaction): String =
        phone10(loan.counterpartyContact.ifBlank { loan.personContact })

    fun isCounterparty(loan: LoanTransaction, userPhone: String, activeUserId: String = ""): Boolean {
        if (isCreator(loan, userPhone, activeUserId)) return false
        return isCounterparty(canonicalCounterpartyPhone(loan), userPhone, loan.creatorPhone)
    }

    fun isParticipant(loan: LoanTransaction, userPhone: String, activeUserId: String): Boolean =
        isCreator(loan, userPhone, activeUserId) || isCounterparty(loan, userPhone, activeUserId)

    /**
     * Resolves the opposite party's 10-digit phone number from the perspective of the current actor.
     * - If actor is Person A (creator) -> returns Person B's phone (counterpartyContact / personContact)
     * - If actor is Person B (counterparty) -> returns Person A's phone (creatorPhone / personContact)
     */
    fun oppositePartyPhone(loan: LoanTransaction, actorPhone: String, actorUserId: String = ""): String {
        val actorIsCreator = isCreator(loan, actorPhone, actorUserId)
        val target = if (actorIsCreator) {
            loan.counterpartyContact.ifBlank { loan.personContact }
        } else {
            loan.creatorPhone.ifBlank { loan.personContact }
        }
        return phone10(target)
    }

    /**
     * Determines whether the viewer proposed a child ledger entry.
     * Prefers proposerPhone when available so cross-device identity is exact.
     */
    fun isEntryProposer(
        entry: LoanLedgerEntry,
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ): Boolean {
        val cleanProposer = phone10(entry.proposerPhone)
        val cleanUser = phone10(userPhone)
        if (cleanProposer.length == 10 && cleanUser.length == 10) {
            return cleanProposer == cleanUser
        }
        val viewerIsCreator = isCreator(loan, userPhone, activeUserId)
        return entry.proposerIsCreator == viewerIsCreator
    }

    fun invertLoanType(type: LoanType): LoanType = when (type) {
        LoanType.LENT -> LoanType.BORROWED
        LoanType.BORROWED -> LoanType.LENT
        LoanType.GIVEN -> LoanType.TAKEN
        LoanType.TAKEN -> LoanType.GIVEN
    }
}
