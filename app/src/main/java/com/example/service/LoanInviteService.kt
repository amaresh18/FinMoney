package com.example.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.MainActivity
import com.example.cloud.CloudSyncPreferences
import com.example.cloud.CloudUserContext
import com.example.cloud.CloudUserContextResolver
import com.example.cloud.LocalFirstCloudSync
import com.example.cloud.UserCloudDataRepository
import com.example.data.local.AppDatabase
import com.example.data.local.FinMoneyDao
import com.example.data.model.AppNotification
import com.example.data.model.LoanApprovalStatus
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanLedgerKind
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType
import com.example.domain.usecase.LoanLedgerMath
import com.example.domain.usecase.LoanPartyAuth
import com.example.identity.UserIdentityRegistry
import com.example.util.PhoneNotificationHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Bidirectional notification and sync engine for the Lent & Borrow (Khaata) module.
 *
 * Key invariants enforced here:
 *  1. STRICT OPPOSITE-PARTY DELIVERY: An action performed by Party X is delivered ONLY to Party Y's
 *     phone inbox (`loan_inbox_by_phone/{partyYPhone}/items`). Party X NEVER receives an Android push
 *     or unread in-app notification for their own action.
 *  2. REGISTERED VS UNREGISTERED:
 *     - When Person A creates a record for a REGISTERED Person B -> delivers to Person B's in-app inbox.
 *     - When Person B is NOT registered -> writes inbox (for when they sign up) AND opens WhatsApp/SMS/Share
 *       chooser with all details + Play Store install link.
 *  3. MIRRORED PERSPECTIVE:
 *     - On Person A's device: `type = LENT`, `personName = Person B`, `creatorPhone = A`, `counterpartyContact = B`.
 *     - On Person B's device: `type = BORROWED`, `personName = Person A`, `creatorPhone = A`, `counterpartyContact = B`.
 *  4. DECLINED RECORDS STAY VISIBLE:
 *     - `RECORD_DECLINED` updates status to `REJECTED` (Declined) and notifies ONLY Person A — it does NOT delete the record!
 *  5. CHILD PARTIAL PAYMENTS & AUTO-CLOSE:
 *     - Upserts matching child `LoanLedgerEntry` (updating status from Pending -> Approved/Declined),
 *       preserves `proposerPhone` and `proposerIsCreator`, and syncs parent `outstandingAmount` / `SETTLED` (Closed).
 *  6. MUTUAL DELETION FOR CLOSED RECORDS:
 *     - `REQUEST_DELETE` notifies opposite party; `CONFIRM_DELETE` removes the record on both devices and notifies requester;
 *       `DECLINE_DELETE` cancels deletion request and keeps the record Closed.
 */
object LoanInviteService {
    const val ACTION_OPEN_LOAN = "com.example.finmoney.ACTION_OPEN_LOAN"
    const val EXTRA_LOAN_CLOUD_ID = "extra_loan_cloud_id"
    const val EXTRA_LOAN_ID = "extra_loan_id"
    const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.aistudio.finmoney.vqpz"
    const val DEEP_LINK_HOST = "loan"

    private val registry = UserIdentityRegistry()
    private val cloud = UserCloudDataRepository()

    enum class Action {
        APPROVE_RECORD,     // Person A -> Person B: new record pending approval
        RECORD_APPROVED,    // Person B -> Person A: approved -> status Mutually Agreed
        RECORD_DECLINED,    // Person B -> Person A: declined -> status Declined (end of cycle)
        APPROVE_CHANGE,     // Proposer -> Opposite: amendment proposal
        CHANGE_APPROVED,    // Opposite -> Proposer: amendment approved
        CHANGE_DECLINED,    // Opposite -> Proposer: amendment declined
        APPROVE_PAYMENT,    // Proposer -> Opposite: partial payment child record needs confirmation
        PAYMENT_APPROVED,   // Opposite -> Proposer: partial payment confirmed, balance updated
        PAYMENT_DECLINED,   // Opposite -> Proposer: partial payment declined
        CONFIRM_SETTLE,     // Requester -> Opposite: close / settlement confirmation request
        RECORD_CLOSED,      // Opposite -> Party: payment return completed -> status Closed
        REQUEST_DELETE,     // Requester -> Opposite: request mutual deletion of Closed record
        CONFIRM_DELETE,     // Opposite -> Requester: mutual deletion confirmed -> delete on both sides
        DECLINE_DELETE,     // Opposite -> Requester: mutual deletion declined -> keep Closed
        RECORD_DELETED      // Creator -> Counterparty: creator deleted Pending record before approval
    }

    data class DispatchResult(
        val recipientPhone: String,
        val recipientRegistered: Boolean,
        val sentToInbox: Boolean,
        val openedExternalShare: Boolean,
        val feedbackMessage: String
    )

