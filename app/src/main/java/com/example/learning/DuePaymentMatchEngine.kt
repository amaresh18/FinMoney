package com.example.learning

import android.content.Context
import com.example.data.local.FinMoneyDao
import com.example.data.model.BankTransactionRecord
import com.example.data.model.DebitItem
import com.example.data.model.IncomeSource
import com.example.data.model.LoanApprovalStatus
import com.example.data.model.LoanLedgerEntry
import com.example.data.model.LoanLedgerKind
import com.example.data.model.LoanTransaction
import com.example.data.model.LoanType
import com.example.data.model.SalaryRecord
import com.example.data.repository.FinMoneyRepository
import com.example.ui.analytics.AnalyticsAccountIntelligenceEngine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

enum class DueItemType {
    DUE_EXPENSE,           // Unpaid DebitItem
    LENT_MONEY_RECOVERY,   // Lent money owed to user (Credit received)
    BORROWED_MONEY_REPAY,  // Borrowed money user owes (Debit paid)
    PENDING_INCOME         // Unreceived IncomeSource
}

data class DuePaymentMatchCandidate(
    val id: String, // "debit_123", "loan_456", "income_789_2026_10"
    val itemType: DueItemType,
    val title: String,
    val personOrCategoryName: String = "",
    val amount: Double,
    val dateInfo: String,
    val targetDebit: DebitItem? = null,
    val targetLoan: LoanTransaction? = null,
    val targetIncome: IncomeSource? = null,
    val isRecurring: Boolean = false,
    val matchReason: String = "",
    val score: Int = 0,
    val sourceMonth: Int = 0,
    val sourceYear: Int = 0
)

data class DuePaymentMatchPrompt(
    val transaction: BankTransactionRecord,
    val candidate: DuePaymentMatchCandidate,
    val candidates: List<DuePaymentMatchCandidate> = listOf(candidate)
)

/**
 * Axio-style Due & Recurring Payment Match Engine:
 * When a debit or credit alert is approved, evaluates unpaid/planned recurring expenses,
 * unreceived/planned recurring income sources, and active loans to ask the user whether
 * this alert settles one of them instead of creating a duplicate entry.
 */
object DuePaymentMatchEngine {

    private const val MIN_MATCH_SCORE = 60
    private const val MAX_CANDIDATES = 4
    private const val EXACT_AMOUNT_TOLERANCE = 2.0

    private val STOP_WORDS = setOf(
        "the", "and", "for", "from", "with", "via", "upi", "imps", "neft", "rtgs",
        "paid", "payment", "sent", "received", "credited", "debited", "debit", "credit",
        "inr", "rs", "bank", "account", "acct", "card", "alert", "sms", "ref", "txn",
        "transfer", "money", "bill", "monthly", "recurring", "general", "other", "misc",
        "expense", "income", "india", "pvt", "ltd", "limited", "online", "auto", "pay"
    )

    private val GENERIC_CATEGORIES = setOf(
        "general", "other", "others", "misc", "miscellaneous",
        "peer_transfer", "self_transfer", "upi", "bank"
    )

    private val DOMAIN_SYNONYMS: Map<String, Set<String>> = mapOf(
        "chit" to setOf("chit", "chitti", "chits", "committee", "kitty", "fund"),
        "rent" to setOf("rent", "rental", "lease", "landlord", "tenant", "flat", "house", "room", "pg"),
        "salary" to setOf("salary", "payroll", "stipend", "paycheck", "wage", "sal", "company"),
        "emi" to setOf("emi", "installment", "instalment", "loan", "finance", "bajaj", "nach", "ecs"),
        "electricity" to setOf("electricity", "power", "bescom", "tsspdcl", "tsnpdcl", "tangedco", "mseb", "eb", "energy"),
        "broadband" to setOf("broadband", "wifi", "internet", "fiber", "fibernet", "act", "jiofiber", "airtel xstream", "hatway"),
        "maintenance" to setOf("maintenance", "maint", "society", "association", "mygate", "nobrokerhood", "adda"),
        "insurance" to setOf("insurance", "lic", "policy", "premium", "term", "health", "hdfc life", "icici pru"),
        "sip" to setOf("sip", "mutual", "mf", "groww", "zerodha", "kuvera", "coin", "elss", "nps", "ppf"),
        "school" to setOf("school", "tuition", "college", "fees", "fee", "education"),
        "subscription" to setOf("netflix", "spotify", "prime", "hotstar", "youtube", "icloud", "apple", "subscription"),
        "domestic" to setOf("maid", "cook", "driver", "watchman", "milk", "newspaper", "laundry", "water"),
        "gas" to setOf("gas", "lpg", "indane", "bharatgas", "hp gas", "cylinder"),
        "freelance" to setOf("freelance", "consulting", "retainer", "invoice", "client", "project"),
        "dividend" to setOf("dividend", "interest", "bonus", "pension", "refund", "cashback")
    )

