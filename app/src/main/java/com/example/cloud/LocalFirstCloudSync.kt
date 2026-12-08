package com.example.cloud

import android.content.Context
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanTransaction
import com.example.data.model.SalaryRecord

/**
 * Maps Room rows to outbox payloads after the local write has already succeeded.
 */
object LocalFirstCloudSync {

    suspend fun queueBankTransaction(context: Context, cloudUser: CloudUserContext, record: BankTransactionRecord) {
        val docId = record.cloudId.ifBlank { "bank_${record.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "bank_transactions",
            documentId = docId,
            data = mapOf(
                "cloudId" to docId,
                "localBankTxId" to record.id,
                "status" to record.status,
                "bankName" to record.bankName,
                "accountNumberLast4" to record.accountNumberLast4,
                "amount" to record.amount,
                "type" to record.type,
                "classification" to record.classification,
                "category" to record.category,
                "merchant" to record.merchant,
                "referenceNumber" to record.referenceNumber,
                "availableBalance" to record.availableBalance,
                "originalText" to record.originalText,
                "source" to record.source,
                "timestamp" to record.timestamp,
                "isConfirmed" to record.isConfirmed,
                "matchedDebitId" to record.matchedDebitId,
                "matchedDebitTitle" to record.matchedDebitTitle,
                "fingerprint" to record.fingerprint
            ),
            legacyCollections = listOf("bank_transactions")
        )
    }

    suspend fun queueExpense(
        context: Context,
        cloudUser: CloudUserContext,
        item: DebitItem,
        bankTx: BankTransactionRecord? = null
    ) {
        val docId = item.cloudId.ifBlank { "debit_${item.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "expenses",
            documentId = docId,
            data = mapOf(
                "cloudId" to docId,
                "localDebitId" to item.id,
                "month" to item.month,
                "year" to item.year,
                "monthYear" to item.monthYear,
                "category" to item.category,
                "title" to item.title,
                "amount" to item.amount,
                "dueDateDay" to item.dueDateDay,
                "dueDate" to item.dueDate,
                "timestamp" to item.createdAt,
                "isPaid" to item.isPaid,
                "isPaidViaCreditCard" to item.isPaidViaCreditCard,
                "isPaidViaDebitCard" to item.isPaidViaDebitCard,
                "notes" to item.notes,
                "customCategoryName" to item.customCategoryName,
                "tags" to item.tags,
                "isRecurring" to item.isRecurring,
                "principalAmount" to item.principalAmount,
                "interestRate" to item.interestRate,
                "totalTenureMonths" to item.totalTenureMonths,
                "currentMonthTenure" to item.currentMonthTenure,
                "createdAt" to item.createdAt,
                "transactionType" to "EXPENSE",
                "bankTxCloudId" to (bankTx?.cloudId ?: ""),
                "sourceBank" to (bankTx?.bankName ?: ""),
                "referenceNumber" to (bankTx?.referenceNumber ?: "")
            ),
            legacyCollections = listOf("expenses", "debit_items")
        )
    }

    suspend fun queueIncome(
        context: Context,
        cloudUser: CloudUserContext,
        income: IncomeSource,
        month: Int,
        year: Int,
        bankTx: BankTransactionRecord? = null
    ) {
        val docId = income.id.ifBlank { "income_${month}_${year}_${income.amount}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "incomes",
            documentId = docId,
            data = mapOf(
                "id" to docId,
                "name" to income.name,
                "title" to income.title,
                "amount" to income.amount,
                "category" to income.category,
                "isReceived" to income.isReceived,
                "month" to month,
                "year" to year,
                "receivedDateTimestamp" to income.receivedDateTimestamp,
                "bankTxCloudId" to (bankTx?.cloudId ?: ""),
                "transactionType" to "INCOME"
            ),
            legacyCollections = listOf("incomes", "income_records")
        )
    }