    suspend fun dispatch(
        context: Context,
        loan: LoanTransaction,
        action: Action = Action.APPROVE_RECORD,
        entry: LoanLedgerEntry? = null,
        messageOverride: String? = null,
        allowExternalShareIfUnregistered: Boolean = (action == Action.APPROVE_RECORD)
    ): String = dispatchDetailed(
        context = context,
        loan = loan,
        action = action,
        entry = entry,
        messageOverride = messageOverride,
        allowExternalShareIfUnregistered = allowExternalShareIfUnregistered
    ).feedbackMessage

    suspend fun dispatchDetailed(
        context: Context,
        loan: LoanTransaction,
        action: Action = Action.APPROVE_RECORD,
        entry: LoanLedgerEntry? = null,
        messageOverride: String? = null,
        allowExternalShareIfUnregistered: Boolean = (action == Action.APPROVE_RECORD)
    ): DispatchResult {
        val app = context.applicationContext
        val dao = AppDatabase.getDatabase(app).finMoneyDao()
        val sender = CloudUserContextResolver.resolve(dao)
        val senderProfile = dao.getUserProfileDirect()
        val senderDisplayName = senderProfile?.name?.trim()?.takeIf { it.isNotBlank() }
            ?: sender.phone10.takeIf { it.length == 10 }?.let { "+91 $it" }
            ?: "FinMoney user"

        val recipientPhone = LoanPartyAuth.oppositePartyPhone(loan, sender.phone10, sender.userId)
        val cloudId = loan.cloudId.ifBlank { "loan_${loan.id}_${UUID.randomUUID().toString().take(8)}" }
        val ensured = if (loan.cloudId.isBlank()) {
            val copy = loan.copy(cloudId = cloudId)
            dao.updateLoan(copy)
            copy
        } else loan

        // Always sync sender's own cloud copy (unless we just deleted it).
        if (action != Action.RECORD_DELETED && action != Action.CONFIRM_DELETE) {
            LocalFirstCloudSync.queueLoan(app, sender, ensured)
            if (entry != null) {
                LocalFirstCloudSync.queueLedgerEntry(app, sender, entry)
            }
        }

        // Strict guard: NEVER send an inbox notification to the actor's own phone!
        if (recipientPhone.length != 10) {
            if (allowExternalShareIfUnregistered) {
                shareInstallInvite(app, "", buildShareText(ensured, senderDisplayName, registered = false))
                return DispatchResult(
                    recipientPhone = "",
                    recipientRegistered = false,
                    sentToInbox = false,
                    openedExternalShare = true,
                    feedbackMessage = "Shared record details. Add a 10-digit phone number to notify them inside FinMoney."
                )
            }
            return DispatchResult(
                recipientPhone = "",
                recipientRegistered = false,
                sentToInbox = false,
                openedExternalShare = false,
                feedbackMessage = "Updated locally. Add the other party's 10-digit phone number to notify them."
            )
        }

        if (sender.phone10.length == 10 && recipientPhone == sender.phone10) {
            return DispatchResult(
                recipientPhone = recipientPhone,
                recipientRegistered = false,
                sentToInbox = false,
                openedExternalShare = false,
                feedbackMessage = "Cannot send a notification to your own phone number."
            )
        }

        val title = actionTitle(action)
        val body = messageOverride ?: defaultActionBody(action, ensured, entry, senderDisplayName)
        val inviteId = "inv_${cloudId}_${action.name}_${entry?.id ?: 0}_${System.currentTimeMillis()}"
        val payload = buildInvitePayload(
            loan = ensured,
            sender = sender,
            senderName = senderDisplayName,
            action = action,
            entry = entry,
            title = title,
            body = body,
            inviteId = inviteId
        )

        val registeredEntry = try {
            registry.lookupPhone(recipientPhone)
        } catch (_: Exception) {
            null
        }
        val registeredUid = registeredEntry?.uid?.takeIf { it.isNotBlank() }
        val isRegisteredOtherUser = registeredUid != null && registeredUid != sender.userId

        // Always write to recipient's phone inbox (delivered immediately if registered, or upon first login if they register later).
        val inboxResult = cloud.writePhoneInbox(recipientPhone, inviteId, payload)
        if (inboxResult.isFailure && action != Action.RECORD_DELETED && action != Action.CONFIRM_DELETE) {
            LocalFirstCloudSync.queueLoan(app, sender, ensured)
        }

        val otherLabel = ensured.personName.ifBlank { "+91 $recipientPhone" }
        if (isRegisteredOtherUser) {
            return DispatchResult(
                recipientPhone = recipientPhone,
                recipientRegistered = true,
                sentToInbox = inboxResult.isSuccess,
                openedExternalShare = false,
                feedbackMessage = successFeedbackForRegistered(action, otherLabel)
            )
        }

        if (allowExternalShareIfUnregistered) {
            shareInstallInvite(app, recipientPhone, buildShareText(ensured, senderDisplayName, registered = false))
            return DispatchResult(
                recipientPhone = recipientPhone,
                recipientRegistered = false,
                sentToInbox = inboxResult.isSuccess,
                openedExternalShare = true,
                feedbackMessage = "$otherLabel is not registered on FinMoney yet. Share the details & app install link via WhatsApp or SMS."
            )
        }

        return DispatchResult(
            recipientPhone = recipientPhone,
            recipientRegistered = false,
            sentToInbox = inboxResult.isSuccess,
            openedExternalShare = false,
            feedbackMessage = "Saved & queued update for $otherLabel."
        )
    }

