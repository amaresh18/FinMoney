package com.example.gmail

import com.example.merchant247.SavedBillerBrand
import java.util.concurrent.TimeUnit

enum class GmailBillType {
    CREDIT_CARD,
    UTILITY_BILL
}

enum class CardNetwork(val label: String) {
    VISA("VISA"),
    MASTERCARD("Mastercard"),
    RUPAY("RuPay"),
    AMEX("AMEX"),
    DINERS("Diners"),
    UNKNOWN("")
}

/**
 * Parsed credit card statement or utility bill discovered from the user's Gmail inbox
 * via read-only OAuth (`gmail.readonly`). Never stores raw email bodies or full card numbers.
 */
data class GmailDetectedBill(
    val id: String,
    val billType: GmailBillType,
    val issuerName: String,
    val cardVariant: String = "",
    val maskedAccount: String,
    val cardLast4: String = "",
    val cardNetwork: CardNetwork = CardNetwork.UNKNOWN,
    val categoryLabel: String,
    val bbpsCategoryHint: String,
    val brand: SavedBillerBrand,
    val totalAmountDue: Double,
    val minimumAmountDue: Double? = null,
    val creditLimit: Double? = null,
    val dueDateText: String = "",
    val dueDateEpochMs: Long? = null,
    val statementDateText: String = "",
    val emailSubject: String = "",
    val senderEmail: String = "",
    val sourceMessageId: String = "",
    val emailReceivedEpochMs: Long = 0L,
    val isPaid: Boolean = false,
    val paidNote: String = ""
) {
    val hasUnpaidDue: Boolean
        get() = !isPaid && totalAmountDue > 0.0

    fun daysUntilDue(nowEpochMs: Long = System.currentTimeMillis()): Int? {
        val dueMs = dueDateEpochMs ?: return null
        val diffMs = dueMs - nowEpochMs
        return TimeUnit.MILLISECONDS.toDays(diffMs).toInt()
    }
}

data class GmailSyncState(
    val isConnected: Boolean = false,
    val connectedEmail: String = "",
    val isSyncing: Boolean = false,
    val lastSyncedEpochMs: Long = 0L,
    val scannedMessagesCount: Int = 0,
    val bills: List<GmailDetectedBill> = emptyList(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val creditCards: List<GmailDetectedBill>
        get() = bills
            .filter { it.billType == GmailBillType.CREDIT_CARD }
            .sortedWith(
                compareBy<GmailDetectedBill>(
                    { !it.hasUnpaidDue },
                    { it.dueDateEpochMs ?: Long.MAX_VALUE },
                    { -it.totalAmountDue }
                )
            )

    val upcomingDueBills: List<GmailDetectedBill>
        get() = bills
            .filter { it.hasUnpaidDue }
            .sortedWith(
                compareBy<GmailDetectedBill>(
                    { it.dueDateEpochMs ?: Long.MAX_VALUE },
                    { -it.totalAmountDue }
                )
            )
}

/**
 * Lightweight raw email representation passed from Gmail REST API into [GmailBillStatementParser].
 */
data class RawGmailMessage(
    val messageId: String,
    val from: String,
    val subject: String,
    val bodyText: String,
    val snippet: String = "",
    val internalDateMs: Long = 0L
)
