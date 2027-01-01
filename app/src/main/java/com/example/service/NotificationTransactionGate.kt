package com.example.service

import com.example.data.bank.BankTxType
import com.example.data.bank.ParsedBankTransaction

/**
 * Decides whether an intercepted notification should be ignored, applied as a silent
 * balance update, or surfaced to the user for approval.
 */
object NotificationTransactionGate {

    enum class Action {
        IGNORE,
        BALANCE_UPDATE_ONLY,
        REQUEST_USER_APPROVAL
    }

    data class Decision(
        val action: Action,
        val reason: String,
        val balanceToApply: Double? = null
    )

    private val PROMO_PATTERNS = listOf(
        // Loan, EMI & Credit Line Marketing
        Regex("""\b(?:pre[- ]?approved|pre[- ]?qualified|preapproved|prequalified|personal\s+loan|instant\s+loan|top[- ]?up\s+loan|loan\s+offer|loan\s+approved|instant\s+approval|apply\s+(?:for\s+)?loan|eligible\s+for\s+(?:a\s+)?loan|credit\s+line\s+of|instant\s+cash\s+up\s+to|zero\s+processing\s+fee|zero\s+fee|interest\s+rate\s+starting|no[\s-]?cost\s+emi|convert\s+to\s+emi|flexipay|smartemi|overdraft)\b""", RegexOption.IGNORE_CASE),
        // Credit Card Marketing & Limit Offers
        Regex("""\b(?:apply\s+(?:for\s+)?(?:credit\s+)?card|lifetime\s+free\s+(?:credit\s+)?card|upgrade\s+(?:your\s+)?(?:credit\s+)?card|credit\s+limit\s+increase|limit\s+increas(?:ed|e)\s+(?:to|up)|enhance\s+your\s+limit|enhancement\s+on\s+your\s+card|annual\s+fee\s+waiver|welcome\s+benefit|zero\s+markup|lounge\s+access|complimentary\s+(?:lounge|membership|pass))\b""", RegexOption.IGNORE_CASE),
        // Cashback, Reward & Scratch Card Marketing
        Regex("""\b(?:cashback\s+on\s+your|cashback\s+up\s*to|cashback\s+upto|assured\s+cashback|earn\s+(?:up\s*to\s+|upto\s+)?(?:cashback|rs\.?|₹|inr)|win\s+(?:up\s*to\s+|upto\s+)?(?:cashback|rs\.?|₹|inr)|get\s+(?:flat\s+|up\s*to\s+|upto\s+)?(?:cashback|rs\.?|₹|inr)|won\s+a\s+(?:scratch|cashback|reward)|scratch\s+card|spin\s+to\s+win|lucky\s+draw|claim\s+(?:your\s+|now\b)?(?:cashback|reward|voucher|offer)?|rewards?\s+unlocked|reward\s+points?|bonus\s+points?|supercoins?|gift\s+(?:card|voucher)|wallet\s+bonus|exclusive\s+offer|exciting\s+offer|amazing\s+offer|special\s+offer|cashback\s+offer|stand\s+a\s+chance|unclaimed|waiting\s+for\s+you|bumper|jackpot)\b""", RegexOption.IGNORE_CASE),
        // Discount, Sale & Coupon Promos (handles flat ₹500 off, flat 25% off, 15% cashback, enjoy Rs 300 off, etc.)
        Regex("""(?:flat\s+(?:\d+\s*%|(?:rs\.?|₹|inr)\s*[\d,]+)|\b\d+\s*%\s*(?:off|discount|cashback|back)\b|\b(?:up\s*to|upto)\s*(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:save|enjoy|grab|unlock|worth)\s+(?:flat\s+|up\s*to\s+|upto\s+)?(?:rs\.?|₹|inr)\s*[\d,]+|\b(?:starting\s+(?:at|from|@)|just|only)\s*(?:rs\.?|₹|inr)\s*[\d,]+)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:instant\s+discount|extra\s+off|discount\s+on|discount\s+of|use\s+(?:promo\s+)?code\b|coupon\s+code|promo\s+code|voucher\s+inside|coupon\s+inside|deals\s+starting|deal\s+of\s+the\s+day|weekend\s+deal|festival\s+sale|festive\s+(?:sale|offer)|flash\s+sale|sale\s+is\s+live|mega\s+sale|best\s+deals?|hurry|don't\s+miss|miss\s+out|limited\s+time|limited\s+period|offer\s+valid|valid\s+till|expires\s+(?:today|tonight|soon)|ending\s+soon|t\s*&\s*c\s*(?:apply)?|free\s+delivery|when\s+you\s+spend|on\s+spends?\s+of|on\s+your\s+first|min(?:imum)?\s+(?:spend|order|txn))\b""", RegexOption.IGNORE_CASE),
        // Upcoming Bill Due & Bill Generation Notices (NOT yet paid)
        Regex("""\b(?:bill\s+generated|bill\s+is\s+generated|bill\s+of\s+(?:rs|₹|inr)|bill\s+due|bill\s+is\s+due|due\s+date\s+is|payment\s+due\s+of|due\s+on\b|pay\s+before\b|avoid\s+late\s+fee|statement\s+(?:is\s+)?ready|minimum\s+amount\s+due|total\s+amount\s+due|reminder:\s*pay)\b""", RegexOption.IGNORE_CASE),
        // Recharge, Plan Expiry & Data Pack Alerts
        Regex("""\b(?:recharge\s+with|recharge\s+now|recharge\s+of\s+(?:rs|₹|inr)|plan\s+expir(?:ed|ing|es)|pack\s+expir(?:ed|ing|es)|validity\s+expir(?:ed|ing|es)|daily\s+data\s+(?:pack\s+)?exhausted|100%\s+daily\s+data|quota\s+exhausted|unlimited\s+calls\s+and|topup\s+now)\b""", RegexOption.IGNORE_CASE),
        // Referral Loops, Engagement & Investment Ads
        Regex("""\b(?:refer\s+(?:and\s+|&)?earn|refer\s+(?:your\s+)?friends?|invite\s+friends?|rate\s+us|rate\s+our\s+app|update\s+(?:available|app)|download\s+app|new\s+features|new\s+fund\s+offer|fd\s+rate|webinar|survey|open\s+account)\b""", RegexOption.IGNORE_CASE),
        // Call-to-action imperative marketing without actual debit/credit
        Regex("""\b(?:click\s+here|know\s+more|check\s+eligibility|apply\s+now|avail\s+now|grab\s+now|shop\s+now|book\s+now|order\s+now|buy\s+now|invest\s+now|subscribe\s+now|activate\s+now|upgrade\s+now|unlock\s+now|tap\s+to\s+(?:claim|avail|apply|view|pay|unlock|know)|avail\s+(?:the\s+)?offer|complete\s+your\s+kyc\s+to|exclusive\s+for\s+you|just\s+for\s+you|only\s+for\s+you|congratulations|congrats)\b""", RegexOption.IGNORE_CASE)
    )

