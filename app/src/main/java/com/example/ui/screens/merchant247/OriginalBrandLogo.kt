package com.example.ui.screens.merchant247

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.merchant247.BbpsBrandLogoResolver
import com.example.merchant247.BbpsBiller
import com.example.merchant247.PrefetchedBillItem
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import com.example.ui.theme.IndBorder
import java.util.Locale

private fun hasWord(text: String, word: String): Boolean =
    Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(text)

/**
 * Resolves a merchant, utility board, telecom operator, bank, insurer, OTT, or transit provider
 * to its bundled original brand drawable ([R.drawable].brand_*).
 */
@DrawableRes
fun resolveOriginalBrandDrawable(
    nameOrId: String,
    categoryHint: String = ""
): Int? {
    val name = nameOrId.trim().lowercase(Locale.US)
    val hint = categoryHint.trim().lowercase(Locale.US)
    val hay = "$name $hint".trim()
    if (hay.isBlank()) return null

    // 0. Dedicated Insurance / Asset Management subsidiaries that have their own official brand marks
    // MUST NOT inherit their parent bank's logo (resolved cleanly via OfficialBrandLogoDirectory or partner URL).
    if (name.contains("icici prudential") || name.contains("icici pru") || name.contains("icici lombard") ||
        name.contains("hdfc life") || name.contains("hdfc standard life") || name.contains("hdfc ergo") ||
        name.contains("sbi life") || name.contains("sbi general") ||
        name.contains("kotak life") || name.contains("kotak mahindra life") || name.contains("kotak general") ||
        name.contains("bajaj allianz") || name.contains("tata aia") || name.contains("tata aig") ||
        (name.contains("adani") && (name.contains("gas") || hint.contains("gas")))
    ) {
        return null
    }

    // 1. Specific multi-word or exact brand names BEFORE broad parent names (e.g. Axis Max Life before Axis, Tata Play before Tata Power)
    return when {
        // Insurance with bundled original drawables (BEFORE parent banks like Axis)
        name.contains("star health") -> R.drawable.brand_star_health
        name.contains("max life") || name.contains("axis max life") -> R.drawable.brand_max_life
        name.contains("life insurance corporation") || name.contains("lic of india") ||
            name == "lic" || name.startsWith("lic ") || name == "life insurance" -> R.drawable.brand_lic

        // OTT / Digital Subscriptions (BEFORE Jio telecom / Amazon shopping)
        name.contains("hotstar") || name.contains("novi digital") || name.contains("disney+") || name.contains("disney plus") -> R.drawable.brand_hotstar
        name.contains("netflix") -> R.drawable.brand_netflix
        name.contains("prime video") || name.contains("amazon prime") -> R.drawable.brand_prime_video
        name.contains("sonyliv") || name.contains("sony liv") || name.contains("culver max") -> R.drawable.brand_sonyliv
        name.contains("spotify") -> R.drawable.brand_spotify
        name.contains("youtube") -> R.drawable.brand_youtube
        name.contains("zee5") || name.contains("zee 5") -> R.drawable.brand_zee5
        name.contains("microsoft") || name.contains("office 365") || name.contains("m365") -> R.drawable.brand_microsoft_365
        name.contains("quickheal") || name.contains("quick heal") -> R.drawable.brand_quickheal
        name.contains("google play") -> R.drawable.brand_google_play
        (hasWord(name, "apple") || name.contains("itunes")) && !name.contains("pineapple") -> R.drawable.brand_apple
        name.contains("sun nxt") -> R.drawable.brand_sun_direct

        // DTH & Cable TV
        name.contains("tata play") || name.contains("tata sky") -> R.drawable.brand_tata_play
        name.contains("dish tv") || name.contains("dishtv") -> R.drawable.brand_dish_tv
        name.contains("sun direct") -> R.drawable.brand_sun_direct
        name.contains("d2h") || name.contains("videocon") -> R.drawable.brand_d2h

        // Electricity Boards (DISCOMs)
        name.contains("tata power") -> R.drawable.brand_tata_power
        name.contains("bescom") || name.contains("bangalore electricity") -> R.drawable.brand_bescom
        name.contains("msedcl") || name.contains("mahavitaran") -> R.drawable.brand_msedcl
        name.contains("tgnpdcl") || name.contains("tsnpdcl") || name.contains("npdcl") ||
            name.contains("northern power") || name.contains("tgnp") -> R.drawable.brand_tgnpdcl
        name.contains("tgspdcl") || name.contains("tsspdcl") ||
            (name.contains("southern power") && (name.contains("telangana") || name.contains("ts") || name.contains("tg"))) ||
            name.contains("then00000telpr") -> R.drawable.brand_tgspdcl
        name.contains("adani") -> R.drawable.brand_adani_electricity
        name.contains("bses") || name.contains("brpl") || name.contains("bypl") -> R.drawable.brand_bses
        name.contains("torrent") -> R.drawable.brand_torrent_power
        name.contains("cesc") && !name.contains("mysore") -> R.drawable.brand_cesc
        name.contains("tangedco") || name.contains("tneb") || name.contains("tnpdcl") -> R.drawable.brand_tangedco
        name.contains("kseb") || name.contains("kerala state electricity") -> R.drawable.brand_kseb
        name.contains("uppcl") || name.contains("mvvnl") || name.contains("pvvnl") ||
            name.contains("dvvnl") || name.contains("puvvnl") -> R.drawable.brand_uppcl

        // Broadband / Fiber (strict word boundaries so "Activline" does not match ACT Fibernet)
        hasWord(name, "act") ||
            name.contains("act fibernet") ||
            name.contains("act broadband") ||
            name.contains("act corp") ||
            name.contains("atria convergence") -> R.drawable.brand_act_fibernet
        name.contains("hathway") -> R.drawable.brand_hathway

        // Commerce / Quick Commerce / Grocery / Retail BEFORE Jio telecom ("JioMart")
        name.contains("jiomart") || name.contains("jio mart") -> R.drawable.brand_jiomart
        name.contains("reliance digital") || name.contains("reliancedigital") -> R.drawable.brand_reliance_digital
        name.contains("tatacliq") || name.contains("tata cliq") -> R.drawable.brand_tatacliq
        name.contains("tata 1mg") || name.contains("1mg") -> R.drawable.brand_tata_1mg

        // Telecom / Mobile Prepaid & Postpaid
        hasWord(name, "jio") && !name.contains("jiosaavn") && !name.contains("saavn") -> R.drawable.brand_jio
        name.contains("airtel") -> R.drawable.brand_airtel
        name == "vi" || name.startsWith("vi ") || name.contains(" vi ") || hasWord(name, "vi") ||
            name.contains("vodafone") || hasWord(name, "idea") || name.contains("idea cellular") -> R.drawable.brand_vi
        name.contains("bsnl") || name.contains("mtnl") -> R.drawable.brand_bsnl

        // LPG Gas & Piped Gas (split Bharat Petroleum Commercial vs domestic Bharatgas)
        name.contains("indane") || name.contains("indian oil") || name.contains("iocl") -> R.drawable.brand_iocl
        name.contains("hp gas") || name.contains("hpcl") || name.contains("hp pay") || name.contains("hindustan petroleum") -> R.drawable.brand_hpcl_crisp
        name.contains("bharat petroleum") ||
            ((name.contains("bharat gas") || name.contains("bharatgas") || name.contains("bpcl")) && name.contains("commercial")) ||
            name == "bpcl" -> R.drawable.brand_bpcl_crisp
        name.contains("bharat gas") || name.contains("bharatgas") || name.contains("bpcl") -> R.drawable.brand_bharatgas
        name.contains("igl") || name.contains("indraprastha gas") -> R.drawable.brand_igl
        name.contains("mgl") || name.contains("mahanagar gas") -> R.drawable.brand_mgl
        name.contains("gujarat gas") -> R.drawable.brand_gujarat_gas

        // Banks, Credit Cards, FASTag Issuers & NBFCs
        name.contains("hdfc") -> R.drawable.brand_hdfc
        name.contains("icici") -> R.drawable.brand_icici
        name.contains("sbi") || name.contains("state bank") -> R.drawable.brand_sbi
        name.contains("axis") -> R.drawable.brand_axis
        name.contains("kotak") -> R.drawable.brand_kotak
        name.contains("idfc") -> R.drawable.brand_idfc
        name.contains("idbi") -> R.drawable.brand_idbi
        name.contains("indusind") -> R.drawable.brand_indusind
        name.contains("yes bank") || name == "yes" || name.startsWith("yes ") -> R.drawable.brand_yes_bank
        name.contains("au small") || name.contains("au bank") || name.startsWith("au ") -> R.drawable.brand_au_bank
        name.contains("pnb") || name.contains("punjab national") -> R.drawable.brand_pnb
        name.contains("bank of baroda") || name.contains("bobcard") || name.startsWith("bob ") || hasWord(name, "bob") -> R.drawable.brand_bob
        name.contains("bank of maharashtra") || name.contains("maharashtra bank") ||
            hasWord(name, "bom") -> R.drawable.brand_bom
        name.contains("canara") && !name.contains("hsbc") -> R.drawable.brand_canara
        name.contains("union bank") -> R.drawable.brand_union_bank
        name.contains("south indian bank") || hasWord(name, "sib") -> R.drawable.brand_sib
        name.contains("indian bank") -> R.drawable.brand_indian_bank
        name.contains("central bank") -> R.drawable.brand_cbi
        name.contains("bank of india") -> R.drawable.brand_boi
        name.contains("federal") && !name.contains("ageas") -> R.drawable.brand_federal
        name.contains("rbl") -> R.drawable.brand_rbl
        name.contains("bandhan") -> R.drawable.brand_bandhan
        name.contains("city union") || hasWord(name, "cub") -> R.drawable.brand_cub
        name.contains("equitas") -> R.drawable.brand_equitas
        name.contains("karur vysya") || hasWord(name, "kvb") -> R.drawable.brand_kvb
        name.contains("karnataka bank") -> R.drawable.brand_karnataka_bank
        name.contains("jammu") || name.contains("j&k bank") || name.contains("j and k bank") -> R.drawable.brand_jk_bank
        name.contains("uco bank") || hasWord(name, "uco") -> R.drawable.brand_uco_bank
        name.contains("hsbc") && !name.contains("canara") -> R.drawable.brand_hsbc
        name.contains("standard chartered") || name.contains("scb ") || hasWord(name, "scb") -> R.drawable.brand_scb
        name.contains("eroute") || name.contains("omnicard") -> R.drawable.brand_eroute
        name.contains("blackbuck") -> R.drawable.brand_blackbuck
        name.contains("livquik") || name.contains("quikwallet") -> R.drawable.brand_livquik
        name.contains("amex") || name.contains("american express") -> R.drawable.brand_amex
        name.contains("onecard") || name.contains("one card") -> R.drawable.brand_onecard
        name.contains("bajaj") -> R.drawable.brand_bajaj
        name.contains("muthoot") -> R.drawable.brand_muthoot
        name.contains("tata capital") || name.contains("tata card") -> R.drawable.brand_tata_capital

        // Hospitals, Pharmacy & EdTech
        name.contains("apollo") && !name.contains("munich") -> R.drawable.brand_apollo
        name.contains("fortis") -> R.drawable.brand_fortis
        name.contains("max hospital") || name.contains("max health") -> R.drawable.brand_max
        name.contains("manipal") && !name.contains("cigna") -> R.drawable.brand_manipal
        name.contains("orange health") || name.contains("orange lab") || name.contains("orange pharmacy") -> R.drawable.brand_orange
        name.contains("pharmeasy") -> R.drawable.brand_pharmeasy
        name.contains("medplus") -> R.drawable.brand_medplus
        name.contains("netmeds") -> R.drawable.brand_netmeds
        name.contains("byju") -> R.drawable.brand_byjus
        name.contains("unacademy") -> R.drawable.brand_unacademy

        // Wallets, E-Commerce, Quick-Commerce, Food, Transit & Everyday Brands
        hasWord(name, "cred") && !name.contains("credit") -> R.drawable.brand_cred
        name.contains("paytm") -> R.drawable.brand_paytm
        name.contains("phonepe") -> R.drawable.brand_phonepe
        name.contains("google pay") || name.contains("gpay") -> R.drawable.brand_googlepay
        name.contains("amazon") -> R.drawable.brand_amazon
        name.contains("flipkart") -> R.drawable.brand_flipkart
        name.contains("myntra") -> R.drawable.brand_myntra
        hasWord(name, "ajio") || name.contains("ajio") -> R.drawable.brand_ajio
        name.contains("meesho") -> R.drawable.brand_meesho
        name.contains("nykaa") -> R.drawable.brand_nykaa
        hasWord(name, "croma") || name.contains("infiniti retail") -> R.drawable.brand_croma
        name.contains("dmart") || name.contains("d-mart") || name.contains("avenue supermart") -> R.drawable.brand_dmart
        name.contains("bigbasket") || name.contains("big basket") || name.contains("bbdaily") -> R.drawable.brand_bigbasket
        name.contains("blinkit") || name.contains("grofers") -> R.drawable.brand_blinkit
        name.contains("zepto") || name.contains("kiranakart") -> R.drawable.brand_zepto
        name.contains("instamart") -> R.drawable.brand_instamart
        name.contains("dunzo") -> R.drawable.brand_dunzo
        name.contains("zomato") -> R.drawable.brand_zomato
        name.contains("swiggy") || name.contains("bundl technologies") -> R.drawable.brand_swiggy
        name.contains("domino") -> R.drawable.brand_dominos
        name.contains("mcdonald") -> R.drawable.brand_mcdonalds
        hasWord(name, "kfc") -> R.drawable.brand_kfc
        name.contains("starbucks") -> R.drawable.brand_starbucks
        name == "restaurant" || name == "dining" -> R.drawable.brand_restaurant
        hasWord(name, "shell") -> R.drawable.brand_shell
        name.contains("irctc") -> R.drawable.brand_irctc
        name.contains("indigo") -> R.drawable.brand_indigo
        name.contains("air india") -> R.drawable.brand_air_india
        name.contains("makemytrip") -> R.drawable.brand_makemytrip
        name.contains("goibibo") -> R.drawable.brand_goibibo
        name.contains("redbus") -> R.drawable.brand_redbus
        name.contains("uber") -> R.drawable.brand_uber
        hasWord(name, "ola") || name.contains("olacabs") || name.contains("ani technologies") -> R.drawable.brand_ola
        name.contains("rapido") -> R.drawable.brand_rapido
        name.contains("namma yatri") || name.contains("nammayatri") -> R.drawable.brand_namma_yatri

        // Transit, Civic, NHAI/NETC FASTag, Water, Traffic & BBPS Network
        name.contains("metro") || hasWord(name, "dmrc") || hasWord(name, "bmrc") ||
            hasWord(name, "hmrl") || hasWord(name, "ncmc") -> R.drawable.brand_metro
        name.contains("parivahan") || name.contains("challan") || name.contains("echallan") -> R.drawable.brand_parivahan
        name.contains("water board") || name.contains("water supply") || name.contains("water works") ||
            name.contains("jal board") || name.contains("jal nigam") ||
            name.contains("hmwssb") || name.contains("bwssb") || name.contains("cmwssb") ||
            (hint.contains("water") && name.contains("water")) || name == "water" -> R.drawable.brand_water_board
        name.contains("nhai") || name.contains("ihmcl") || name == "fastag" ||
            name == "netc" || name == "netc fastag" -> R.drawable.brand_fastag_nhai
        name.contains("bharat connect") || name.contains("bbps") -> R.drawable.brand_bharat_connect

        // Category-level fallback ONLY for generic civic boards/transit
        hint.contains("challan") && name.contains("challan") -> R.drawable.brand_parivahan
        (hint.contains("metro") || hint.contains("ncmc")) && name.contains("metro") -> R.drawable.brand_metro
        else -> null
    }
}

