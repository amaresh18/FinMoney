package com.example.merchant247

/**
 * Organizes Bharat Connect (BBPS) categories and individual billers so the most popular,
 * everyday billers always appear first and rare/niche billers appear at the bottom —
 * without hiding or dropping any biller.
 */
enum class BbpsBillerTier(val rank: Int, val sectionTitle: String) {
    SAVED(0, "Your Saved Billers"),
    POPULAR(1, "Popular Billers"),
    STANDARD(2, "All Billers"),
    RARE(3, "More & Regional Billers")
}

enum class BbpsCategoryTier(val rank: Int) {
    POPULAR(0),
    USEFUL(1),
    RARE(2)
}

data class RankedBbpsBiller(
    val biller: BbpsBiller,
    val tier: BbpsBillerTier,
    val priorityScore: Int
)

object BbpsCatalogOrganizer {

    private data class KeywordRank(val keywords: List<String>, val rank: Int, val tier: BbpsCategoryTier)

    // Ordered from most popular everyday bills (Amazon Pay top 12) down to rare specialized BBPS categories
    private val CATEGORY_RANK_RULES = listOf(
        // Top 12 everyday Pay Bills categories (matches Amazon Pay visual priority)
        KeywordRank(listOf("electricity", "power"), 10, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("lpg", "cylinder"), 20, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("credit card"), 30, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("mobile postpaid", "postpaid"), 40, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("insurance", "lic"), 50, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("broadband", "internet", "fiber"), 60, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("piped gas", "gas"), 70, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("water"), 80, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("loan", "emi", "repayment"), 90, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("landline"), 100, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("subscription", "ott"), 110, BbpsCategoryTier.POPULAR),
        KeywordRank(listOf("cable"), 120, BbpsCategoryTier.POPULAR),

        // Recharge & frequently used secondary categories
        KeywordRank(listOf("mobile prepaid", "prepaid"), 130, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("dth"), 140, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("fastag"), 150, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("ncmc", "metro", "transit"), 160, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("education", "school", "college", "tuition"), 170, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("municipal tax", "property tax"), 180, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("housing society", "apartment", "society"), 190, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("rental", "rent"), 200, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("prepaid meter"), 210, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("ev recharge", "electric vehicle", "ev "), 220, BbpsCategoryTier.USEFUL),
        KeywordRank(listOf("municipal service", "municipal"), 230, BbpsCategoryTier.USEFUL),

        // Rare / specialized categories at the bottom (always visible, never dropped)
        KeywordRank(listOf("hospital", "pathology", "health"), 300, BbpsCategoryTier.RARE),
        KeywordRank(listOf("recurring deposit", "rd "), 310, BbpsCategoryTier.RARE),
        KeywordRank(listOf("national pension", "nps"), 320, BbpsCategoryTier.RARE),
        KeywordRank(listOf("mutual fund", "investment"), 330, BbpsCategoryTier.RARE),
        KeywordRank(listOf("fleet card", "fleet"), 340, BbpsCategoryTier.RARE),
        KeywordRank(listOf("e-challan", "challan", "traffic"), 350, BbpsCategoryTier.RARE),
        KeywordRank(listOf("club", "association"), 360, BbpsCategoryTier.RARE),
        KeywordRank(listOf("donation", "charity", "temple"), 370, BbpsCategoryTier.RARE),
        KeywordRank(listOf("agent collection", "collection"), 380, BbpsCategoryTier.RARE)
    )