    /**
     * Explicit share action (WhatsApp / SMS / Share Sheet) with full record details + FinMoney install link.
     * Can be triggered anytime by Person A on a Pending for Approval record.
     */
    fun shareLoanViaExternalApp(context: Context, loan: LoanTransaction, senderName: String = "") {
        val phone = LoanPartyAuth.phone10(loan.counterpartyContact.ifBlank { loan.personContact })
        val text = buildShareText(loan, senderName.ifBlank { "Your contact" }, registered = false)
        shareInstallInvite(context.applicationContext, phone, text)
    }

    suspend fun pullInbox(context: Context) {
        val app = context.applicationContext
        val dao = AppDatabase.getDatabase(app).finMoneyDao()
        val me = CloudUserContextResolver.resolve(dao)
        val phone = me.phone10
        if (phone.length != 10) return

        val items = cloud.listPhoneInbox(phone)
            .sortedBy { (it["updatedAt"] as? Number)?.toLong() ?: 0L }

        for (item in items) {
            val shouldDeleteInboxItem = applyInboxItem(app, dao, me, item, postSystemNotification = true)
            val inviteId = item["inviteId"]?.toString().orEmpty()
            if (shouldDeleteInboxItem && inviteId.isNotBlank()) {
                cloud.deletePhoneInboxItem(phone, inviteId)
            }
        }
    }