/**
 * Curated lists of original Indian provider/bank/board drawables for every category showcase card.
 */
fun categoryOriginalBrandDrawables(iconType: BillTileIconType): List<Int> = when (iconType) {
    BillTileIconType.MOBILE_RECHARGE,
    BillTileIconType.MOBILE_POSTPAID -> listOf(
        R.drawable.brand_jio,
        R.drawable.brand_airtel,
        R.drawable.brand_vi,
        R.drawable.brand_bsnl
    )
    BillTileIconType.DTH -> listOf(
        R.drawable.brand_tata_play,
        R.drawable.brand_airtel,
        R.drawable.brand_dish_tv,
        R.drawable.brand_sun_direct
    )
    BillTileIconType.CABLE_TV -> listOf(
        R.drawable.brand_hathway,
        R.drawable.brand_d2h,
        R.drawable.brand_dish_tv,
        R.drawable.brand_tata_play
    )
    BillTileIconType.FASTAG -> listOf(
        R.drawable.brand_idfc,
        R.drawable.brand_icici,
        R.drawable.brand_hdfc,
        R.drawable.brand_sbi
    )
    BillTileIconType.ELECTRICITY,
    BillTileIconType.PREPAID_METER -> listOf(
        R.drawable.brand_tata_power,
        R.drawable.brand_tgnpdcl,
        R.drawable.brand_bescom,
        R.drawable.brand_msedcl
    )
    BillTileIconType.LPG_GAS -> listOf(
        R.drawable.brand_iocl,
        R.drawable.brand_hpcl_crisp,
        R.drawable.brand_bharatgas,
        R.drawable.brand_bpcl_crisp
    )
    BillTileIconType.PIPED_GAS -> listOf(
        R.drawable.brand_igl,
        R.drawable.brand_mgl,
        R.drawable.brand_gujarat_gas,
        R.drawable.brand_bharat_connect
    )
    BillTileIconType.CREDIT_CARD -> listOf(
        R.drawable.brand_hdfc,
        R.drawable.brand_sbi,
        R.drawable.brand_icici,
        R.drawable.brand_kotak
    )
    BillTileIconType.LOAN_REPAYMENT -> listOf(
        R.drawable.brand_bajaj,
        R.drawable.brand_hdfc,
        R.drawable.brand_muthoot,
        R.drawable.brand_tata_capital
    )
    BillTileIconType.BROADBAND,
    BillTileIconType.LANDLINE -> listOf(
        R.drawable.brand_jio,
        R.drawable.brand_airtel,
        R.drawable.brand_act_fibernet,
        R.drawable.brand_bsnl
    )
    BillTileIconType.INSURANCE -> listOf(
        R.drawable.brand_lic,
        R.drawable.brand_star_health,
        R.drawable.brand_max_life,
        R.drawable.brand_bajaj
    )
    BillTileIconType.SUBSCRIPTIONS -> listOf(
        R.drawable.brand_netflix,
        R.drawable.brand_prime_video,
        R.drawable.brand_hotstar,
        R.drawable.brand_microsoft_365
    )
    BillTileIconType.WATER -> listOf(
        R.drawable.brand_water_board,
        R.drawable.brand_bharat_connect
    )
    BillTileIconType.NCMC_METRO -> listOf(
        R.drawable.brand_metro,
        R.drawable.brand_sbi,
        R.drawable.brand_paytm
    )
    BillTileIconType.HOSPITAL -> listOf(
        R.drawable.brand_apollo,
        R.drawable.brand_fortis,
        R.drawable.brand_max,
        R.drawable.brand_manipal
    )
    BillTileIconType.EDUCATION_FEES -> listOf(
        R.drawable.brand_byjus,
        R.drawable.brand_unacademy,
        R.drawable.brand_bharat_connect
    )
    BillTileIconType.E_CHALLAN -> listOf(
        R.drawable.brand_parivahan,
        R.drawable.brand_paytm,
        R.drawable.brand_bharat_connect
    )
    BillTileIconType.FLEET_CARD -> listOf(
        R.drawable.brand_iocl,
        R.drawable.brand_hpcl_crisp,
        R.drawable.brand_bpcl_crisp
    )
    BillTileIconType.EV_RECHARGE -> listOf(
        R.drawable.brand_tata_power,
        R.drawable.brand_adani_electricity,
        R.drawable.brand_iocl
    )
    BillTileIconType.MUTUAL_FUND,
    BillTileIconType.RECURRING_DEPOSIT,
    BillTileIconType.NPS_PENSION -> listOf(
        R.drawable.brand_sbi,
        R.drawable.brand_hdfc,
        R.drawable.brand_icici,
        R.drawable.brand_axis
    )
    BillTileIconType.MUNICIPAL_TAX,
    BillTileIconType.HOUSING_SOCIETY,
    BillTileIconType.RENTAL,
    BillTileIconType.CLUBS_ASSOCIATIONS,
    BillTileIconType.DONATIONS,
    BillTileIconType.CIBIL_SCORE,
    BillTileIconType.OTHER_BILLER -> listOf(
        R.drawable.brand_bharat_connect,
        R.drawable.brand_sbi,
        R.drawable.brand_hdfc
    )
}