    private val UNSETTLED_REQUEST_MARKERS = listOf(
        "payment request", "collect request", "has requested", "is requesting",
        "money request", "upi request", "pay request", "awaiting your approval",
        "approve the request", "requesting rs", "requesting ₹", "requesting inr", "please pay",
        "reminder to pay", "payment pending", "awaiting payment", "pay by clicking",
        "tap to pay", "pending approval"
    )

    private val EXPLICIT_DEBIT_VERBS = listOf(
        "debited", "debit of", "is debited", "has been debited", "was debited",
        "debited by", "debited with", "debited for", "debited from", "debited towards",
        "deducted", "deducted from", "is deducted", "was deducted", "has been deducted",
        "utilized", "utilised", "used at", "used on", "used for",
        "swiped", "swiped at", "swiped on", "billed", "settled",
        "auto-debited", "auto debited", "auto debit", "nach", "ecs",
        "paid to", "paid at", "paid for", "paid towards", "paid rs", "paid ₹", "paid inr",
        "you paid", "payment successful", "successfully paid", "purchase of",
        "spent on", "spent at", "spent via", "spent rs", "spent ₹", "spent inr",
        "sent to", "sent rs", "sent ₹", "sent inr", "money sent to",
        "transferred to", "transferred rs", "transferred inr", "transferred ₹",
        "withdrawn from", "withdrawal of", "cash withdrawal", "atm cash",
        "charged to", "charged rs", "charged ₹", "charged inr",
        "autopay of", "mandate of", "imps to", "neft to", "upi to"
    )

    private val EXPLICIT_CREDIT_VERBS = listOf(
        "credited", "credit of", "is credited", "has been credited", "was credited",
        "credited with", "credited to", "credited by", "credited in", "inward credit",
        "credited back", "settled to your", "reversed back",
        "received from", "received in", "received rs", "received ₹", "received inr",
        "recd rs", "recd ₹", "recd.", "rec'd rs", "rec'd ₹", "money received from", "payment received from",
        "you received", "you have received", "deposited to", "deposited in",
        "refund of", "refund credited", "refunded to your", "reversal credited", "reversed to",
        "cashback credited", "cashback received", "cashback of rs", "cashback of ₹", "cashback of inr",
        "salary credited", "salary of", "salary deposit", "stipend credited",
        "transferred to your", "transferred to you", "sent you", "paid you",
        "added to account", "added to your account", "added to wallet"
    )