    /**
     * Pure/testable inbox processor that applies a single inbox event to [dao] on the recipient's device.
     * Returns true when the inbox item has been cleanly consumed and should be removed from Firestore.
     */
    suspend fun applyInboxItem(
        context: Context,
        dao: FinMoneyDao,
        me: CloudUserContext,
        item: Map<String, Any?>,
        postSystemNotification: Boolean = false
    ): Boolean {
        val inviteId = item["inviteId"]?.toString().orEmpty()
        val senderPhone = LoanPartyAuth.phone10(item["senderPhone"]?.toString().orEmpty())
        val senderUid = item["senderUid"]?.toString().orEmpty()

        // Belt-and-suspenders guard: NEVER apply or notify the sender themselves!
        if (senderPhone.length == 10 && me.phone10.length == 10 && senderPhone == me.phone10) {
            return true
        }
        if (senderUid.isNotBlank() && me.userId.isNotBlank() && senderUid == me.userId && senderPhone.isBlank()) {
            return true
        }

        val actionName = item["action"]?.toString()?.uppercase().orEmpty()
        val action = try {
            Action.valueOf(actionName)
        } catch (_: Exception) {
            if (item["isDeleted"] == true || item["actionType"] == "DELETE" || item["status"] == "DELETED") {
                Action.RECORD_DELETED
            } else {
                Action.APPROVE_RECORD
            }
        }

        val loanCloudId = item["loanCloudId"]?.toString().orEmpty()
        val localLoanId = (item["localLoanId"] as? Number)?.toLong() ?: 0L
        val entryAmount = (item["entryAmount"] as? Number)?.toDouble() ?: 0.0
        val entryCreatedAt = (item["entryCreatedAt"] as? Number)?.toLong() ?: 0L

        // 1. Handle explicit record deletion tombstones (`RECORD_DELETED` or `CONFIRM_DELETE`).
        // IMPORTANT: `RECORD_DECLINED` (status == REJECTED) is NOT a deletion!
        val isHardDelete = action == Action.RECORD_DELETED ||
            action == Action.CONFIRM_DELETE ||
            item["isDeleted"] == true ||
            item["actionType"] == "DELETE" ||
            item["status"] == "DELETED"

        if (isHardDelete) {
            val existing = if (loanCloudId.isNotBlank()) dao.getLoanByCloudId(loanCloudId) else null
            if (entryAmount > 0.0 && item["entryKind"] != null && existing != null && action == Action.RECORD_DELETED) {
                // Single ledger entry withdrawal/deletion
                dao.deleteLedgerEntryByDetails(existing.id, entryAmount, entryCreatedAt)
                if (inviteId.isNotBlank()) {
                    dao.deleteNotificationByRelated(existing.id, 0L)
                }
                return true
            }
            val removedId = existing?.id ?: localLoanId
            if (loanCloudId.isNotBlank()) {
                CloudSyncPreferences.markLoanDeleted(context, me.userId, loanCloudId)
                dao.deleteLoanByCloudId(loanCloudId)
            }
            if (existing != null) {
                dao.deleteLedgerEntriesByLoanId(existing.id)
                dao.deleteLoanById(existing.id)
                dao.deleteNotificationByRelated(existing.id, 0L)
            }
            if (action == Action.CONFIRM_DELETE && inviteId.isNotBlank() && dao.getNotificationByCloudId(inviteId) == null) {
                val notifTitle = item["title"]?.toString()?.ifBlank { "Closed record deleted" } ?: "Closed record deleted"
                val notifBody = item["body"]?.toString()?.ifBlank { "Both parties confirmed deletion of the closed record." }
                    ?: "Both parties confirmed deletion of the closed record."
                dao.insertNotification(
                    AppNotification(
                        userId = me.userId,
                        cloudId = inviteId,
                        title = notifTitle,
                        message = notifBody,
                        type = "LOAN_ACTION",
                        actionType = action.name,
                        relatedLoanId = removedId.takeIf { it > 0L },
                        referenceId = 0L,
                        isRead = false
                    )
                )
                if (postSystemNotification) {
                    postLocalActionNotification(context, removedId, loanCloudId, notifTitle, notifBody, inviteId)
                }
            }
            return true
        }

        // 2. Skip if this loan was already explicitly deleted by this user earlier.
        val isLoanDeletedInPrefs = (loanCloudId.isNotBlank() && CloudSyncPreferences.isLoanDeleted(context, me.userId, loanCloudId))
        if (isLoanDeletedInPrefs && action != Action.APPROVE_RECORD) {
            return true
        }

        // 3. Reconstruct loan from the viewer's perspective (Creator vs Counterparty).
        val incomingLoan = loanFromPayload(item, me) ?: return true
        val existing = if (incomingLoan.cloudId.isNotBlank()) dao.getLoanByCloudId(incomingLoan.cloudId) else null

        var localLoan = if (existing == null) {
            val insertedId = dao.insertLoan(incomingLoan.copy(id = 0L, userId = me.userId))
            incomingLoan.copy(id = insertedId, userId = me.userId)
        } else {
            val merged = existing.copy(
                creatorPhone = incomingLoan.creatorPhone.ifBlank { existing.creatorPhone },
                counterpartyContact = incomingLoan.counterpartyContact.ifBlank { existing.counterpartyContact },
                counterpartyName = incomingLoan.counterpartyName.ifBlank { existing.counterpartyName },
                personName = existing.personName.ifBlank { incomingLoan.personName },
                personContact = existing.personContact.ifBlank { incomingLoan.personContact },
                status = incomingLoan.status,
                totalAmount = incomingLoan.totalAmount.takeIf { it > 0.0 } ?: existing.totalAmount,
                principalAmount = incomingLoan.principalAmount.takeIf { it > 0.0 } ?: existing.principalAmount,
                outstandingAmount = incomingLoan.outstandingAmount,
                paidAmount = incomingLoan.paidAmount,
                settledAmount = incomingLoan.settledAmount,
                notes = incomingLoan.notes.ifBlank { existing.notes },
                amendmentPending = incomingLoan.amendmentPending,
                proposedAmount = incomingLoan.proposedAmount,
                proposedNotes = incomingLoan.proposedNotes,
                counterpartyApproved = incomingLoan.counterpartyApproved,
                agreementText = incomingLoan.agreementText.ifBlank { existing.agreementText },
                deletePending = incomingLoan.deletePending,
                deleteRequestedByPhone = incomingLoan.deleteRequestedByPhone,
                actionRequestedByPhone = incomingLoan.actionRequestedByPhone,
                updatedAt = maxOf(existing.updatedAt, incomingLoan.updatedAt)
            )
            dao.updateLoan(merged)
            merged
        }

        // 4. Upsert child ledger entry (if present) and recompute parent balance + auto-close if needed.
        var savedEntryId = 0L
        val incomingEntry = entryFromPayload(item, localLoan.id, me.userId)
        if (incomingEntry != null) {
            val existingEntries = dao.listLedgerEntries(localLoan.id)
            val matched = existingEntries.firstOrNull {
                it.kind == incomingEntry.kind &&
                    kotlin.math.abs(it.amount - incomingEntry.amount) < 0.01 &&
                    kotlin.math.abs(it.createdAt - incomingEntry.createdAt) < 5_000
            }
            savedEntryId = if (matched != null) {
                val updatedEntry = matched.copy(
                    status = incomingEntry.status,
                    notes = incomingEntry.notes.ifBlank { matched.notes },
                    proposerPhone = incomingEntry.proposerPhone.ifBlank { matched.proposerPhone },
                    proposerIsCreator = incomingEntry.proposerIsCreator,
                    agreementText = incomingEntry.agreementText.ifBlank { matched.agreementText },
                    updatedAt = maxOf(matched.updatedAt, incomingEntry.updatedAt)
                )
                dao.updateLedgerEntry(updatedEntry)
                matched.id
            } else {
                dao.insertLedgerEntry(incomingEntry)
            }

            // Recompute parent totals whenever an approved payment arrives.
            if (incomingEntry.status == LoanApprovalStatus.MUTUAL_APPROVED ||
                action == Action.PAYMENT_APPROVED ||
                action == Action.RECORD_CLOSED
            ) {
                val allEntries = dao.listLedgerEntries(localLoan.id)
                val newOutstanding = LoanLedgerMath.outstanding(localLoan.totalAmount, allEntries).coerceAtLeast(0.0)
                val newCleared = LoanLedgerMath.cleared(allEntries)
                val shouldClose = newOutstanding <= 0.01 || action == Action.RECORD_CLOSED || localLoan.status == LoanApprovalStatus.SETTLED
                val recomputed = localLoan.copy(
                    outstandingAmount = if (shouldClose) 0.0 else newOutstanding,
                    paidAmount = newCleared,
                    settledAmount = if (shouldClose) newCleared.coerceAtLeast(localLoan.totalAmount) else localLoan.settledAmount,
                    status = if (shouldClose) LoanApprovalStatus.SETTLED else localLoan.status,
                    updatedAt = maxOf(localLoan.updatedAt, System.currentTimeMillis())
                )
                dao.updateLoan(recomputed)
                localLoan = recomputed
            }
        }

        // 5. Queue updated loan into the receiver's own cloud ledger so reinstalling restores it cleanly.
        if (me.canSyncToCloud) {
            LocalFirstCloudSync.queueLoan(context, me, localLoan)
        }

        // 6. Insert in-app notification + post Android system notification ONLY ON THE RECEIVER'S DEVICE.
        if (inviteId.isNotBlank() && dao.getNotificationByCloudId(inviteId) == null) {
            val notifTitle = item["title"]?.toString()?.ifBlank { actionTitle(action) } ?: actionTitle(action)
            val notifBody = item["body"]?.toString()?.ifBlank { "Open this record to review." } ?: "Open this record to review."
            dao.insertNotification(
                AppNotification(
                    userId = me.userId,
                    cloudId = inviteId,
                    title = notifTitle,
                    message = notifBody,
                    type = "LOAN_ACTION",
                    actionType = action.name,
                    relatedLoanId = localLoan.id,
                    referenceId = savedEntryId,
                    isRead = false
                )
            )
            if (postSystemNotification) {
                postLocalActionNotification(context, localLoan.id, localLoan.cloudId, notifTitle, notifBody, inviteId)
            }
        }
        return true
    }

