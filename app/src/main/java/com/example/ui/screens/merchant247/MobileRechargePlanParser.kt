package com.example.ui.screens.merchant247

import androidx.compose.ui.graphics.Color
import com.example.merchant247.MobileRechargePlan
import java.util.Locale
import kotlin.math.roundToInt

enum class RechargePlanSortOption(val label: String) {
    RECOMMENDED("Recommended"),
    PRICE_LOW_HIGH("Price: Low to High"),
    PRICE_HIGH_LOW("Price: High to Low"),
    VALIDITY_HIGH_LOW("Longest Validity"),
    BEST_VALUE_PER_DAY("Best Value (₹/day)")
}

enum class ValidityBucket(val label: String) {
    UP_TO_28("Up to 28d"),
    DAYS_29_TO_56("29–56d"),
    DAYS_57_TO_90("57–90d"),
    DAYS_91_PLUS("90d+ / Annual");

    fun matches(days: Int?): Boolean {
        if (days == null || days <= 0) return false
        return when (this) {
            UP_TO_28 -> days <= 28
            DAYS_29_TO_56 -> days in 29..56
            DAYS_57_TO_90 -> days in 57..90
            DAYS_91_PLUS -> days > 90
        }
    }
}

data class OttBenefitBadge(
    val key: String,
    val displayName: String,
    val shortCode: String,
    val bgColor: Color,
    val fgColor: Color
)

data class ParsedRechargePlan(
    val raw: MobileRechargePlan,
    val amountDisplay: String,
    val normalizedCategory: String,
    val dataHeadline: String,
    val dataSubLabel: String,
    val validityShort: String,
    val validityDays: Int?,
    val pricePerDayDisplay: String?,
    val pricePerDayValue: Double?,
    val dataEstimateGb: Double,
    val is5G: Boolean,
    val isVoiceOnly: Boolean,
    val isUnlimitedCallsOrData: Boolean,
    val isDataPack: Boolean,
    val isInternational: Boolean,
    val isTopUp: Boolean,
    val isAnnual: Boolean,
    val ottBadges: List<OttBenefitBadge>,
    val benefitSummary: String,
    val ribbonLabel: String?,
    val searchIndex: String
)

data class PlanCategoryTab(
    val id: String,
    val label: String,
    val count: Int
)

data class RechargePlanFilterState(
    val sort: RechargePlanSortOption = RechargePlanSortOption.RECOMMENDED,
    val selectedValidityBuckets: Set<ValidityBucket> = emptySet(),
    val only5G: Boolean = false,
    val onlyOtt: Boolean = false,
    val onlyVoiceOnly: Boolean = false,
    val onlyUnlimited: Boolean = false,
    val onlyDataPacks: Boolean = false,
    val onlyInternational: Boolean = false,
    val selectedOttKeys: Set<String> = emptySet()
) {
    val activeFilterCount: Int
        get() = selectedValidityBuckets.size +
            selectedOttKeys.size +
            (if (only5G) 1 else 0) +
            (if (onlyOtt) 1 else 0) +
            (if (onlyVoiceOnly) 1 else 0) +
            (if (onlyUnlimited) 1 else 0) +
            (if (onlyDataPacks) 1 else 0) +
            (if (onlyInternational) 1 else 0) +
            (if (sort != RechargePlanSortOption.RECOMMENDED) 1 else 0)

    val hasContentFilters: Boolean
        get() = activeFilterCount > (if (sort != RechargePlanSortOption.RECOMMENDED) 1 else 0)
}

data class RechargeQuickChip(
    val id: String,
    val label: String,
    val isSelected: Boolean
)

object MobileRechargePlanHelper {
    const val TAB_ALL = "__ALL__"

    private data class OttRule(
        val key: String,
        val displayName: String,
        val shortCode: String,
        val regex: Regex,
        val bgColor: Color,
        val fgColor: Color
    )

