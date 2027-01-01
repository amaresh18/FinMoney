package com.example.ui.screens.merchant247

import java.util.Locale

private data class BrandDomainRule(
    val matcher: (String) -> Boolean,
    val domain: String
)

private fun containsWord(text: String, word: String): Boolean =
    Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(text)

private val OFFICIAL_BRAND_DOMAIN_RULES: List<BrandDomainRule> = listOf(
    // --- Mobile Prepaid / Postpaid / Broadband flagship operators ---
    BrandDomainRule({ containsWord(it, "jio") && !it.contains("jiosaavn") && !it.contains("saavn") }, "jio.com"),
    BrandDomainRule({ it.contains("airtel") || it.contains("airtel payments") }, "airtel.in"),
    BrandDomainRule({ it == "vi" || it.startsWith("vi ") || it.contains(" vodafone") || it.contains("idea cellular") }, "myvi.in"),
    BrandDomainRule({ containsWord(it, "bsnl") || containsWord(it, "mtnl") }, "bsnl.co.in"),

    // --- DTH & satellite TV ---
    BrandDomainRule({ it.contains("tata play") || it.contains("tata sky") }, "tataplay.com"),
    BrandDomainRule({ it.contains("dish tv") || it.contains("dishtv") }, "dishtv.in"),
    BrandDomainRule({ it.contains("sun direct") }, "sundirect.in"),
    BrandDomainRule({ it.contains("d2h") || it.contains("videocon d2h") }, "d2h.com"),
    BrandDomainRule({ it.contains("airtel digital") || it.contains("airtel dth") }, "airtel.in"),

    // --- Metro / NCMC / Urban transit ---
    BrandDomainRule({ it.contains("delhi metro") || containsWord(it, "dmrc") }, "delhimetrorail.com"),
    BrandDomainRule({ it.contains("mumbai metro") || containsWord(it, "mmrcl") }, "mmrcl.com"),
    BrandDomainRule({ it.contains("bangalore metro") || containsWord(it, "bmrc") }, "mybmtc.org"),
    BrandDomainRule({ it.contains("chennai metro") || containsWord(it, "cmrl") }, "chennaimetrorail.org"),
    BrandDomainRule({ it.contains("hyderabad metro") || containsWord(it, "hmrl") }, "ltmetro.com"),
    BrandDomainRule({ it.contains("kochi metro") }, "kochimetro.org"),
    BrandDomainRule({ it.contains("lucknow metro") }, "lmrcl.com"),
    BrandDomainRule({ it.contains("nagpur metro") }, "mahametro.org"),
    BrandDomainRule({ it.contains("kanpur metro") }, "kanpurmetro.com"),
    BrandDomainRule({ it.contains("namma metro") || it.contains("bengaluru metro") }, "bengalurumetro.gov.in"),
    BrandDomainRule({ it.contains("kolkata metro") }, "metrorailwaykolkata.gov.in"),
    BrandDomainRule({ containsWord(it, "ncmc") && it.contains("sbi") }, "sbi.co.in"),
    BrandDomainRule({ containsWord(it, "ncmc") && it.contains("paytm") }, "paytm.com"),

    // --- Electricity DISCOMs (All India) ---
    BrandDomainRule({ it.contains("apepdcl") || it.contains("eastern power distribution") }, "apepdcl.com"),
    BrandDomainRule({ it.contains("apspdcl") || (it.contains("southern power") && it.contains("andhra")) }, "apspdcl.in"),
    BrandDomainRule({ it.contains("apcpdcl") || it.contains("central power distribution") }, "apcpdcl.in"),
    BrandDomainRule({ it.contains("mescom") || it.contains("mangalore electricity") }, "mescom.karnataka.gov.in"),
    BrandDomainRule({ it.contains("hescom") || it.contains("hubli electricity") }, "hescom.karnataka.gov.in"),
    BrandDomainRule({ it.contains("gescom") || it.contains("gulbarga electricity") }, "gescom.karnataka.gov.in"),
    BrandDomainRule({ it.contains("cescom") || it.contains("cesc mysore") || it.contains("chamundeshwari electricity") }, "cescmysore.karnataka.gov.in"),
    BrandDomainRule({ it.contains("pgvcl") || it.contains("paschim gujarat vij") }, "pgvcl.com"),
    BrandDomainRule({ it.contains("mgvcl") || it.contains("madhya gujarat vij") }, "mgvcl.com"),
    BrandDomainRule({ it.contains("ugvcl") || it.contains("uttar gujarat vij") }, "ugvcl.com"),
    BrandDomainRule({ it.contains("dgvcl") || it.contains("dakshin gujarat vij") }, "dgvcl.com"),
    BrandDomainRule({ it.contains("gift power") }, "giftgujarat.in"),
    BrandDomainRule({ containsWord(it, "best") || it.contains("brihanmumbai electric") }, "bestundertaking.com"),
    BrandDomainRule({ it.contains("tpddl") || it.contains("tata power delhi") || containsWord(it, "ndpl") }, "tatapower-ddl.com"),
    BrandDomainRule({ containsWord(it, "ndmc") || it.contains("new delhi municipal") }, "ndmc.gov.in"),
    BrandDomainRule({ it.contains("wbsedcl") || it.contains("west bengal state electricity") }, "wbsedcl.in"),
    BrandDomainRule({ it.contains("nbpdcl") || it.contains("north bihar power") }, "nbpdcl.co.in"),
    BrandDomainRule({ it.contains("sbpdcl") || it.contains("south bihar power") }, "sbpdcl.co.in"),
    BrandDomainRule({ containsWord(it, "npcl") || it.contains("noida power") }, "noidapower.com"),
    BrandDomainRule({ it.contains("kesco") || it.contains("kanpur electricity") }, "kesco.co.in"),
    BrandDomainRule({ it.contains("jvvnl") || it.contains("jaipur vidyut") }, "energy.rajasthan.gov.in"),
    BrandDomainRule({ it.contains("avvnl") || it.contains("ajmer vidyut") }, "energy.rajasthan.gov.in"),
    BrandDomainRule({ it.contains("jdvvnl") || it.contains("jodhpur vidyut") }, "energy.rajasthan.gov.in"),
    BrandDomainRule({ it.contains("mppkvvcl") || it.contains("mpmkvvcl") || it.contains("mppoorv") || containsWord(it, "mpwz") || containsWord(it, "mpcz") || containsWord(it, "mpez") }, "mpwz.co.in"),
    BrandDomainRule({ it.contains("pspcl") || it.contains("punjab state power") }, "pspcl.in"),
    BrandDomainRule({ it.contains("dhbvn") || it.contains("dakshin haryana bijli") }, "dhbvn.org.in"),
    BrandDomainRule({ it.contains("uhbvn") || it.contains("uttar haryana bijli") }, "uhbvn.org.in"),
    BrandDomainRule({ it.contains("hpseb") || it.contains("himachal pradesh state electricity") }, "hpseb.in"),
    BrandDomainRule({ it.contains("upcl") || it.contains("uttarakhand power") }, "upcl.org"),
    BrandDomainRule({ it.contains("jkpdd") || it.contains("jpdcl") || it.contains("kpdcl") }, "jkpdd.net"),
    BrandDomainRule({ it.contains("tpcodl") || it.contains("tp central odisha") }, "tpcentralodisha.com"),
    BrandDomainRule({ it.contains("tpnodl") || it.contains("tp northern odisha") }, "tpnorthernodisha.com"),
    BrandDomainRule({ it.contains("tpwodl") || it.contains("tp western odisha") }, "tpwesternodisha.com"),
    BrandDomainRule({ it.contains("tpsodl") || it.contains("tp southern odisha") }, "tpsouthernodisha.com"),
    BrandDomainRule({ it.contains("cspdcl") || it.contains("chhattisgarh state power") }, "cspdcl.co.in"),
    BrandDomainRule({ it.contains("jbvnl") || it.contains("jharkhand bijli") }, "jbvnl.co.in"),
    BrandDomainRule({ it.contains("apdcl") || it.contains("assam power") }, "apdcl.org"),
    BrandDomainRule({ it.contains("mepdcl") || it.contains("meghalaya power") }, "mepdcl.in"),
    BrandDomainRule({ it.contains("tsecl") || it.contains("tripura state electricity") }, "tsecl.in"),
    BrandDomainRule({ it.contains("goa electricity") || it.contains("ged goa") }, "goaelectricity.gov.in"),
    BrandDomainRule({ it.contains("dnhpdcl") }, "dnhpdcl.in"),
    BrandDomainRule({ it.contains("ddpdcl") }, "ddpdcl.in"),
    BrandDomainRule({ it.contains("tneb") || it.contains("tnpdcl") }, "tangedco.org"),

    // --- Broadband, Fiber & Cable TV ---
    BrandDomainRule({ it.contains("excitel") }, "excitel.com"),
    BrandDomainRule({ it.contains("spectra") }, "spectra.co"),
    BrandDomainRule({ it.contains("gtpl") }, "gtpl.net"),
    BrandDomainRule({ it.contains("asianet") }, "asianetbroadband.in"),
    BrandDomainRule({ it.contains("alliance broadband") }, "alliancebroadband.co.in"),
    BrandDomainRule({ it.contains("railwire") }, "railwire.co.in"),
    BrandDomainRule({ it.contains("tikona") }, "tikona.in"),
    BrandDomainRule({ it.contains("you broadband") }, "youbroadband.in"),
    BrandDomainRule({ it.contains("den networks") || it.contains("den broadband") || containsWord(it, "den") }, "dennetworks.com"),
    BrandDomainRule({ it.contains("siti cable") || it.contains("siti broadband") || it.contains("siti networks") }, "sitinetworks.com"),
    BrandDomainRule({ it.contains("keralavision") || it.contains("kerala vision") }, "keralavisionisp.com"),
    BrandDomainRule({ it.contains("nxtdigital") || it.contains("indigital") }, "nxtdigital.co.in"),
    BrandDomainRule({ it.contains("netplus") }, "netplus.co.in"),
    BrandDomainRule({ it.contains("wishnet") }, "wishnet.in"),
    BrandDomainRule({ it.contains("sify") }, "sify.com"),
    BrandDomainRule({ it.contains("cherrinet") }, "cherrinet.in"),
    BrandDomainRule({ it.contains("bbnl") }, "bbnl.co.in"),
    BrandDomainRule({ it.contains("connect broadband") }, "connectbroadband.in"),
    BrandDomainRule({ it.contains("timbl") }, "timbl.co.in"),
    BrandDomainRule({ it.contains("mach1") }, "mach1broadband.in"),
    BrandDomainRule({ it.contains("meghbela") }, "meghbelabroadband.com"),
    BrandDomainRule({ it.contains("fastway") }, "fastway.in"),
    BrandDomainRule({ it.contains("fusionnet") }, "fusionnet.in"),
    BrandDomainRule({ it.contains("d-vois") || it.contains("dvois") || containsWord(it, "ion") }, "i-on.in"),
    BrandDomainRule({ it.contains("one broadband") }, "onebroadband.in"),

    // --- Piped Gas & City Gas ---
    BrandDomainRule({ it.contains("gail gas") || it.contains("gail india") }, "gailgas.com"),
    BrandDomainRule({ it.contains("mngl") || it.contains("maharashtra natural gas") }, "mngl.in"),
    BrandDomainRule({ it.contains("cugl") || it.contains("central u.p. gas") || it.contains("central up gas") }, "cugl.co.in"),
    BrandDomainRule({ it.contains("green gas") }, "gglindia.com"),
    BrandDomainRule({ it.contains("sabarmati gas") }, "sabarmatigas.in"),
    BrandDomainRule({ it.contains("aavantika gas") }, "aavantikagas.com"),
    BrandDomainRule({ it.contains("bhagyanagar gas") || containsWord(it, "bgl") }, "bglgas.com"),
    BrandDomainRule({ it.contains("think gas") }, "think-gas.com"),
    BrandDomainRule({ it.contains("megha gas") }, "meghagas.in"),
    BrandDomainRule({ it.contains("agp cgd") || it.contains("ag&p") }, "agpcgd.com"),
    BrandDomainRule({ it.contains("irm energy") }, "irmenergy.com"),
    BrandDomainRule({ it.contains("vadodara gas") }, "vadodaragas.com"),
    BrandDomainRule({ it.contains("ioagpl") || it.contains("indianoil-adani") }, "ioagpl.com"),
    BrandDomainRule({ it.contains("haryana city gas") }, "hcgonline.co.in"),
    BrandDomainRule({ it.contains("charotar gas") }, "charotargas.com"),
    BrandDomainRule({ it.contains("tripura natural gas") || containsWord(it, "tngcl") }, "tngcl.com"),
    BrandDomainRule({ it.contains("assam gas") }, "assamgas.org"),
    BrandDomainRule({ it.contains("bengal gas") }, "bgcl.co.in"),
    BrandDomainRule({ it.contains("goa natural gas") }, "goanaturalgas.com"),
    BrandDomainRule({ it.contains("hp oil") || it.contains("hpoil") }, "hpoilgas.in"),
    BrandDomainRule({ it.contains("sanwariya gas") }, "sanwariyagas.com"),
    BrandDomainRule({ it.contains("naveriya gas") }, "naveriyagas.com"),
    BrandDomainRule({ it.contains("adani total gas") || it.contains("adani gas") }, "adanigas.com"),

    // --- Banks, Credit Cards, FASTag & Payment Banks ---
    BrandDomainRule({ containsWord(it, "dbs") }, "dbs.com"),
    BrandDomainRule({ it.contains("citibank") || containsWord(it, "citi") }, "citibank.co.in"),
    BrandDomainRule({ it.contains("deutsche bank") }, "deutschebank.co.in"),
    BrandDomainRule({ it.contains("saraswat") }, "saraswatbank.com"),
    BrandDomainRule({ it.contains("cosmos bank") || it.contains("cosmos cooperative") }, "cosmosbank.com"),
    BrandDomainRule({ it.contains("punjab & sind") || it.contains("punjab and sind") || containsWord(it, "psb") }, "psbindia.com"),
    BrandDomainRule({ it.contains("indian overseas") || containsWord(it, "iob") }, "iob.in"),
    BrandDomainRule({ it.contains("ujjivan") }, "ujjivansfb.in"),
    BrandDomainRule({ it.contains("jana small") || it.contains("jana bank") }, "janabank.com"),
    BrandDomainRule({ it.contains("esaf") }, "esafbank.com"),
    BrandDomainRule({ it.contains("suryoday") }, "suryodaybank.com"),
    BrandDomainRule({ containsWord(it, "fino") }, "finobank.com"),
    BrandDomainRule({ it.contains("ippb") || it.contains("india post payments") }, "ippbonline.com"),
    BrandDomainRule({ it.contains("park+") || it.contains("parkplus") }, "parkplus.io"),
    BrandDomainRule({ it.contains("nsdl") }, "nsdlbank.com"),
    BrandDomainRule({ it.contains("mobikwik") }, "mobikwik.com"),
    BrandDomainRule({ it.contains("freecharge") }, "freecharge.in"),
    BrandDomainRule({ it.contains("scapia") }, "scapia.cards"),
    BrandDomainRule({ it.contains("jupiter") }, "jupiter.money"),
    BrandDomainRule({ containsWord(it, "niyo") }, "goniyo.com"),
    BrandDomainRule({ containsWord(it, "slice") }, "sliceit.com"),
    BrandDomainRule({ it.contains("uni card") || it.contains("unicard") }, "uni.cards"),

    // --- Insurance (subsidiaries BEFORE parent banks / NBFCs) ---
    BrandDomainRule({ it.contains("icici prudential") || it.contains("icici pru") }, "iciciprulife.com"),
    BrandDomainRule({ it.contains("icici lombard") }, "icicilombard.com"),
    BrandDomainRule({ it.contains("hdfc life") || it.contains("hdfc standard life") }, "hdfclife.com"),
    BrandDomainRule({ it.contains("hdfc ergo") }, "hdfcergo.com"),
    BrandDomainRule({ it.contains("sbi life") }, "sbilife.co.in"),
    BrandDomainRule({ it.contains("sbi general") }, "sbigeneral.in"),
    BrandDomainRule({ it.contains("kotak mahindra life") || it.contains("kotak life") }, "kotaklife.com"),
    BrandDomainRule({ it.contains("kotak general") || it.contains("kotak mahindra general") }, "kotakgeneral.com"),
    BrandDomainRule({ it.contains("bajaj allianz life") }, "bajajallianzlife.com"),
    BrandDomainRule({ it.contains("bajaj allianz") }, "bajajallianz.com"),
    BrandDomainRule({ it.contains("tata aia") }, "tataaia.com"),
    BrandDomainRule({ it.contains("tata aig") }, "tataaig.com"),
    BrandDomainRule({ it.contains("shriram life") }, "shriramlife.com"),
    BrandDomainRule({ it.contains("shriram general") }, "shriramgi.com"),
    BrandDomainRule({ it.contains("new india assurance") }, "newindia.co.in"),
    BrandDomainRule({ it.contains("oriental insurance") }, "orientalinsurance.org.in"),
    BrandDomainRule({ it.contains("united india insurance") }, "uiic.co.in"),
    BrandDomainRule({ it.contains("national insurance") }, "nationalinsurance.nic.co.in"),
    BrandDomainRule({ it.contains("care health") || it.contains("religare health") }, "careinsurance.com"),
    BrandDomainRule({ it.contains("niva bupa") || it.contains("max bupa") }, "nivabupa.com"),
    BrandDomainRule({ it.contains("acko") }, "acko.com"),
    BrandDomainRule({ it.contains("go digit") || it.contains("digit insurance") }, "godigit.com"),
    BrandDomainRule({ it.contains("reliance general") }, "reliancegeneral.co.in"),
    BrandDomainRule({ it.contains("reliance nippon") }, "reliancenipponlife.com"),
    BrandDomainRule({ it.contains("pnb metlife") }, "pnbmetlife.com"),
    BrandDomainRule({ it.contains("canara hsbc") }, "canarahsbclife.com"),
    BrandDomainRule({ it.contains("ageas federal") }, "ageasfederal.com"),
    BrandDomainRule({ it.contains("bharti axa") }, "bhartiaxa.com"),
    BrandDomainRule({ it.contains("future generali") }, "futuregenerali.in"),
    BrandDomainRule({ it.contains("magma hdi") }, "magmahdi.com"),
    BrandDomainRule({ it.contains("iffco tokio") || it.contains("iffco-tokio") }, "iffcotokio.co.in"),
    BrandDomainRule({ it.contains("universal sompo") }, "universalsompo.com"),
    BrandDomainRule({ it.contains("edelweiss") }, "edelweisslife.in"),
    BrandDomainRule({ it.contains("indiafirst") || it.contains("india first") }, "indiafirstlife.com"),
    BrandDomainRule({ it.contains("aviva") }, "avivaindia.com"),
    BrandDomainRule({ it.contains("manipal cigna") || it.contains("manipalcigna") }, "manipalcigna.com"),
    BrandDomainRule({ it.contains("royal sundaram") }, "royalsundaram.in"),
    BrandDomainRule({ it.contains("liberty general") }, "libertyinsurance.in"),
    BrandDomainRule({ it.contains("zuno") }, "hizuno.com"),

    // --- NBFCs & Loan Repayment ---
    BrandDomainRule({ it.contains("shriram") }, "shriramfinance.in"),
    BrandDomainRule({ it.contains("l&t finance") || it.contains("l and t finance") || containsWord(it, "ltfs") }, "ltfs.com"),
    BrandDomainRule({ it.contains("mahindra finance") || it.contains("mahindra & mahindra") }, "mahindrafinance.com"),
    BrandDomainRule({ it.contains("iifl") }, "iifl.com"),
    BrandDomainRule({ it.contains("aditya birla") }, "adityabirlacapital.com"),
    BrandDomainRule({ it.contains("cholamandalam") || containsWord(it, "chola") }, "cholamandalam.com"),
    BrandDomainRule({ it.contains("piramal") }, "piramalfinance.com"),
    BrandDomainRule({ it.contains("hero fincorp") }, "herofincorp.com"),
    BrandDomainRule({ it.contains("tvs credit") }, "tvscredit.com"),
    BrandDomainRule({ it.contains("sundaram finance") || it.contains("sundaram home") }, "sundaramfinance.in"),
    BrandDomainRule({ it.contains("manappuram") }, "manappuram.com"),
    BrandDomainRule({ it.contains("home credit") }, "homecredit.co.in"),
    BrandDomainRule({ it.contains("hdb financial") || containsWord(it, "hdbfs") }, "hdbfs.com"),
    BrandDomainRule({ it.contains("smfg") || it.contains("fullerton") }, "smfgindiacredit.com"),
    BrandDomainRule({ it.contains("indiabulls") || it.contains("sammaan") }, "sammaancapital.com"),
    BrandDomainRule({ it.contains("kreditbee") }, "kreditbee.in"),
    BrandDomainRule({ containsWord(it, "navi") || it.contains("navi finserv") }, "navi.com"),
    BrandDomainRule({ it.contains("fibe") || it.contains("earlysalary") }, "fibe.in"),
    BrandDomainRule({ it.contains("cashe") }, "cashe.co.in"),
    BrandDomainRule({ it.contains("kissht") || containsWord(it, "ring") }, "kissht.com"),
    BrandDomainRule({ it.contains("paysense") }, "gopaysense.com"),
    BrandDomainRule({ it.contains("axio") || it.contains("capital float") }, "axio.co.in"),
    BrandDomainRule({ it.contains("lic housing") || it.contains("lichfl") }, "lichousing.com"),
    BrandDomainRule({ it.contains("pnb housing") }, "pnbhousing.com"),
    BrandDomainRule({ it.contains("gic housing") }, "gichfindia.com"),
    BrandDomainRule({ it.contains("aavas") }, "aavas.in"),
    BrandDomainRule({ it.contains("aptus") }, "aptusindia.com"),
    BrandDomainRule({ it.contains("can fin") || it.contains("canfin") }, "canfinhomes.com"),
    BrandDomainRule({ it.contains("repco") }, "repcohome.com"),
    BrandDomainRule({ it.contains("ugro") }, "ugrocapital.com"),
    BrandDomainRule({ it.contains("kogta") }, "kogta.in"),
    BrandDomainRule({ it.contains("dmi finance") }, "dmifinance.in"),
    BrandDomainRule({ it.contains("lendingkart") }, "lendingkart.com"),
    BrandDomainRule({ it.contains("dhani") }, "dhani.com"),
    BrandDomainRule({ it.contains("branch international") }, "branch.co"),

    // --- Water Boards & Municipal Corporations ---
    BrandDomainRule({ it.contains("delhi jal board") || containsWord(it, "djb") }, "delhijalboard.nic.in"),
    BrandDomainRule({ it.contains("bwssb") || it.contains("bangalore water") }, "bwssb.gov.in"),
    BrandDomainRule({ it.contains("hmwssb") || it.contains("hyderabad metropolitan water") }, "hyderabadwater.gov.in"),
    BrandDomainRule({ it.contains("mcgm") || it.contains("brihanmumbai") || containsWord(it, "bmc") }, "mcgm.gov.in"),
    BrandDomainRule({ it.contains("cmwssb") || it.contains("chennai metro water") }, "chennaimetrowater.tn.gov.in"),
    BrandDomainRule({ it.contains("kerala water") || containsWord(it, "kwa") }, "kwa.kerala.gov.in"),
    BrandDomainRule({ it.contains("pcmc") || it.contains("pimpri chinchwad") }, "pcmcindia.gov.in"),
    BrandDomainRule({ it.contains("pune municipal") || containsWord(it, "pmc") }, "pmc.gov.in"),
    BrandDomainRule({ it.contains("ahmedabad municipal") || containsWord(it, "amc") }, "ahmedabadcity.gov.in"),
    BrandDomainRule({ it.contains("ghmc") || it.contains("greater hyderabad municipal") }, "ghmc.gov.in"),
    BrandDomainRule({ it.contains("bbmp") || it.contains("bruhat bengaluru") }, "bbmp.gov.in"),
    BrandDomainRule({ it.contains("surat municipal") || containsWord(it, "smc") }, "suratmunicipal.gov.in"),
    BrandDomainRule({ it.contains("vadodara municipal") || containsWord(it, "vmc") }, "vmc.gov.in"),
    BrandDomainRule({ it.contains("indore municipal") || containsWord(it, "imc") }, "imcindore.mp.gov.in"),
    BrandDomainRule({ it.contains("kolkata municipal") || containsWord(it, "kmc") }, "kmcgov.in"),
    BrandDomainRule({ it.contains("nagpur municipal") || containsWord(it, "nmc") }, "nmcnagpur.gov.in"),
    BrandDomainRule({ it.contains("gvmc") || it.contains("visakhapatnam") }, "gvmc.gov.in"),
    BrandDomainRule({ it.contains("gmda") || it.contains("gurugram metropolitan") }, "gmda.gov.in"),

    // --- OTT, Subscriptions, Digital & Credit Bureaus ---
    BrandDomainRule({ containsWord(it, "aha") || it.contains("aha video") }, "aha.video"),
    BrandDomainRule({ it.contains("hoichoi") }, "hoichoi.tv"),
    BrandDomainRule({ it.contains("lionsgate") }, "lionsgateplay.com"),
    BrandDomainRule({ it.contains("discovery+") || it.contains("discovery plus") }, "discoveryplus.in"),
    BrandDomainRule({ it.contains("fancode") }, "fancode.com"),
    BrandDomainRule({ it.contains("jiosaavn") || it.contains("saavn") }, "jiosaavn.com"),
    BrandDomainRule({ it.contains("gaana") }, "gaana.com"),
    BrandDomainRule({ it.contains("audible") }, "audible.in"),
    BrandDomainRule({ it.contains("times prime") }, "timesprime.com"),
    BrandDomainRule({ it.contains("mx player") }, "mxplayer.in"),
    BrandDomainRule({ it.contains("shemaroo") }, "shemaroome.com"),
    BrandDomainRule({ it.contains("eros now") }, "erosnow.com"),
    BrandDomainRule({ it.contains("altt") || it.contains("altbalaji") }, "altt.co.in"),
    BrandDomainRule({ it.contains("hungama") }, "hungama.com"),
    BrandDomainRule({ it.contains("chaupal") }, "chaupal.tv"),
    BrandDomainRule({ it.contains("crunchyroll") }, "crunchyroll.com"),
    BrandDomainRule({ it.contains("canva") }, "canva.com"),
    BrandDomainRule({ it.contains("adobe") }, "adobe.com"),
    BrandDomainRule({ it.contains("linkedin") }, "linkedin.com"),
    BrandDomainRule({ it.contains("dropbox") }, "dropbox.com"),
    BrandDomainRule({ it.contains("notion") }, "notion.so"),
    BrandDomainRule({ it.contains("zoom") }, "zoom.us"),
    BrandDomainRule({ it.contains("mcafee") }, "mcafee.com"),
    BrandDomainRule({ it.contains("norton") }, "norton.com"),
    BrandDomainRule({ it.contains("kaspersky") }, "kaspersky.co.in"),
    BrandDomainRule({ it.contains("nordvpn") }, "nordvpn.com"),
    BrandDomainRule({ it.contains("bookmyshow") }, "bookmyshow.com"),
    BrandDomainRule({ it.contains("cibil") || it.contains("transunion") }, "cibil.com"),
    BrandDomainRule({ it.contains("experian") }, "experian.in"),
    BrandDomainRule({ it.contains("equifax") }, "equifax.co.in"),
    BrandDomainRule({ it.contains("crif") }, "crifhighmark.com"),
    BrandDomainRule({ it.contains("vedantu") }, "vedantu.com"),
    BrandDomainRule({ it.contains("upgrad") }, "upgrad.com"),
    BrandDomainRule({ it.contains("physics wallah") || it.contains("physicswallah") }, "pw.live"),
    BrandDomainRule({ it.contains("coursera") }, "coursera.org"),
    BrandDomainRule({ it.contains("narayana") }, "narayanagroup.com"),
    BrandDomainRule({ it.contains("chaitanya") }, "srichaitanya.net")
)