/**
 * Renders the authentic brand logo:
 * bundled original [R.drawable.brand_*] first (offline-safe & exact),
 * otherwise supported API-supplied [logoUrl], then verified official domain mark,
 * then clean tinted category icon or Bharat Connect emblem.
 */
@Composable
fun OriginalBrandImageBadge(
    name: String,
    categoryHint: String = "",
    logoUrl: String = "",
    size: Dp = 44.dp,
    shape: Shape = CircleShape,
    showBorder: Boolean = true,
    fallbackIcon: ImageVector? = null,
    fallbackTint: Color = Color(0xFF1E3A8A),
    fallbackBg: Color = Color(0xFFE0E7FF),
    modifier: Modifier = Modifier
) {
    val lookupName = remember(name, categoryHint) { name.trim() }
    val localRes = remember(lookupName, categoryHint) {
        resolveOriginalBrandDrawable(lookupName, categoryHint)
    }
    val partnerUrl = remember(logoUrl, localRes) {
        if (localRes == null) BbpsBrandLogoResolver.pickPartnerLogoUrl(logoUrl) else ""
    }
    val officialUrl = remember(lookupName, categoryHint, localRes, partnerUrl) {
        if (localRes == null && partnerUrl.isBlank()) resolveOfficialBrandLogoUrl(lookupName, categoryHint) else null
    }
    val remoteUrl = partnerUrl.ifBlank { officialUrl.orEmpty() }
    var remoteLoadFailed by remember(remoteUrl, lookupName) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color.White)
            .then(
                if (showBorder) Modifier.border(1.dp, IndBorder, shape) else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            localRes != null -> {
                Image(
                    painter = painterResource(localRes),
                    contentDescription = lookupName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(size * 0.78f)
                        .padding(1.dp)
                )
            }
            remoteUrl.isNotBlank() && !remoteLoadFailed -> {
                AsyncImage(
                    model = remoteUrl,
                    contentDescription = lookupName,
                    placeholder = painterResource(R.drawable.brand_bharat_connect),
                    error = painterResource(R.drawable.brand_bharat_connect),
                    onError = { remoteLoadFailed = true },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(size * 0.78f)
                        .padding(1.dp)
                )
            }
            fallbackIcon != null -> {
                Box(
                    modifier = Modifier
                        .size(size * 0.80f)
                        .clip(shape)
                        .background(fallbackBg)
                        .border(1.dp, fallbackTint.copy(alpha = 0.25f), shape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = lookupName,
                        tint = fallbackTint,
                        modifier = Modifier.size(size * 0.45f)
                    )
                }
            }
            else -> {
                Image(
                    painter = painterResource(R.drawable.brand_bharat_connect),
                    contentDescription = lookupName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(size * 0.76f)
                        .padding(1.dp)
                )
            }
        }
    }
}