    suspend fun deleteLedgerEntryInboxInvites(
        context: Context,
        loan: LoanTransaction,
        entry: LoanLedgerEntry,
        phones: List<String>
    ) {
        val cloudId = loan.cloudId
        for (rawPhone in phones) {
            val phone = LoanPartyAuth.phone10(rawPhone)
            if (phone.length != 10) continue
            try {
                val items = cloud.listPhoneInbox(phone)
                for (item in items) {
                    val inviteId = item["inviteId"]?.toString().orEmpty()
                    val itemLoanCloudId = item["loanCloudId"]?.toString().orEmpty()
                    val entryAmount = (item["entryAmount"] as? Number)?.toDouble() ?: 0.0
                    val entryCreatedAt = (item["entryCreatedAt"] as? Number)?.toLong() ?: 0L

                    val matchesLoan = (cloudId.isNotBlank() && itemLoanCloudId == cloudId) ||
                        (item["localLoanId"] == loan.id)
                    val matchesEntry = (entry.id > 0 && inviteId.contains("_${entry.id}_")) ||
                        (matchesLoan && kotlin.math.abs(entryAmount - entry.amount) < 0.01 &&
                            (entryCreatedAt == 0L || kotlin.math.abs(entryCreatedAt - entry.createdAt) < 5_000))

                    if (matchesEntry && inviteId.isNotBlank()) {
                        cloud.deletePhoneInboxItem(phone, inviteId)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("LoanInviteService", "Failed to clean up inbox invite for ***${phone.takeLast(4)}: ${e.message}")
            }
        }
    }

    fun loanOpenIntent(context: Context, loanCloudId: String, loanId: Long): Intent {
        return Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_LOAN
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_LOAN_CLOUD_ID, loanCloudId)
            putExtra(EXTRA_LOAN_ID, loanId)
            data = Uri.parse("finmoney://$DEEP_LINK_HOST/${loanCloudId.ifBlank { loanId }}")
        }
    }

    private fun postLocalActionNotification(
        context: Context,
        loanId: Long,
        loanCloudId: String,
        title: String,
        body: String,
        inviteId: String
    ) {
        val notifId = PhoneNotificationHelper.getNotificationId(loanId, loanCloudId, inviteId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            loanOpenIntent(context, loanCloudId, loanId),
            flags
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val channelId = "finmoney_reminders"
        val notification = androidx.core.app.NotificationCompat.Builder(context, channelId)
            .setSmallIcon(com.example.R.drawable.ic_stat_finmoney)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            manager.notify(notifId, notification)
        } catch (_: Exception) {
        }
    }