    private fun formatShortDate(month: Int, year: Int, day: Int): String {
        val cal = Calendar.getInstance()
        val safeMonth = (month.coerceIn(1, 12)) - 1
        val safeDay = day.coerceIn(1, 28)
        cal.set(year.takeIf { it > 1970 } ?: cal.get(Calendar.YEAR), safeMonth, safeDay)
        return SimpleDateFormat("dd MMM", Locale.getDefault()).format(cal.time)
    }

    private fun formatMonthYear(month: Int, year: Int): String {
        val cal = Calendar.getInstance()
        cal.set(year.takeIf { it > 1970 } ?: cal.get(Calendar.YEAR), month.coerceIn(1, 12) - 1, 1)
        return SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(cal.time)
    }

    private fun extractMonthYear(timestamp: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        return (cal.get(Calendar.MONTH) + 1) to cal.get(Calendar.YEAR)
    }

    private fun monthDistance(m1: Int, y1: Int, m2: Int, y2: Int): Int {
        if (m1 <= 0 || y1 <= 0 || m2 <= 0 || y2 <= 0) return 99
        return abs((y1 * 12 + m1) - (y2 * 12 + m2))
    }

    internal fun buildLedgerToken(tx: BankTransactionRecord): String =
        "bankTx:${if (tx.cloudId.isNotBlank()) tx.cloudId else tx.id}"