/**
 * Premium bill-section avatar: Merchant247 partner [logoUrl] → official HD mark → bundled original → category fallback.
 */
@Composable
fun Merchant247BillerLogoBadge(
    billerName: String,
    categoryLabel: String,
    logoUrl: String = "",
    brand: SavedBillerBrand = SavedBillerBrand.OTHER,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val enrichedName = remember(billerName, categoryLabel, brand) {
        enrichBrandNameForLogoLookup(
            name = billerName,
            categoryHint = categoryLabel,
            brandDisplayName = brand.displayName
        )
    }
    val iconType = remember(categoryLabel, billerName) {
        resolveBillTileIconType(categoryLabel).takeIf { it != BillTileIconType.OTHER_BILLER }
            ?: resolveBillTileIconType(billerName)
    }
    val (fallbackVector, fallbackTint, fallbackSoftBg) = billTileVisuals(iconType)
    OriginalBrandImageBadge(
        name = enrichedName,
        categoryHint = categoryLabel,
        logoUrl = logoUrl,
        size = size,
        shape = CircleShape,
        showBorder = true,
        fallbackIcon = fallbackVector,
        fallbackTint = fallbackTint,
        fallbackBg = fallbackSoftBg,
        modifier = modifier
    )
}

@Composable
fun Merchant247BillerLogoBadge(
    biller: BbpsBiller,
    categoryHint: String = "",
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) = BbpsBillerBrandIcon(
    biller = biller,
    categoryHint = categoryHint,
    size = size,
    modifier = modifier
)

@Composable
fun Merchant247BillerLogoBadge(
    record: SavedBillerRecord,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val effectiveName = record.billerName.ifBlank {
        record.operatorName.ifBlank { record.nickname }
    }
    Merchant247BillerLogoBadge(
        billerName = effectiveName,
        categoryLabel = record.categoryLabel,
        logoUrl = record.logoUrl,
        brand = record.brand,
        size = size,
        modifier = modifier
    )
}

@Composable
fun Merchant247BillerLogoBadge(
    bill: PrefetchedBillItem,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    Merchant247BillerLogoBadge(
        billerName = bill.billerName,
        categoryLabel = bill.categoryLabel,
        logoUrl = bill.logoUrl,
        brand = bill.brand,
        size = size,
        modifier = modifier
    )
}