    private val ottRules = listOf(
        OttRule("netflix", "Netflix", "N", Regex("""\bnetflix\b""", RegexOption.IGNORE_CASE), Color(0xFF141414), Color(0xFFE50914)),
        OttRule("hotstar", "JioHotstar", "JH", Regex("""jio\s*hotstar|hotstar""", RegexOption.IGNORE_CASE), Color(0xFF0A39A3), Color(0xFF7DD3FC)),
        OttRule("prime", "Prime Video", "PV", Regex("""prime\s*video|amazon\s*prime|\bprime\b""", RegexOption.IGNORE_CASE), Color(0xFF0077C2), Color.White),
        OttRule("xstream", "Xstream Play", "X", Regex("""xstream""", RegexOption.IGNORE_CASE), Color(0xFFB91C1C), Color.White),
        OttRule("apple_music", "Apple Music", "AM", Regex("""apple\s*music""", RegexOption.IGNORE_CASE), Color(0xFFFA243C), Color.White),
        OttRule("sonyliv", "SonyLIV", "SL", Regex("""sony\s*liv""", RegexOption.IGNORE_CASE), Color(0xFF1E293B), Color(0xFFFBBF24)),
        OttRule("zee5", "ZEE5", "Z5", Regex("""\bzee5\b""", RegexOption.IGNORE_CASE), Color(0xFF6D28D9), Color.White),
        OttRule("aha", "Aha", "aha", Regex("""\baha\b""", RegexOption.IGNORE_CASE), Color(0xFFEA580C), Color.White),
        OttRule("fancode", "FanCode", "FC", Regex("""fancode""", RegexOption.IGNORE_CASE), Color(0xFFDC2626), Color.White),
        OttRule("youtube", "YouTube", "YT", Regex("""youtube""", RegexOption.IGNORE_CASE), Color(0xFFDC2626), Color.White),
        OttRule("jiosaavn", "JioSaavn", "JS", Regex("""jio\s*saavn|saavn""", RegexOption.IGNORE_CASE), Color(0xFF059669), Color.White),
        OttRule("wynk", "Wynk", "W", Regex("""wynk""", RegexOption.IGNORE_CASE), Color(0xFFE11D48), Color.White),
        OttRule("adobe", "Adobe Express", "Ae", Regex("""adobe""", RegexOption.IGNORE_CASE), Color(0xFF111827), Color(0xFFF43F5E)),
        OttRule("canva", "Canva", "C", Regex("""canva""", RegexOption.IGNORE_CASE), Color(0xFF06B6D4), Color.White),
        OttRule("google_one", "Google One", "G1", Regex("""google\s*one""", RegexOption.IGNORE_CASE), Color(0xFF1D4ED8), Color.White),
        OttRule("discovery", "Discovery+", "D+", Regex("""discovery\+?""", RegexOption.IGNORE_CASE), Color(0xFF0F766E), Color.White),
        OttRule("sunnxt", "Sun NXT", "SN", Regex("""sun\s*nxt""", RegexOption.IGNORE_CASE), Color(0xFFB45309), Color.White),
        OttRule("lionsgate", "Lionsgate", "LG", Regex("""lionsgate""", RegexOption.IGNORE_CASE), Color(0xFF1E3A8A), Color.White),
        OttRule("jiocinema", "JioCinema", "JC", Regex("""jio\s*cinema""", RegexOption.IGNORE_CASE), Color(0xFFBE185D), Color.White),
        OttRule("hellotunes", "Hello Tunes", "HT", Regex("""hello\s*tunes""", RegexOption.IGNORE_CASE), Color(0xFF334155), Color.White),
        OttRule("perplexity", "Perplexity", "PX", Regex("""perplexity""", RegexOption.IGNORE_CASE), Color(0xFF0E7490), Color.White)
    )

