package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cloud.CloudUserContext
import com.example.data.local.AppDatabase
import com.example.data.local.FinMoneyDao
import com.example.data.model.LoanApprovalStatus
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanLedgerKind
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType
import com.example.domain.usecase.LoanLedgerMath
import com.example.domain.usecase.LoanPartyAuth
import com.example.domain.usecase.ValidateLoanLifecycleUseCase
import com.example.domain.usecase.ValidateLoanLifecycleUseCase.ValidationResult
import com.example.service.LoanInviteService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LentBorrowLifecycleTest {

    private lateinit var context: Context
    private lateinit var dbA: AppDatabase
    private lateinit var daoA: FinMoneyDao
    private lateinit var dbB: AppDatabase
    private lateinit var daoB: FinMoneyDao
    private val rules = ValidateLoanLifecycleUseCase()

    private val personAPhone = "9876543210"
    private val personBPhone = "9123456789"
    private val strangerPhone = "9000000000"

    private val personA = CloudUserContext(
        userId = "uid_person_a",
        email = "a@finmoney.app",
        phone10 = personAPhone,
        canSyncToCloud = false
    )
    private val personB = CloudUserContext(
        userId = "uid_person_b",
        email = "b@finmoney.app",
        phone10 = personBPhone,
        canSyncToCloud = false
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        daoA = dbA.finMoneyDao()
        dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        daoB = dbB.finMoneyDao()
    }

    @After
    fun tearDown() {
        dbA.close()
        dbB.close()
    }

    private fun samplePendingLoanOnA(cloudId: String = "loan_cloud_10k"): LoanTransaction =
        LoanTransaction(
            id = 1L,
            userId = personA.userId,
            creatorPhone = personAPhone,
            cloudId = cloudId,
            personName = "Person B",
            personContact = personBPhone,
            counterpartyName = "Person B",
            counterpartyContact = personBPhone,
            type = LoanType.LENT,
            totalAmount = 10_000.0,
            principalAmount = 10_000.0,
            outstandingAmount = 10_000.0,
            status = LoanApprovalStatus.PENDING_APPROVAL,
            notes = "Emergency help"
        )

    // ==================== POSITIVE SCENARIOS ====================

    @Test
    fun positive_createLoan_deliversMirroredRecordAndNotificationOnlyToPersonB() = runBlocking {
        val loanA = samplePendingLoanOnA()
        daoA.insertLoan(loanA)

        // Person A builds outbound APPROVE_RECORD payload
        val payload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.APPROVE_RECORD,
            entry = null,
            title = LoanInviteService.actionTitle(LoanInviteService.Action.APPROVE_RECORD),
            body = "Person A lent you ₹10,000. Open FinMoney to approve or decline.",
            inviteId = "inv_create_1"
        )

        // Delivery to Person B's device
        LoanInviteService.applyInboxItem(context, daoB, personB, payload, postSystemNotification = false)

        // Person B receives mirrored BORROWED record and 1 unread notification
        val loanB = daoB.getLoanByCloudId(loanA.cloudId)
        assertNotNull("Person B must receive the record", loanB)
        assertEquals(LoanType.BORROWED, loanB!!.type)
        assertEquals(LoanApprovalStatus.PENDING_APPROVAL, loanB.status)
        assertEquals("Person A", loanB.personName)
        assertEquals(personAPhone, loanB.creatorPhone)
        assertEquals(personBPhone, loanB.counterpartyContact)
        assertEquals(personB.userId, loanB.userId)

        // CRITICAL: On Person B's device, even though loanB.userId == personB.userId,
        // Person B MUST NOT be treated as creator and MUST be recognized as counterparty!
        assertFalse(LoanPartyAuth.isCreator(loanB, personBPhone, personB.userId))
        assertTrue(LoanPartyAuth.isCounterparty(loanB, personBPhone, personB.userId))
        assertEquals(personAPhone, LoanPartyAuth.oppositePartyPhone(loanB, personBPhone, personB.userId))

        val notifsB = daoB.getNotificationsForLoan(loanB.id)
        assertEquals(1, notifsB.size)
        assertEquals("APPROVE_RECORD", notifsB[0].actionType)

        // Person A must NEVER get notified if the same payload somehow hits Person A
        LoanInviteService.applyInboxItem(context, daoA, personA, payload, postSystemNotification = false)
        assertEquals(0, daoA.getNotificationsForLoan(loanA.id).size)
    }

    @Test
    fun positive_unregisteredShareText_containsFullDetailsAndInstallLink() {
        val loanA = samplePendingLoanOnA()
        val text = LoanInviteService.buildShareText(loanA, senderName = "Person A", registered = false)

        assertTrue(text.contains("₹10,000"))
        assertTrue(text.contains("Person B"))
        assertTrue(text.contains("Emergency help"))
        assertTrue(text.contains("Pending for Approval"))
        assertTrue(text.contains(LoanInviteService.PLAY_STORE_URL))
    }

    @Test
    fun positive_personBDeclines_notifiesOnlyPersonA_keepsDeclinedRecord_andEitherPartyCanDelete() = runBlocking {
        val loanAId = daoA.insertLoan(samplePendingLoanOnA().copy(id = 0L))
        val loanA = daoA.getLoanById(loanAId)!!

        // Mirror to Person B
        val createPayload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.APPROVE_RECORD,
            entry = null,
            title = "Pending Approval Request",
            body = "Person A lent you ₹10,000",
            inviteId = "inv_create_dec"
        )
        LoanInviteService.applyInboxItem(context, daoB, personB, createPayload, postSystemNotification = false)
        val loanB = daoB.getLoanByCloudId(loanA.cloudId)!!

        // Person B is permitted to decline
        val rejectCheck = rules.validateRejectPermission(
            creatorPhone = loanB.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loanB),
            userPhone = personBPhone,
            creatorUserId = loanB.userId,
            activeUserId = personB.userId,
            currentStatus = loanB.status
        )
        assertTrue("Person B must be allowed to decline", rejectCheck is ValidationResult.Valid)

        // Person B declines -> sends RECORD_DECLINED ONLY to Person A
        val declinedB = loanB.copy(status = LoanApprovalStatus.REJECTED, counterpartyApproved = false, outstandingAmount = 0.0)
        daoB.updateLoan(declinedB)
        val declinePayload = LoanInviteService.buildInvitePayload(
            loan = declinedB,
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.RECORD_DECLINED,
            entry = null,
            title = "Record Declined",
            body = "Person B has declined the ₹10,000 record.",
            inviteId = "inv_decline_1"
        )

        LoanInviteService.applyInboxItem(context, daoA, personA, declinePayload, postSystemNotification = false)

        // Person A's record MUST NOT be deleted; it must now be REJECTED (Declined) with a notification!
        val updatedLoanA = daoA.getLoanByCloudId(loanA.cloudId)
        assertNotNull("Declined record must remain visible until user confirms delete", updatedLoanA)
        assertEquals(LoanApprovalStatus.REJECTED, updatedLoanA!!.status)
        assertEquals(0.0, updatedLoanA.outstandingAmount, 0.01)

        val notifsA = daoA.getNotificationsForLoan(updatedLoanA.id)
        assertEquals(1, notifsA.size)
        assertEquals("RECORD_DECLINED", notifsA[0].actionType)
        assertTrue(notifsA[0].message.contains("declined", ignoreCase = true))

        // Person B must NOT receive the decline notification
        LoanInviteService.applyInboxItem(context, daoB, personB, declinePayload, postSystemNotification = false)
        assertTrue(daoB.getNotificationsForLoan(loanB.id).none { it.actionType == "RECORD_DECLINED" })

        // End of cycle: BOTH Person A and Person B can delete a Declined record!
        val deleteByA = rules.validateDeletePermission(
            creatorPhone = updatedLoanA.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(updatedLoanA),
            userPhone = personAPhone,
            creatorUserId = updatedLoanA.userId,
            activeUserId = personA.userId,
            currentStatus = updatedLoanA.status
        )
        val deleteByB = rules.validateDeletePermission(
            creatorPhone = declinedB.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(declinedB),
            userPhone = personBPhone,
            creatorUserId = declinedB.userId,
            activeUserId = personB.userId,
            currentStatus = declinedB.status
        )
        assertTrue("Person A can delete Declined record", deleteByA is ValidationResult.Valid)
        assertTrue("Person B can delete Declined record", deleteByB is ValidationResult.Valid)
    }

    @Test
    fun positive_fullLifecycle_approve_partialPayments_autoClose_mutualDeleteConfirmation() = runBlocking {
        // 1. Person A creates ₹10,000 Lent record
        val loanAId = daoA.insertLoan(samplePendingLoanOnA().copy(id = 0L))
        var loanA = daoA.getLoanById(loanAId)!!
        val createPayload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.APPROVE_RECORD,
            entry = null,
            title = "Pending Approval Request",
            body = "Person A lent you ₹10,000",
            inviteId = "inv_full_1"
        )
        LoanInviteService.applyInboxItem(context, daoB, personB, createPayload, postSystemNotification = false)
        var loanB = daoB.getLoanByCloudId(loanA.cloudId)!!

        // 2. Person B approves -> status becomes Mutually Agreed, ONLY Person A receives approval notification
        val approveCheck = rules.validateApprovalPermission(
            creatorPhone = loanB.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loanB),
            userPhone = personBPhone,
            creatorUserId = loanB.userId,
            activeUserId = personB.userId,
            currentStatus = loanB.status
        )
        assertTrue(approveCheck is ValidationResult.Valid)

        loanB = loanB.copy(status = LoanApprovalStatus.MUTUAL_APPROVED, counterpartyApproved = true)
        daoB.updateLoan(loanB)
        val approvePayload = LoanInviteService.buildInvitePayload(
            loan = loanB,
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.RECORD_APPROVED,
            entry = null,
            title = "Record Approved",
            body = "Person B has approved the ₹10,000 record. Status is now Mutually Agreed.",
            inviteId = "inv_full_2"
        )
        LoanInviteService.applyInboxItem(context, daoA, personA, approvePayload, postSystemNotification = false)
        loanA = daoA.getLoanByCloudId(loanA.cloudId)!!
        assertEquals(LoanApprovalStatus.MUTUAL_APPROVED, loanA.status)
        assertTrue(loanA.counterpartyApproved)
        assertEquals(1, daoA.getNotificationsForLoan(loanA.id).count { it.actionType == "RECORD_APPROVED" })

        // 3. Partial Payment #1: Person B sends ₹4,000 repayment -> child record Pending, balance still ₹10,000
        val pay1Check = rules.validatePartialPaymentProposal(
            loan = loanB,
            existingEntries = emptyList(),
            kind = LoanLedgerKind.CLEARING,
            amount = 4_000.0,
            userPhone = personBPhone,
            activeUserId = personB.userId
        )
        assertTrue(pay1Check is ValidationResult.Valid)

        val now1 = System.currentTimeMillis()
        val entry1BId = daoB.insertLedgerEntry(
            LoanLedgerEntry(
                loanId = loanB.id,
                userId = personB.userId,
                proposerPhone = personBPhone,
                proposerIsCreator = false,
                kind = LoanLedgerKind.CLEARING,
                amount = 4_000.0,
                notes = "First installment",
                status = LoanApprovalStatus.PENDING_APPROVAL,
                createdAt = now1,
                updatedAt = now1
            )
        )
        val entry1B = daoB.getLedgerEntry(entry1BId)!!
        assertEquals(10_000.0, LoanLedgerMath.outstanding(loanB.totalAmount, listOf(entry1B)), 0.01)

        // Deliver partial payment #1 to Person A
        val pay1Payload = LoanInviteService.buildInvitePayload(
            loan = loanB,
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.APPROVE_PAYMENT,
            entry = entry1B,
            title = "Confirm Partial Payment",
            body = "Person B recorded a partial payment of ₹4,000.",
            inviteId = "inv_pay_1"
        )
        LoanInviteService.applyInboxItem(context, daoA, personA, pay1Payload, postSystemNotification = false)
        val entriesOnA = daoA.listLedgerEntries(loanA.id)
        assertEquals(1, entriesOnA.size)
        assertEquals(LoanApprovalStatus.PENDING_APPROVAL, entriesOnA[0].status)
        assertEquals(personBPhone, entriesOnA[0].proposerPhone)

        // Person A approves Partial Payment #1 -> balance updates to ₹6,000
        val approvePay1Check = rules.validatePartialPaymentDecision(entriesOnA[0], loanA, personAPhone, personA.userId)
        assertTrue(approvePay1Check is ValidationResult.Valid)

        val approvedEntry1A = entriesOnA[0].copy(status = LoanApprovalStatus.MUTUAL_APPROVED)
        daoA.updateLedgerEntry(approvedEntry1A)
        val remAfterPay1 = LoanLedgerMath.outstanding(loanA.totalAmount, daoA.listLedgerEntries(loanA.id))
        assertEquals(6_000.0, remAfterPay1, 0.01)
        loanA = loanA.copy(outstandingAmount = remAfterPay1, paidAmount = 4_000.0)
        daoA.updateLoan(loanA)

        // Sync approval back to Person B (must UPDATE existing child entry, NOT duplicate!)
        val pay1ApprovedPayload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.PAYMENT_APPROVED,
            entry = approvedEntry1A,
            title = "Partial Payment Approved",
            body = "Person A approved ₹4,000. Remaining: ₹6,000.",
            inviteId = "inv_pay_1_ok"
        )
        LoanInviteService.applyInboxItem(context, daoB, personB, pay1ApprovedPayload, postSystemNotification = false)
        val entriesOnBAfter1 = daoB.listLedgerEntries(loanB.id)
        assertEquals("Existing child entry must be updated, not duplicated", 1, entriesOnBAfter1.size)
        assertEquals(LoanApprovalStatus.MUTUAL_APPROVED, entriesOnBAfter1[0].status)
        loanB = daoB.getLoanByCloudId(loanA.cloudId)!!
        assertEquals(6_000.0, loanB.outstandingAmount, 0.01)

        // 4. Partial Payment #2: Person B pays final ₹6,000 -> Person A approves -> AUTO-CLOSED (SETTLED)!
        val now2 = now1 + 10_000L
        val entry2BId = daoB.insertLedgerEntry(
            LoanLedgerEntry(
                loanId = loanB.id,
                userId = personB.userId,
                proposerPhone = personBPhone,
                proposerIsCreator = false,
                kind = LoanLedgerKind.CLEARING,
                amount = 6_000.0,
                notes = "Final installment",
                status = LoanApprovalStatus.PENDING_APPROVAL,
                createdAt = now2,
                updatedAt = now2
            )
        )
        val entry2B = daoB.getLedgerEntry(entry2BId)!!
        val pay2Payload = LoanInviteService.buildInvitePayload(
            loan = loanB,
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.APPROVE_PAYMENT,
            entry = entry2B,
            title = "Confirm Partial Payment",
            body = "Person B recorded final ₹6,000.",
            inviteId = "inv_pay_2"
        )
        LoanInviteService.applyInboxItem(context, daoA, personA, pay2Payload, postSystemNotification = false)
        val entry2A = daoA.listLedgerEntries(loanA.id).first { kotlin.math.abs(it.amount - 6_000.0) < 0.01 }
        val approvedEntry2A = entry2A.copy(status = LoanApprovalStatus.MUTUAL_APPROVED)
        daoA.updateLedgerEntry(approvedEntry2A)

        val remAfterPay2 = LoanLedgerMath.outstanding(loanA.totalAmount, daoA.listLedgerEntries(loanA.id))
        assertEquals(0.0, remAfterPay2, 0.01)
        loanA = loanA.copy(
            status = LoanApprovalStatus.SETTLED,
            outstandingAmount = 0.0,
            paidAmount = 10_000.0,
            settledAmount = 10_000.0
        )
        daoA.updateLoan(loanA)

        val closedPayload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.RECORD_CLOSED,
            entry = approvedEntry2A,
            title = "Record Closed",
            body = "Payment return completed. Status is now Closed.",
            inviteId = "inv_closed_1"
        )
        LoanInviteService.applyInboxItem(context, daoB, personB, closedPayload, postSystemNotification = false)
        loanB = daoB.getLoanByCloudId(loanA.cloudId)!!
        assertEquals(LoanApprovalStatus.SETTLED, loanB.status)
        assertEquals(0.0, loanB.outstandingAmount, 0.01)
        assertEquals(2, daoB.listLedgerEntries(loanB.id).size)

        // 5. Mutual Deletion on Closed record: Person A requests -> Person B confirms -> deleted on BOTH devices!
        val reqDelCheck = rules.validateRequestClosedDelete(loanA, personAPhone, personA.userId)
        assertTrue(reqDelCheck is ValidationResult.Valid)

        loanA = loanA.copy(deletePending = true, deleteRequestedByPhone = personAPhone)
        daoA.updateLoan(loanA)
        val reqDeletePayload = LoanInviteService.buildInvitePayload(
            loan = loanA,
            sender = personA,
            senderName = "Person A",
            action = LoanInviteService.Action.REQUEST_DELETE,
            entry = null,
            title = "Confirm Closed Record Deletion",
            body = "Person A requested to delete the closed ₹10,000 record.",
            inviteId = "inv_req_del"
        )
        LoanInviteService.applyInboxItem(context, daoB, personB, reqDeletePayload, postSystemNotification = false)
        loanB = daoB.getLoanByCloudId(loanA.cloudId)!!
        assertTrue(loanB.deletePending)
        assertEquals(personAPhone, loanB.deleteRequestedByPhone)

        // Person B is permitted to confirm deletion
        val confirmDelCheck = rules.validateConfirmClosedDelete(loanB, personBPhone, personB.userId)
        assertTrue(confirmDelCheck is ValidationResult.Valid)

        val confirmDeletePayload = LoanInviteService.buildInvitePayload(
            loan = loanB,
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.CONFIRM_DELETE,
            entry = null,
            title = "Closed Record Deleted",
            body = "Person B confirmed mutual deletion.",
            inviteId = "inv_confirm_del"
        )
        daoB.deleteLedgerEntriesByLoanId(loanB.id)
        daoB.deleteLoanById(loanB.id)

        // Delivery to Person A deletes loan & child entries on Person A's device too!
        LoanInviteService.applyInboxItem(context, daoA, personA, confirmDeletePayload, postSystemNotification = false)
        assertNull("Closed loan must be deleted on Person A after mutual confirmation", daoA.getLoanByCloudId(loanA.cloudId))
        assertNull("Closed loan must be deleted on Person B after mutual confirmation", daoB.getLoanByCloudId(loanA.cloudId))
    }

    @Test
    fun positive_closedMutualDeleteDeclined_keepsRecordClosed() = runBlocking {
        val loanAId = daoA.insertLoan(
            samplePendingLoanOnA(cloudId = "loan_closed_keep").copy(
                id = 0L,
                status = LoanApprovalStatus.SETTLED,
                outstandingAmount = 0.0,
                deletePending = true,
                deleteRequestedByPhone = personAPhone
            )
        )
        val loanA = daoA.getLoanById(loanAId)!!
        val declineDelPayload = LoanInviteService.buildInvitePayload(
            loan = loanA.copy(deletePending = false, deleteRequestedByPhone = ""),
            sender = personB,
            senderName = "Person B",
            action = LoanInviteService.Action.DECLINE_DELETE,
            entry = null,
            title = "Deletion Request Declined",
            body = "Person B declined to delete the closed record.",
            inviteId = "inv_decline_del"
        )
        LoanInviteService.applyInboxItem(context, daoA, personA, declineDelPayload, postSystemNotification = false)
        val after = daoA.getLoanByCloudId("loan_closed_keep")
        assertNotNull(after)
        assertEquals(LoanApprovalStatus.SETTLED, after!!.status)
        assertFalse(after.deletePending)
        assertEquals("", after.deleteRequestedByPhone)
    }

    // ==================== NEGATIVE SCENARIOS ====================

    @Test
    fun negative_createLoan_blocksOwnPhoneAndZeroAmount() {
        val selfLoan = rules.validateCreateLoan(personAPhone, personAPhone, 10_000.0)
        assertTrue("Cannot create loan with own phone number", selfLoan is ValidationResult.Denied)

        val zeroLoan = rules.validateCreateLoan(personAPhone, personBPhone, 0.0)
        assertTrue("Zero amount must be denied", zeroLoan is ValidationResult.Denied)

        val negLoan = rules.validateCreateLoan(personAPhone, personBPhone, -500.0)
        assertTrue("Negative amount must be denied", negLoan is ValidationResult.Denied)
    }

    @Test
    fun negative_personACannotApproveOrDeclineOwnPendingRecord() {
        val loanA = samplePendingLoanOnA()

        val selfApprove = rules.validateApprovalPermission(
            creatorPhone = loanA.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loanA),
            userPhone = personAPhone,
            creatorUserId = loanA.userId,
            activeUserId = personA.userId,
            currentStatus = loanA.status
        )
        assertTrue("Person A MUST NOT be allowed to approve own record", selfApprove is ValidationResult.Denied)

        val selfDecline = rules.validateRejectPermission(
            creatorPhone = loanA.creatorPhone,
            counterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loanA),
            userPhone = personAPhone,
            creatorUserId = loanA.userId,
            activeUserId = personA.userId,
            currentStatus = loanA.status
        )
        assertTrue("Person A MUST NOT be allowed to decline own record", selfDecline is ValidationResult.Denied)
    }

    @Test
    fun negative_strangerCannotApproveDeclineDeleteOrAddPayment() {
        val loan = samplePendingLoanOnA()
        assertTrue(
            rules.validateApprovalPermission(loan.creatorPhone, loan.counterpartyContact, strangerPhone, loan.userId, "uid_stranger", loan.status)
                is ValidationResult.Denied
        )
        assertTrue(
            rules.validateRejectPermission(loan.creatorPhone, loan.counterpartyContact, strangerPhone, loan.userId, "uid_stranger", loan.status)
                is ValidationResult.Denied
        )
        assertTrue(
            rules.validateDeletePermission(loan.creatorPhone, strangerPhone, loan.userId, "uid_stranger", LoanApprovalStatus.REJECTED, loan.counterpartyContact)
                is ValidationResult.Denied
        )
        assertTrue(
            rules.validatePartialPaymentProposal(loan.copy(status = LoanApprovalStatus.MUTUAL_APPROVED), emptyList(), LoanLedgerKind.CLEARING, 1000.0, strangerPhone, "uid_stranger")
                is ValidationResult.Denied
        )
    }

    @Test
    fun negative_personBCannotDeletePendingRecord_andNeitherCanUnilaterallyDeleteActiveOrClosed() {
        val pendingLoan = samplePendingLoanOnA()
        // Person B cannot delete pending (must decline instead)
        val bDeletePending = rules.validateDeletePermission(
            creatorPhone = pendingLoan.creatorPhone,
            counterpartyPhone = pendingLoan.counterpartyContact,
            userPhone = personBPhone,
            creatorUserId = pendingLoan.userId,
            activeUserId = personB.userId,
            currentStatus = LoanApprovalStatus.PENDING_APPROVAL
        )
        assertTrue("Person B cannot delete a Pending record", bDeletePending is ValidationResult.Denied)

        // Neither can delete an active Mutually Agreed record
        val aDeleteAgreed = rules.validateDeletePermission(
            creatorPhone = pendingLoan.creatorPhone,
            counterpartyPhone = pendingLoan.counterpartyContact,
            userPhone = personAPhone,
            creatorUserId = pendingLoan.userId,
            activeUserId = personA.userId,
            currentStatus = LoanApprovalStatus.MUTUAL_APPROVED
        )
        val bDeleteAgreed = rules.validateDeletePermission(
            creatorPhone = pendingLoan.creatorPhone,
            counterpartyPhone = pendingLoan.counterpartyContact,
            userPhone = personBPhone,
            creatorUserId = pendingLoan.userId,
            activeUserId = personB.userId,
            currentStatus = LoanApprovalStatus.MUTUAL_APPROVED
        )
        assertTrue("Person A cannot delete active Mutually Agreed record", aDeleteAgreed is ValidationResult.Denied)
        assertTrue("Person B cannot delete active Mutually Agreed record", bDeleteAgreed is ValidationResult.Denied)

        // Neither can unilaterally direct-delete a Closed (SETTLED) record
        val aDirectDeleteClosed = rules.validateDeletePermission(
            creatorPhone = pendingLoan.creatorPhone,
            counterpartyPhone = pendingLoan.counterpartyContact,
            userPhone = personAPhone,
            creatorUserId = pendingLoan.userId,
            activeUserId = personA.userId,
            currentStatus = LoanApprovalStatus.SETTLED
        )
        assertTrue("Closed record MUST NOT allow unilateral direct delete", aDirectDeleteClosed is ValidationResult.Denied)
    }

    @Test
    fun negative_mutualDeleteRequesterCannotSelfConfirmDeletion() {
        val closedWithRequest = samplePendingLoanOnA().copy(
            status = LoanApprovalStatus.SETTLED,
            outstandingAmount = 0.0,
            deletePending = true,
            deleteRequestedByPhone = personAPhone
        )

        val selfConfirm = rules.validateConfirmClosedDelete(closedWithRequest, personAPhone, personA.userId)
        assertTrue("Requester MUST NOT be allowed to self-confirm mutual deletion", selfConfirm is ValidationResult.Denied)

        val duplicateReq = rules.validateRequestClosedDelete(closedWithRequest, personBPhone, personB.userId)
        assertTrue("Duplicate delete request while already pending must be denied", duplicateReq is ValidationResult.Denied)
    }

    @Test
    fun negative_partialPayments_blocksNonAgreed_overpayment_andSelfApproval() {
        val pendingLoan = samplePendingLoanOnA()
        val declinedLoan = pendingLoan.copy(status = LoanApprovalStatus.REJECTED)
        val closedLoan = pendingLoan.copy(status = LoanApprovalStatus.SETTLED, outstandingAmount = 0.0)
        val agreedLoan = pendingLoan.copy(status = LoanApprovalStatus.MUTUAL_APPROVED, counterpartyApproved = true)

        assertTrue(rules.validatePartialPaymentProposal(pendingLoan, emptyList(), LoanLedgerKind.CLEARING, 1000.0, personAPhone, personA.userId) is ValidationResult.Denied)
        assertTrue(rules.validatePartialPaymentProposal(declinedLoan, emptyList(), LoanLedgerKind.CLEARING, 1000.0, personAPhone, personA.userId) is ValidationResult.Denied)
        assertTrue(rules.validatePartialPaymentProposal(closedLoan, emptyList(), LoanLedgerKind.CLEARING, 1000.0, personAPhone, personA.userId) is ValidationResult.Denied)

        // Overpayment (> ₹10,000) blocked
        assertTrue(rules.validatePartialPaymentProposal(agreedLoan, emptyList(), LoanLedgerKind.CLEARING, 12_000.0, personBPhone, personB.userId) is ValidationResult.Denied)

        // Reserved pending clearing (₹4,000 pending -> proposing ₹7,000 more exceeds ₹6,000 remaining!)
        val pendingEntry = LoanLedgerEntry(
            id = 5L,
            loanId = agreedLoan.id,
            userId = personB.userId,
            proposerPhone = personBPhone,
            proposerIsCreator = false,
            kind = LoanLedgerKind.CLEARING,
            amount = 4_000.0,
            status = LoanApprovalStatus.PENDING_APPROVAL
        )
        assertTrue(
            rules.validatePartialPaymentProposal(agreedLoan, listOf(pendingEntry), LoanLedgerKind.CLEARING, 7_000.0, personBPhone, personB.userId)
                is ValidationResult.Denied
        )

        // Proposer (Person B) CANNOT self-approve their own partial payment!
        val selfApprovePayment = rules.validatePartialPaymentDecision(pendingEntry, agreedLoan, personBPhone, personB.userId)
        assertTrue("Proposer MUST NOT self-approve partial payment", selfApprovePayment is ValidationResult.Denied)

        // Creator proposing a partial payment ALSO cannot self-approve!
        val creatorEntry = pendingEntry.copy(proposerPhone = personAPhone, proposerIsCreator = true)
        val creatorSelfApprove = rules.validatePartialPaymentDecision(creatorEntry, agreedLoan, personAPhone, personA.userId)
        assertTrue("Creator proposing partial payment MUST NOT self-approve", creatorSelfApprove is ValidationResult.Denied)
    }
}