/**
 * Resolves a verified Indian BBPS brand/board/bank/insurer/ISP/OTT provider name to its official domain.
 * Returns null for unknown/hyper-local entities so generic fallback icons are kept only when no official domain exists.
 */
fun resolveOfficialBrandDomain(nameOrId: String, categoryHint: String = ""): String? {
    val cleanName = nameOrId.trim().lowercase(Locale.US)
    if (cleanName.isBlank()) return null
    val match = OFFICIAL_BRAND_DOMAIN_RULES.firstOrNull { it.matcher(cleanName) }?.domain
    if (match != null) return match
    val hint = categoryHint.trim().lowercase(Locale.US)
    return when {
        hint.contains("credit score") && cleanName.contains("credit") -> "cibil.com"
        else -> null
    }
}

/**
 * Builds a high-resolution (128x128) official brand icon URL via Google's public favicon CDN
 * for verified Indian BBPS billers that do not yet have a bundled local drawable.
 */
fun resolveOfficialBrandLogoUrl(nameOrId: String, categoryHint: String = ""): String? {
    val domain = resolveOfficialBrandDomain(nameOrId, categoryHint) ?: return null
    return "https://www.google.com/s2/favicons?domain=$domain&sz=128"
}

/** Category-aware hints when the biller name is generic (e.g. "DTH", "Water Board"). */
fun enrichBrandNameForLogoLookup(name: String, categoryHint: String, brandDisplayName: String = ""): String {
    val trimmed = name.trim()
    if (trimmed.isNotBlank() && trimmed.length > 2 &&
        !trimmed.equals("utility", ignoreCase = true) &&
        !trimmed.equals("dth", ignoreCase = true) &&
        !trimmed.equals("fastag", ignoreCase = true)
    ) {
        return trimmed
    }
    val fromBrand = brandDisplayName.trim()
    if (fromBrand.isNotBlank() && fromBrand.length > 2 &&
        !fromBrand.equals("utility", ignoreCase = true) &&
        !fromBrand.equals("dth", ignoreCase = true) &&
        !fromBrand.equals("fastag", ignoreCase = true)
    ) {
        return fromBrand
    }
    val hint = categoryHint.trim()
    return when {
        hint.contains("electric", ignoreCase = true) -> "Electricity Board"
        hint.contains("water", ignoreCase = true) -> "Water Board"
        hint.contains("fastag", ignoreCase = true) -> "FASTag"
        hint.contains("dth", ignoreCase = true) -> "Tata Play"
        hint.contains("mobile", ignoreCase = true) || hint.contains("prepaid", ignoreCase = true) -> "Jio"
        hint.contains("postpaid", ignoreCase = true) -> "Airtel"
        hint.contains("broadband", ignoreCase = true) || hint.contains("fiber", ignoreCase = true) -> "ACT Fibernet"
        hint.contains("gas", ignoreCase = true) && hint.contains("lpg", ignoreCase = true) -> "Indane Gas"
        hint.contains("piped gas", ignoreCase = true) -> "Indraprastha Gas"
        hint.contains("insurance", ignoreCase = true) || hint.contains("lic", ignoreCase = true) -> "LIC of India"
        hint.contains("loan", ignoreCase = true) -> "Bajaj Finance"
        hint.contains("credit card", ignoreCase = true) -> "HDFC Bank"
        hint.contains("subscription", ignoreCase = true) || hint.contains("ott", ignoreCase = true) -> "Netflix"
        hint.contains("metro", ignoreCase = true) || hint.contains("ncmc", ignoreCase = true) -> "Delhi Metro"
        else -> trimmed
    }
}