    private val BALANCE_ONLY_MARKERS = listOf(
        "avl bal", "avail bal", "available bal", "available balance",
        "account balance", "a/c balance", "ac balance", "balance in a/c",
        "balance in account", "balance for account", "balance is rs",
        "balance is ₹", "ending balance", "updated balance", "cur bal",
        "current balance", "closing balance", "clear bal", "eff bal"
    )

    fun evaluate(
        title: String,
        body: String,
        parseResult: TransactionParseResult,
        parsedTx: ParsedBankTransaction?
    ): Decision {
        val combined = "$title $body"
        val lower = combined.lowercase()

        val nonFinancial = TransactionParser.determineNonFinancialReason(body, title)
        if (nonFinancial != null) {
            return Decision(Action.IGNORE, nonFinancial)
        }

        if (matchesPromoWithoutSettlement(lower)) {
            return Decision(Action.IGNORE, "Promotional or marketing message without settled transaction")
        }

        if (isUnsettledPaymentRequest(lower)) {
            return Decision(Action.IGNORE, "UPI/payment request — not a completed debit or credit")
        }

        val txAmount = parseResult.amount
        val avlBalance = parseResult.availableBalance
        val hasExplicitTx = hasExplicitTransactionVerb(lower)
        val hasRef = parseResult.referenceNumber.isNotBlank()
        val balanceOnly = isBalanceOnlyAlert(lower, txAmount, hasExplicitTx, hasRef)

        if (balanceOnly && avlBalance != null && avlBalance >= 0.0) {
            return Decision(
                action = Action.BALANCE_UPDATE_ONLY,
                reason = "Balance enquiry alert — updating reconciliation without approval prompt",
                balanceToApply = avlBalance
            )
        }

        if (parsedTx == null || txAmount == null || txAmount <= 0.0) {
            if (avlBalance != null && avlBalance >= 0.0 && !hasExplicitTx) {
                return Decision(
                    action = Action.BALANCE_UPDATE_ONLY,
                    reason = "Balance-only alert with no transaction amount",
                    balanceToApply = avlBalance
                )
            }
            return Decision(Action.IGNORE, "No valid transaction amount detected")
        }

        val incorrect = EntryIntegrityEngine.evaluateIncorrectness(
            amount = parseResult.amount,
            type = parseResult.transactionType,
            bankName = parseResult.bankName,
            merchant = parseResult.merchantName,
            rawText = combined
        )
        if (incorrect != null) {
            return Decision(Action.IGNORE, incorrect)
        }

        val hasMaskedAccount = parseResult.accountEnding.isNotBlank()
        if (!hasExplicitTx && !hasRef && !hasMaskedAccount) {
            return Decision(Action.IGNORE, "No explicit debit/credit verb, UTR/reference, or masked account number")
        }

        if (isPromotionalCashbackWording(lower) && !hasExplicitCreditSettlement(lower)) {
            return Decision(Action.IGNORE, "Cashback/reward promo — not a settled credit transaction")
        }

        return Decision(Action.REQUEST_USER_APPROVAL, "Valid debit/credit transaction")
    }

    fun hasExplicitTransactionVerb(lowerText: String): Boolean {
        if (EXPLICIT_DEBIT_VERBS.any { lowerText.contains(it) }) return true
        if (EXPLICIT_CREDIT_VERBS.any { lowerText.contains(it) }) return true
        if (Regex("""\b(?:dr|cr)[:.]|\b(?:dr|cr)\s""").containsMatchIn(lowerText)) return true
        if (Regex("""(?:upi|imps|neft|rtgs)[\s\:\/\-]+(?:dr|cr)""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText)) return true
        if (Regex("""\b(?:upi|imps|neft|rtgs)\s+(?:ref|txn|transaction)\b""").containsMatchIn(lowerText)) return true
        if (Regex("""\b(?:txn|transaction)\s+(?:id|ref|done|successful|completed)\b""").containsMatchIn(lowerText)) return true
        if (Regex("""\b(?:paid|sent|received)\s+(?:inr|rs\.?|₹|\$)\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText)) return true
        return false
    }