    private fun shareInstallInvite(context: Context, phone: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val extras = mutableListOf<Intent>()
        if (phone.length >= 8) {
            extras += Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
                putExtra("sms_body", text)
            }
            extras += Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/91$phone?text=${Uri.encode(text)}"))
        }
        val chooser = Intent.createChooser(send, "Share FinMoney record via WhatsApp / SMS")
        if (extras.isNotEmpty()) {
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        }
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: Exception) {
        }
    }

    fun buildShareText(loan: LoanTransaction, senderName: String, registered: Boolean): String {
        val recipientName = loan.personName.ifBlank { "there" }
        val amount = "₹${"%,.0f".format(loan.totalAmount)}"
        val direction = if (loan.type == LoanType.LENT || loan.type == LoanType.GIVEN) "lent to you" else "borrowed from you"
        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(loan.startDateTimestamp))
        val dueStr = loan.dueDateTimestamp?.let {
            "\nReturn Date: ${SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(it))}"
        }.orEmpty()
        val interestStr = if (loan.interestRatePercent > 0.0) "\nInterest: ${loan.interestRatePercent}%" else ""
        val purpose = loan.notes.ifBlank { "Personal record" }
        return buildString {
            append("Hi $recipientName,\n\n")
            append("$senderName created a FinMoney record: $amount $direction on $dateStr.")
            append("\nAmount: $amount")
            append("\nPurpose: $purpose")
            append(interestStr)
            append(dueStr)
            if (loan.creatorPhone.isNotBlank()) {
                append("\nFrom: +91 ${LoanPartyAuth.phone10(loan.creatorPhone)}")
            }
            append("\nStatus: Pending for Approval")
            if (!registered) {
                append("\n\nInstall FinMoney to review, approve, or decline this record in-app:\n$PLAY_STORE_URL")
            } else {
                append("\n\nOpen FinMoney → Notifications to approve or decline this record.")
            }
        }
    }

    fun actionTitle(action: Action): String = when (action) {
        Action.APPROVE_RECORD -> "Pending Approval Request"
        Action.RECORD_APPROVED -> "Record Approved"
        Action.RECORD_DECLINED -> "Record Declined"
        Action.APPROVE_CHANGE -> "Approve Record Change"
        Action.CHANGE_APPROVED -> "Record Change Approved"
        Action.CHANGE_DECLINED -> "Record Change Declined"
        Action.APPROVE_PAYMENT -> "Confirm Partial Payment"
        Action.PAYMENT_APPROVED -> "Partial Payment Approved"
        Action.PAYMENT_DECLINED -> "Partial Payment Declined"
        Action.CONFIRM_SETTLE -> "Confirm Record Closure"
        Action.RECORD_CLOSED -> "Record Closed"
        Action.REQUEST_DELETE -> "Confirm Closed Record Deletion"
        Action.CONFIRM_DELETE -> "Closed Record Deleted"
        Action.DECLINE_DELETE -> "Deletion Request Declined"
        Action.RECORD_DELETED -> "Pending Record Removed"
    }

    private fun defaultActionBody(
        action: Action,
        loan: LoanTransaction,
        entry: LoanLedgerEntry?,
        senderName: String
    ): String {
        val totalFmt = "₹${"%,.0f".format(loan.totalAmount)}"
        val entryFmt = entry?.let { "₹${"%,.0f".format(it.amount)}" }.orEmpty()
        return when (action) {
            Action.APPROVE_RECORD -> {
                val dir = if (loan.type == LoanType.LENT || loan.type == LoanType.GIVEN) "lent you" else "borrowed from you"
                "$senderName $dir $totalFmt. Open FinMoney to approve or decline."
            }
            Action.RECORD_APPROVED -> "$senderName has approved the $totalFmt record. Status is now Mutually Agreed."
            Action.RECORD_DECLINED -> "$senderName has declined the $totalFmt record."
            Action.APPROVE_CHANGE -> "$senderName proposed changing the $totalFmt record to ₹${"%,.0f".format(loan.proposedAmount)}."
            Action.CHANGE_APPROVED -> "$senderName approved your proposed change on the $totalFmt record."
            Action.CHANGE_DECLINED -> "$senderName declined your proposed change on the $totalFmt record."
            Action.APPROVE_PAYMENT -> {
                val kindLabel = if (entry?.kind == LoanLedgerKind.ADDITIONAL) "additional amount" else "partial payment"
                "$senderName recorded a $kindLabel of $entryFmt on the $totalFmt record. Tap to approve or decline."
            }
            Action.PAYMENT_APPROVED -> {
                val remFmt = "₹${"%,.0f".format(loan.outstandingAmount.coerceAtLeast(0.0))}"
                "$senderName approved the $entryFmt partial payment. Remaining pending amount: $remFmt."
            }
            Action.PAYMENT_DECLINED -> "$senderName declined the $entryFmt partial payment entry."
            Action.CONFIRM_SETTLE -> "$senderName requested to mark the $totalFmt record as Closed. Tap to confirm."
            Action.RECORD_CLOSED -> "Payment return completed on the $totalFmt record with $senderName. Status is now Closed."
            Action.REQUEST_DELETE -> "$senderName requested to permanently delete the closed $totalFmt record. Tap to confirm or decline."
            Action.CONFIRM_DELETE -> "$senderName confirmed mutual deletion of the closed $totalFmt record."
            Action.DECLINE_DELETE -> "$senderName declined to delete the closed $totalFmt record. It remains Closed."
            Action.RECORD_DELETED -> "$senderName deleted the pending $totalFmt record."
        }
    }

    private fun successFeedbackForRegistered(action: Action, otherLabel: String): String = when (action) {
        Action.APPROVE_RECORD -> "Sent approval notification to $otherLabel on FinMoney."
        Action.RECORD_APPROVED -> "Record approved! Status is now Mutually Agreed and $otherLabel has been notified."
        Action.RECORD_DECLINED -> "Record declined. $otherLabel has been notified."
        Action.APPROVE_PAYMENT -> "Partial payment recorded. Notification sent to $otherLabel for confirmation."
        Action.PAYMENT_APPROVED -> "Partial payment approved. Balance updated and $otherLabel has been notified."
        Action.PAYMENT_DECLINED -> "Partial payment declined. $otherLabel has been notified."
        Action.RECORD_CLOSED -> "Payment return completed! Record is now Closed and $otherLabel has been notified."
        Action.CONFIRM_SETTLE -> "Closure request sent to $otherLabel for confirmation."
        Action.REQUEST_DELETE -> "Deletion request sent to $otherLabel for mutual confirmation."
        Action.CONFIRM_DELETE -> "Mutual deletion confirmed. Closed record deleted."
        Action.DECLINE_DELETE -> "Deletion request declined. Record stays Closed and $otherLabel has been notified."
        Action.RECORD_DELETED -> "Pending record deleted."
        else -> "Notification sent to $otherLabel on FinMoney."
    }

    fun buildInvitePayload(
        loan: LoanTransaction,
        sender: CloudUserContext,
        senderName: String,
        action: Action,
        entry: LoanLedgerEntry?,
        title: String,
        body: String,
        inviteId: String
    ): Map<String, Any?> {
        val senderIsCreator = LoanPartyAuth.isCreator(loan, sender.phone10, sender.userId)
        val canonicalCreatorPhone = LoanPartyAuth.phone10(loan.creatorPhone)
        val canonicalCounterpartyPhone = LoanPartyAuth.canonicalCounterpartyPhone(loan)
        // Always normalize loan type to CREATOR'S perspective so the receiver computes exact mirror!
        val creatorLoanType = if (senderIsCreator) loan.type else LoanPartyAuth.invertLoanType(loan.type)
        val creatorName = if (senderIsCreator) senderName else loan.personName
        val counterpartyName = if (senderIsCreator) loan.counterpartyName.ifBlank { loan.personName } else senderName

        return buildMap {
            put("inviteId", inviteId)
            put("action", action.name)
            put("title", title)
            put("body", body)
            put("senderUid", sender.userId)
            put("senderPhone", sender.phone10)
            put("senderName", senderName)
            put("loanCloudId", loan.cloudId)
            put("localLoanId", loan.id)
            put("creatorPhone", canonicalCreatorPhone)
            put("creatorName", creatorName)
            put("creatorUserId", if (senderIsCreator) sender.userId else "")
            put("counterpartyName", counterpartyName)
            put("counterpartyContact", canonicalCounterpartyPhone)
            put("personName", counterpartyName)
            put("personContact", canonicalCounterpartyPhone)
            put("creatorLoanType", creatorLoanType.name)
            put("type", creatorLoanType.name)
            put("status", loan.status.name)
            put("totalAmount", loan.totalAmount)
            put("principalAmount", loan.principalAmount.takeIf { it > 0.0 } ?: loan.totalAmount)
            put("outstandingAmount", loan.outstandingAmount)
            put("paidAmount", loan.paidAmount)
            put("settledAmount", loan.settledAmount)
            put("notes", loan.notes)
            put("interestRatePercent", loan.interestRatePercent)
            put("startDateTimestamp", loan.startDateTimestamp)
            put("dueDateTimestamp", loan.dueDateTimestamp)
            put("amendmentPending", loan.amendmentPending)
            put("proposedAmount", loan.proposedAmount)
            put("proposedNotes", loan.proposedNotes)
            put("counterpartyApproved", loan.counterpartyApproved)
            put("agreementText", loan.agreementText)
            put("deletePending", loan.deletePending)
            put("deleteRequestedByPhone", loan.deleteRequestedByPhone)
            put("actionRequestedByPhone", loan.actionRequestedByPhone)
            put("updatedAt", System.currentTimeMillis())
            if (action == Action.RECORD_DELETED || action == Action.CONFIRM_DELETE) {
                put("isDeleted", true)
            }
            if (entry != null) {
                put("localEntryId", entry.id)
                put("entryKind", entry.kind.name)
                put("entryAmount", entry.amount)
                put("entryNotes", entry.notes)
                put("entryStatus", entry.status.name)
                put("entryCreatedAt", entry.createdAt)
                put("entryUpdatedAt", entry.updatedAt)
                put("entryProposerPhone", entry.proposerPhone)
                put("entryProposerIsCreator", entry.proposerIsCreator)
                put("entryAgreementText", entry.agreementText)
            }
        }
    }

    fun loanFromPayload(item: Map<String, Any?>, viewer: CloudUserContext): LoanTransaction? {
        val cloudId = item["loanCloudId"]?.toString().orEmpty()
        if (cloudId.isBlank() && item["localLoanId"] == null) return null

        val creatorLoanType = try {
            LoanType.valueOf((item["creatorLoanType"] ?: item["type"])?.toString() ?: "LENT")
        } catch (_: Exception) {
            LoanType.LENT
        }
        val status = try {
            LoanApprovalStatus.valueOf(item["status"]?.toString() ?: "PENDING_APPROVAL")
        } catch (_: Exception) {
            LoanApprovalStatus.PENDING_APPROVAL
        }

        val creatorPhone = LoanPartyAuth.phone10(item["creatorPhone"]?.toString().orEmpty())
        val counterpartyContact = LoanPartyAuth.phone10(
            item["counterpartyContact"]?.toString().orEmpty()
                .ifBlank { item["personContact"]?.toString().orEmpty() }
        )
        val creatorName = item["creatorName"]?.toString().orEmpty()
            .ifBlank { item["senderName"]?.toString().orEmpty() }
        val counterpartyName = item["counterpartyName"]?.toString().orEmpty()
            .ifBlank { item["personName"]?.toString().orEmpty() }

        val viewerIsCreator = creatorPhone.length == 10 && LoanPartyAuth.phonesMatch(creatorPhone, viewer.phone10)
        val displayType = if (viewerIsCreator) creatorLoanType else LoanPartyAuth.invertLoanType(creatorLoanType)
        val displayPersonName = if (viewerIsCreator) {
            counterpartyName.ifBlank { "+91 $counterpartyContact" }
        } else {
            creatorName.ifBlank { if (creatorPhone.isNotBlank()) "+91 $creatorPhone" else "FinMoney User" }
        }
        val displayPersonContact = if (viewerIsCreator) counterpartyContact else creatorPhone

        val total = (item["totalAmount"] as? Number)?.toDouble() ?: 0.0
        val principal = (item["principalAmount"] as? Number)?.toDouble()?.takeIf { it > 0.0 } ?: total

        return LoanTransaction(
            userId = viewer.userId,
            cloudId = cloudId,
            creatorPhone = creatorPhone,
            personName = displayPersonName,
            personContact = displayPersonContact,
            counterpartyName = counterpartyName,
            counterpartyContact = counterpartyContact,
            type = displayType,
            status = status,
            totalAmount = total,
            principalAmount = principal,
            outstandingAmount = (item["outstandingAmount"] as? Number)?.toDouble() ?: total,
            paidAmount = (item["paidAmount"] as? Number)?.toDouble() ?: 0.0,
            settledAmount = (item["settledAmount"] as? Number)?.toDouble() ?: 0.0,
            notes = item["notes"]?.toString().orEmpty(),
            interestRatePercent = (item["interestRatePercent"] as? Number)?.toDouble() ?: 0.0,
            startDateTimestamp = (item["startDateTimestamp"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            dueDateTimestamp = (item["dueDateTimestamp"] as? Number)?.toLong(),
            amendmentPending = item["amendmentPending"] as? Boolean ?: false,
            proposedAmount = (item["proposedAmount"] as? Number)?.toDouble() ?: 0.0,
            proposedNotes = item["proposedNotes"]?.toString().orEmpty(),
            counterpartyApproved = item["counterpartyApproved"] as? Boolean ?: false,
            agreementText = item["agreementText"]?.toString().orEmpty(),
            deletePending = item["deletePending"] as? Boolean ?: false,
            deleteRequestedByPhone = LoanPartyAuth.phone10(item["deleteRequestedByPhone"]?.toString().orEmpty()),
            actionRequestedByPhone = LoanPartyAuth.phone10(item["actionRequestedByPhone"]?.toString().orEmpty()),
            updatedAt = (item["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    private fun entryFromPayload(item: Map<String, Any?>, loanId: Long, userId: String): LoanLedgerEntry? {
        val amount = (item["entryAmount"] as? Number)?.toDouble() ?: return null
        val kind = try {
            LoanLedgerKind.valueOf(item["entryKind"]?.toString() ?: return null)
        } catch (_: Exception) {
            return null
        }
        val status = try {
            LoanApprovalStatus.valueOf(item["entryStatus"]?.toString() ?: "PENDING_APPROVAL")
        } catch (_: Exception) {
            LoanApprovalStatus.PENDING_APPROVAL
        }
        val proposerPhone = LoanPartyAuth.phone10(
            item["entryProposerPhone"]?.toString().orEmpty()
                .ifBlank { item["senderPhone"]?.toString().orEmpty() }
        )
        val proposerIsCreator = item["entryProposerIsCreator"] as? Boolean ?: true
        val createdAt = (item["entryCreatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        val updatedAt = (item["entryUpdatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        return LoanLedgerEntry(
            loanId = loanId,
            userId = userId,
            proposerPhone = proposerPhone,
            proposerIsCreator = proposerIsCreator,
            kind = kind,
            amount = amount,
            notes = item["entryNotes"]?.toString().orEmpty(),
            agreementText = item["entryAgreementText"]?.toString().orEmpty(),
            status = status,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }
}