    private val perDayDataRegex = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB)\s*/\s*(?:day|d)\b""", RegexOption.IGNORE_CASE)
    private val perDayWordRegex = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB)\s+per\s+day\b""", RegexOption.IGNORE_CASE)
    private val totalDataRegex = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB)\b""", RegexOption.IGNORE_CASE)
    private val daysRegex = Regex("""(\d+)\s*(?:days?|d)\b""", RegexOption.IGNORE_CASE)
    private val monthsRegex = Regex("""(\d+)\s*months?\b""", RegexOption.IGNORE_CASE)
    private val yearsRegex = Regex("""(\d+)\s*years?\b""", RegexOption.IGNORE_CASE)
    private val fiveGRegex = Regex("""\b5g\b|true\s*5g|unlimited\s*5g""", RegexOption.IGNORE_CASE)
    private val ottCountRegex = Regex("""\b(\d+)\s*(?:\+?\s*)?(?:ott|apps)\b""", RegexOption.IGNORE_CASE)

    fun parseAll(plans: List<MobileRechargePlan>): List<ParsedRechargePlan> {
        val parsed = plans.map(::parse)
        // Find the single best annual/long-validity ₹/day value plan to subtly highlight (only when ≥4 plans exist)
        val bestValueCandidate = if (parsed.size >= 4) {
            parsed.filter { (it.validityDays ?: 0) >= 28 && it.pricePerDayValue != null && !it.isDataPack && !it.isTopUp && !it.isInternational }
                .minByOrNull { it.pricePerDayValue ?: Double.MAX_VALUE }
        } else null

        return if (bestValueCandidate != null) {
            parsed.map { item ->
                if (item === bestValueCandidate && item.ribbonLabel == null) {
                    item.copy(ribbonLabel = "BEST ₹/DAY VALUE")
                } else {
                    item
                }
            }
        } else {
            parsed
        }
    }

    fun parse(plan: MobileRechargePlan): ParsedRechargePlan {
        val desc = plan.description.trim()
        val cat = plan.category.trim()
        val combined = "$cat $desc"
        val combinedLower = combined.lowercase(Locale.US)

        val amountDisplay = if (plan.amount % 1.0 == 0.0) {
            plan.amount.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", plan.amount).trimEnd('0').trimEnd('.')
        }

        val normalizedCategory = normalizeCategoryName(cat, desc)
        val validityDays = parseValidityDays(plan.validity)
        val validityShort = formatValidityShort(plan.validity, validityDays)

        val is5G = fiveGRegex.containsMatchIn(combined)
        val isInternational = combinedLower.contains("roaming") ||
            combinedLower.contains("international") ||
            Regex("""\bisd\b|\bworks in\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined)
        val isTopUp = cat.contains("top", ignoreCase = true) ||
            cat.contains("voucher", ignoreCase = true) ||
            combinedLower.contains("talktime") && !combinedLower.contains("unlimited")

        val isExplicitVoiceOnly = combinedLower.contains("voice only") ||
            combinedLower.contains("voice-only") ||
            cat.contains("trai", ignoreCase = true) && !totalDataRegex.containsMatchIn(desc)

        val perDayMatch = perDayDataRegex.find(desc) ?: perDayWordRegex.find(desc)
        val totalMatch = totalDataRegex.find(desc)
        val hasUnlimitedData = Regex("""unlimited\s*(?:4g\s*(?:&|and)\s*5g\s*|5g\s*|4g\s*)?data""", RegexOption.IGNORE_CASE).containsMatchIn(desc)
        val hasUnlimitedVoice = Regex("""unlimited\s*(?:voice|calls?|calling)""", RegexOption.IGNORE_CASE).containsMatchIn(desc)

        val isVoiceOnly = isExplicitVoiceOnly ||
            (hasUnlimitedVoice && perDayMatch == null && totalMatch == null && !hasUnlimitedData && !isInternational && !isTopUp)

        val isDataPack = !isInternational && !isTopUp && !isVoiceOnly && (
            normalizedCategory.equals("Data Packs", ignoreCase = true) ||
                ((perDayMatch != null || totalMatch != null) && !hasUnlimitedVoice && !combinedLower.contains("calls") && !combinedLower.contains("voice") && !combinedLower.contains("sms"))
            )

        val isUnlimitedCallsOrData = !isTopUp && (hasUnlimitedData || hasUnlimitedVoice || combinedLower.contains("unlimited"))
        val isAnnual = (validityDays ?: 0) >= 330

        val dataHeadline: String
        val dataSubLabel: String
        val dataEstimateGb: Double

        when {
            perDayMatch != null -> {
                val num = perDayMatch.groupValues[1]
                val unit = perDayMatch.groupValues[2].uppercase(Locale.US)
                dataHeadline = "$num$unit/day"
                dataSubLabel = if (is5G) "data • 5G" else "data"
                val gbPerDay = if (unit == "MB") (num.toDoubleOrNull() ?: 0.0) / 1024.0 else (num.toDoubleOrNull() ?: 0.0)
                dataEstimateGb = gbPerDay * (validityDays ?: 28)
            }
            hasUnlimitedData -> {
                dataHeadline = if (is5G) "Unlimited 5G" else "Unlimited"
                dataSubLabel = "data"
                dataEstimateGb = 9999.0
            }
            totalMatch != null -> {
                val num = totalMatch.groupValues[1]
                val unit = totalMatch.groupValues[2].uppercase(Locale.US)
                dataHeadline = "$num$unit"
                dataSubLabel = if (is5G) "data • 5G" else "data"
                dataEstimateGb = if (unit == "MB") (num.toDoubleOrNull() ?: 0.0) / 1024.0 else (num.toDoubleOrNull() ?: 0.0)
            }
            isVoiceOnly -> {
                dataHeadline = "Unlimited Voice"
                dataSubLabel = "benefits"
                dataEstimateGb = 0.0
            }
            isTopUp -> {
                val talktime = Regex("""(?:talktime|tt)\s*(?:of\s*)?(?:rs\.?|₹)?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(desc)
                dataHeadline = talktime?.let { "₹${it.groupValues[1]} TT" } ?: "Top-up"
                dataSubLabel = "talktime"
                dataEstimateGb = 0.0
            }
            else -> {
                dataHeadline = if (is5G) "5G Plan" else if (isUnlimitedCallsOrData) "Unlimited" else "Combo"
                dataSubLabel = "benefits"
                dataEstimateGb = 0.0
            }
        }

        val ottBadges = ottRules.filter { it.regex.containsMatchIn(desc) }.map {
            OttBenefitBadge(
                key = it.key,
                displayName = it.displayName,
                shortCode = it.shortCode,
                bgColor = it.bgColor,
                fgColor = it.fgColor
            )
        }

        val benefitSummary = buildBenefitSummary(desc, ottBadges, isInternational, isVoiceOnly)

        val pricePerDayValue = if (validityDays != null && validityDays >= 7 && plan.amount > 0 && !isTopUp) {
            plan.amount / validityDays.toDouble()
        } else null
        val pricePerDayDisplay = pricePerDayValue?.let { rate ->
            if (rate >= 10.0) "₹${rate.roundToInt()}/day"
            else "₹${String.format(Locale.US, "%.1f", rate)}/day"
        }

        val ribbonLabel = when {
            isVoiceOnly -> "VOICE ONLY PLAN"
            isInternational -> "INTL ROAMING"
            isAnnual -> "ANNUAL PLAN"
            is5G && !isDataPack -> "UNLIMITED 5G"
            isDataPack -> "DATA PACK"
            isTopUp -> "TOP-UP VOUCHER"
            else -> null
        }

        val searchIndex = buildString {
            append(amountDisplay).append(' ')
            append(validityShort).append(' ')
            append(plan.validity).append(' ')
            append(normalizedCategory).append(' ')
            append(cat).append(' ')
            append(desc).append(' ')
            ottBadges.forEach { append(it.displayName).append(' ') }
            if (is5G) append("5g true 5g ")
            if (isVoiceOnly) append("voice only trai ")
            if (isInternational) append("roaming international isd ")
        }.lowercase(Locale.US)

        return ParsedRechargePlan(
            raw = plan,
            amountDisplay = amountDisplay,
            normalizedCategory = normalizedCategory,
            dataHeadline = dataHeadline,
            dataSubLabel = dataSubLabel,
            validityShort = validityShort,
            validityDays = validityDays,
            pricePerDayDisplay = pricePerDayDisplay,
            pricePerDayValue = pricePerDayValue,
            dataEstimateGb = dataEstimateGb,
            is5G = is5G,
            isVoiceOnly = isVoiceOnly,
            isUnlimitedCallsOrData = isUnlimitedCallsOrData,
            isDataPack = isDataPack,
            isInternational = isInternational,
            isTopUp = isTopUp,
            isAnnual = isAnnual,
            ottBadges = ottBadges,
            benefitSummary = benefitSummary,
            ribbonLabel = ribbonLabel,
            searchIndex = searchIndex
        )
    }

    fun normalizeCategoryName(rawCategory: String, description: String): String {
        val c = rawCategory.trim().lowercase(Locale.US)
        val d = description.lowercase(Locale.US)
        return when {
            c.contains("roam") || c.contains("international") -> "Intl Roaming"
            c.contains("isd") -> "ISD"
            c.contains("top") || c.contains("voucher") || c == "fulltt" -> "Top-Ups"
            c.contains("data") || c.contains("3g") || c.contains("4g") || c.contains("addon") || c.contains("add-on") -> "Data Packs"
            c.contains("trai") || c.contains("voice") || d.contains("voice only") -> "Voice Only"
            c.contains("annual") || c.contains("yearly") -> "Annual"
            c.contains("unlimited") || c.contains("hero") || c.contains("true") -> "Unlimited"
            c.contains("recommend") || c.contains("popular") || c.contains("combo") || c.contains("best") || c.contains("hot") -> "Recommended"
            c.contains("cricket") || c.contains("sport") || c.contains("entertainment") || c.contains("ott") -> "Entertainment"
            c.contains("value") || c.contains("saver") -> "Value"
            c.isBlank() || c == "plans" || c == "other" || c == "others" -> "Others"
            else -> rawCategory.trim().split(Regex("\\s+")).joinToString(" ") { word ->
                word.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
            }
        }
    }

    fun parseValidityDays(validity: String): Int? {
        val v = validity.trim()
        if (v.isBlank() || v.contains("existing", ignoreCase = true) || v.contains("na", ignoreCase = true)) {
            return null
        }
        yearsRegex.find(v)?.let { return (it.groupValues[1].toIntOrNull() ?: return@let) * 365 }
        monthsRegex.find(v)?.let { return (it.groupValues[1].toIntOrNull() ?: return@let) * 30 }
        daysRegex.find(v)?.let { return it.groupValues[1].toIntOrNull() }
        if (v.contains("calendar month", ignoreCase = true) || v.contains("1 month", ignoreCase = true)) return 30
        if (v.contains("year", ignoreCase = true)) return 365
        return v.filter(Char::isDigit).toIntOrNull()?.takeIf { it in 1..1500 }
    }

    private fun formatValidityShort(raw: String, days: Int?): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.equals("Standard validity", ignoreCase = true)) {
            return "Standard"
        }
        if (trimmed.contains("calendar month", ignoreCase = true)) return "Calendar Month"
        if (trimmed.contains("existing", ignoreCase = true)) return "Existing Plan"
        if (days != null && days >= 365 && days % 365 == 0) {
            val yrs = days / 365
            return if (yrs == 1) "365 days" else "$yrs years"
        }
        return if (days != null && trimmed.length > 16) "$days days" else trimmed
    }

    private fun buildBenefitSummary(
        description: String,
        ottBadges: List<OttBenefitBadge>,
        isInternational: Boolean,
        isVoiceOnly: Boolean
    ): String {
        val worksIn = Regex("""works in [^.|\n]{3,42}""", RegexOption.IGNORE_CASE).find(description)?.value?.trim()
        if (isInternational && worksIn != null) return worksIn
        if (ottBadges.isNotEmpty()) {
            val firstNames = ottBadges.take(2).joinToString(", ") { it.displayName }
            val remaining = ottBadges.size - 2
            return if (remaining > 0) "$firstNames + $remaining more" else firstNames
        }
        val ottCount = ottCountRegex.find(description)?.groupValues?.get(1)?.toIntOrNull()
        if (ottCount != null && ottCount > 0) {
            return "Includes $ottCount OTT / partner apps"
        }
        if (isVoiceOnly) {
            val sms = Regex("""(\d+)\s*sms(?:\s*/\s*day)?""", RegexOption.IGNORE_CASE).find(description)?.value
            return if (sms != null) "Unlimited voice • $sms" else "Unlimited voice calls"
        }
        return description
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { "Tap more for complete plan benefits" }
    }

    fun buildCategoryTabs(parsedPlans: List<ParsedRechargePlan>): List<PlanCategoryTab> {
        if (parsedPlans.isEmpty()) return emptyList()
        val preferredOrder = listOf(
            "Recommended", "Unlimited", "Data Packs", "Voice Only",
            "Value", "Entertainment", "Annual", "Top-Ups", "Intl Roaming", "ISD", "Others"
        )
        val grouped = parsedPlans.groupBy { it.normalizedCategory }
        val sortedCategories = grouped.keys.sortedWith(
            compareBy<String> {
                val idx = preferredOrder.indexOf(it)
                if (idx == -1) preferredOrder.size else idx
            }.thenBy { it }
        )
        val tabs = mutableListOf(
            PlanCategoryTab(id = TAB_ALL, label = "All Plans", count = parsedPlans.size)
        )
        sortedCategories.forEach { cat ->
            tabs.add(PlanCategoryTab(id = cat, label = cat, count = grouped[cat]?.size ?: 0))
        }
        return tabs
    }

    fun buildAvailableOttOptions(parsedPlans: List<ParsedRechargePlan>): List<OttBenefitBadge> {
        val counts = mutableMapOf<String, Int>()
        val firstSeen = mutableMapOf<String, OttBenefitBadge>()
        parsedPlans.forEach { plan ->
            plan.ottBadges.forEach { badge ->
                counts[badge.key] = (counts[badge.key] ?: 0) + 1
                firstSeen.putIfAbsent(badge.key, badge)
            }
        }
        return counts.entries
            .sortedByDescending { it.value }
            .mapNotNull { firstSeen[it.key] }
    }

    fun buildQuickChips(
        allPlans: List<ParsedRechargePlan>,
        filter: RechargePlanFilterState
    ): List<RechargeQuickChip> {
        val chips = mutableListOf<RechargeQuickChip>()
        if (allPlans.any { it.is5G }) {
            chips.add(RechargeQuickChip("5g", "5G Plans", filter.only5G))
        }
        if (allPlans.any { it.validityDays in 27..30 }) {
            chips.add(RechargeQuickChip("v_28", "28 days", ValidityBucket.UP_TO_28 in filter.selectedValidityBuckets))
        }
        if (allPlans.any { it.validityDays in 57..90 }) {
            chips.add(RechargeQuickChip("v_84", "84 days", ValidityBucket.DAYS_57_TO_90 in filter.selectedValidityBuckets))
        }
        if (allPlans.any { (it.validityDays ?: 0) >= 300 }) {
            chips.add(RechargeQuickChip("v_365", "365 days", ValidityBucket.DAYS_91_PLUS in filter.selectedValidityBuckets))
        }
        if (allPlans.any { it.ottBadges.isNotEmpty() }) {
            chips.add(RechargeQuickChip("ott", "OTT Plans", filter.onlyOtt))
        }
        if (allPlans.any { it.isVoiceOnly }) {
            chips.add(RechargeQuickChip("voice", "Voice Only", filter.onlyVoiceOnly))
        }
        val topOtts = buildAvailableOttOptions(allPlans).take(3)
        topOtts.forEach { ott ->
            chips.add(RechargeQuickChip("ott_${ott.key}", ott.displayName, ott.key in filter.selectedOttKeys))
        }
        return chips
    }

    fun toggleQuickChip(current: RechargePlanFilterState, chipId: String): RechargePlanFilterState {
        return when {
            chipId == "5g" -> current.copy(only5G = !current.only5G)
            chipId == "ott" -> current.copy(onlyOtt = !current.onlyOtt)
            chipId == "voice" -> current.copy(onlyVoiceOnly = !current.onlyVoiceOnly)
            chipId == "v_28" -> current.copy(selectedValidityBuckets = current.selectedValidityBuckets.toggle(ValidityBucket.UP_TO_28))
            chipId == "v_84" -> current.copy(selectedValidityBuckets = current.selectedValidityBuckets.toggle(ValidityBucket.DAYS_57_TO_90))
            chipId == "v_365" -> current.copy(selectedValidityBuckets = current.selectedValidityBuckets.toggle(ValidityBucket.DAYS_91_PLUS))
            chipId.startsWith("ott_") -> {
                val key = chipId.removePrefix("ott_")
                current.copy(selectedOttKeys = current.selectedOttKeys.toggle(key))
            }
            else -> current
        }
    }

    private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

    fun filterAndSort(
        plans: List<ParsedRechargePlan>,
        selectedTabId: String,
        filter: RechargePlanFilterState,
        searchQuery: String
    ): List<ParsedRechargePlan> {
        val q = searchQuery.trim().lowercase(Locale.US)
        val filtered = plans.filter { plan ->
            val matchesTab = selectedTabId == TAB_ALL || q.isNotBlank() || plan.normalizedCategory == selectedTabId
            val matchesQuery = q.isBlank() || q.split(Regex("\\s+")).all { token ->
                token.isBlank() || plan.searchIndex.contains(token)
            }
            val matchesValidity = filter.selectedValidityBuckets.isEmpty() ||
                filter.selectedValidityBuckets.any { it.matches(plan.validityDays) }
            val matches5G = !filter.only5G || plan.is5G
            val matchesOtt = !filter.onlyOtt || plan.ottBadges.isNotEmpty()
            val matchesVoice = !filter.onlyVoiceOnly || plan.isVoiceOnly
            val matchesUnlimited = !filter.onlyUnlimited || plan.isUnlimitedCallsOrData
            val matchesData = !filter.onlyDataPacks || plan.isDataPack
            val matchesIntl = !filter.onlyInternational || plan.isInternational
            val matchesOttApps = filter.selectedOttKeys.isEmpty() ||
                plan.ottBadges.any { it.key in filter.selectedOttKeys }

            matchesTab && matchesQuery && matchesValidity && matches5G && matchesOtt &&
                matchesVoice && matchesUnlimited && matchesData && matchesIntl && matchesOttApps
        }

        return when (filter.sort) {
            RechargePlanSortOption.RECOMMENDED -> filtered
            RechargePlanSortOption.PRICE_LOW_HIGH -> filtered.sortedBy { it.raw.amount }
            RechargePlanSortOption.PRICE_HIGH_LOW -> filtered.sortedByDescending { it.raw.amount }
            RechargePlanSortOption.VALIDITY_HIGH_LOW -> filtered.sortedWith(
                compareByDescending<ParsedRechargePlan> { it.validityDays ?: -1 }
                    .thenBy { it.raw.amount }
            )
            RechargePlanSortOption.BEST_VALUE_PER_DAY -> filtered.sortedWith(
                compareBy<ParsedRechargePlan> { it.pricePerDayValue ?: Double.MAX_VALUE }
                    .thenByDescending { it.validityDays ?: 0 }
            )
        }
    }
}
