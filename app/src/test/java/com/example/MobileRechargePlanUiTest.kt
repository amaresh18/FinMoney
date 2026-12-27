package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.MobileOperator
import com.example.merchant247.MobilePlansResult
import com.example.merchant247.MobileRechargePlan
import com.example.ui.screens.merchant247.MobileRechargePlanHelper
import com.example.ui.screens.merchant247.MobileRechargeScreen
import com.example.ui.screens.merchant247.RechargePlanFilterState
import com.example.ui.screens.merchant247.RechargePlanSortOption
import com.example.ui.screens.merchant247.ValidityBucket
import com.example.ui.theme.FinMoneyTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class MobileRechargePlanUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val samplePlans = listOf(
        MobileRechargePlan(
            amount = 349.0,
            validity = "28 days",
            description = "Unlimited 5G + 2GB/day data, Unlimited Calls, 100 SMS/day, JioHotstar & Prime Video",
            category = "Unlimited",
            regionCode = "AP"
        ),
        MobileRechargePlan(
            amount = 3599.0,
            validity = "365 days",
            description = "Unlimited 5G + 2.5GB/day data, Unlimited Calls, 100 SMS/day, Netflix Basic",
            category = "Annual",
            regionCode = "AP"
        ),
        MobileRechargePlan(
            amount = 448.0,
            validity = "84 days",
            description = "Unlimited Voice Calls only, 1000 SMS total",
            category = "TRAI Mandated Packs",
            regionCode = "AP"
        ),
        MobileRechargePlan(
            amount = 49.0,
            validity = "1 day",
            description = "20GB data booster pack",
            category = "Data",
            regionCode = "AP"
        ),
        MobileRechargePlan(
            amount = 1298.0,
            validity = "10 days",
            description = "6GB data. Works in USA, Europe + 3 more countries",
            category = "International Roaming",
            regionCode = "AP"
        )
    )

    @Test
    fun parser_extractsSpecsOttsAndValueWithoutFakeOffers() {
        val parsed = MobileRechargePlanHelper.parseAll(samplePlans)
        val p349 = parsed.first { it.amountDisplay == "349" }
        assertEquals("2GB/day", p349.dataHeadline)
        assertEquals(28, p349.validityDays)
        assertTrue(p349.is5G)
        assertFalse(p349.isVoiceOnly)
        assertEquals(listOf("hotstar", "prime"), p349.ottBadges.map { it.key })
        assertNotNull(p349.pricePerDayDisplay)
        assertFalse(p349.benefitSummary.contains("Cashback", ignoreCase = true))

        val p448 = parsed.first { it.amountDisplay == "448" }
        assertTrue(p448.isVoiceOnly)
        assertEquals("VOICE ONLY PLAN", p448.ribbonLabel)
        assertTrue(p448.ottBadges.isEmpty())

        val p1298 = parsed.first { it.amountDisplay == "1298" }
        assertTrue(p1298.isInternational)
        assertEquals("INTL ROAMING", p1298.ribbonLabel)
        assertTrue(p1298.benefitSummary.startsWith("Works in USA"))
    }

    @Test
    fun filteringAndSorting_handlesSearchValidityOttAndPricePerDay() {
        val parsed = MobileRechargePlanHelper.parseAll(samplePlans)
        val tabs = MobileRechargePlanHelper.buildCategoryTabs(parsed)
        assertEquals("All Plans", tabs.first().label)
        assertTrue(tabs.any { it.label == "Unlimited" })
        assertTrue(tabs.any { it.label == "Data Packs" })
        assertTrue(tabs.any { it.label == "Voice Only" })
        assertTrue(tabs.any { it.label == "Intl Roaming" })

        val byNetflix = MobileRechargePlanHelper.filterAndSort(
            parsed,
            MobileRechargePlanHelper.TAB_ALL,
            RechargePlanFilterState(selectedOttKeys = setOf("netflix")),
            ""
        )
        assertEquals(listOf("3599"), byNetflix.map { it.amountDisplay })

        val byLowHigh = MobileRechargePlanHelper.filterAndSort(
            parsed,
            MobileRechargePlanHelper.TAB_ALL,
            RechargePlanFilterState(sort = RechargePlanSortOption.PRICE_LOW_HIGH),
            ""
        )
        assertEquals(listOf("49", "349", "448", "1298", "3599"), byLowHigh.map { it.amountDisplay })

        val byAnnual = MobileRechargePlanHelper.filterAndSort(
            parsed,
            MobileRechargePlanHelper.TAB_ALL,
            RechargePlanFilterState(selectedValidityBuckets = setOf(ValidityBucket.DAYS_91_PLUS)),
            ""
        )
        assertEquals(listOf("3599"), byAnnual.map { it.amountDisplay })

        val byBestValue = MobileRechargePlanHelper.filterAndSort(
            parsed,
            MobileRechargePlanHelper.TAB_ALL,
            RechargePlanFilterState(
                only5G = true,
                sort = RechargePlanSortOption.BEST_VALUE_PER_DAY
            ),
            ""
        )
        assertEquals(listOf("3599", "349"), byBestValue.map { it.amountDisplay })
    }

    @Test
    fun ui_displaysCredJioHybridLayoutSearchDetailSheetAndBuyCallback() {
        var submittedNumber: String? = null
        var submittedAmount: String? = null
        var submittedRegion: String? = null

        val uiState = Merchant247UiState(
            isConfigured = true,
            userDefaultMobile = "9876543210",
            operators = listOf(MobileOperator(1, "Airtel")),
            selectedOperator = MobileOperator(1, "Airtel"),
            mobilePlansResult = MobilePlansResult(
                number = "9876543210",
                regionCode = "AP",
                operatorName = "Airtel",
                circleName = "Andhra Pradesh",
                plans = samplePlans
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                MobileRechargeScreen(
                    uiState = uiState,
                    onBack = {},
                    onRefreshOperators = {},
                    onSelectOperator = {},
                    onFetchPlans = {},
                    onSubmitRecharge = { num, amt, reg ->
                        submittedNumber = num
                        submittedAmount = amt
                        submittedRegion = reg
                    },
                    onDismissAlert = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("m247_recharge_edit_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_plan_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_plan_more_tabs_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_sticky_filters_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_plans_list")
            .performScrollToNode(hasTestTag("m247_plan_card_349"))
        composeTestRule.onNodeWithText("₹349").assertIsDisplayed()
        composeTestRule.onNodeWithText("2GB/day").assertIsDisplayed()

        // Tapping Buy on a plan triggers recharge with exact number, amount, and region
        composeTestRule.onNodeWithTag("m247_plan_pay_349").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("9876543210", submittedNumber)
        assertEquals("349", submittedAmount)
        assertEquals("AP", submittedRegion)

        // Tapping "more" opens the Plan Details sheet
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("more", substring = true))[0].performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_plan_detail_sheet").assertIsDisplayed()
        submittedAmount = null
        composeTestRule.onNodeWithTag("m247_plan_detail_pay_btn")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals("349", submittedAmount)

        // Typing a custom numeric amount surfaces the direct recharge pill
        composeTestRule.onNodeWithTag("m247_plan_search_input").performTextInput("499")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Recharge ₹499 directly").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_custom_amount_recharge_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals("9876543210", submittedNumber)
        assertEquals("499", submittedAmount)
        assertEquals("AP", submittedRegion)

        // Tapping sticky FILTERS bar opens Sort & Filter sheet
        composeTestRule.onNodeWithTag("m247_sticky_filters_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_filter_sheet").assertIsDisplayed()
    }

    @Test
    fun autoFetch_triggersOnTenDigitsAndStripsCountryCode() {
        val fetched = mutableListOf<String>()
        var state by androidx.compose.runtime.mutableStateOf(
            Merchant247UiState(
                isConfigured = true,
                userDefaultMobile = "",
                operators = listOf(MobileOperator(1, "Airtel")),
                selectedOperator = MobileOperator(1, "Airtel")
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                MobileRechargeScreen(
                    uiState = state,
                    onBack = {},
                    onRefreshOperators = {},
                    onSelectOperator = {},
                    onFetchPlans = { num ->
                        fetched.add(num)
                        state = state.copy(isFetchingPlans = true)
                    },
                    onSubmitRecharge = { _, _, _ -> },
                    onDismissAlert = {}
                )
            }
        }

        // Paste with +91 prefix and spaces
        composeTestRule.onNodeWithTag("m247_recharge_number_input").performTextInput("+91 98765 43210")
        composeTestRule.waitForIdle()
        assertEquals(listOf("9876543210"), fetched)
        composeTestRule.onNodeWithTag("m247_plans_loading_card").assertIsDisplayed()

        // Plans arrive -> editor auto-collapses and plans are immediately visible
        composeTestRule.runOnIdle {
            state = state.copy(
                isFetchingPlans = false,
                mobilePlansResult = MobilePlansResult(
                    number = "9876543210",
                    regionCode = "AP",
                    operatorName = "Airtel",
                    circleName = "Andhra Pradesh",
                    plans = samplePlans
                )
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_plan_card_349").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_recharge_edit_btn").assertIsDisplayed()
    }

    @Test
    fun autoFetch_hidesStalePlansAndShowsRetryWhenEmpty() {
        val fetched = mutableListOf<String>()
        val state = Merchant247UiState(
            isConfigured = true,
            userDefaultMobile = "9123456789",
            operators = listOf(MobileOperator(1, "Jio")),
            selectedOperator = MobileOperator(1, "Jio"),
            mobilePlansResult = MobilePlansResult(
                number = "9123456789",
                regionCode = "TS",
                operatorName = "Jio",
                circleName = "Telangana",
                plans = emptyList()
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                MobileRechargeScreen(
                    uiState = state,
                    onBack = {},
                    onRefreshOperators = {},
                    onSelectOperator = {},
                    onFetchPlans = { fetched.add(it) },
                    onSubmitRecharge = { _, _, _ -> },
                    onDismissAlert = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("m247_plans_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_plans_retry_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("9123456789"), fetched)
    }

    @Test
    fun repository_parsesNestedAndAliasRechargePlanPayloads() {
        val cfg = com.example.merchant247.Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "secret_token"
        )
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val json = """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "OK",
                      "data": {
                        "info": { "operator": "Jio", "circle": "Telangana", "circle_code": "TS" },
                        "records": {
                          "UNLIMITED": {
                            "list": [
                              { "plan_amount": "349", "duration": "28 days", "benefits": "2GB/day + Unlimited 5G" }
                            ]
                          }
                        }
                      }
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = com.example.merchant247.Merchant247Repository(
            config = cfg,
            transactionStore = com.example.merchant247.InMemoryMerchant247TransactionStore(),
            apiProvider = { com.example.merchant247.Merchant247ApiService.create(it, client) }
        )

        val res = kotlinx.coroutines.runBlocking { repo.getMobilePlans("9876543210") }
        assertTrue(res is com.example.merchant247.Merchant247Result.Success)
        val data = (res as com.example.merchant247.Merchant247Result.Success).data
        assertEquals("Jio", data.operatorName)
        assertEquals("Telangana", data.circleName)
        assertEquals("TS", data.regionCode)
        assertEquals(1, data.plans.size)
        assertEquals(349.0, data.plans.first().amount, 0.01)
        assertEquals("28 days", data.plans.first().validity)
        assertTrue(data.plans.first().description.contains("2GB/day"))
    }

    @Test
    fun repository_parsesCategoryArrayWrappersCurrencyStringsAndPriceKeyMaps() {
        val cfg = com.example.merchant247.Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "secret_token"
        )
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val json = """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "OK",
                      "data": {
                        "region_code": "12",
                        "Plans": [
                          {
                            "category": "Unlimited",
                            "value": 1,
                            "plans": [
                              { "rs": "₹349", "validity": "28 days", "desc": "2GB/day + Unlimited 5G" },
                              { "amount": "Rs. 199/-", "validity": "18 days", "desc": "1.5GB/day" }
                            ]
                          }
                        ],
                        "TopUp": {
                          "299": "1.5GB/day for 28 days unlimited calls"
                        }
                      }
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = com.example.merchant247.Merchant247Repository(
            config = cfg,
            transactionStore = com.example.merchant247.InMemoryMerchant247TransactionStore(),
            apiProvider = { com.example.merchant247.Merchant247ApiService.create(it, client) }
        )

        val res = kotlinx.coroutines.runBlocking { repo.getMobilePlans("8801264474", operatorId = 2) }
        assertTrue(res is com.example.merchant247.Merchant247Result.Success)
        val data = (res as com.example.merchant247.Merchant247Result.Success).data
        assertEquals("12", data.regionCode)
        assertEquals(listOf(349.0, 199.0), data.plans.filter { it.category == "Unlimited" }.map { it.amount })
        val priceKeyPlan = data.plans.find { it.amount == 299.0 }
        assertNotNull(priceKeyPlan)
        assertTrue(priceKeyPlan!!.description.contains("1.5GB/day"))
        assertFalse(data.plans.any { it.amount == 1.0 })
    }

    @Test
    fun repository_retriesWithOperatorIdAndRegionCodeWhenPrimaryReturnsEmpty() {
        val requestBodies = mutableListOf<String>()
        val cfg = com.example.merchant247.Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "secret_token"
        )
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val buffer = okio.Buffer()
                chain.request().body?.writeTo(buffer)
                val bodyText = buffer.readUtf8()
                requestBodies.add(bodyText)

                val json = if (requestBodies.size == 1) {
                    """
                        {
                          "status_code": 200,
                          "status": true,
                          "message": "OK",
                          "data": { "region_code": "12", "operator": "BSNL", "plans": [] }
                        }
                    """.trimIndent()
                } else {
                    """
                        {
                          "status_code": 200,
                          "status": true,
                          "message": "OK",
                          "data": {
                            "region_code": "12",
                            "operator": "BSNL",
                            "plans": [
                              { "rs": 107, "validity": "35 days", "desc": "3GB data + 200 min voice" }
                            ]
                          }
                        }
                    """.trimIndent()
                }
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = com.example.merchant247.Merchant247Repository(
            config = cfg,
            transactionStore = com.example.merchant247.InMemoryMerchant247TransactionStore(),
            apiProvider = { com.example.merchant247.Merchant247ApiService.create(it, client) }
        )

        val res = kotlinx.coroutines.runBlocking { repo.getMobilePlans("8801264474", operatorId = 2) }
        assertTrue(res is com.example.merchant247.Merchant247Result.Success)
        val data = (res as com.example.merchant247.Merchant247Result.Success).data
        assertEquals(2, requestBodies.size)
        assertFalse(requestBodies[0].contains("operator_id"))
        assertTrue(requestBodies[1].contains("\"operator_id\":2"))
        assertTrue(requestBodies[1].contains("\"region_code\":\"12\""))
        assertEquals(1, data.plans.size)
        assertEquals(107.0, data.plans.first().amount, 0.01)
    }

    @Test
    fun repository_includesSafeResponseShapeWithoutPiiWhenPlansAreEmpty() {
        val cfg = com.example.merchant247.Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "secret_token"
        )
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val json = """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "No plans",
                      "data": {
                        "region_code": "12",
                        "number": "8801264474",
                        "mystery_bucket": [
                          { "foo_key": "SUPER_SECRET_VALUE", "bar_num": 42 }
                        ]
                      }
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = com.example.merchant247.Merchant247Repository(
            config = cfg,
            transactionStore = com.example.merchant247.InMemoryMerchant247TransactionStore(),
            apiProvider = { com.example.merchant247.Merchant247ApiService.create(it, client) }
        )

        val res = kotlinx.coroutines.runBlocking { repo.getMobilePlans("8801264474", operatorId = 2) }
        assertTrue(res is com.example.merchant247.Merchant247Result.Success)
        val data = (res as com.example.merchant247.Merchant247Result.Success).data
        assertTrue(data.plans.isEmpty())
        assertTrue(data.rawSummary.contains("Response shape:"))
        assertTrue(data.rawSummary.contains("mystery_bucket:arr[1]{foo_key:str, bar_num:num}"))
        assertFalse(data.rawSummary.contains("8801264474"))
        assertFalse(data.rawSummary.contains("SUPER_SECRET_VALUE"))
    }
}
