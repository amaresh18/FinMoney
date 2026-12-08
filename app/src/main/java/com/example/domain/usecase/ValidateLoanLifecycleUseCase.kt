package com.example.domain.usecase

import com.example.data.model.LoanApprovalStatus
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanLedgerKind
import com.example.data.model.LoanTransaction

/**
 * Enforces strict party authorization (creator vs counterparty) and transition checks
 * for the full Lent & Borrow lifecycle:
 *  1. Create (Person A) -> Pending for Approval (only Person B notified if registered)
 *  2. Approve / Decline -> ONLY Person B (never Person A); ONLY Person A notified
 *  3. Pending delete -> ONLY Person A (with confirmation)
 *  4. Declined delete -> EITHER Person A or Person B (end of cycle, with confirmation)
 *  5. Partial payments (child records) -> allowed when Mutually Agreed; ONLY opposite party approves/declines
 *  6. Auto-close / Settle -> status becomes Closed (SETTLED) when pending balance hits 0 or mutually confirmed
 *  7. Closed delete -> requires MUTUAL confirmation (requester asks, ONLY opposite party confirms)
 */
class ValidateLoanLifecycleUseCase {

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Denied(val reason: String) : ValidationResult
    }

    fun isPendingApproval(status: LoanApprovalStatus): Boolean =
        status == LoanApprovalStatus.PENDING || status == LoanApprovalStatus.PENDING_APPROVAL

    fun isMutuallyAgreed(status: LoanApprovalStatus): Boolean =
        status == LoanApprovalStatus.MUTUAL_APPROVED || status == LoanApprovalStatus.APPROVED

    fun validateCreateLoan(
        creatorPhone: String,
        counterpartyPhone: String,
        amount: Double
    ): ValidationResult {
        if (amount <= 0.0) {
            return ValidationResult.Denied("Amount must be greater than zero.")
        }
        val cleanCounterparty = LoanPartyAuth.phone10(counterpartyPhone)
        if (cleanCounterparty.length == 10 && LoanPartyAuth.phonesMatch(creatorPhone, cleanCounterparty)) {
            return ValidationResult.Denied("You cannot create a lend/borrow record with your own phone number.")
        }
        return ValidationResult.Valid
    }

    /**
     * ONLY Person B (the invited counterparty) can approve a Pending for Approval record.
     * Person A (the creator) can NEVER approve their own record.
     */
    fun validateApprovalPermission(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus
    ): ValidationResult {
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before approving records.")
        }
        if (!isPendingApproval(currentStatus)) {
            return ValidationResult.Denied("Record is already ${currentStatus.name}. Cannot approve again.")
        }
        if (LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)) {
            return ValidationResult.Denied("You created this record. Only the other party can approve it.")
        }
        if (!LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)) {
            return ValidationResult.Denied("Only the invited party (${LoanPartyAuth.phone10(counterpartyPhone)}) can approve this request.")
        }
        return ValidationResult.Valid
    }

    /**
     * ONLY Person B (the invited counterparty) can decline a Pending for Approval record.
     * Person A (the creator) CANNOT decline their own record (creator can Delete a pending record instead).
     */
    fun validateRejectPermission(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus
    ): ValidationResult {
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before declining records.")
        }
        if (!isPendingApproval(currentStatus)) {
            return ValidationResult.Denied("Only pending records can be declined.")
        }
        if (LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)) {
            return ValidationResult.Denied("You created this record. Only the other party can decline it. Use Delete to remove a pending record.")
        }
        if (!LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)) {
            return ValidationResult.Denied("Only the invited party can decline this request.")
        }
        return ValidationResult.Valid
    }

    /**
     * Direct deletion rules (always gated behind a UI confirmation dialog):
     *  - Pending for Approval: ONLY the creator (Person A) can delete directly.
     *  - Declined (REJECTED): End of cycle — EITHER Person A or Person B can delete directly.
     *  - Mutually Agreed / Pending Settlement: BLOCKED.
     *  - Closed (SETTLED): Requires 2-step mutual delete confirmation (never unilateral direct delete).
     */
    fun canCreatorDelete(status: LoanApprovalStatus): Boolean =
        isPendingApproval(status) || status == LoanApprovalStatus.REJECTED

    fun canDirectDelete(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus
    ): Boolean = validateDeletePermission(
        creatorPhone = creatorPhone,
        counterpartyPhone = counterpartyPhone,
        userPhone = userPhone,
        creatorUserId = creatorUserId,
        activeUserId = activeUserId,
        currentStatus = currentStatus
    ) is ValidationResult.Valid

    fun validateDeletePermission(
        creatorPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus,
        counterpartyPhone: String = ""
    ): ValidationResult {
        val isCreator = LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)
        val isCounterparty = counterpartyPhone.isNotBlank() &&
            LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)

        return when {
            isPendingApproval(currentStatus) -> {
                if (isCreator) {
                    ValidationResult.Valid
                } else {
                    ValidationResult.Denied("Only the creator can delete a pending record. You can decline it instead.")
                }
            }
            currentStatus == LoanApprovalStatus.REJECTED -> {
                if (isCreator || isCounterparty) {
                    ValidationResult.Valid
                } else {
                    ValidationResult.Denied("Only the creator or counterparty can delete a declined record.")
                }
            }
            currentStatus == LoanApprovalStatus.SETTLED -> {
                ValidationResult.Denied("Closed records require mutual confirmation from the other party before deletion.")
            }
            else -> {
                ValidationResult.Denied(
                    "Active mutually agreed records cannot be deleted until payment return is closed."
                )
            }
        }
    }

    /**
     * Step 1 of Mutual Deletion for a Closed (SETTLED) record:
     * Either Person A or Person B can request deletion, notifying the opposite party.
     */
    fun validateRequestClosedDelete(
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ): ValidationResult {
        if (loan.status != LoanApprovalStatus.SETTLED) {
            return ValidationResult.Denied("Mutual deletion is only for Closed records.")
        }
        if (loan.deletePending) {
            return ValidationResult.Denied("A deletion request is already pending confirmation from the other party.")
        }
        if (!LoanPartyAuth.isParticipant(loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("Only participants of this record can request deletion.")
        }
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        val opposite = LoanPartyAuth.oppositePartyPhone(loan, userPhone, activeUserId)
        if (opposite.length == 10 && cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile to request mutual deletion.")
        }
        return ValidationResult.Valid
    }

    /**
     * Step 2 of Mutual Deletion for a Closed (SETTLED) record:
     * ONLY the opposite party (NOT the requester) can confirm deletion!
     */
    fun validateConfirmClosedDelete(
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ): ValidationResult {
        if (loan.status != LoanApprovalStatus.SETTLED || !loan.deletePending) {
            return ValidationResult.Denied("No deletion request is waiting for confirmation.")
        }
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before confirming deletion.")
        }
        if (!LoanPartyAuth.isParticipant(loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("Only the other party can confirm deletion.")
        }
        if (loan.deleteRequestedByPhone.isNotBlank() && LoanPartyAuth.phonesMatch(loan.deleteRequestedByPhone, userPhone)) {
            return ValidationResult.Denied("You requested this deletion. Only the other party can confirm it.")
        }
        return ValidationResult.Valid
    }

    /**
     * Opposite party can decline a pending mutual deletion request (or requester can cancel their own request).
     */
    fun validateDeclineOrCancelClosedDelete(
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ): ValidationResult {
        if (loan.status != LoanApprovalStatus.SETTLED || !loan.deletePending) {
            return ValidationResult.Denied("No deletion request is pending.")
        }
        if (!LoanPartyAuth.isParticipant(loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("Only participants can respond to this deletion request.")
        }
        return ValidationResult.Valid
    }

    /**
     * Partial payment child record proposal validation.
     * Allowed ONLY on Mutually Agreed records; CLEARING cannot exceed remaining balance minus reserved pending clearings.
     */
    fun validatePartialPaymentProposal(
        loan: LoanTransaction,
        existingEntries: List<LoanLedgerEntry>,
        kind: LoanLedgerKind,
        amount: Double,
        userPhone: String,
        activeUserId: String
    ): ValidationResult {
        if (!isMutuallyAgreed(loan.status)) {
            return ValidationResult.Denied("Partial payments are allowed only after the record is Mutually Agreed.")
        }
        if (loan.amendmentPending) {
            return ValidationResult.Denied("Wait for the pending amount change to be decided before adding a payment.")
        }
        if (!LoanPartyAuth.isParticipant(loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("Only participants can add partial payments to this record.")
        }
        if (amount <= 0.0) {
            return ValidationResult.Denied("Enter a payment amount greater than zero.")
        }
        if (kind == LoanLedgerKind.CLEARING) {
            val currentOutstanding = LoanLedgerMath.outstanding(loan.totalAmount, existingEntries)
            val reserved = LoanLedgerMath.reservedClearing(existingEntries)
            val available = LoanLedgerMath.money(currentOutstanding - reserved)
            if (amount > available + 0.009) {
                return ValidationResult.Denied(
                    "Payment (₹${"%,.0f".format(amount)}) exceeds the remaining pending amount (₹${"%,.0f".format(available.coerceAtLeast(0.0))})."
                )
            }
        }
        return ValidationResult.Valid
    }

    /**
     * ONLY the opposite party (NOT the proposer) can approve or decline a pending partial payment child record.
     */
    fun validatePartialPaymentDecision(
        entry: LoanLedgerEntry,
        loan: LoanTransaction,
        userPhone: String,
        activeUserId: String
    ): ValidationResult {
        if (!isPendingApproval(entry.status)) {
            return ValidationResult.Denied("This payment entry is already ${entry.status.name}.")
        }
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before responding to payment entries.")
        }
        if (!LoanPartyAuth.isParticipant(loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("Only the opposite party can approve or decline this payment entry.")
        }
        if (LoanPartyAuth.isEntryProposer(entry, loan, userPhone, activeUserId)) {
            return ValidationResult.Denied("You recorded this payment. Only the other party can approve or decline it.")
        }
        return ValidationResult.Valid
    }

    fun validateSettlementRequest(
        creatorPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus,
        amendmentPending: Boolean = false,
        counterpartyPhone: String = ""
    ): ValidationResult {
        if (!isMutuallyAgreed(currentStatus)) {
            return ValidationResult.Denied("Closure can only be requested after mutual agreement.")
        }
        if (amendmentPending) {
            return ValidationResult.Denied("A change is still waiting for approval. Close only after that change is resolved.")
        }
        val isCreator = LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)
        val isCounterparty = counterpartyPhone.isNotBlank() &&
            LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)
        if (!isCreator && !isCounterparty) {
            return ValidationResult.Denied("Only participants can request closure.")
        }
        return ValidationResult.Valid
    }

    fun validateSettlementConfirm(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        currentStatus: LoanApprovalStatus,
        actionRequestedByPhone: String = ""
    ): ValidationResult {
        if (currentStatus != LoanApprovalStatus.PENDING_SETTLEMENT) {
            return ValidationResult.Denied("No closure is pending confirmation.")
        }
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before confirming closure.")
        }
        if (actionRequestedByPhone.isNotBlank()) {
            if (LoanPartyAuth.phonesMatch(actionRequestedByPhone, userPhone)) {
                return ValidationResult.Denied("You requested closure. Only the other party can confirm it.")
            }
            val isParticipant = LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId) ||
                LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)
            return if (isParticipant) ValidationResult.Valid else ValidationResult.Denied("Only the opposite party can confirm closure.")
        }
        if (LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)) {
            return ValidationResult.Denied("Creator cannot confirm closure. Counterparty must confirm.")
        }
        if (!LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)) {
            return ValidationResult.Denied("Only the counterparty can confirm closure.")
        }
        return ValidationResult.Valid
    }

    fun validateAmendmentApproval(
        creatorPhone: String,
        counterpartyPhone: String,
        userPhone: String,
        creatorUserId: String,
        activeUserId: String,
        amendmentPending: Boolean,
        actionRequestedByPhone: String = ""
    ): ValidationResult {
        val cleanUser = LoanPartyAuth.phone10(userPhone)
        if (cleanUser.length != 10) {
            return ValidationResult.Denied("Add your verified mobile number in profile before approving changes.")
        }
        if (!amendmentPending) {
            return ValidationResult.Denied("There is no change waiting for approval.")
        }
        if (actionRequestedByPhone.isNotBlank()) {
            if (LoanPartyAuth.phonesMatch(actionRequestedByPhone, userPhone)) {
                return ValidationResult.Denied("You proposed this change. Only the other party can approve it.")
            }
            val isParticipant = LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId) ||
                LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)
            return if (isParticipant) ValidationResult.Valid else ValidationResult.Denied("Only the opposite party can approve this change.")
        }
        if (LoanPartyAuth.isCreator(creatorPhone, userPhone, creatorUserId, activeUserId)) {
            return ValidationResult.Denied("You proposed this change. Only the counterparty can approve it.")
        }
        if (!LoanPartyAuth.isCounterparty(counterpartyPhone, userPhone, creatorPhone)) {
            return ValidationResult.Denied("Only the counterparty can approve this change.")
        }
        return ValidationResult.Valid
    }

    fun calculateTotalPayable(principal: Double, interestPercent: Double, tenureMonths: Int): Double {
        if (principal <= 0.0) return 0.0
        if (interestPercent <= 0.0 || tenureMonths <= 0) return principal
        val interest = (principal * (interestPercent / 100.0) * (tenureMonths / 12.0)).coerceAtLeast(0.0)
        return principal + interest
    }
}
