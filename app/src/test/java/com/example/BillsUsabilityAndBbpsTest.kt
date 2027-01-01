package com.example

import com.example.merchant247.BbpsBillHelpers
import com.example.merchant247.BbpsInputParamSpec
import com.example.merchant247.InMemoryMerchant247SavedBillerStore
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.PrefetchedBillItem
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillsUsabilityAndBbpsTest {

    @Test
    fun repairAndDeduplicate_idfcFastagSavedAsElectricityAndFastag_collapsesToSingleFastag() {
        val misclassified = SavedBillerRecord(
            id = "old_elec",
            nickname = "Gajawad Srinivas",
            categoryLabel = "Electricity",
            accountNumber = "TS08EV2288",
            brand = SavedBillerBrand.ELECTRICITY,
            billerId = "IDFC00000NAT01",
            billerName = "IDFC FIRST Bank FASTag",
            paramName = "Vehicle Registration Number",
            verifiedFromApi = true,
            createdAtEpochMs = 1000L
        )
        val properFastag = SavedBillerRecord(
            id = "new_fastag",
            nickname = "Gajawad Srinivas",
            categoryLabel = "FASTag",
            accountNumber = "ts08 ev 2288",
            brand = SavedBillerBrand.FASTAG,
            billerId = "IDFC00000NAT01",
            billerName = "IDFC FIRST Bank FASTag",
            paramName = "Vehicle Registration Number",
            savedParams = mapOf("Vehicle Registration Number" to "TS08EV2288"),
            verifiedFromApi = true,
            createdAtEpochMs = 2000L
        )

        val deduped = BbpsBillHelpers.deduplicateSavedBillers(listOf(misclassified, properFastag))
        assertEquals(1, deduped.size)
        assertEquals(SavedBillerBrand.FASTAG, deduped.first().brand)
        assertEquals("FASTag", deduped.first().categoryLabel)
        assertTrue(deduped.first().isRechargeBased)
    }

    @Test
    fun repairMisclassifiedBrand_vehiclePlateUnderElectricity_becomesFastag() {
        val record = SavedBillerRecord(
            id = "veh_1",
            nickname = "My Car",
            categoryLabel = "Electricity",
            accountNumber = "TS08EV2288",
            brand = SavedBillerBrand.ELECTRICITY,
            billerName = "IDFC FIRST Bank",
            verifiedFromApi = true
        )
        val repaired = BbpsBillHelpers.repairMisclassifiedBrand(record)
        assertEquals(SavedBillerBrand.FASTAG, repaired.brand)
        assertTrue(repaired.isRechargeBased)
    }

    @Test
    fun sortPrefetchedBillsByDueDate_excludesFastagDthPrepaidAndNcmc() {
        val fastagBill = sampleBill(
            recordId = "fastag_1",
            billerId = "IDFC00000NAT01",
            billerName = "IDFC FIRST Bank FASTag",
            category = "FASTag",
            account = "TS08EV2288",
            amount = 100.0,
            dueDate = "",
            brand = SavedBillerBrand.FASTAG,
            requestId = "req_f1"
        )
        val dthBill = sampleBill(
            recordId = "dth_1",
            billerId = "TATA00000NAT01",
            billerName = "Tata Play DTH",
            category = "DTH",
            account = "1234567890",
            amount = 350.0,
            dueDate = "",
            brand = SavedBillerBrand.DTH,
            requestId = "req_d1"
        )
        val prepaidBill = sampleBill(
            recordId = "pre_1",
            billerId = "JIO00000NAT01",
            billerName = "Jio Prepaid",
            category = "Mobile Prepaid",
            account = "9876543210",
            amount = 299.0,
            dueDate = "",
            brand = SavedBillerBrand.JIO,
            requestId = "req_p1"
        )
        val iciciCcBill = sampleBill(
            recordId = "icici_1",
            billerId = "ICIC00000NAT01",
            billerName = "ICICI Credit Card",
            category = "Credit Card",
            account = "9005",
            amount = 14365.52,
            dueDate = "2027-01-03",
            brand = SavedBillerBrand.CREDIT_CARD,
            requestId = "req_cc1"
        )

        val sorted = Merchant247Validators.sortPrefetchedBillsByDueDate(
            listOf(fastagBill, dthBill, prepaidBill, iciciCcBill)
        )
        assertEquals(1, sorted.size)
        assertEquals("icici_1", sorted.first().billerRecordId)
        assertFalse(sorted.first().isRechargeBased)
    }

    @Test
    fun deduplicatePrefetchedBills_collapsesDuplicateRequestAndAccountEntries() {
        val olderNoDate = sampleBill(
            recordId = "cc_a",
            billerId = "HDFC00000NAT01",
            billerName = "HDFC Bank Credit Card",
            category = "Credit Card",
            account = "XX4321",
            amount = 5200.0,
            dueDate = "",
            brand = SavedBillerBrand.CREDIT_CARD,
            requestId = "req_hdfc_1",
            fetchedAt = 1000L
        )
        val newerWithDate = sampleBill(
            recordId = "cc_b",
            billerId = "HDFC00000NAT01",
            billerName = "HDFC Bank Credit Card",
            category = "Credit Card",
            account = "4321",
            amount = 5200.0,
            dueDate = "2027-01-10",
            brand = SavedBillerBrand.CREDIT_CARD,
            requestId = "req_hdfc_2",
            fetchedAt = 2000L
        )
        val exactSameReq = newerWithDate.copy(billerRecordId = "cc_c", billAmount = 5200.0)

        val result = BbpsBillHelpers.deduplicatePrefetchedBills(
            listOf(olderNoDate, newerWithDate, exactSameReq)
        )
        assertEquals(1, result.size)
        assertEquals("2027-01-10", result.first().dueDate)
    }

    @Test
    fun buildBbpsParams_hdfcCreditCard_mapsMobileAndLast4WithoutSwapping() {
        val specs = listOf(
            BbpsInputParamSpec(
                paramName = "Registered Mobile Number",
                dataType = "NUMERIC",
                minLength = 10,
                maxLength = 10,
                isOptional = false
            ),
            BbpsInputParamSpec(
                paramName = "Last 4 digits of Credit Card Number",
                dataType = "NUMERIC",
                minLength = 4,
                maxLength = 4,
                isOptional = false
            )
        )

        val params = BbpsBillHelpers.buildBbpsParams(
            specs = specs,
            savedParams = emptyMap(),
            primaryAccount = "XX4321",
            mobileNumber = "+91 9876543210"
        )

        assertEquals("9876543210", params["Registered Mobile Number"])
        assertEquals("4321", params["Last 4 digits of Credit Card Number"])
        assertTrue(BbpsBillHelpers.missingRequiredParams(specs, params).isEmpty())
    }

    @Test
    fun buildBbpsParams_savedParamsPreservedAcrossMultipleCreditCardFields() {
        val specs = listOf(
            BbpsInputParamSpec(paramName = "Registered Mobile Number", dataType = "NUMERIC", minLength = 10, maxLength = 10),
            BbpsInputParamSpec(paramName = "Last 4 digits of Card", dataType = "NUMERIC", minLength = 4, maxLength = 4)
        )
        val params = BbpsBillHelpers.buildBbpsParams(
            specs = specs,
            savedParams = mapOf(
                "Registered Mobile Number" to "9123456789",
                "Last 4 digits of Card" to "8899"
            ),
            primaryAccount = "8899",
            mobileNumber = "9000000000"
        )
        assertEquals("9123456789", params["Registered Mobile Number"])
        assertEquals("8899", params["Last 4 digits of Card"])
    }

    @Test
    fun inMemoryStore_upsertDeduplicatesAndMergesSavedParams() {
        val store = InMemoryMerchant247SavedBillerStore()
        store.upsert(
            SavedBillerRecord(
                id = "hdfc_1",
                nickname = "HDFC Card",
                categoryLabel = "Credit Card",
                accountNumber = "XX4321",
                brand = SavedBillerBrand.CREDIT_CARD,
                billerId = "HDFC00000NAT01",
                billerName = "HDFC Bank Credit Card",
                paramName = "Last 4 digits of Credit Card Number",
                savedParams = mapOf("Last 4 digits of Credit Card Number" to "4321"),
                verifiedFromApi = true
            )
        )
        store.upsert(
            SavedBillerRecord(
                id = "hdfc_2",
                nickname = "HDFC Card",
                categoryLabel = "Credit Card",
                accountNumber = "4321",
                brand = SavedBillerBrand.CREDIT_CARD,
                billerId = "HDFC00000NAT01",
                billerName = "HDFC Bank Credit Card",
                paramName = "Last 4 digits of Credit Card Number",
                savedParams = mapOf(
                    "Registered Mobile Number" to "9876543210",
                    "Last 4 digits of Credit Card Number" to "4321"
                ),
                verifiedFromApi = true
            )
        )

        val stored = store.billers.value
        assertEquals(1, stored.size)
        assertEquals("9876543210", stored.first().savedParams["Registered Mobile Number"])
        assertEquals("4321", stored.first().savedParams["Last 4 digits of Credit Card Number"])
    }

    @Test
    fun buildBbpsParams_vehicleRegisteredNumberVrn_doesNotPrefillMobileNumber() {
        val specs = listOf(
            BbpsInputParamSpec(
                paramName = "Vehicle Registered Number (VRN)",
                dataType = "ALPHANUMERIC",
                minLength = 7,
                maxLength = 15,
                isOptional = false
            )
        )
        val params = BbpsBillHelpers.buildBbpsParams(
            specs = specs,
            savedParams = emptyMap(),
            primaryAccount = "",
            mobileNumber = "9493833887"
        )
        assertFalse(BbpsBillHelpers.isMobileParamSpec(specs.first()))
        assertTrue(params["Vehicle Registered Number (VRN)"].isNullOrBlank())
    }

    @Test
    fun isMobileParamSpec_distinguishesMobileFieldsFromOtherRegisteredFields() {
        assertFalse(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Vehicle Registered Number (VRN)")))
        assertFalse(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Registered Vehicle Number")))
        assertFalse(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Registered Email ID")))
        assertFalse(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Registered Account Number")))
        assertFalse(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Contact Email")))

        assertTrue(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Registered Mobile Number", dataType = "NUMERIC", minLength = 10, maxLength = 10)))
        assertTrue(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("Mobile Number linked to Credit Card", dataType = "NUMERIC", minLength = 10, maxLength = 10)))
        assertTrue(BbpsBillHelpers.isMobileParamSpec(BbpsInputParamSpec("RMN", dataType = "NUMERIC", minLength = 10, maxLength = 10)))
    }

    @Test
    fun npsTierWithZeroMaxLength_resolvesToDropdownAndNeverTruncatesToEmpty() {
        val tierSpec = BbpsInputParamSpec(
            paramName = "Tier",
            dataType = "ALPHANUMERIC",
            minLength = 0,
            maxLength = 0,
            isOptional = false
        )
        val resolved = com.example.merchant247.BbpsFieldCatalog.resolveField(
            spec = tierSpec,
            categoryHint = "National Pension System",
            billerName = "National Pension System"
        )
        assertEquals(com.example.merchant247.BbpsFieldControlType.DROPDOWN, resolved.controlType)
        assertEquals(listOf("Tier I", "Tier II"), resolved.dropdownOptions)
        assertEquals("Tier I", com.example.merchant247.BbpsFieldCatalog.sanitizeInput("Tier I", resolved))
        assertFalse(resolved.helperText.contains("0 characters"))
        assertFalse(resolved.allowPrefillMobile)
        assertFalse(resolved.allowPrefillPrimaryAccount)
    }

    @Test
    fun npsAllFields_resolveToProperControlsAndSafePrefills() {
        val amountSpec = BbpsInputParamSpec("Contribution Amount (Rs.)", "NUMERIC", minLength = 3, maxLength = 12)
        val dobSpec = BbpsInputParamSpec("DOB (dd/mm/yyyy)", "ALPHANUMERIC", minLength = 10, maxLength = 10)
        val pranSpec = BbpsInputParamSpec("PRAN (12 Digit)/Mobile Number (10 Digit)", "NUMERIC", minLength = 10, maxLength = 12)
        val tierSpec = BbpsInputParamSpec("Tier", "ALPHANUMERIC", minLength = 0, maxLength = 0)

        val rAmount = com.example.merchant247.BbpsFieldCatalog.resolveField(amountSpec, "National Pension System", "NPS")
        val rDob = com.example.merchant247.BbpsFieldCatalog.resolveField(dobSpec, "National Pension System", "NPS")
        val rPran = com.example.merchant247.BbpsFieldCatalog.resolveField(pranSpec, "National Pension System", "NPS")
        val rTier = com.example.merchant247.BbpsFieldCatalog.resolveField(tierSpec, "National Pension System", "NPS")

        assertEquals(com.example.merchant247.BbpsFieldControlType.AMOUNT, rAmount.controlType)
        assertEquals("100.50", com.example.merchant247.BbpsFieldCatalog.sanitizeInput("100.509", rAmount))
        assertEquals(com.example.merchant247.BbpsFieldControlType.DATE, rDob.controlType)
        assertEquals("18/08/1992", com.example.merchant247.BbpsFieldCatalog.formatDateForPattern(1992, 8, 18, rDob.dateFormatPattern))
        assertEquals(com.example.merchant247.BbpsFieldControlType.PRAN_OR_MOBILE, rPran.controlType)
        assertEquals(com.example.merchant247.BbpsFieldControlType.DROPDOWN, rTier.controlType)

        val mapped = BbpsBillHelpers.buildBbpsParams(
            specs = listOf(amountSpec, dobSpec, pranSpec, tierSpec),
            savedParams = emptyMap(),
            primaryAccount = "9493833887",
            mobileNumber = "9493833887",
            categoryHint = "National Pension System",
            billerName = "National Pension System"
        )
        assertTrue(mapped["Contribution Amount (Rs.)"].isNullOrBlank())
        assertTrue(mapped["DOB (dd/mm/yyyy)"].isNullOrBlank())
        assertTrue(mapped["Tier"].isNullOrBlank())
        assertEquals("9493833887", mapped["PRAN (12 Digit)/Mobile Number (10 Digit)"])
    }

    @Test
    fun regexAlternationAndApiOptions_resolveToDropdown() {
        val fromRegex = BbpsInputParamSpec(
            paramName = "Payment Mode",
            regex = "^(Monthly|Quarterly|Yearly)$"
        )
        val rRegex = com.example.merchant247.BbpsFieldCatalog.resolveField(fromRegex, "Insurance", "LIC")
        assertEquals(com.example.merchant247.BbpsFieldControlType.DROPDOWN, rRegex.controlType)
        assertEquals(listOf("Monthly", "Quarterly", "Yearly"), rRegex.dropdownOptions)

        val fromApi = BbpsInputParamSpec(
            paramName = "Billing Unit (BU)",
            options = listOf("4011 - Pune", "4012 - Mumbai")
        )
        val rApi = com.example.merchant247.BbpsFieldCatalog.resolveField(fromApi, "Electricity", "MSEDCL")
        assertEquals(com.example.merchant247.BbpsFieldControlType.DROPDOWN, rApi.controlType)
        assertEquals(listOf("4011 - Pune", "4012 - Mumbai"), rApi.dropdownOptions)
    }

    @Test
    fun bbpsErrorMessages_extractsSpecificUpstreamReasonOverGenericOuterMessage() {
        val json = com.google.gson.JsonParser.parseString(
            """
            {
              "status": false,
              "message": "BBPS request failed.",
              "data": {
                "billFetchResponse": {
                  "responseCode": "BFR001",
                  "responseReason": "FAILURE",
                  "errorInfo": {
                    "error": [
                      { "errorCode": "BFR001", "errorMessage": "Invalid Vehicle Registration Number" }
                    ]
                  }
                }
              }
            }
            """.trimIndent()
        ).asJsonObject

        val extracted = com.example.merchant247.BbpsErrorMessages.extractUpstreamMessage(json)
        assertEquals("Invalid Vehicle Registration Number (BFR001)", extracted)

        val formatted503 = com.example.merchant247.BbpsErrorMessages.formatHttpErrorMessage(
            httpCode = 503,
            upstreamMessage = "BBPS request failed."
        )
        assertTrue(formatted503.contains("temporarily down", ignoreCase = true))
        assertTrue(formatted503.contains("503"))

        val formatted502WithDetail = com.example.merchant247.BbpsErrorMessages.formatHttpErrorMessage(
            httpCode = 502,
            upstreamMessage = "Biller bank gateway is down for maintenance"
        )
        assertTrue(formatted502WithDetail.contains("Biller bank gateway is down for maintenance"))
        assertTrue(formatted502WithDetail.contains("502"))

        val timeoutMsg = com.example.merchant247.BbpsErrorMessages.formatNetworkException(
            java.net.SocketTimeoutException("Read timed out")
        )
        assertTrue(timeoutMsg.contains("timed out", ignoreCase = true))
    }

    @Test
    fun iciciPrudentialDobDdMmmYyyy_detectsPatternAllowsLettersAndConvertsCommonFormats() {
        val dobSpec = BbpsInputParamSpec(
            paramName = "DOB (DD-MMM-YYYY)",
            dataType = "ALPHANUMERIC",
            isOptional = false,
            minLength = 11,
            maxLength = 11
        )
        val policySpec = BbpsInputParamSpec(
            paramName = "Policy Number",
            dataType = "ALPHANUMERIC",
            isOptional = false,
            minLength = 8,
            maxLength = 16
        )

        val resolvedDob = com.example.merchant247.BbpsFieldCatalog.resolveField(
            spec = dobSpec,
            categoryHint = "Insurance",
            billerName = "ICICI Prudential Life Insurance Renewal"
        )
        assertEquals(com.example.merchant247.BbpsFieldControlType.DATE, resolvedDob.controlType)
        assertEquals("dd-MMM-yyyy", resolvedDob.dateFormatPattern)
        assertTrue(resolvedDob.helperText.contains("DD-MMM-YYYY"))
        assertFalse(resolvedDob.helperText.contains("DD/MM/YYYY"))

        // Letters must NOT be stripped when typing DD-MMM-YYYY manually
        assertEquals("18-Aug-1992", com.example.merchant247.BbpsFieldCatalog.sanitizeInput("18-Aug-1992", resolvedDob))
        assertEquals("18-AUG-1992", com.example.merchant247.BbpsFieldCatalog.sanitizeInput("18-AUG-1992", resolvedDob))

        // Typing or pasting 18/08/1992 or 18-08-1992 or 1992-08-18 or 18081992 auto-converts to 18-Aug-1992
        assertEquals("18-Aug-1992", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("18/08/1992", resolvedDob))
        assertEquals("18-Aug-1992", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("18-08-1992", resolvedDob))
        assertEquals("18-Aug-1992", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("1992-08-18", resolvedDob))
        assertEquals("18-Aug-1992", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("18081992", resolvedDob))

        // Calendar formatter outputs exact 11-char DD-MMM-YYYY
        assertEquals(
            "18-Aug-1992",
            com.example.merchant247.BbpsFieldCatalog.formatDateForPattern(1992, 8, 18, resolvedDob.dateFormatPattern)
        )

        // Validation accepts auto-converted 18/08/1992 + 8-char Policy Number F4500739 with zero errors
        val validationError = Merchant247Validators.validateBbpsInputParams(
            specs = listOf(dobSpec, policySpec),
            params = mapOf(
                "DOB (DD-MMM-YYYY)" to "18/08/1992",
                "Policy Number" to "F4500739"
            ),
            categoryHint = "Insurance",
            billerName = "ICICI Prudential Life Insurance Renewal"
        )
        assertEquals(null, validationError)
    }

    @Test
    fun allDateFormatsAndRegexCasing_detectFormatAndConvertAccurately() {
        // Uppercase month regex like ICICI/LIC strict regexes
        val upperMonthSpec = BbpsInputParamSpec(
            paramName = "DOB (DD-MMM-YYYY)",
            regex = "^(0[1-9]|[12][0-9]|3[01])-(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)-(19|20)\\d{2}$",
            minLength = 11,
            maxLength = 11
        )
        val rUpper = com.example.merchant247.BbpsFieldCatalog.resolveField(upperMonthSpec, "Insurance", "LIC")
        assertEquals("18-AUG-1992", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("18/08/1992", rUpper))
        assertEquals(
            null,
            Merchant247Validators.validateBbpsInputParams(listOf(upperMonthSpec), mapOf("DOB (DD-MMM-YYYY)" to "18/08/1992"))
        )

        // Regex-only DOB without pattern in paramName
        val isoDobSpec = BbpsInputParamSpec(
            paramName = "DOB",
            regex = "^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$",
            minLength = 10,
            maxLength = 10
        )
        val rIso = com.example.merchant247.BbpsFieldCatalog.resolveField(isoDobSpec, "Loan", "Bajaj")
        assertEquals("yyyy-MM-dd", rIso.dateFormatPattern)
        assertEquals("1992-08-18", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("18/08/1992", rIso))

        // Compact 8-digit ddmmyyyy DOB converts pasted 18/08/1992 instead of truncating to "18/08/19"
        val compactSpec = BbpsInputParamSpec(
            paramName = "Date of Birth (DDMMYYYY)",
            dataType = "NUMERIC",
            minLength = 8,
            maxLength = 8
        )
        val rCompact = com.example.merchant247.BbpsFieldCatalog.resolveField(compactSpec, "Insurance", "SBI Life")
        assertEquals("ddMMyyyy", rCompact.dateFormatPattern)
        assertEquals("18081992", com.example.merchant247.BbpsFieldCatalog.sanitizeInput("18/08/1992", rCompact))
        assertEquals(
            null,
            Merchant247Validators.validateBbpsInputParams(listOf(compactSpec), mapOf("Date of Birth (DDMMYYYY)" to "18/08/1992"))
        )

        // Month-Year MMM-YYYY format
        val monthYearSpec = BbpsInputParamSpec(paramName = "Bill Month (MMM-YYYY)", minLength = 8, maxLength = 8)
        val rMonthYear = com.example.merchant247.BbpsFieldCatalog.resolveField(monthYearSpec)
        assertEquals("MMM-yyyy", rMonthYear.dateFormatPattern)
        assertEquals("Aug-2026", com.example.merchant247.BbpsFieldCatalog.normalizeDateValue("08/2026", rMonthYear))

        // Invalid calendar date (31 Feb) is rejected with clear date format guidance
        val invalidDateErr = Merchant247Validators.validateBbpsInputParams(
            listOf(upperMonthSpec),
            mapOf("DOB (DD-MMM-YYYY)" to "31/02/1992")
        )
        assertTrue(invalidDateErr != null && invalidDateErr.contains("DD-MMM-YYYY"))
    }

    @Test
    fun allCategoriesAudit_preventsCrossCategoryMisclassificationAndValidatesAmountsAndNames() {
        // 1. NPS Contribution Amount with NUMERIC dataType allows decimal rupees like "100.50"
        val npsAmount = BbpsInputParamSpec("Contribution Amount (Rs.)", dataType = "NUMERIC", minLength = 3, maxLength = 12)
        assertEquals(
            null,
            Merchant247Validators.validateBbpsInputParams(
                listOf(npsAmount),
                mapOf("Contribution Amount (Rs.)" to "100.50"),
                categoryHint = "National Pension System"
            )
        )

        // 2. Education "Registration Number" must NOT resolve to Vehicle Number ("TS09AB1234")
        val eduReg = BbpsInputParamSpec("Registration Number", dataType = "ALPHANUMERIC", minLength = 6, maxLength = 20)
        val rEdu = com.example.merchant247.BbpsFieldCatalog.resolveField(eduReg, "Education Fees", "Delhi University")
        assertEquals(com.example.merchant247.BbpsFieldControlType.ALPHANUMERIC_ID, rEdu.controlType)
        assertFalse(rEdu.helperText.contains("TS09AB1234"))

        // 3. Landline "Telephone Number (with STD Code)" must NOT resolve as 10-digit mobile or prefill mobile
        val landline = BbpsInputParamSpec("Telephone Number (with STD Code)", dataType = "NUMERIC", minLength = 10, maxLength = 11)
        assertFalse(BbpsBillHelpers.isMobileParamSpec(landline))
        val rLandline = com.example.merchant247.BbpsFieldCatalog.resolveField(landline, "Landline Postpaid", "BSNL Landline")
        assertEquals(com.example.merchant247.BbpsFieldControlType.NUMERIC_ID, rLandline.controlType)
        assertFalse(rLandline.allowPrefillMobile)

        // 4. Credit Card Holder Name stays text (not forced to Credit Card numeric input)
        val cardHolderName = BbpsInputParamSpec("Credit Card Holder Name", dataType = "ALPHANUMERIC", minLength = 2, maxLength = 50)
        val rCardName = com.example.merchant247.BbpsFieldCatalog.resolveField(cardHolderName, "Credit Card", "Axis Bank")
        assertEquals(com.example.merchant247.BbpsFieldControlType.ALPHANUMERIC_ID, rCardName.controlType)
        assertFalse(rCardName.allowPrefillPrimaryAccount)

        // 5. DTH Viewing Card Number is NOT labeled as 15-16 digit Credit Card
        val vcSpec = BbpsInputParamSpec("Viewing Card Number", dataType = "NUMERIC", minLength = 11, maxLength = 11)
        val rVc = com.example.merchant247.BbpsFieldCatalog.resolveField(vcSpec, "DTH", "Dish TV")
        assertEquals(com.example.merchant247.BbpsFieldControlType.NUMERIC_ID, rVc.controlType)

        // 6. Non-capturing regex dropdown ^(?:Tier I|Tier II)$ and OfflineBbpsParamSpec zero-length sanitization
        val nonCapturing = BbpsInputParamSpec("Tier", regex = "^(?:Tier I|Tier II)$", minLength = 0, maxLength = 0)
        val rNonCap = com.example.merchant247.BbpsFieldCatalog.resolveField(nonCapturing, "NPS", "NPS")
        assertEquals(com.example.merchant247.BbpsFieldControlType.DROPDOWN, rNonCap.controlType)
        assertEquals(listOf("Tier I", "Tier II"), rNonCap.dropdownOptions)

        val offlineSpec = com.example.merchant247.OfflineBbpsParamSpec(
            name = "dob",
            displayName = "DOB (DD-MMM-YYYY)",
            required = true,
            minLength = 0,
            maxLength = 0,
            dataType = "DATE"
        ).toBbpsInputParamSpec()
        assertEquals(null, offlineSpec.maxLength)
        assertEquals("dd-MMM-yyyy", com.example.merchant247.BbpsFieldCatalog.resolveField(offlineSpec).dateFormatPattern)
    }

    @Test
    fun insuranceRankingAndVariantBadges_placeRenewalBeforeFirstPremiumAndCarryOverInputs() {
        val iciciFirst = com.example.merchant247.BbpsBiller(
            billerId = "ICIC00000NATF1",
            billerName = "ICICI Prudential Life Insurance First Premium",
            categoryName = "Insurance",
            coverage = "IND"
        )
        val iciciRenewal = com.example.merchant247.BbpsBiller(
            billerId = "ICIC00000NATR1",
            billerName = "ICICI Prudential Life Insurance Renewal",
            categoryName = "Insurance",
            coverage = "IND"
        )
        val hdfcFirst = com.example.merchant247.BbpsBiller(
            billerId = "HDFC00000NATF1",
            billerName = "HDFC Life Insurance First Premium",
            categoryName = "Insurance",
            coverage = "IND"
        )
        val hdfcRenewal = com.example.merchant247.BbpsBiller(
            billerId = "HDFC00000NATR1",
            billerName = "HDFC Life Insurance Renewal",
            categoryName = "Insurance",
            coverage = "IND"
        )

        val sorted = com.example.merchant247.BbpsCatalogOrganizer.sortBillersByPopularity(
            listOf(iciciFirst, hdfcFirst, hdfcRenewal, iciciRenewal)
        )
        assertEquals(
            listOf("HDFC00000NATR1", "ICIC00000NATR1", "HDFC00000NATF1", "ICIC00000NATF1"),
            sorted.map { it.biller.billerId }
        )
        assertEquals("Renewal", com.example.merchant247.BbpsCatalogOrganizer.billerVariantBadge(iciciRenewal.billerName))
        assertEquals("1st Premium", com.example.merchant247.BbpsCatalogOrganizer.billerVariantBadge(iciciFirst.billerName))

        val counterpart = com.example.merchant247.BbpsCatalogOrganizer.findRenewalCounterpart(
            selected = iciciFirst,
            billers = listOf(iciciFirst, iciciRenewal, hdfcRenewal)
        )
        assertEquals("ICIC00000NATR1", counterpart?.billerId)

        // Switching from First Premium ("Application Number" + "Date of Birth") to Renewal
        // ("Policy Number" + "DOB (DD-MMM-YYYY)") preserves F4500739 and converts 18/08/1992 -> 18-Aug-1992
        val renewalSpecs = listOf(
            BbpsInputParamSpec("Policy Number", dataType = "ALPHANUMERIC", minLength = 8, maxLength = 16, regex = "^[A-Z0-9]{8,16}$"),
            BbpsInputParamSpec("DOB (DD-MMM-YYYY)", dataType = "ALPHANUMERIC", minLength = 11, maxLength = 11)
        )
        val carriedOver = BbpsBillHelpers.buildBbpsParams(
            specs = renewalSpecs,
            savedParams = mapOf("Application Number" to "f4500739", "Date of Birth" to "18/08/1992"),
            primaryAccount = "f4500739",
            mobileNumber = "9493833887",
            categoryHint = "Insurance",
            billerName = iciciRenewal.billerName
        )
        val normalizedCarried = com.example.merchant247.BbpsFieldCatalog.normalizeParams(
            specs = renewalSpecs,
            params = carriedOver,
            categoryHint = "Insurance",
            billerName = iciciRenewal.billerName
        )
        assertEquals("F4500739", normalizedCarried["Policy Number"])
        assertEquals("18-Aug-1992", normalizedCarried["DOB (DD-MMM-YYYY)"])
        assertEquals(
            null,
            Merchant247Validators.validateBbpsInputParams(
                specs = renewalSpecs,
                params = normalizedCarried,
                categoryHint = "Insurance",
                billerName = iciciRenewal.billerName
            )
        )

        // Entering 8-char Policy Number F4500739 on First Premium surfaces a clear Switch to Renewal hint
        val firstPremiumSpecs = listOf(
            BbpsInputParamSpec("Application Number", dataType = "ALPHANUMERIC", minLength = 10, maxLength = 15),
            BbpsInputParamSpec("Date of Birth", dataType = "ALPHANUMERIC", minLength = 10, maxLength = 10)
        )
        val firstErr = Merchant247Validators.validateBbpsInputParams(
            specs = firstPremiumSpecs,
            params = mapOf("Application Number" to "F4500739", "Date of Birth" to "18/08/1992"),
            categoryHint = "Insurance",
            billerName = iciciFirst.billerName
        )
        assertTrue(firstErr != null && firstErr.contains("at least 10 characters") && firstErr.contains("Renewal"))
    }

    private fun sampleBill(
        recordId: String,
        billerId: String,
        billerName: String,
        category: String,
        account: String,
        amount: Double,
        dueDate: String,
        brand: SavedBillerBrand,
        requestId: String,
        fetchedAt: Long = 1000L
    ) = PrefetchedBillItem(
        billerRecordId = recordId,
        billerId = billerId,
        billerName = billerName,
        categoryLabel = category,
        accountNumber = account,
        paramName = "Account",
        mobileNumber = "9876543210",
        customerName = "Test User",
        billAmount = amount,
        dueDate = dueDate,
        billNumber = "BILL123",
        requestId = requestId,
        brand = brand,
        fetchedAtEpochMs = fetchedAt
    )
}