    fun isBalanceOnlyAlert(
        lowerText: String,
        transactionAmount: Double?,
        hasExplicitTx: Boolean,
        hasReference: Boolean
    ): Boolean {
        if (hasExplicitTx || hasReference) return false
        val mentionsBalance = BALANCE_ONLY_MARKERS.any { lowerText.contains(it) } ||
            (lowerText.contains("balance") && !lowerText.contains("minimum balance"))
        if (!mentionsBalance) return false
        // Balance-only: no separate payment line, or amount equals extracted balance with no verb
        return transactionAmount == null || !hasExplicitTx
    }

    private fun matchesPromoWithoutSettlement(lower: String): Boolean {
        val promoHit = PROMO_PATTERNS.any { it.containsMatchIn(lower) }
        if (!promoHit) return false

        // Uncompromising promotional markers that are NEVER actual bank debits or credits
        val strictPromos = listOf(
            "scratch card", "spin to win", "lucky draw", "win up to", "won a scratch",
            "pre-approved", "preapproved", "pre-qualified", "prequalified", "personal loan",
            "instant loan", "loan approved", "instant approval", "avail now",
            "grab now", "shop now", "book now", "order now", "buy now",
            "eligible for loan", "eligible for", "check eligibility",
            "no cost emi", "no-cost emi",
            "discount on", "instant discount", "extra off", "save up to", "save upto",
            "use code", "coupon code", "promo code", "gift card", "gift voucher",
            "deals starting", "festival sale", "flash sale",
            "sale is live", "mega sale", "weekend deal", "bill is due", "bill due",
            "bill generated", "recharge with", "recharge now", "plan expires", "pack expired",
            "data exhausted", "refer and earn", "refer & earn", "refer your friend",
            "refer friends", "invite friends", "cashback on your next", "cashback up to",
            "cashback upto", "assured cashback", "earn cashback", "get cashback",
            "win cashback", "cashback offer", "claim your", "rewards unlocked",
            "when you spend", "on spends of", "min spend", "minimum spend",
            "credited in 5 min", "credited instantly", "wallet bonus", "lounge access",
            "zero markup", "lifetime free credit card", "limit increase"
        )
        if (strictPromos.any { lower.contains(it) }) {
            return true
        }

        // Only permit through (e.g., alerts with footers like "Convert to EMI", "Earn reward points",
        // "Know more", "Click here", "T&C apply") if there is an explicit settled account/card debit or credit.
        val hasSettledAccountDebitOrCredit = Regex("""\b(?:a\/c|account|acct|card\s+(?:ending|xx|\*\*|x*\d{4}))\b.*?\b(?:debited|credited|deducted|spent|charged|withdrawn)\b""").containsMatchIn(lower) ||
            Regex("""\b(?:debited|credited|deducted|spent|charged|withdrawn)\b.*?\b(?:a\/c|account|acct|card\s+(?:ending|xx|\*\*|x*\d{4}))\b""").containsMatchIn(lower) ||
            Regex("""\b(?:debited\s+from|credited\s+to\s+(?:your\s+)?(?:a\/c|account|acct)|refund\s+credited|cashback\s+credited\s+to)\b""").containsMatchIn(lower)

        return !hasSettledAccountDebitOrCredit
    }

    private fun isPromotionalCashbackWording(lower: String): Boolean {
        return lower.contains("cashback on your next") ||
            lower.contains("cashback up to") ||
            lower.contains("cashback upto") ||
            lower.contains("assured cashback") ||
            lower.contains("earn cashback") ||
            lower.contains("get cashback") ||
            lower.contains("cashback offer") ||
            lower.contains("cashback rewards") ||
            lower.contains("win cashback") ||
            lower.contains("claim cashback") ||
            lower.contains("cashback unlocked") ||
            lower.contains("when you spend") ||
            lower.contains("on spends of") ||
            (lower.contains("cashback") && (lower.contains("next") || lower.contains("order") || lower.contains("offer") || lower.contains("upto") || lower.contains("up to") || lower.contains("t&c") || lower.contains("valid")))
    }

    private fun hasExplicitCreditSettlement(lower: String): Boolean {
        return lower.contains("cashback credited to") ||
            lower.contains("cashback received in") ||
            lower.contains("cashback of inr") ||
            lower.contains("cashback of rs") ||
            lower.contains("cashback of ₹") ||
            lower.contains("credited to your account") ||
            lower.contains("credited to your a/c") ||
            lower.contains("credited to a/c") ||
            lower.contains("credited to account") ||
            lower.contains("has been credited to")
    }

    private fun isUnsettledPaymentRequest(lower: String): Boolean {
        return UNSETTLED_REQUEST_MARKERS.any { lower.contains(it) }
    }
}