    private fun tokenize(vararg parts: String): Set<String> {
        val combined = parts.joinToString(" ").lowercase(Locale.US)
        return combined
            .split(Regex("""[^a-z0-9]+"""))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS && !it.all(Char::isDigit) }
            .toSet()
    }

    private fun findDomainConcepts(tokens: Set<String>, rawLower: String): Set<String> {
        val hits = mutableSetOf<String>()
        for ((concept, keywords) in DOMAIN_SYNONYMS) {
            if (keywords.any { kw ->
                    if (kw.contains(' ')) rawLower.contains(kw) else kw in tokens
                }
            ) {
                hits.add(concept)
            }
        }
        return hits
    }

    private fun computeKeywordScore(
        txTextLower: String,
        txTokens: Set<String>,
        txConcepts: Set<String>,
        itemTextLower: String,
        itemTokens: Set<String>,
        itemConcepts: Set<String>
    ): Int {
        val sharedTokens = txTokens.intersect(itemTokens)
        val sharedConcepts = txConcepts.intersect(itemConcepts)
        return when {
            sharedTokens.size >= 2 -> 28
            sharedTokens.size == 1 -> 22
            sharedConcepts.isNotEmpty() -> 24
            itemTextLower.length >= 4 && txTextLower.contains(itemTextLower) -> 26
            else -> 0
        }
    }

    private fun isSameSpecificCategory(txCat: String, itemCat: String): Boolean {
        val t = txCat.trim().lowercase(Locale.US)
        val i = itemCat.trim().lowercase(Locale.US)
        if (t.isBlank() || i.isBlank()) return false
        if (t in GENERIC_CATEGORIES || i in GENERIC_CATEGORIES) return false
        return t == i || t.contains(i) || i.contains(t)
    }

    private fun formatCategoryLabel(raw: String): String =
        raw.replace('_', ' ')
            .trim()
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .joinToString(" ") { w ->
                w.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
            }

    /**
     * Pure, unit-testable scorer for DEBIT transactions against unpaid expenses and borrowed loans.
     */
    internal fun scoreAndRankDebitCandidates(
        tx: BankTransactionRecord,
        allDebits: List<DebitItem>,
        allLoans: List<LoanTransaction>,
        txMonth: Int,
        txYear: Int
    ): List<DuePaymentMatchCandidate> {
        val txAmount = tx.amount
        if (txAmount <= 0.0) return emptyList()

        val txRawLower = "${tx.merchant} ${tx.originalText} ${tx.category} ${tx.bankName}".lowercase(Locale.US)
        val txTokens = tokenize(tx.merchant, tx.originalText, tx.category)
        val txConcepts = findDomainConcepts(txTokens, txRawLower)
        val candidates = mutableListOf<DuePaymentMatchCandidate>()

        for (debit in allDebits) {
            if (debit.isPaid || debit.amount <= 0.0) continue
            val existingToken = AnalyticsAccountIntelligenceEngine.extractBankTxToken(debit.notes)
            if (existingToken != null &&
                (existingToken == tx.id.toString().lowercase(Locale.US) ||
                    (tx.cloudId.isNotBlank() && existingToken == tx.cloudId.lowercase(Locale.US)))
            ) {
                continue
            }

            val mDist = monthDistance(debit.month, debit.year, txMonth, txYear)
            val diff = abs(debit.amount - txAmount)
            val diffPct = diff / maxOf(debit.amount, txAmount, 1.0)
            val isExact = diff <= EXACT_AMOUNT_TOLERANCE

            // Avoid matching very old non-recurring bills with unrelated dates
            if (!debit.isRecurring && mDist > 2 && !isExact) continue
            if (debit.isRecurring && mDist > 2 && !isExact) continue

            val label = debit.title.ifBlank { formatCategoryLabel(debit.category).ifBlank { "Planned Expense" } }
            val itemTextLower = "$label ${debit.customCategoryName} ${debit.tags}".lowercase(Locale.US)
            val itemTokens = tokenize(label, debit.customCategoryName, debit.tags, debit.category)
            val itemConcepts = findDomainConcepts(itemTokens, itemTextLower)
            val kwScore = computeKeywordScore(txRawLower, txTokens, txConcepts, itemTextLower, itemTokens, itemConcepts)
            val catMatch = isSameSpecificCategory(tx.category, debit.category) ||
                isSameSpecificCategory(tx.category, debit.customCategoryName)

            val monthBonus = when (mDist) {
                0 -> 20
                1 -> 10
                else -> 0
            }

            var score = 0
            var reason = ""

            if (isExact) {
                score = 80 + (if (debit.isRecurring) 25 else 0) + monthBonus + kwScore.coerceAtMost(25)
                reason = when {
                    debit.isRecurring && kwScore > 0 -> "Exact match for recurring \"$label\""
                    debit.isRecurring -> "Same amount as recurring bill"
                    kwScore > 0 -> "Matches planned bill \"$label\""
                    else -> "Exact amount match"
                }
            } else if (debit.isRecurring) {
                when {
                    kwScore > 0 && (diffPct <= 0.35 || diff <= 500.0) -> {
                        score = 45 + 20 + monthBonus.coerceAtMost(15) + kwScore
                        reason = "Matches recurring \"$label\""
                    }
                    catMatch && mDist == 0 && diffPct <= 0.40 -> {
                        score = 35 + 20 + 12 + 12
                        reason = "Same category as recurring ${formatCategoryLabel(debit.category)}"
                    }
                    mDist == 0 && diffPct <= 0.12 -> {
                        score = 30 + 18 + 12
                        reason = "Close amount to recurring bill"
                    }
                }
            }

            if (score >= MIN_MATCH_SCORE) {
                val displayCategory = debit.customCategoryName.ifBlank { formatCategoryLabel(debit.category) }
                val dateLabel = if (mDist == 0) {
                    "Due on ${formatShortDate(debit.month, debit.year, debit.dueDateDay)}"
                } else {
                    "Due ${formatShortDate(debit.month, debit.year, debit.dueDateDay)} (${formatMonthYear(debit.month, debit.year)})"
                }
                candidates.add(
                    DuePaymentMatchCandidate(
                        id = "debit_${debit.id}",
                        itemType = DueItemType.DUE_EXPENSE,
                        title = label,
                        personOrCategoryName = displayCategory,
                        amount = debit.amount,
                        dateInfo = dateLabel,
                        targetDebit = debit,
                        isRecurring = debit.isRecurring,
                        matchReason = reason,
                        score = score,
                        sourceMonth = debit.month,
                        sourceYear = debit.year
                    )
                )
            }
        }

        // Borrowed money repayments (exact amount match)
        for (loan in allLoans) {
            if ((loan.type != LoanType.BORROWED && loan.type != LoanType.TAKEN) ||
                loan.status == LoanApprovalStatus.SETTLED ||
                loan.status == LoanApprovalStatus.REJECTED
            ) continue

            val matchesAmount = abs(loan.outstandingAmount - txAmount) <= EXACT_AMOUNT_TOLERANCE ||
                abs(loan.totalAmount - txAmount) <= EXACT_AMOUNT_TOLERANCE
            if (!matchesAmount) continue

            val person = loan.personName.ifBlank { loan.counterpartyName }.ifBlank { "Lender" }
            val personTokens = tokenize(person)
            val nameBonus = if (personTokens.any { it in txTokens || txRawLower.contains(it) }) 15 else 0
            val amountToShow = if (loan.outstandingAmount > 0.0) loan.outstandingAmount else loan.totalAmount
            candidates.add(
                DuePaymentMatchCandidate(
                    id = "loan_${loan.id}",
                    itemType = DueItemType.BORROWED_MONEY_REPAY,
                    title = "Loan Repayment to $person",
                    personOrCategoryName = person,
                    amount = amountToShow,
                    dateInfo = "Borrowed from $person",
                    targetLoan = loan,
                    isRecurring = false,
                    matchReason = if (nameBonus > 0) "Matches lender name & amount" else "Matches borrowed loan amount",
                    score = 82 + nameBonus
                )
            )
        }

        return candidates
            .sortedWith(
                compareByDescending<DuePaymentMatchCandidate> { it.score }
                    .thenByDescending { it.isRecurring }
                    .thenBy { abs(it.amount - txAmount) }
            )
            .take(MAX_CANDIDATES)
    }

    /**
     * Pure, unit-testable scorer for CREDIT transactions against unreceived recurring/planned
     * income sources and lent money recoveries.
     */
    internal fun scoreAndRankCreditCandidates(
        tx: BankTransactionRecord,
        salaryRecords: List<SalaryRecord>,
        allLoans: List<LoanTransaction>,
        txMonth: Int,
        txYear: Int
    ): List<DuePaymentMatchCandidate> {
        val txAmount = tx.amount
        if (txAmount <= 0.0) return emptyList()

        val txRawLower = "${tx.merchant} ${tx.originalText} ${tx.category} ${tx.bankName}".lowercase(Locale.US)
        val txTokens = tokenize(tx.merchant, tx.originalText, tx.category)
        val txConcepts = findDomainConcepts(txTokens, txRawLower)
        val candidates = mutableListOf<DuePaymentMatchCandidate>()
        val seenIds = mutableSetOf<String>()

        for (record in salaryRecords) {
            val sources = FinMoneyRepository.parseIncomeSources(record.incomeSourcesJson)
            for (src in sources) {
                if (src.isReceived || src.amount <= 0.0) continue

                val linkedToken = AnalyticsAccountIntelligenceEngine.extractBankTxToken(src.id)
                    ?: AnalyticsAccountIntelligenceEngine.extractBankTxToken(src.instrumentTag.orEmpty())
                if (linkedToken != null &&
                    (linkedToken == tx.id.toString().lowercase(Locale.US) ||
                        (tx.cloudId.isNotBlank() && linkedToken == tx.cloudId.lowercase(Locale.US)))
                ) {
                    continue
                }

                val srcMonth = if (src.sourceMonth > 0) src.sourceMonth else record.month
                val srcYear = if (src.sourceYear > 0) src.sourceYear else record.year
                val mDist = monthDistance(srcMonth, srcYear, txMonth, txYear)
                val diff = abs(src.amount - txAmount)
                val diffPct = diff / maxOf(src.amount, txAmount, 1.0)
                val isExact = diff <= EXACT_AMOUNT_TOLERANCE

                if (mDist > 1 && !isExact) continue
                if (mDist > 2) continue

                val label = src.title.ifBlank { src.name }.ifBlank { formatCategoryLabel(src.category).ifBlank { "Planned Income" } }
                val itemTextLower = "$label ${src.name} ${src.category}".lowercase(Locale.US)
                val itemTokens = tokenize(label, src.name, src.category)
                val itemConcepts = findDomainConcepts(itemTokens, itemTextLower)
                val kwScore = computeKeywordScore(txRawLower, txTokens, txConcepts, itemTextLower, itemTokens, itemConcepts)
                val catMatch = isSameSpecificCategory(tx.category, src.category)

                val monthBonus = when (mDist) {
                    0 -> 20
                    1 -> 10
                    else -> 0
                }

                var score = 0
                var reason = ""

                if (isExact) {
                    score = 80 + (if (src.isRecurring) 25 else 0) + monthBonus + kwScore.coerceAtMost(25)
                    reason = when {
                        src.isRecurring && kwScore > 0 -> "Exact match for recurring \"$label\""
                        src.isRecurring -> "Same amount as recurring income"
                        kwScore > 0 -> "Matches planned income \"$label\""
                        else -> "Exact amount match"
                    }
                } else if (src.isRecurring) {
                    when {
                        kwScore > 0 && (diffPct <= 0.35 || diff <= 1000.0) -> {
                            score = 45 + 20 + monthBonus.coerceAtMost(15) + kwScore
                            reason = "Matches recurring \"$label\""
                        }
                        catMatch && mDist == 0 && diffPct <= 0.40 -> {
                            score = 35 + 20 + 12 + 12
                            reason = "Same category as recurring ${formatCategoryLabel(src.category)}"
                        }
                        mDist == 0 && diffPct <= 0.12 -> {
                            score = 30 + 18 + 12
                            reason = "Close amount to recurring income"
                        }
                    }
                }

                val candidateId = "income_${src.id.ifBlank { label }}_${srcMonth}_${srcYear}"
                if (score >= MIN_MATCH_SCORE && seenIds.add(candidateId)) {
                    candidates.add(
                        DuePaymentMatchCandidate(
                            id = candidateId,
                            itemType = DueItemType.PENDING_INCOME,
                            title = label,
                            personOrCategoryName = formatCategoryLabel(src.category),
                            amount = src.amount,
                            dateInfo = "Expected ${formatMonthYear(srcMonth, srcYear)}",
                            targetIncome = src.copy(sourceMonth = srcMonth, sourceYear = srcYear),
                            isRecurring = src.isRecurring,
                            matchReason = reason,
                            score = score,
                            sourceMonth = srcMonth,
                            sourceYear = srcYear
                        )
                    )
                }
            }
        }

        // Lent money recoveries (exact amount match)
        for (loan in allLoans) {
            if ((loan.type != LoanType.LENT && loan.type != LoanType.GIVEN) ||
                loan.status == LoanApprovalStatus.SETTLED ||
                loan.status == LoanApprovalStatus.REJECTED
            ) continue

            val matchesAmount = abs(loan.outstandingAmount - txAmount) <= EXACT_AMOUNT_TOLERANCE ||
                abs(loan.totalAmount - txAmount) <= EXACT_AMOUNT_TOLERANCE
            if (!matchesAmount) continue

            val person = loan.personName.ifBlank { loan.counterpartyName }.ifBlank { "Borrower" }
            val personTokens = tokenize(person)
            val nameBonus = if (personTokens.any { it in txTokens || txRawLower.contains(it) }) 15 else 0
            val amountToShow = if (loan.outstandingAmount > 0.0) loan.outstandingAmount else loan.totalAmount
            candidates.add(
                DuePaymentMatchCandidate(
                    id = "loan_${loan.id}",
                    itemType = DueItemType.LENT_MONEY_RECOVERY,
                    title = "Lent Money from $person",
                    personOrCategoryName = person,
                    amount = amountToShow,
                    dateInfo = "Lent to $person",
                    targetLoan = loan,
                    isRecurring = false,
                    matchReason = if (nameBonus > 0) "Matches borrower name & amount" else "Matches lent loan amount",
                    score = 82 + nameBonus
                )
            )
        }

        return candidates
            .sortedWith(
                compareByDescending<DuePaymentMatchCandidate> { it.score }
                    .thenByDescending { it.isRecurring }
                    .thenBy { abs(it.amount - txAmount) }
            )
            .take(MAX_CANDIDATES)
    }

    /**
     * Evaluates a bank transaction (DEBIT or CREDIT) against unpaid/recurring expenses,
     * unreceived/recurring income sources, and active lent/borrowed loans.
     */
    suspend fun findMatchingDueItem(
        dao: FinMoneyDao,
        tx: BankTransactionRecord,
        userId: String = ""
    ): DuePaymentMatchPrompt? {
        if (tx.amount <= 0.0) return null
        val isDebit = tx.type.equals("DEBIT", ignoreCase = true)
        val isCredit = tx.type.equals("CREDIT", ignoreCase = true)
        if (!isDebit && !isCredit) return null

        val activeUserId = userId.ifBlank { tx.userId }
        val (txMonth, txYear) = extractMonthYear(tx.timestamp)

        val candidates = if (isDebit) {
            val allDebits = runCatching { dao.getAllDebitsDirect(activeUserId) }.getOrDefault(emptyList())
            val allLoans = runCatching { dao.getAllLoansDirect(activeUserId) }.getOrDefault(emptyList())
            scoreAndRankDebitCandidates(tx, allDebits, allLoans, txMonth, txYear)
        } else {
            val salaryRecords = runCatching { dao.getAllSalaryRecordsDirect(activeUserId) }.getOrDefault(emptyList())
            val allLoans = runCatching { dao.getAllLoansDirect(activeUserId) }.getOrDefault(emptyList())
            scoreAndRankCreditCandidates(tx, salaryRecords, allLoans, txMonth, txYear)
        }

        val top = candidates.firstOrNull() ?: return null
        return DuePaymentMatchPrompt(
            transaction = tx,
            candidate = top,
            candidates = candidates
        )
    }

    /**
     * Executes settlement/confirmation for the user-selected candidate and links the bank alert
     * so Analytics & Accounts never double-count it.
     */
    suspend fun executeSettleAndApprove(
        context: Context,
        dao: FinMoneyDao,
        prompt: DuePaymentMatchPrompt,
        selectedCandidate: DuePaymentMatchCandidate = prompt.candidate,
        userId: String = "",
        onIncomeSettled: (suspend (SalaryRecord?, List<IncomeSource>, Int, Int) -> Unit)? = null
    ): String {
        val tx = prompt.transaction
        val activeUserId = userId.ifBlank { tx.userId }
        val ledgerToken = buildLedgerToken(tx)
        val (txMonth, txYear) = extractMonthYear(tx.timestamp)

        return when (selectedCandidate.itemType) {
            DueItemType.DUE_EXPENSE -> {
                val targetDebit = selectedCandidate.targetDebit?.let { d ->
                    if (d.id > 0L) runCatching { dao.getDebitById(d.id) }.getOrNull() ?: d else d
                }
                if (targetDebit != null) {
                    val existingToken = AnalyticsAccountIntelligenceEngine.extractBankTxToken(targetDebit.notes)
                    val updatedNotes = if (existingToken == null) {
                        listOf(targetDebit.notes.trim(), ledgerToken)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                    } else {
                        targetDebit.notes
                    }
                    val updatedDebit = targetDebit.copy(
                        isPaid = true,
                        paidDateTimestamp = tx.timestamp,
                        paidDate = tx.timestamp,
                        notes = updatedNotes
                    )
                    dao.updateDebit(updatedDebit)
                    dao.updateBankTransaction(
                        tx.copy(
                            isConfirmed = true,
                            status = "APPROVED",
                            matchedDebitId = updatedDebit.id,
                            matchedDebitTitle = selectedCandidate.title
                        )
                    )
                } else {
                    dao.updateBankTransactionStatus(tx.id, confirmed = true, status = "APPROVED")
                }
                val prefix = if (selectedCandidate.isRecurring) "recurring expense" else "due expense"
                "Marked $prefix '${selectedCandidate.title}' as PAID!"
            }

            DueItemType.PENDING_INCOME -> {
                val targetIncome = selectedCandidate.targetIncome
                val targetMonth = selectedCandidate.sourceMonth.takeIf { it in 1..12 } ?: txMonth
                val targetYear = selectedCandidate.sourceYear.takeIf { it > 1970 } ?: txYear
                val existingRecord = runCatching {
                    dao.getSalaryRecordDirect(targetMonth, targetYear, activeUserId)
                }.getOrNull()

                if (existingRecord != null && targetIncome != null) {
                    val sources = FinMoneyRepository.parseIncomeSources(existingRecord.incomeSourcesJson).toMutableList()
                    val matchIndex = sources.indexOfFirst { src ->
                        (targetIncome.id.isNotBlank() && src.id == targetIncome.id) ||
                            (src.title.equals(targetIncome.title, ignoreCase = true) &&
                                src.name.equals(targetIncome.name, ignoreCase = true) &&
                                abs(src.amount - targetIncome.amount) <= EXACT_AMOUNT_TOLERANCE)
                    }
                    if (matchIndex != -1) {
                        val old = sources[matchIndex]
                        val oldTag = old.instrumentTag.orEmpty()
                        val updatedTag = if (AnalyticsAccountIntelligenceEngine.extractBankTxToken(oldTag) == null &&
                            AnalyticsAccountIntelligenceEngine.extractBankTxToken(old.id) == null
                        ) {
                            listOf(oldTag.trim(), ledgerToken).filter { it.isNotBlank() }.joinToString(" ")
                        } else {
                            old.instrumentTag
                        }
                        sources[matchIndex] = old.copy(
                            isReceived = true,
                            receivedDateTimestamp = tx.timestamp,
                            instrumentTag = updatedTag
                        )
                        if (onIncomeSettled != null) {
                            onIncomeSettled(existingRecord, sources, targetMonth, targetYear)
                        } else {
                            val newJson = FinMoneyRepository.encodeIncomeSources(sources)
                            dao.insertOrUpdateSalary(
                                existingRecord.copy(
                                    incomeSourcesJson = newJson,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
                dao.updateBankTransaction(
                    tx.copy(
                        isConfirmed = true,
                        status = "APPROVED",
                        matchedDebitTitle = selectedCandidate.title
                    )
                )
                val prefix = if (selectedCandidate.isRecurring) "recurring income" else "planned income"
                "Marked $prefix '${selectedCandidate.title}' as RECEIVED!"
            }

            DueItemType.LENT_MONEY_RECOVERY, DueItemType.BORROWED_MONEY_REPAY -> {
                selectedCandidate.targetLoan?.let { loan ->
                    dao.insertLedgerEntry(
                        LoanLedgerEntry(
                            loanId = loan.id,
                            userId = loan.userId,
                            proposerPhone = loan.creatorPhone,
                            proposerIsCreator = true,
                            kind = LoanLedgerKind.CLEARING,
                            amount = tx.amount,
                            notes = "Settled via incoming ${tx.type} alert of ₹${tx.amount} (${tx.merchant.ifBlank { tx.bankName }})",
                            status = LoanApprovalStatus.MUTUAL_APPROVED,
                            agreementText = "Payment of ₹${tx.amount} recognized automatically.",
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    dao.settleLoan(loan.id)
                }
                dao.updateBankTransaction(
                    tx.copy(
                        isConfirmed = true,
                        status = "APPROVED",
                        matchedDebitTitle = selectedCandidate.title
                    )
                )
                val typeDesc = if (selectedCandidate.itemType == DueItemType.LENT_MONEY_RECOVERY) {
                    "lent money recovery"
                } else {
                    "borrowed money repayment"
                }
                "Settled $typeDesc with ${selectedCandidate.personOrCategoryName}!"
            }
        }
    }
}