    // Widely-used pan-India and flagship state billers ranked in priority order
    private val POPULAR_BILLER_PATTERNS: List<Pair<String, Int>> = listOf(
        // Major Electricity Boards / DISCOMs
        "tgspdcl" to 10, "tsspdcl" to 10, "tgnpdcl" to 11, "tsnpdcl" to 11,
        "then00000telpr" to 10,
        "bescom" to 12, "msedcl" to 13, "mahavitaran" to 13,
        "tata power" to 14, "adani electricity" to 15,
        "bses rajdhani" to 16, "bses yamuna" to 17, "bses" to 18,
        "torrent power" to 19, "cesc" to 20, "tangedco" to 21, "kseb" to 22,
        "uppcl" to 23, "pspcl" to 24, "wbsedcl" to 25,
        "apspdcl" to 26, "apepdcl" to 26, "apcpdcl" to 26,
        "dhbvn" to 27, "uhbvn" to 27, "jvvnl" to 28, "avvnl" to 28, "jdvvnl" to 28,
        "mgvcl" to 29, "ugvcl" to 29, "pgvcl" to 29, "dgvcl" to 29,
        "nbpdcl" to 30, "sbpdcl" to 30, "apdcl" to 31, "tpcodl" to 32,

        // Major Telecom, Broadband, Postpaid & DTH
        "jio" to 10, "airtel" to 11, "vi " to 12, "vodafone" to 12, "bsnl" to 13,
        "act fibernet" to 14, "act broadband" to 14, "hathway" to 15, "excitel" to 16, "spectra" to 17,
        "tata play" to 10, "tata sky" to 10, "dish tv" to 12, "sun direct" to 13, "d2h" to 14, "videocon" to 14,

        // Major Banks, Credit Cards, Loans & FASTag
        "hdfc" to 10, "icici" to 11, "sbi" to 12, "state bank" to 12,
        "axis bank" to 13, "axis " to 13, "kotak" to 14,
        "au small finance" to 15, "au bank" to 15,
        "idfc first" to 16, "idfc" to 16, "indusind" to 17,
        "rbl bank" to 18, "yes bank" to 19, "american express" to 20, "amex" to 20,
        "onecard" to 21, "federal bank" to 22, "bank of baroda" to 23, "canara" to 24,
        "punjab national" to 25, "pnb" to 25, "union bank" to 26, "hsbc" to 27, "standard chartered" to 28,
        "bajaj finance" to 14, "bajaj finserv" to 14, "muthoot" to 18, "tata capital" to 19,
        "l&t finance" to 20, "home credit" to 21, "shriram" to 22, "manappuram" to 23, "nhai" to 15,

        // Major LPG & Piped Gas
        "indane" to 10, "indian oil" to 10, "hp gas" to 11, "bharat gas" to 12,
        "indraprastha gas" to 13, "igl" to 13, "mahanagar gas" to 14, "mgl" to 14,
        "adani total gas" to 15, "adani gas" to 15, "gujarat gas" to 16, "bhagyanagar gas" to 17, "gail gas" to 18,

        // Major Insurance
        "life insurance corporation" to 10, "lic of india" to 10, "lic " to 10,
        "icici prudential" to 11, "hdfc life" to 12, "sbi life" to 13,
        "kotak life" to 14, "aditya birla" to 14,
        "max life" to 15, "bajaj allianz" to 16, "tata aia" to 17, "star health" to 18,
        "care health" to 19, "niva bupa" to 20, "new india assurance" to 21,
        "pnb metlife" to 22, "canara hsbc" to 22, "reliance nippon" to 23,
        "acko" to 24, "go digit" to 25, "shriram life" to 26,

        // Major Water Boards & OTT
        "delhi jal" to 12, "bwssb" to 13, "hmwssb" to 14, "hyderabad metropolitan water" to 14,
        "chennai metro water" to 15, "mcgm" to 16, "bmc" to 16,
        "amazon prime" to 12, "netflix" to 13, "hotstar" to 14, "sony liv" to 15, "zee5" to 16, "spotify" to 17
    )

    private val RARE_BILLER_HINTS = listOf(
        "cooperative", "co-operative", "co-op", "rural", "gramin", "panchayat",
        "society", "association", "club", "trust", "foundation", "charity", "temple",
        "church", "school", "academy", "college", "institute", "microfinance",
        "nidhi", "samiti", "parishad", "cantonment", "nagarpalika", "nagar palika",
        "municipal council", "local cable", "pathlab", "hospital", "clinic"
    )

    /**
     * Adjusts score within the same insurer/brand so everyday Renewal / Regular bills
     * appear ahead of First Premium / New Policy proposal billers.
     */
    private fun variantPriorityDelta(hayLower: String): Int = when {
        hayLower.contains("renewal") || hayLower.contains("regular premium") -> -2
        hayLower.contains("first premium") ||
            hayLower.contains("new business") ||
            hayLower.contains("new policy") ||
            hayLower.contains("proposal") -> 10
        else -> 0
    }

    /**
     * Returns a short distinguishing tag when an insurer or lender exposes separate BBPS billers
     * for different payment stages (e.g. Renewal vs First Premium).
     */
    fun billerVariantBadge(billerName: String): String? {
        val lower = billerName.trim().lowercase()
        return when {
            lower.contains("renewal") -> "Renewal"
            lower.contains("first premium") ||
                lower.contains("new business") ||
                lower.contains("new policy") ||
                lower.contains("proposal") -> "1st Premium"
            else -> null
        }
    }

    fun isFirstPremiumBiller(billerName: String): Boolean {
        val lower = billerName.trim().lowercase()
        return lower.contains("first premium") ||
            lower.contains("new business") ||
            lower.contains("new policy") ||
            lower.contains("proposal")
    }