    suspend fun queueSalary(context: Context, cloudUser: CloudUserContext, record: SalaryRecord) {
        val docId = "salary_${cloudUser.userId}_${record.month}_${record.year}"
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "salary_records",
            documentId = docId,
            data = mapOf(
                "month" to record.month,
                "year" to record.year,
                "monthYear" to record.monthYear,
                "salaryAmount" to record.salaryAmount,
                "additionalIncome" to record.additionalIncome,
                "notes" to record.notes,
                "incomeSourcesJson" to record.incomeSourcesJson,
                "updatedAt" to record.updatedAt
            ),
            legacyCollections = listOf("salary_records")
        )
    }

    suspend fun queueLoan(context: Context, cloudUser: CloudUserContext, loan: LoanTransaction) {
        val docId = loan.cloudId.ifBlank { "loan_${loan.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "loans",
            documentId = docId,
            data = mapOf(
                "cloudId" to docId,
                "localLoanId" to loan.id,
                "personName" to loan.personName,
                "personContact" to loan.personContact,
                "counterpartyName" to loan.counterpartyName,
                "counterpartyContact" to loan.counterpartyContact,
                "type" to loan.type.name,
                "totalAmount" to loan.totalAmount,
                "principalAmount" to loan.principalAmount,
                "outstandingAmount" to loan.outstandingAmount,
                "paidAmount" to loan.paidAmount,
                "settledAmount" to loan.settledAmount,
                "interestRatePercent" to loan.interestRatePercent,
                "startDateTimestamp" to loan.startDateTimestamp,
                "dueDateTimestamp" to loan.dueDateTimestamp,
                "status" to loan.status.name,
                "counterpartyApproved" to loan.counterpartyApproved,
                "amendmentPending" to loan.amendmentPending,
                "proposedAmount" to loan.proposedAmount,
                "proposedNotes" to loan.proposedNotes,
                "notes" to loan.notes,
                "agreementText" to loan.agreementText,
                "creatorPhone" to loan.creatorPhone,
                "deletePending" to loan.deletePending,
                "deleteRequestedByPhone" to loan.deleteRequestedByPhone,
                "actionRequestedByPhone" to loan.actionRequestedByPhone,
                "updatedAt" to loan.updatedAt
            ),
            legacyCollections = listOf("loans")
        )
    }

    suspend fun queueLedgerEntry(context: Context, cloudUser: CloudUserContext, entry: LoanLedgerEntry) {
        val docId = "loan_entry_${entry.loanId}_${entry.id}"
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "loan_ledger",
            documentId = docId,
            data = mapOf(
                "localEntryId" to entry.id,
                "loanId" to entry.loanId,
                "proposerPhone" to entry.proposerPhone,
                "proposerIsCreator" to entry.proposerIsCreator,
                "kind" to entry.kind.name,
                "amount" to entry.amount,
                "status" to entry.status.name,
                "notes" to entry.notes,
                "agreementText" to entry.agreementText,
                "amendmentPending" to entry.amendmentPending,
                "createdAt" to entry.createdAt,
                "updatedAt" to entry.updatedAt
            ),
            legacyCollections = emptyList()
        )
    }

    suspend fun queueCustomCategory(context: Context, cloudUser: CloudUserContext, category: com.example.data.model.CustomCategory) {
        val cleanName = category.name.trim().lowercase().replace(" ", "_")
        val docId = "cat_${cleanName}"
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "custom_categories",
            documentId = docId,
            data = mapOf(
                "name" to category.name,
                "displayName" to category.displayName,
                "iconName" to category.iconName,
                "colorHex" to category.colorHex
            ),
            legacyCollections = emptyList()
        )
    }

    suspend fun queueCustomExpenseTag(context: Context, cloudUser: CloudUserContext, tag: com.example.data.model.CustomExpenseTag) {
        val cleanName = tag.name.trim().lowercase().replace(" ", "_")
        val docId = "tag_${cleanName}"
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "custom_expense_tags",
            documentId = docId,
            data = mapOf(
                "name" to tag.name,
                "iconName" to tag.iconName,
                "colorHex" to tag.colorHex
            ),
            legacyCollections = emptyList()
        )
    }

    // --- Deletion Queuing ---

    suspend fun queueExpenseDeletion(context: Context, cloudUser: CloudUserContext, item: DebitItem) {
        val docId = item.cloudId.ifBlank { "debit_${item.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "expenses",
            documentId = docId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true, "cloudId" to docId),
            legacyCollections = listOf("expenses", "debit_items")
        )
    }

    suspend fun queueLoanDeletion(context: Context, cloudUser: CloudUserContext, loan: LoanTransaction) {
        val docId = loan.cloudId.ifBlank { "loan_${loan.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "loans",
            documentId = docId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true, "cloudId" to docId),
            legacyCollections = listOf("loans")
        )
    }

    suspend fun queueBankTransactionDeletion(context: Context, cloudUser: CloudUserContext, record: BankTransactionRecord) {
        val docId = record.cloudId.ifBlank { "bank_${record.id}" }
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "bank_transactions",
            documentId = docId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true, "cloudId" to docId),
            legacyCollections = listOf("bank_transactions")
        )
    }

    suspend fun queueCustomCategoryDeletion(context: Context, cloudUser: CloudUserContext, category: com.example.data.model.CustomCategory) {
        val cleanName = category.name.trim().lowercase().replace(" ", "_")
        val canonicalDocId = "cat_${cleanName}"
        val legacyDocId = "cat_${category.id}_${cleanName}"

        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "custom_categories",
            documentId = canonicalDocId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true, "name" to category.name),
            legacyCollections = emptyList()
        )
        if (canonicalDocId != legacyDocId) {
            CloudSyncOutboxManager.enqueueAndSchedule(
                context = context,
                cloudUser = cloudUser,
                subcollection = "custom_categories",
                documentId = legacyDocId,
                data = mapOf("actionType" to "DELETE", "isDeleted" to true, "name" to category.name),
                legacyCollections = emptyList()
            )
        }
    }

    suspend fun queueCustomExpenseTagDeletion(context: Context, cloudUser: CloudUserContext, tag: com.example.data.model.CustomExpenseTag) {
        val cleanName = tag.name.trim().lowercase().replace(" ", "_")
        val canonicalDocId = "tag_${cleanName}"
        val legacyDocId = "tag_${tag.id}_${cleanName}"

        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "custom_expense_tags",
            documentId = canonicalDocId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true, "name" to tag.name),
            legacyCollections = emptyList()
        )
        if (canonicalDocId != legacyDocId) {
            CloudSyncOutboxManager.enqueueAndSchedule(
                context = context,
                cloudUser = cloudUser,
                subcollection = "custom_expense_tags",
                documentId = legacyDocId,
                data = mapOf("actionType" to "DELETE", "isDeleted" to true, "name" to tag.name),
                legacyCollections = emptyList()
            )
        }
    }

    suspend fun queueLedgerEntryDeletion(context: Context, cloudUser: CloudUserContext, entry: LoanLedgerEntry) {
        val docId = "loan_entry_${entry.loanId}_${entry.id}"
        CloudSyncOutboxManager.enqueueAndSchedule(
            context = context,
            cloudUser = cloudUser,
            subcollection = "loan_ledger",
            documentId = docId,
            data = mapOf("actionType" to "DELETE", "isDeleted" to true),
            legacyCollections = emptyList()
        )
    }
}