    /**
     * Finds the matching Renewal biller for a selected First Premium / New Policy biller
     * from the loaded category/search list so users can switch with a single tap.
     */
    fun findRenewalCounterpart(selected: BbpsBiller, billers: List<BbpsBiller>): BbpsBiller? {
        if (!isFirstPremiumBiller(selected.billerName)) return null
        val normalizedPrefix = selected.billerName
            .lowercase()
            .replace("first premium", "")
            .replace("new business", "")
            .replace("new policy", "")
            .replace("proposal", "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val significantTokens = normalizedPrefix.split(" ")
            .filter { it.length >= 3 && it !in setOf("life", "insurance", "general", "ltd", "limited", "india") }
        val renewalCandidates = billers.filter { candidate ->
            !candidate.billerId.equals(selected.billerId, ignoreCase = true) &&
                candidate.billerName.contains("renewal", ignoreCase = true)
        }
        if (renewalCandidates.isEmpty()) return null
        return renewalCandidates.firstOrNull { candidate ->
            val candLower = candidate.billerName.lowercase()
            significantTokens.isNotEmpty() && significantTokens.all { tok -> candLower.contains(tok) }
        } ?: renewalCandidates.firstOrNull { candidate ->
            val firstToken = significantTokens.firstOrNull() ?: return@firstOrNull false
            candidate.billerName.contains(firstToken, ignoreCase = true)
        }
    }

    fun categoryRank(name: String, slug: String = ""): Pair<Int, BbpsCategoryTier> {
        val hay = "${name.trim()} ${slug.trim()}".lowercase()
        if (hay.isBlank()) return 999 to BbpsCategoryTier.RARE
        for (rule in CATEGORY_RANK_RULES) {
            if (rule.keywords.any { kw -> hay.contains(kw) }) {
                return rule.rank to rule.tier
            }
        }
        return 900 to BbpsCategoryTier.RARE
    }

    fun sortCategoriesByPopularity(categories: List<BbpsCategory>): List<BbpsCategory> {
        return categories.sortedWith(
            compareBy<BbpsCategory>(
                { categoryRank(it.name, it.slug).first },
                { it.name.lowercase() }
            )
        )
    }

    fun classifyBiller(
        biller: BbpsBiller,
        savedBillerIds: Set<String> = emptySet()
    ): RankedBbpsBiller {
        val normalizedId = biller.billerId.trim().uppercase()
        if (normalizedId.isNotBlank() && savedBillerIds.any { it.equals(normalizedId, ignoreCase = true) }) {
            return RankedBbpsBiller(biller, BbpsBillerTier.SAVED, 0)
        }

        val hay = "${biller.billerName} ${biller.billerId}".lowercase()
        val cov = biller.coverage.trim().uppercase()
        val variantDelta = variantPriorityDelta(hay)

        // Check major/popular national & flagship state billers first
        var bestPopularScore: Int? = null
        for ((pattern, score) in POPULAR_BILLER_PATTERNS) {
            if (hay.contains(pattern)) {
                if (bestPopularScore == null || score < bestPopularScore) {
                    bestPopularScore = score
                }
            }
        }
        if (bestPopularScore != null) {
            // Demote obvious rare sub-entities (e.g., a tiny cooperative with "bank" in its name) only if not matched explicitly
            return RankedBbpsBiller(biller, BbpsBillerTier.POPULAR, bestPopularScore * 10 + variantDelta)
        }

        // Explicitly rare/niche billers go to the bottom tier
        if (RARE_BILLER_HINTS.any { hint -> hay.contains(hint) }) {
            return RankedBbpsBiller(biller, BbpsBillerTier.RARE, 8000 + variantDelta)
        }

        // Pan-India billers are generally more broadly useful than hyper-local ones
        if (cov == "IND" || cov == "INDIA" || cov == "PAN INDIA" || cov == "ALL INDIA") {
            return RankedBbpsBiller(biller, BbpsBillerTier.STANDARD, 2000 + variantDelta)
        }

        // State/city billers sit above rare/unclassified ones
        if (cov.isNotBlank()) {
            return RankedBbpsBiller(biller, BbpsBillerTier.STANDARD, 4000 + variantDelta)
        }

        return RankedBbpsBiller(biller, BbpsBillerTier.RARE, 9000 + variantDelta)
    }

    /**
     * Sorts ALL billers so saved & popular billers appear first, standard regional billers in the middle,
     * and rare/niche billers at the bottom — preserving 100% of billers.
     */
    fun sortBillersByPopularity(
        billers: List<BbpsBiller>,
        savedBillerIds: Set<String> = emptySet()
    ): List<RankedBbpsBiller> {
        return billers
            .distinctBy { it.billerId }
            .map { classifyBiller(it, savedBillerIds) }
            .sortedWith(
                compareBy<RankedBbpsBiller>(
                    { it.tier.rank },
                    { it.priorityScore },
                    { it.biller.billerName.lowercase() }
                )
            )
    }
}
