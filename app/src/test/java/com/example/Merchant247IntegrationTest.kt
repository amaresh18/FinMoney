package com.example

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DebitItem
import com.example.merchant247.BbpsBiller
import com.example.merchant247.CibilFetchRequest
import com.example.merchant247.HistoricalBillerExtractor
import com.example.merchant247.InMemoryMerchant247SavedBillerStore
import com.example.merchant247.InMemoryMerchant247TransactionStore
import com.example.merchant247.Merchant247ApiService
import com.example.merchant247.Merchant247Config
import com.example.merchant247.Merchant247Repository
import com.example.merchant247.Merchant247Result
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TransactionRecord
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.Merchant247ViewModel
import com.example.merchant247.MobileOperator
import com.example.merchant247.SavedBillerBrand
import com.example.merchant247.SavedBillerRecord
import com.example.ui.screens.merchant247.CibilReportScreen
import com.example.ui.screens.merchant247.Merchant247HubScreen
import com.example.ui.screens.merchant247.UpcomingBillUiItem
import com.example.ui.theme.FinMoneyTheme
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Merchant247IntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val jsonMediaType = "application/json".toMediaType()

    private fun buildMockClient(
        handler: (request: Request, bodyText: String) -> Pair<Int, String>
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val bodyText = req.body?.let { body ->
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    buffer.readUtf8()
                }.orEmpty()
                val (code, responseJson) = handler(req, bodyText)
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(responseJson.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()
    }

    // --- 1. Config & Security Positive/Negative Tests ---

    @Test
    fun config_proxyModeConfiguredWithoutEmbeddingClientSecret() {
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "live_proxy_bearer_9911",
            clientId = "your_merchant247_client_id",
            clientSecret = "your_merchant247_client_secret"
        )
        assertTrue(cfg.isBackendProxyMode)
        assertFalse(cfg.isDirectCredentialsMode)
        assertTrue(cfg.isConfigured)
    }

    @Test
    fun config_rejectsHttpAndPlaceholderUrls() {
        val httpCfg = Merchant247Config(
            baseUrl = "http://live.merchant247.in/api/v1/external/",
            clientId = "00000000-0000-0000-0000-000000000001",
            clientSecret = "real_secret_value"
        )
        assertFalse(httpCfg.isConfigured)

        val placeholderCfg = Merchant247Config(
            baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/",
            clientId = "your_merchant247_client_id",
            clientSecret = "your_merchant247_client_secret"
        )
        assertFalse(placeholderCfg.isConfigured)
        assertTrue(placeholderCfg.missingConfigHints.contains("MERCHANT247_BASE_URL"))
    }

    // --- 2. Auth Token Caching, 401 Refresh & Error Mapping ---

    @Test
    fun auth_cachesTokenAndRefreshesAutomaticallyOn401() = runBlocking {
        var authCalls = 0
        var walletCalls = 0
        val cfg = Merchant247Config(
            baseUrl = Merchant247Config.SANDBOX_GATEWAY_URL,
            clientId = "00000000-0000-0000-0000-000000000001",
            clientSecret = "test_sandbox_secret_123"
        )
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/authenticate") -> {
                    authCalls++
                    200 to """{"status_code":200,"status":true,"message":"Authenticated","data":{"token_type":"Bearer","access_token":"tok_$authCalls","expires_in":3600}}"""
                }
                req.url.encodedPath.endsWith("/wallet/balance") -> {
                    walletCalls++
                    if (walletCalls == 2 && req.header("Authorization") == "Bearer tok_1") {
                        401 to """{"status_code":401,"status":false,"message":"Token expired","data":null}"""
                    } else {
                        200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"12500.50","reserved_balance":"100.00","lien_amount":"0.00","available_balance":"12400.50"}}"""
                    }
                }
                else -> 404 to """{"status_code":404,"status":false,"message":"Not found"}"""
            }
        }
        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )

        val first = repo.getWalletBalance()
        assertTrue(first is Merchant247Result.Success)
        assertEquals("12400.50", (first as Merchant247Result.Success).data.availableBalance)
        assertEquals(1, authCalls)

        // Second call gets 401 -> auto-refreshes token -> succeeds on retry
        val second = repo.getWalletBalance()
        assertTrue(second is Merchant247Result.Success)
        assertEquals(2, authCalls)
    }

    @Test
    fun errors_maps403IpAllowlistAnd422FieldValidationClearly() = runBlocking {
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_secret_token"
        )
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") ->
                    403 to """{"status_code":403,"status":false,"message":"Client IP address is not allowlisted","data":null}"""
                req.url.encodedPath.endsWith("/mobile-recharge/plans") ->
                    422 to """{"message":"The given data was invalid.","errors":{"number":["The number format is invalid."]}}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )

        val ipErr = repo.getWalletBalance()
        assertTrue(ipErr is Merchant247Result.Error)
        assertTrue((ipErr as Merchant247Result.Error).message.contains("Whitelisted IPs", ignoreCase = true))

        val valErr = repo.getMobilePlans("9876543210")
        assertTrue(valErr is Merchant247Result.Error)
        val err422 = valErr as Merchant247Result.Error
        assertEquals(422, err422.httpCode)
        assertTrue(err422.fieldErrors.containsKey("number"))
    }

    // --- 3. Mobile Recharge Positive & Negative Tests ---

    @Test
    fun mobileRecharge_positiveFlowUsesAuthoritativeTransactionStatusAndPolls() = runBlocking {
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val store = InMemoryMerchant247TransactionStore()
        var payPayloadJson = ""
        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/mobile-recharge/operators") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"operator_id":1,"operator_name":"Jio"},{"operator_id":2,"operator_name":"Airtel"}]}"""
                req.url.encodedPath.endsWith("/mobile-recharge/plans") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"region_code":"AP","plans":{"Unlimited":[{"rs":299,"validity":"28 days","desc":"1.5GB/day Unlimited"}]}}}"""
                req.url.encodedPath.endsWith("/mobile-recharge/payment") -> {
                    payPayloadJson = body
                    // Outer status=true, authoritative inner transaction_status=pending!
                    200 to """{"status_code":200,"status":true,"message":"Accepted","data":{"transaction_id":"TX_MREC_100","partner_reference":"MREC_REF_1","transaction_status":"pending"}}"""
                }
                req.url.encodedPath.endsWith("/mobile-recharge/status") ->
                    200 to """{"status_code":200,"status":true,"message":"Settled","data":{"transaction_id":"TX_MREC_100","partner_reference":"MREC_REF_1","transaction_status":"success","operator_ref":"OP9988"}}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, store, apiProvider = { Merchant247ApiService.create(it, client) })

        val ops = repo.getMobileOperators() as Merchant247Result.Success
        assertEquals(2, ops.data.size)

        val plans = repo.getMobilePlans("9876543210") as Merchant247Result.Success
        assertEquals("AP", plans.data.regionCode)
        assertEquals(1, plans.data.plans.size)

        val paid = repo.payMobileRecharge(1, "Jio", "9876543210", 299.0, "MREC_REF_1", "AP") as Merchant247Result.Success
        assertEquals(Merchant247TxStatus.PENDING, paid.data.status)
        val sentObj = JsonParser.parseString(payPayloadJson).asJsonObject
        assertEquals(1, sentObj.get("operator_id").asInt)
        assertEquals("AP", sentObj.get("region_code").asString)

        val polled = repo.checkMobileRechargeStatus(transactionId = "TX_MREC_100") as Merchant247Result.Success
        assertEquals(Merchant247TxStatus.SUCCESS, polled.data.status)
        assertEquals(Merchant247TxStatus.SUCCESS, store.transactions.value.first().status)
    }

    @Test
    fun mobileRecharge_negativeValidationRejectsBadNumberAndAmount() {
        assertNotNull(Merchant247Validators.validateMobileRecharge(1, "12345", 199.0, "REF_1"))
        assertNotNull(Merchant247Validators.validateMobileRecharge(0, "9876543210", 199.0, "REF_1"))
        assertNotNull(Merchant247Validators.validateMobileRecharge(1, "9876543210", 0.0, "REF_1"))
        assertNotNull(Merchant247Validators.validateMobileRecharge(1, "9876543210", 199.123, "REF_1"))
        assertNull(Merchant247Validators.validateMobileRecharge(1, "9876543210", 299.50, "REF_OK_1"))
    }

    // --- 4. Online BBPS Positive & Negative Tests ---

    @Test
    fun bbps_serializesParamsAsJsonObjectOmitsPanBelow50kAndHandles202Pending() = runBlocking {
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val store = InMemoryMerchant247TransactionStore()
        var fetchBody = ""
        var payBody = ""

        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/bbps/bill/fetch") -> {
                    fetchBody = body
                    200 to """{"status_code":200,"status":true,"message":"Fetched","data":{"request_id":"REQ_BBPS_1","billerId":"ELEC001","billerResponse":{"customerName":"Amaresh","billAmount":"1450.50","dueDate":"2026-12-25","billNumber":"BN123"}}}"""
                }
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> {
                    payBody = body
                    202 to """{"status_code":202,"status":true,"message":"Processing","data":{"transaction":{"id":"BBPS_TX_202","status":"pending"}}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, store, apiProvider = { Merchant247ApiService.create(it, client) })

        val fetchRes = repo.fetchBbpsBill("ELEC001", "9876543210", mapOf("Consumer Number" to "CA990011"))
        assertTrue(fetchRes is Merchant247Result.Success)
        val fetchJson = JsonParser.parseString(fetchBody).asJsonObject
        assertTrue("BBPS params MUST be a JSON object", fetchJson.get("params").isJsonObject)

        val payRes = repo.payBbpsBill(
            billerAdhoc = false,
            billerId = "ELEC001",
            billerName = "TSSPDCL",
            mobileNumber = "9876543210",
            requestId = "REQ_BBPS_1",
            amount = 1450.50,
            customerPan = null,
            params = mapOf("Consumer Number" to "CA990011")
        )
        assertTrue(payRes is Merchant247Result.Success)
        val paid = (payRes as Merchant247Result.Success).data
        assertTrue(paid.isAsyncAccepted)
        assertEquals(Merchant247TxStatus.PENDING, paid.status)

        val payJson = JsonParser.parseString(payBody).asJsonObject
        assertFalse("customer_pan must be omitted for amount <= 50,000", payJson.has("customer_pan"))
    }

    @Test
    fun bbps_negativeRejectsMissingOrInvalidPanAbove50k() {
        val missingPan = Merchant247Validators.validateBbpsPayment(
            billerId = "ELEC001",
            mobileNumber = "9876543210",
            requestId = "REQ1",
            amount = 50_001.0,
            customerPan = null
        )
        assertNotNull(missingPan)

        val placeholderPan = Merchant247Validators.validateBbpsPayment(
            billerId = "ELEC001",
            mobileNumber = "9876543210",
            requestId = "REQ1",
            amount = 55_000.0,
            customerPan = "string"
        )
        assertNotNull(placeholderPan)

        val validPan = Merchant247Validators.validateBbpsPayment(
            billerId = "ELEC001",
            mobileNumber = "9876543210",
            requestId = "REQ1",
            amount = 55_000.0,
            customerPan = "ABCDE1234F"
        )
        assertNull(validPan)
    }

    // --- 5. High Commission BBPS (Offline BBPS) Positive & Negative Tests ---

    @Test
    fun offlineBbps_serializesCustomerParamsAsArrayAndPollsByClientId() = runBlocking {
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val store = InMemoryMerchant247TransactionStore()
        var payBody = ""
        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/offline-bbps/bill/pay") -> {
                    payBody = body
                    200 to """{"status_code":200,"status":true,"message":"Queued","data":{"client_id":"CLI_OFF_77","transaction_id":"OFF_TX_77","transaction_status":"pending"}}"""
                }
                req.url.encodedPath.endsWith("/offline-bbps/bill/status") ->
                    200 to """{"status_code":200,"status":true,"message":"Success","data":{"client_id":"CLI_OFF_77","transaction_id":"OFF_TX_77","transaction_status":"success"}}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, store, apiProvider = { Merchant247ApiService.create(it, client) })

        val pay = repo.payOfflineBbpsBill(
            providerId = 42,
            providerName = "BESCOM",
            customerParams = listOf("account_id" to "1234567890"),
            amount = 980.0,
            latitude = "17.3850",
            longitude = "78.4867"
        ) as Merchant247Result.Success

        val payJson = JsonParser.parseString(payBody).asJsonObject
        assertTrue("Offline BBPS customer_params MUST be JSON array", payJson.get("customer_params").isJsonArray)
        assertEquals("account_id", payJson.getAsJsonArray("customer_params")[0].asJsonObject.get("name").asString)
        assertEquals("CLI_OFF_77", pay.data.clientId)

        val status = repo.checkOfflineBbpsStatus("CLI_OFF_77") as Merchant247Result.Success
        assertEquals(Merchant247TxStatus.SUCCESS, status.data.status)
    }

    @Test
    fun offlineBbps_negativeRejectsInvalidCoordinatesOrIdempotencyKey() {
        assertNotNull(Merchant247Validators.validateOfflineBbpsPayment(1, 500.0, "999.0", "78.4867", "IDEMP_12345"))
        assertNotNull(Merchant247Validators.validateOfflineBbpsPayment(1, 500.0, "17.3850", "78.4867", "short"))
        assertNull(Merchant247Validators.validateOfflineBbpsPayment(1, 500.0, "17.3850", "78.4867", "IDEMP_VALID_12345"))
    }

    // --- 6. CIBIL Report Positive & Negative Tests ---

    @Test
    fun cibil_positiveQuoteFetchWithIdempotencyHeaderAndScoreExtraction() = runBlocking {
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val store = InMemoryMerchant247TransactionStore()
        var capturedIdempHeader: String? = null
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/cibil/quote") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"total_debit_amount_rupees":49.0,"consent_version":"cibil-v2","consent_text":"I consent to fetch my CIBIL report."}}"""
                req.url.encodedPath.endsWith("/cibil/fetch") -> {
                    capturedIdempHeader = req.header("Idempotency-Key")
                    200 to """{"status_code":200,"status":true,"message":"Fetched","data":{"transaction_id":"CIBIL_TX_9","transaction_status":"success","replayed":false,"total_debit_amount_rupees":49.0,"report":{"credit_score":782}}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, store, apiProvider = { Merchant247ApiService.create(it, client) })

        val quote = repo.getCibilQuote() as Merchant247Result.Success
        assertEquals("cibil-v2", quote.data.consentVersion)
        assertEquals(49.0, quote.data.totalDebitAmountRupees, 0.01)

        val fetched = repo.fetchCibilReport(
            CibilFetchRequest(
                fullName = "Amaresh Gajawada",
                dob = "1995-08-15",
                pan = "ABCDE1234F",
                mobile = "9876543210",
                address = "12-4-56 Madhapur, Hyderabad",
                pincode = "500081",
                consent = true,
                consentVersion = "cibil-v2"
            )
        ) as Merchant247Result.Success

        assertFalse(capturedIdempHeader.isNullOrBlank())
        assertEquals(782, fetched.data.creditScore)
        assertEquals(Merchant247TxStatus.SUCCESS, fetched.data.status)
    }

    @Test
    fun cibil_negativeRejectsUncheckedConsentInvalidDobPanAndMobile() {
        val base = CibilFetchRequest(
            fullName = "Amaresh Gajawada",
            dob = "1995-08-15",
            pan = "ABCDE1234F",
            mobile = "9876543210",
            address = "12-4-56 Madhapur, Hyderabad",
            pincode = "500081",
            consent = true,
            consentVersion = "cibil-v2"
        )
        assertNull(Merchant247Validators.validateCibilFetch(base))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(consent = false)))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(dob = "15-08-1995")))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(pan = "BADPAN")))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(mobile = "5876543210")))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(pincode = "000081")))
        assertNotNull(Merchant247Validators.validateCibilFetch(base.copy(consentVersion = "cibil-v1")))
    }

    // --- 7. Robolectric Compose UI Tests ---

    @Test
    fun hubScreen_displaysAllFourAssignedServicesAndOpensMobileRecharge() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val vm = Merchant247ViewModel(app, repo)

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_service_${Merchant247ServiceType.BBPS.id}"))
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.BBPS.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.HIGH_COMMISSION_BBPS.id}").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_service_${Merchant247ServiceType.MOBILE_RECHARGE.id}"))
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.MOBILE_RECHARGE.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_service_${Merchant247ServiceType.CIBIL_REPORT.id}"))
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.CIBIL_REPORT.id}").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.MOBILE_RECHARGE.id}").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_recharge_screen").assertIsDisplayed()
    }

    @Test
    fun cibilScreen_showsValidationErrorWhenConsentNotAccepted() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val vm = Merchant247ViewModel(app, repo)

        composeTestRule.setContent {
            FinMoneyTheme {
                CibilReportScreen(
                    uiState = vm.uiState.value,
                    onBack = {},
                    onRefreshQuote = {},
                    onSubmitFetch = { vm.submitCibilFetch(it) },
                    onPollStatus = {},
                    onDismissAlert = { vm.clearAlerts() }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_cibil_name").performTextInput("Amaresh Gajawada")
        composeTestRule.onNodeWithTag("m247_cibil_dob").performTextInput("1995-08-15")
        composeTestRule.onNodeWithTag("m247_cibil_pan").performTextInput("ABCDE1234F")
        composeTestRule.onNodeWithTag("m247_cibil_mobile").performTextInput("9876543210")
        composeTestRule.onNodeWithTag("m247_cibil_address").performScrollTo().performTextInput("12-4-56 Madhapur, Hyderabad")
        composeTestRule.onNodeWithTag("m247_cibil_pincode").performScrollTo().performTextInput("500081")
        composeTestRule.onNodeWithTag("m247_cibil_submit_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("consent", ignoreCase = true))
    }

    @Test
    fun bbps_unwrapsNestedBillerInputParamsDoubleEncodedJsonAndConvertsPaisaToRupees() = runBlocking {
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val store = InMemoryMerchant247TransactionStore()
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/billers/info") ->
                    200 to """"{\"status_code\":200,\"status\":true,\"data\":{\"billerInfoResponse\":{\"biller\":{\"billerId\":\"TGSPDCL01\",\"billerName\":\"TGSPDCL\",\"billerInputParams\":{\"paramInfo\":{\"paramName\":\"Unique Service Number\",\"dataType\":\"NUMERIC\",\"minLength\":9,\"maxLength\":13}}}}}}""""
                req.url.encodedPath.endsWith("/bbps/bill/fetch") ->
                    200 to """{"status_code":200,"status":true,"message":"Fetched","data":{"request_id":"REQ_USN_1","billerId":"TGSPDCL01","billerResponse":{"customerName":"Amaresh","billAmount":"10000","dueDate":"2026-12-28","billNumber":"USN9988"}}}"""
                req.url.encodedPath.endsWith("/mobile-recharge/operators") ->
                    200 to """{"status_code":200,"status":true,"message":"Operators fetched successfully.","data":{"operators":[{"id":11,"name":"Jio"},{"id":12,"name":"Airtel"}]}}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, store, apiProvider = { Merchant247ApiService.create(it, client) })

        val info = repo.getBbpsBillerInfo("TGSPDCL01") as Merchant247Result.Success
        assertEquals(1, info.data.inputParams.size)
        assertEquals("Unique Service Number", info.data.inputParams.first().paramName)

        val fetched = repo.fetchBbpsBill("TGSPDCL01", "9876543210", mapOf("Unique Service Number" to "1122334455")) as Merchant247Result.Success
        assertEquals(100.0, fetched.data.billAmount ?: 0.0, 0.01)

        val ops = repo.getMobileOperators() as Merchant247Result.Success
        assertEquals(2, ops.data.size)
        assertEquals("Jio", ops.data.first().operatorName)
    }

    @Test
    fun savedBillers_validatesPositiveAndNegativeCasesAndPrefillsOnOpen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val billerStore = InMemoryMerchant247SavedBillerStore()
        val vm = Merchant247ViewModel(app, repo, billerStore)

        // Negative cases: short account & invalid mobile prepaid number
        assertNotNull(vm.addSavedBiller("Home", "12", SavedBillerBrand.ELECTRICITY))
        assertNotNull(vm.addSavedBiller("Amma", "12345", SavedBillerBrand.JIO))
        assertTrue(vm.savedBillers.value.isEmpty())

        // Positive cases: Electricity USN & 10-digit Jio Prepaid
        assertNull(vm.addSavedBiller("Home Power", "16757640", SavedBillerBrand.ELECTRICITY))
        assertNull(vm.addSavedBiller("Amma", "9876543210", SavedBillerBrand.JIO))
        assertEquals(2, vm.savedBillers.value.size)

        val jioBiller = vm.savedBillers.value.first { it.brand == SavedBillerBrand.JIO }
        vm.openSavedBiller(jioBiller)
        assertEquals(Merchant247ServiceType.MOBILE_RECHARGE, vm.uiState.value.activeService)
        assertEquals("9876543210", vm.uiState.value.prefillMobileNumber)
        assertEquals("Jio", vm.uiState.value.prefillOperatorHint)

        val elecBiller = vm.savedBillers.value.first { it.brand == SavedBillerBrand.ELECTRICITY }
        vm.openSavedBiller(elecBiller)
        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
        assertEquals("16757640", vm.uiState.value.prefillConsumerNumber)
        assertEquals("Electricity", vm.uiState.value.pendingBbpsCategoryHint)

        vm.deleteSavedBiller(jioBiller.id)
        assertEquals(1, vm.savedBillers.value.size)
    }

    @Test
    fun billsAndRechargesHub_rendersUpcomingPaymentPayBillsAndAddBillerFlow() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val verifiedBiller = SavedBillerRecord(
            id = "bbps_tgspdcl_16258886",
            nickname = "Home Power",
            categoryLabel = "Electricity",
            accountNumber = "16258886",
            brand = SavedBillerBrand.ELECTRICITY,
            billerId = "THEN00000TELPR",
            billerName = "TGSPDCL Telangana",
            paramName = "Unique Service Number",
            fromHistory = false,
            verifiedFromApi = true
        )
        val billerStore = InMemoryMerchant247SavedBillerStore(listOf(verifiedBiller))
        val vm = Merchant247ViewModel(app, repo, billerStore)

        // Local FinMoney ledger upcoming items MUST NOT be shown in Upcoming Payments
        val localLedgerUpcoming = listOf(
            UpcomingBillUiItem(
                id = "elec_1",
                dueLabel = "Due 18 Dec",
                categoryLabel = "Electricity",
                title = "16757640",
                subtitle = "Monthly recurring • Zero convenience fee",
                amount = 3966.0,
                brand = SavedBillerBrand.ELECTRICITY,
                bbpsCategoryHint = "Electricity"
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    upcomingBills = localLedgerUpcoming,
                    onBack = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()

        // Header rendered cleanly; local ledger upcoming bill MUST NOT appear
        composeTestRule.onNodeWithTag("m247_bills_recharges_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_upcoming_elec_1").assertDoesNotExist()

        // Verified API biller IS rendered under Your billers, and Manage dialog can inspect/delete it
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_your_billers_section"))
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_saved_biller_bbps_tgspdcl_16258886"))
        composeTestRule.onNodeWithTag("m247_saved_biller_bbps_tgspdcl_16258886").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_add_manage_biller_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_delete_biller_bbps_tgspdcl_16258886").performClick()
        composeTestRule.waitForIdle()

        assertTrue(vm.savedBillers.value.isEmpty())
        composeTestRule.onNodeWithText("Done").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertDoesNotExist()

        // Tap Electricity tile in Pay Bills grid -> opens BBPS with Electricity hint
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_electricity"))
        composeTestRule.onNodeWithTag("m247_bill_electricity").performClick()
        composeTestRule.waitForIdle()

        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
        assertEquals("Electricity", vm.uiState.value.pendingBbpsCategoryHint)
    }

    @Test
    fun historicalBillerExtractor_discoversMobileAndUtilityAccountsAndIgnoresNonBills() {
        // Positive & Negative mobile normalization
        assertEquals("9876543210", HistoricalBillerExtractor.normalizeIndianMobile("+91 98765-43210"))
        assertEquals("", HistoricalBillerExtractor.normalizeIndianMobile("12345"))
        assertEquals("", HistoricalBillerExtractor.normalizeIndianMobile("0000000000"))

        val debits = listOf(
            DebitItem(
                id = 1L,
                category = "Electricity",
                title = "TGSPDCL Power Bill",
                amount = 3966.0,
                notes = "USN: 16757640",
                month = 11,
                year = 2026
            ),
            DebitItem(
                id = 2L,
                category = "Electricity",
                title = "TGSPDCL Power Bill",
                amount = 3100.0,
                notes = "USN: 16757640",
                month = 10,
                year = 2026
            ),
            DebitItem(
                id = 3L,
                category = "Recharge",
                title = "Jio Prepaid Amma",
                amount = 299.0,
                notes = "9247204856",
                month = 11,
                year = 2026
            ),
            DebitItem(
                id = 4L,
                category = "Groceries",
                title = "Fresh Vegetables",
                amount = 650.0,
                notes = "Market",
                month = 11,
                year = 2026
            )
        )

        val discovered = HistoricalBillerExtractor.extractFromDebits(debits, "9876543210")
        assertEquals(2, discovered.size)

        val elec = discovered.first { it.brand == SavedBillerBrand.ELECTRICITY }
        assertEquals("16757640", elec.accountNumber)
        assertEquals(3966.0, elec.lastAmount ?: 0.0, 0.01) // Latest month retained

        val jio = discovered.first { it.brand == SavedBillerBrand.JIO }
        assertEquals("9247204856", jio.accountNumber)
        assertEquals(299.0, jio.lastAmount ?: 0.0, 0.01)
    }

    @Test
    fun prefetchAndOneClickPay_fetchesLiveDueBillPaysInOneClickAndHandlesNegativeCases() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val txStore = InMemoryMerchant247TransactionStore()
        var payCalls = 0
        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/bbps/bill/fetch") -> {
                    if (body.contains("16757640")) {
                        200 to """{"status_code":200,"status":true,"message":"Fetched","data":{"request_id":"REQ_PREF_1","billerId":"TGSPDCL01","billerResponse":{"customerName":"Amaresh","billAmount":"1450.00","dueDate":"2026-12-22","billNumber":"BN1675"}}}"""
                    } else {
                        // Second biller has no dues -> must fail silently without hub error banner
                        400 to """{"status_code":400,"status":false,"message":"No bill due"}"""
                    }
                }
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> {
                    payCalls++
                    200 to """{"status_code":200,"status":true,"message":"Paid","data":{"transaction":{"id":"BBPS_1CLICK_9","status":"success"}}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, txStore, apiProvider = { Merchant247ApiService.create(it, client) })
        val billerStore = InMemoryMerchant247SavedBillerStore(
            listOf(
                SavedBillerRecord(
                    id = "b_elec_due",
                    nickname = "Home Power",
                    categoryLabel = "Electricity",
                    accountNumber = "16757640",
                    brand = SavedBillerBrand.ELECTRICITY,
                    billerId = "TGSPDCL01",
                    billerName = "TGSPDCL",
                    paramName = "Unique Service Number"
                ),
                SavedBillerRecord(
                    id = "b_elec_nodue",
                    nickname = "Office Power",
                    categoryLabel = "Electricity",
                    accountNumber = "99999999",
                    brand = SavedBillerBrand.ELECTRICITY,
                    billerId = "TGSPDCL01",
                    billerName = "TGSPDCL",
                    paramName = "Unique Service Number"
                )
            )
        )
        val vm = Merchant247ViewModel(app, repo, billerStore)

        // Sync user profile mobile -> triggers silent background prefetch
        vm.syncUserContextAndHistory("+91 9876543210", "Amaresh", emptyList())

        // Wait for async prefetch coroutine to finish
        val deadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.prefetchedBills.isEmpty() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()

        assertNull("Silent prefetch failure on 2nd biller must not set error banner", vm.uiState.value.errorMessage)
        assertEquals(1, vm.uiState.value.prefetchedBills.size)
        val prefetched = vm.uiState.value.prefetchedBills.first()
        assertEquals(1450.0, prefetched.billAmount, 0.01)

        // Negative case: High-value bill (> ₹50,000) must route to PAN form instead of silent 1-click pay
        vm.payPrefetchedBillOneClick(prefetched.copy(billAmount = 55_000.0))
        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
        assertEquals(0, payCalls)
        vm.closeService()

        // Positive case: Render hub, verify NO partner jargon, tap 1-click Pay -> Confirm -> Paid!
        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Partner Wallet", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("High Commission", substring = true).assertDoesNotExist()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_one_click_pay_b_elec_due"))
        composeTestRule.onNodeWithTag("m247_one_click_pay_b_elec_due").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_confirm_one_click_pay_btn").performClick()
        val payDeadline = System.currentTimeMillis() + 3000L
        while (payCalls == 0 && System.currentTimeMillis() < payDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        assertEquals(1, payCalls)
        assertTrue(vm.uiState.value.prefetchedBills.isEmpty())
    }

    @Test
    fun oneClickRepeatRecharge_resolvesOperatorRechargesAndRejectsBadNumber() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok")
        val txStore = InMemoryMerchant247TransactionStore()
        var rechargeCalls = 0
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/mobile-recharge/operators") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"operator_id":1,"operator_name":"Jio"}]}"""
                req.url.encodedPath.endsWith("/mobile-recharge/payment") -> {
                    rechargeCalls++
                    200 to """{"status_code":200,"status":true,"message":"Success","data":{"transaction_id":"TX_1CLICK_R","partner_reference":"REF_1","transaction_status":"success"}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, txStore, apiProvider = { Merchant247ApiService.create(it, client) })
        val billerStore = InMemoryMerchant247SavedBillerStore()
        val vm = Merchant247ViewModel(app, repo, billerStore)

        // Negative case: invalid number does not call recharge API
        val badBiller = SavedBillerRecord(
            nickname = "Bad",
            categoryLabel = "Prepaid",
            accountNumber = "12345",
            brand = SavedBillerBrand.JIO,
            lastAmount = 299.0
        )
        vm.quickRepeatRechargeOneClick(badBiller)
        assertNotNull(vm.uiState.value.errorMessage)
        assertEquals(0, rechargeCalls)

        // Positive case: valid Jio prepaid biller resolves operator and recharges in 1 click
        val goodBiller = SavedBillerRecord(
            nickname = "Amma",
            categoryLabel = "Prepaid",
            accountNumber = "9876543210",
            brand = SavedBillerBrand.JIO,
            lastAmount = 299.0
        )
        vm.quickRepeatRechargeOneClick(goodBiller)
        val deadline = System.currentTimeMillis() + 3000L
        while (rechargeCalls == 0 && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(1, rechargeCalls)
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastRechargeResult?.status)
    }

    @Test
    fun supportedBillersAndUpcoming_excludesNonBillsAndIncludesCcBbpsRechargeDthFastag() {
        val debits = listOf(
            // Non-supported personal expenses that MUST NEVER appear in Upcoming Payments or Your Billers
            DebitItem(
                id = 10L,
                category = "RENT",
                title = "House Rent",
                amount = 18000.0,
                notes = "Account 12345678",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 11L,
                category = "MAID",
                title = "Maid & Cook Salary",
                amount = 4500.0,
                notes = "9876543210",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 12L,
                category = "CHIT",
                title = "Monthly Chit Fund",
                amount = 10000.0,
                notes = "Chit ID 88990011",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 13L,
                category = "LENDING",
                title = "Hand Loan to Raju",
                amount = 5000.0,
                notes = "9876500011",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 14L,
                category = "SHOPPING",
                title = "Amazon Order XX9999",
                amount = 2499.0,
                isPaidViaCreditCard = true,
                isPaid = false,
                month = 12,
                year = 2026
            ),
            // Supported BBPS / Credit Card Bill / Recharge / DTH / FASTag / Postpaid / Bank Loan EMI
            DebitItem(
                id = 20L,
                category = "Credit Card",
                title = "HDFC Credit Card Bill",
                amount = 12450.0,
                notes = "Card XX1407",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 21L,
                category = "DTH",
                title = "Tata Play DTH",
                amount = 450.0,
                notes = "Subscriber ID 1098421804",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 22L,
                category = "Utilities",
                title = "HDFC FASTag Recharge",
                amount = 500.0,
                notes = "Vehicle TS09EA8832",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 23L,
                category = "EMI",
                title = "HDFC Bank Home Loan EMI",
                amount = 24500.0,
                notes = "LAN HL8831920",
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 24L,
                category = "INTERNET",
                title = "Airtel Xstream Fiber",
                amount = 999.0,
                notes = "Account 0402841029",
                isPaid = true,
                month = 11,
                year = 2026
            )
        )

        // 1. Your billers discovery: only the 5 supported entries with valid accounts are extracted
        val discovered = HistoricalBillerExtractor.extractFromDebits(debits, "9876543210")
        assertEquals(5, discovered.size)
        assertTrue(discovered.any { it.brand == SavedBillerBrand.CREDIT_CARD && it.accountNumber == "XX1407" })
        assertTrue(discovered.any { it.brand == SavedBillerBrand.DTH && it.accountNumber == "1098421804" })
        assertTrue(discovered.any { it.brand == SavedBillerBrand.FASTAG && it.accountNumber == "TS09EA8832" })
        assertTrue(discovered.any { it.brand == SavedBillerBrand.LOAN && it.accountNumber == "HL8831920" })
        assertTrue(discovered.any { it.brand == SavedBillerBrand.BROADBAND && it.accountNumber == "0402841029" })
        assertFalse(discovered.any { !it.brand.isSupportedBiller })

        // 2. Upcoming payments filter: Rent/Maid/Chit/Lending/Card-spend MUST return null; paid Broadband ignored
        val upcomingMatches = debits.mapNotNull { HistoricalBillerExtractor.extractSupportedUpcomingBill(it) }
        assertEquals(4, upcomingMatches.size)
        assertEquals(
            setOf(
                SavedBillerBrand.CREDIT_CARD,
                SavedBillerBrand.DTH,
                SavedBillerBrand.FASTAG,
                SavedBillerBrand.LOAN
            ),
            upcomingMatches.map { it.brand }.toSet()
        )
    }

    @Test
    fun syncUserContext_purgesStaleLocalHistoryAndOnlyKeepsRealMerchant247ApiBillers() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val txStore = InMemoryMerchant247TransactionStore()
        // Seed one real Merchant247 BBPS API transaction
        txStore.upsert(
            Merchant247TransactionRecord(
                id = "BBPS_REAL_77",
                serviceType = Merchant247ServiceType.BBPS,
                title = "TGSPDCL Electricity",
                subtitle = "16757640 • REQ_77",
                amount = 1850.0,
                status = Merchant247TxStatus.SUCCESS,
                transactionId = "BBPS_REAL_77"
            )
        )
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/"),
            transactionStore = txStore
        )
        val staleUnsupported = SavedBillerRecord(
            id = "hist_other_99999999",
            nickname = "House Rent",
            categoryLabel = "Rent",
            accountNumber = "99999999",
            brand = SavedBillerBrand.OTHER,
            fromHistory = true
        )
        val staleLocalDebitBiller = SavedBillerRecord(
            id = "hist_cc_XX6725",
            nickname = "ICICI Credit Card Bill",
            categoryLabel = "Credit Card",
            accountNumber = "XX6725",
            brand = SavedBillerBrand.CREDIT_CARD,
            fromHistory = true
        )
        val unverifiedManualBiller = SavedBillerRecord(
            id = "manual_fake_1",
            nickname = "Unverified Electricity",
            categoryLabel = "Electricity",
            accountNumber = "55443322",
            brand = SavedBillerBrand.ELECTRICITY,
            fromHistory = false,
            verifiedFromApi = false
        )
        val billerStore = InMemoryMerchant247SavedBillerStore(
            listOf(staleUnsupported, staleLocalDebitBiller, unverifiedManualBiller)
        )
        val vm = Merchant247ViewModel(app, repo, billerStore)

        val localDebits = listOf(
            DebitItem(
                id = 1L,
                category = "RENT",
                title = "House Rent",
                amount = 15000.0,
                isPaid = false,
                month = 12,
                year = 2026
            ),
            DebitItem(
                id = 2L,
                category = "Credit Card",
                title = "ICICI Credit Card Bill",
                amount = 8450.0,
                notes = "Card XX6725",
                isPaid = false,
                month = 12,
                year = 2026
            )
        )

        vm.syncUserContextAndHistory("9876543210", "Amaresh", localDebits)

        // All stale local-ledger & unverified billers MUST be purged; ONLY the real Merchant247 API tx biller remains
        assertEquals(1, vm.savedBillers.value.size)
        val onlyBiller = vm.savedBillers.value.first()
        assertEquals(SavedBillerBrand.ELECTRICITY, onlyBiller.brand)
        assertEquals("16757640", onlyBiller.accountNumber)
        assertTrue(onlyBiller.isFromMerchant247Api)

        val localUpcoming = listOf(
            UpcomingBillUiItem(
                id = "cc_1",
                dueLabel = "Due 18 Dec",
                categoryLabel = "Credit Card",
                title = "ICICI Credit Card • XX6725",
                subtitle = "Zero convenience fee",
                amount = 8450.0,
                brand = SavedBillerBrand.CREDIT_CARD,
                bbpsCategoryHint = "Credit Card",
                accountNumber = "XX6725"
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    upcomingBills = localUpcoming,
                    userMobile = "9876543210",
                    userName = "Amaresh",
                    historicalDebits = localDebits,
                    onBack = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()

        // Local ledger upcoming bill MUST NOT render; real API-verified biller DOES render and prefills BBPS on click
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_upcoming_pay_cc_1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_your_billers_section"))
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_saved_biller_${onlyBiller.id}"))
        composeTestRule.onNodeWithTag("m247_saved_biller_${onlyBiller.id}").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
        assertEquals("Electricity", vm.uiState.value.pendingBbpsCategoryHint)
        assertEquals("16757640", vm.uiState.value.prefillConsumerNumber)
    }

    // --- 7. Live 6-Step BBPS Flow (Positive & Negative Scenarios) ---

    @Test
    fun bbps_fullSixStepFlowMatchesLiveCurlContractsAndCursorPagination() = runBlocking {
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_bbps_6step"
        )
        val txStore = InMemoryMerchant247TransactionStore()
        var capturedBillersPerPage: String? = null
        var capturedFetchBody = ""
        var capturedPayBody = ""

        val client = buildMockClient { req, body ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/bbps/categories") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[
                      {"id":9,"slug":"electricity","name":"Electricity","pricing_mode":"commission","is_active":true},
                      {"id":12,"slug":"gas","name":"Gas","pricing_mode":"commission","is_active":true}
                    ]}
                """.trimIndent()
                path.endsWith("/bbps/billers") -> {
                    capturedBillersPerPage = req.url.queryParameter("per_page")
                    val cursor = req.url.queryParameter("cursor")
                    if (cursor == null) {
                        200 to """
                            {"status_code":200,"status":true,"message":"OK","data":{
                              "billers":[{"biller_id":"DELECTRICITY01","biller_name":"Demo Electricity","category_name":"Electricity","biller_coverage":"IND","biller_adhoc":false}],
                              "next_cursor":"CUR_PAGE_2"
                            }}
                        """.trimIndent()
                    } else {
                        200 to """
                            {"status_code":200,"status":true,"message":"OK","data":{
                              "billers":[{"biller_id":"THEN00000TELPR","biller_name":"TGSPDCL Telangana","category_name":"Electricity","biller_coverage":"Telangana","biller_adhoc":false}],
                              "next_cursor":null
                            }}
                        """.trimIndent()
                    }
                }
                path.endsWith("/bbps/billers/info") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "biller":{
                        "billerId":"THEN00000TELPR",
                        "billerName":"TGSPDCL Telangana",
                        "billerFetchRequiremet":"MANDATORY",
                        "billerPaymentExactness":"Exact",
                        "billerAdhoc":false,
                        "billerInputParams":{"paramInfo":[
                          {"paramName":"Unique Service Number","dataType":"NUMERIC","isOptional":false,"minLength":8,"maxLength":12}
                        ]}
                      }
                    }}
                """.trimIndent()
                path.endsWith("/bbps/bill/fetch") -> {
                    capturedFetchBody = body
                    200 to """
                        {"status_code":200,"status":true,"message":"Bill fetched","data":{
                          "request_id":"REQ-123",
                          "biller_id":"THEN00000TELPR",
                          "responseCode":"000",
                          "responseReason":"Successful",
                          "billerResponse":{
                            "billAmount":"10000",
                            "billDate":"2026-11-02",
                            "billNumber":"179077622476",
                            "billPeriod":"MONTHLY",
                            "customerName":"John Doe",
                            "dueDate":"2026-11-17"
                          },
                          "additionalInfo":{"info":{"infoName":"Section","infoValue":"Secunderabad"}}
                        }}
                    """.trimIndent()
                }
                path.endsWith("/bbps/bill/pay") -> {
                    capturedPayBody = body
                    200 to """
                        {"status_code":200,"status":true,"message":"Bill paid","data":{
                          "transaction":{"id":"BBPS_TX_901","request_id":"REQ-123","transaction_status":"success"}
                        }}
                    """.trimIndent()
                }
                path.endsWith("/bbps/transactions") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[
                      {"id":"BBPS_TX_OTHER","request_id":"REQ-OTHER","biller_name":"Other Biller","amount":"250.00","transaction_status":"failed"},
                      {"id":"BBPS_TX_901","request_id":"REQ-123","biller_name":"TGSPDCL Telangana","amount":"100.00","transaction_status":"success"}
                    ]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }

        val repo = Merchant247Repository(cfg, txStore, apiProvider = { Merchant247ApiService.create(it, client) })

        // Step 1: Categories
        val catsRes = repo.getBbpsCategories() as Merchant247Result.Success
        assertEquals(2, catsRes.data.size)
        assertEquals(9, catsRes.data.first().id)

        // Step 2: Billers with per_page=100 + cursor pagination
        val page1 = repo.getBbpsBillersPage(categoryId = 9, perPage = 100) as Merchant247Result.Success
        assertEquals("100", capturedBillersPerPage)
        assertEquals("CUR_PAGE_2", page1.data.nextCursor)
        val page2 = repo.getBbpsBillersPage(categoryId = 9, perPage = 100, cursor = page1.data.nextCursor) as Merchant247Result.Success
        assertNull(page2.data.nextCursor)
        assertEquals("THEN00000TELPR", page2.data.billers.first().billerId)
        assertEquals("Telangana", page2.data.billers.first().coverage)

        // Step 3: Biller Info
        val info = (repo.getBbpsBillerInfo("THEN00000TELPR") as Merchant247Result.Success).data
        assertTrue(info.isFetchMandatory)
        assertTrue(info.isExactAmountOnly)
        assertFalse(info.billerAdhoc)
        assertEquals("Unique Service Number", info.inputParams.single().paramName)
        assertEquals("NUMERIC", info.inputParams.single().dataType)

        // Step 4: Bill Fetch
        val fetched = (repo.fetchBbpsBill(
            billerId = "THEN00000TELPR",
            mobileNumber = "9493833887",
            params = mapOf("Unique Service Number" to "16757640")
        ) as Merchant247Result.Success).data
        val fetchJson = JsonParser.parseString(capturedFetchBody).asJsonObject
        assertEquals("THEN00000TELPR", fetchJson.get("biller_id").asString)
        assertEquals("9493833887", fetchJson.get("mobile_number").asString)
        assertEquals("16757640", fetchJson.getAsJsonObject("params").get("Unique Service Number").asString)
        assertEquals(100.0, fetched.billAmount!!, 0.001)
        assertEquals("John Doe", fetched.customerName)
        assertEquals("2026-11-02", fetched.billDate)
        assertEquals("2026-11-17", fetched.dueDate)
        assertEquals("MONTHLY", fetched.billPeriod)
        assertEquals(1, fetched.additionalInfoItems.size)
        assertEquals("Section", fetched.additionalInfoItems.first().name)
        assertEquals("Secunderabad", fetched.additionalInfoItems.first().value)

        // Step 5: Bill Pay — amount MUST be 2-decimal string "100.00" and additional_info.info MUST be an array
        val payRes = (repo.payBbpsBill(
            billerAdhoc = false,
            billerId = "THEN00000TELPR",
            billerName = "TGSPDCL Telangana",
            mobileNumber = "9493833887",
            requestId = fetched.requestId,
            amount = fetched.billAmount!!,
            customerPan = null,
            params = mapOf("Unique Service Number" to "16757640"),
            rawBillerResponseJson = fetched.rawBillerResponseJson,
            rawAdditionalInfoJson = fetched.rawAdditionalInfoJson
        ) as Merchant247Result.Success).data
        assertEquals(Merchant247TxStatus.SUCCESS, payRes.status)
        val payJson = JsonParser.parseString(capturedPayBody).asJsonObject
        assertTrue(payJson.get("amount").asJsonPrimitive.isString)
        assertEquals("100.00", payJson.get("amount").asString)
        assertFalse(payJson.get("biller_adhoc").asBoolean)
        assertFalse(payJson.has("customer_pan"))
        assertTrue(payJson.getAsJsonObject("additional_info").get("info").isJsonArray)
        assertEquals("10000", payJson.getAsJsonObject("biller_response").get("billAmount").asString)

        // Step 6: Transactions status matching (must NOT blindly pick first item "failed")
        val statusRes = (repo.refreshBbpsTransactionStatus("REQ-123") as Merchant247Result.Success).data
        assertEquals(Merchant247TxStatus.SUCCESS, statusRes)
        val history = (repo.getBbpsTransactions() as Merchant247Result.Success).data
        assertEquals(2, history.size)
    }

    @Test
    fun bbps_negativeCases_embeddedNpciErrorEmptyParamsSubRupeePaiseAndDefaultAdditionalInfo() = runBlocking {
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_bbps_neg"
        )
        var mode = "NPCI_ERR"
        var capturedPayBody = ""
        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/bbps/bill/fetch") && mode == "NPCI_ERR" -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "responseCode":"001",
                      "responseReason":"FAILURE",
                      "errorInfo":{"error":{"errorCode":"BFR004","errorMessage":"No bill due for consumer 16757640"}}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/fetch") && mode == "SUB_RUPEE" -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "request_id":"REQ-50P",
                      "responseCode":"000",
                      "billerResponse":{"billAmount":"50","customerName":"Mini Bill"}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> {
                    capturedPayBody = body
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"id":"TX_50P","transaction_status":"success"}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })

        // 1. Blank params rejected before hitting network
        val emptyParamRes = repo.fetchBbpsBill("THEN00000TELPR", "9493833887", emptyMap())
        assertTrue(emptyParamRes is Merchant247Result.Error)

        // 2. Embedded NPCI error in HTTP 200 response surfaces as Merchant247Result.Error
        val npciErrRes = repo.fetchBbpsBill("THEN00000TELPR", "9493833887", mapOf("Unique Service Number" to "16757640"))
        assertTrue(npciErrRes is Merchant247Result.Error)
        assertTrue((npciErrRes as Merchant247Result.Error).message.contains("No bill due"))

        // 3. Sub-₹1 NPCI paise string ("50") converts to ₹0.50 (NOT ₹50.00!)
        mode = "SUB_RUPEE"
        val subRupeeRes = (repo.fetchBbpsBill("THEN00000TELPR", "9493833887", mapOf("Unique Service Number" to "16757640")) as Merchant247Result.Success).data
        assertEquals(0.50, subRupeeRes.billAmount!!, 0.001)

        // 4. Paying with null rawAdditionalInfoJson still sends additional_info: {"info": []} when biller_response exists
        val payRes = repo.payBbpsBill(
            billerAdhoc = false,
            billerId = "THEN00000TELPR",
            billerName = "TGSPDCL",
            mobileNumber = "9493833887",
            requestId = subRupeeRes.requestId,
            amount = 0.50,
            params = mapOf("Unique Service Number" to "16757640"),
            rawBillerResponseJson = subRupeeRes.rawBillerResponseJson,
            rawAdditionalInfoJson = null
        )
        assertTrue(payRes is Merchant247Result.Success)
        val payJson = JsonParser.parseString(capturedPayBody).asJsonObject
        assertEquals("0.50", payJson.get("amount").asString)
        assertTrue(payJson.has("additional_info"))
        assertEquals(0, payJson.getAsJsonObject("additional_info").getAsJsonArray("info").size())
    }

    @Test
    fun bbps_validatorsAndViewModelGuards_enforcesParamRulesMandatoryFetchExactAmountAndAdhoc() {
        val specs = listOf(
            com.example.merchant247.BbpsInputParamSpec(
                paramName = "Unique Service Number",
                dataType = "NUMERIC",
                isOptional = false,
                minLength = 8,
                maxLength = 12,
                regex = "^[0-9]{8,12}$"
            ),
            com.example.merchant247.BbpsInputParamSpec(
                paramName = "Email",
                dataType = "ALPHANUMERIC",
                isOptional = true
            )
        )
        assertNotNull(Merchant247Validators.validateBbpsInputParams(specs, emptyMap()))
        assertNotNull(Merchant247Validators.validateBbpsInputParams(specs, mapOf("Unique Service Number" to "1234")))
        assertNotNull(Merchant247Validators.validateBbpsInputParams(specs, mapOf("Unique Service Number" to "1234ABCD")))
        assertNotNull(Merchant247Validators.validateBbpsInputParams(specs, mapOf("Unique Service Number" to "1234567890123")))
        assertNull(Merchant247Validators.validateBbpsInputParams(specs, mapOf("Unique Service Number" to "16757640")))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_guards"
        )
        var payCalls = 0
        var billerMode = "MANDATORY"
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/billers/info") && billerMode == "MANDATORY" -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "billerId":"THEN00000TELPR","billerName":"TGSPDCL",
                      "billerFetchRequiremet":"MANDATORY","billerPaymentExactness":"Exact","billerAdhoc":false,
                      "billerInputParams":{"paramInfo":[{"paramName":"Unique Service Number","dataType":"NUMERIC","minLength":8,"maxLength":12}]}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers/info") && billerMode == "NOT_SUPPORTED" -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "billerId":"FASTAG001","billerName":"Demo FASTag",
                      "billerFetchRequiremet":"NOT_SUPPORTED","billerAdhoc":true,
                      "billerInputParams":{"paramInfo":[{"paramName":"Vehicle Number","dataType":"ALPHANUMERIC","minLength":6,"maxLength":12}]}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> {
                    payCalls++
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"id":"TX_ADHOC_1","transaction_status":"success"}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())

        // Mandatory-fetch biller blocks payment before fetch
        vm.selectBbpsBiller(com.example.merchant247.BbpsBiller("THEN00000TELPR", "TGSPDCL"))
        val t1 = System.currentTimeMillis() + 2000L
        while (vm.uiState.value.bbpsBillerInfo == null && System.currentTimeMillis() < t1) {
            ShadowLooper.idleMainLooper(); Thread.sleep(10)
        }
        vm.payBbpsBill("9493833887", "100.00", null, mapOf("Unique Service Number" to "16757640"))
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("fetch your bill first", ignoreCase = true))
        assertEquals(0, payCalls)

        // Adhoc / NOT_SUPPORTED-fetch biller succeeds without prior fetch
        billerMode = "NOT_SUPPORTED"
        vm.selectBbpsBiller(com.example.merchant247.BbpsBiller("FASTAG001", "Demo FASTag"))
        val t2 = System.currentTimeMillis() + 2000L
        while (vm.uiState.value.bbpsBillerInfo?.billerId != "FASTAG001" && System.currentTimeMillis() < t2) {
            ShadowLooper.idleMainLooper(); Thread.sleep(10)
        }
        vm.payBbpsBill("9493833887", "500.00", null, mapOf("Vehicle Number" to "TS09EA8832"))
        val t3 = System.currentTimeMillis() + 2000L
        while (payCalls == 0 && System.currentTimeMillis() < t3) {
            ShadowLooper.idleMainLooper(); Thread.sleep(10)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(1, payCalls)
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastBbpsPaymentResult?.status)
    }

    @Test
    fun bbps_backgroundPrefetch_resolvesRealParamNameFromBillerInfoBeforeFetching() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_prefetch_param"
        )
        var capturedFetchBody = ""
        val client = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/bbps/billers/info") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "billerId":"THEN00000TELPR","billerName":"TGSPDCL","billerFetchRequiremet":"MANDATORY","billerAdhoc":false,
                      "billerInputParams":{"paramInfo":[{"paramName":"Unique Service Number","dataType":"NUMERIC"}]}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/fetch") -> {
                    capturedFetchBody = body
                    200 to """
                        {"status_code":200,"status":true,"message":"OK","data":{
                          "request_id":"REQ-PF-1",
                          "responseCode":"000",
                          "billerResponse":{"billAmount":"396600","customerName":"Amaresh","dueDate":"2026-12-18","billNumber":"BILL9988"}
                        }}
                    """.trimIndent()
                }
                else -> 404 to "{}"
            }
        }
        val saved = SavedBillerRecord(
            nickname = "Home Electricity",
            categoryLabel = "Electricity",
            accountNumber = "16757640",
            brand = SavedBillerBrand.ELECTRICITY,
            billerId = "THEN00000TELPR",
            billerName = "TGSPDCL",
            paramName = "", // Intentionally blank — prefetch must resolve "Unique Service Number" via /billers/info
            customerMobile = "9493833887"
        )
        val billerStore = InMemoryMerchant247SavedBillerStore(listOf(saved))
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, billerStore)
        vm.prefetchSavedBillsIfEligible(force = true)

        val deadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.prefetchedBills.isEmpty() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()

        assertTrue(capturedFetchBody.isNotBlank())
        val fetchJson = JsonParser.parseString(capturedFetchBody).asJsonObject
        assertEquals("16757640", fetchJson.getAsJsonObject("params").get("Unique Service Number").asString)
        assertEquals(1, vm.uiState.value.prefetchedBills.size)
        assertEquals(3966.0, vm.uiState.value.prefetchedBills.first().billAmount, 0.01)
        assertEquals("Unique Service Number", vm.savedBillers.value.first().paramName)
    }

    @Test
    fun bbpsUi_displaysBillersBeyond12CollapsesPickerOnSelectAndCompletesFetchPay() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_ui_bbps"
        )
        val fifteenBillersJson = (1..14).joinToString(",") { idx ->
            """{"biller_id":"ELEC_BILLER_$idx","biller_name":"Power Board $idx","category_name":"Electricity","biller_coverage":"State $idx"}"""
        } + """,""" + """{"biller_id":"THEN00000TELPR","biller_name":"TGSPDCL Telangana","category_name":"Electricity","biller_coverage":"Telangana"}"""

        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/categories") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[{"id":9,"slug":"electricity","name":"Electricity","is_active":true}]}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"billers":[$fifteenBillersJson],"next_cursor":"CUR_NEXT"}}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers/info") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "billerId":"THEN00000TELPR","billerName":"TGSPDCL Telangana",
                      "billerFetchRequiremet":"MANDATORY","billerPaymentExactness":"Exact","billerAdhoc":false,
                      "billerInputParams":{"paramInfo":[{"paramName":"Unique Service Number","dataType":"NUMERIC","minLength":8,"maxLength":12}]}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/fetch") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "request_id":"REQ-UI-1",
                      "responseCode":"000",
                      "billerResponse":{"billAmount":"10000","customerName":"John Doe","billNumber":"179077622476","dueDate":"2026-11-17","billDate":"2026-11-02","billPeriod":"MONTHLY"}
                    }}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"id":"TX_UI_1","transaction_status":"success"}}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/transactions") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.openService(Merchant247ServiceType.BBPS)

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9493833887",
                    userName = "John Doe",
                    onBack = {},
                    viewModel = vm
                )
            }
        }

        val t1 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillers.size < 15 && System.currentTimeMillis() < t1) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        // Filter locally for the 15th biller (previously unreachable past .take(12)!)
        composeTestRule.onNodeWithTag("m247_bbps_search_input").performTextInput("TGSPDCL")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_biller_THEN00000TELPR").assertIsDisplayed().performClick()

        val t2 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillerInfo == null && System.currentTimeMillis() < t2) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        // Biller list collapsed into compact header with Change button and param field is immediately visible
        composeTestRule.onNodeWithTag("m247_bbps_change_biller_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_bbps_param_0").assertIsDisplayed().performTextInput("16757640")
        composeTestRule.onNodeWithTag("m247_bbps_fetch_btn").performScrollTo().performClick()

        val t3 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsFetchResult == null && System.currentTimeMillis() < t3) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()
        assertNotNull("Expected bbpsFetchResult, error=${vm.uiState.value.errorMessage}", vm.uiState.value.bbpsFetchResult)

        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_fetch_summary"))
        composeTestRule.onNodeWithTag("m247_bbps_fetch_summary").assertIsDisplayed()
        composeTestRule.onNodeWithText("John Doe").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_pay_btn"))
        composeTestRule.onNodeWithTag("m247_bbps_pay_btn").performClick()

        val t4 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.lastBbpsPaymentResult == null && System.currentTimeMillis() < t4) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_payment_receipt"))
        composeTestRule.onNodeWithTag("m247_bbps_payment_receipt").assertIsDisplayed()
    }

    @Test
    fun bbpsCatalogOrganizer_ranksPopularFirstAndRareLastWithoutDroppingAnyItem() {
        val shuffledCategories = listOf(
            com.example.merchant247.BbpsCategory(id = 40, name = "Donations", slug = "donations"),
            com.example.merchant247.BbpsCategory(id = 41, name = "Clubs and Associations", slug = "clubs"),
            com.example.merchant247.BbpsCategory(id = 42, name = "Future Civic Utility", slug = "future-civic"),
            com.example.merchant247.BbpsCategory(id = 43, name = "Water", slug = "water"),
            com.example.merchant247.BbpsCategory(id = 44, name = "Electricity", slug = "electricity"),
            com.example.merchant247.BbpsCategory(id = 45, name = "Credit Card", slug = "credit-card"),
            com.example.merchant247.BbpsCategory(id = 46, name = "LPG Gas", slug = "lpg-gas"),
            com.example.merchant247.BbpsCategory(id = 47, name = "Hospital", slug = "hospital"),
            com.example.merchant247.BbpsCategory(id = 48, name = "", slug = "")
        )

        val sortedCats = com.example.merchant247.BbpsCatalogOrganizer.sortCategoriesByPopularity(shuffledCategories)
        assertEquals(shuffledCategories.size, sortedCats.size)
        assertEquals("Electricity", sortedCats[0].name)
        assertEquals("LPG Gas", sortedCats[1].name)
        assertEquals("Credit Card", sortedCats[2].name)
        assertEquals("Water", sortedCats[3].name)
        assertTrue(sortedCats.indexOfFirst { it.name == "Hospital" } > sortedCats.indexOfFirst { it.name == "Water" })
        assertTrue(sortedCats.indexOfFirst { it.name == "Donations" } > sortedCats.indexOfFirst { it.name == "Hospital" })
        assertTrue(sortedCats.indexOfFirst { it.name == "Future Civic Utility" } > sortedCats.indexOfFirst { it.name == "Donations" })
        assertEquals("", sortedCats.last().name)

        // Negative & positive icon resolution checks
        assertEquals(
            com.example.ui.screens.merchant247.BillTileIconType.ELECTRICITY,
            com.example.ui.screens.merchant247.resolveBillTileIconType("Electricity")
        )
        assertEquals(
            com.example.ui.screens.merchant247.BillTileIconType.DONATIONS,
            com.example.ui.screens.merchant247.resolveBillTileIconType("Donations")
        )
        assertEquals(
            com.example.ui.screens.merchant247.BillTileIconType.OTHER_BILLER,
            com.example.ui.screens.merchant247.resolveBillTileIconType("Unknown Future Civic", "")
        )
        assertEquals(
            com.example.ui.screens.merchant247.BillTileIconType.OTHER_BILLER,
            com.example.ui.screens.merchant247.resolveBillTileIconType("", "")
        )

        // Billers ranking: SAVED -> POPULAR -> STANDARD -> RARE, deduplicating duplicate IDs without losing distinct billers
        val shuffledBillers = listOf(
            com.example.merchant247.BbpsBiller("RARE_1", "A.P. Rural Cooperative Power", "Electricity", coverage = "AP"),
            com.example.merchant247.BbpsBiller("RARE_2", "Zonal Club Association", "Clubs", coverage = "IND"),
            com.example.merchant247.BbpsBiller("RARE_3", "", "Electricity", coverage = ""),
            com.example.merchant247.BbpsBiller("STD_1", "Meghalaya Power Distribution", "Electricity", coverage = "Meghalaya"),
            com.example.merchant247.BbpsBiller("POP_HDFC", "HDFC Bank Credit Card", "Credit Card", coverage = "IND"),
            com.example.merchant247.BbpsBiller("THEN00000TELPR", "TGSPDCL Telangana", "Electricity", coverage = "Telangana"),
            com.example.merchant247.BbpsBiller("THEN00000TELPR", "TGSPDCL Telangana Duplicate", "Electricity", coverage = "Telangana"),
            com.example.merchant247.BbpsBiller("SAVED_LOCAL", "My Apartment Society", "Housing Society", coverage = "TS")
        )
        val ranked = com.example.merchant247.BbpsCatalogOrganizer.sortBillersByPopularity(
            billers = shuffledBillers,
            savedBillerIds = setOf("SAVED_LOCAL")
        )
        assertEquals(7, ranked.size)
        assertEquals("SAVED_LOCAL", ranked[0].biller.billerId)
        assertEquals(com.example.merchant247.BbpsBillerTier.SAVED, ranked[0].tier)
        assertEquals(com.example.merchant247.BbpsBillerTier.POPULAR, ranked[1].tier)
        assertEquals(com.example.merchant247.BbpsBillerTier.POPULAR, ranked[2].tier)
        assertEquals("STD_1", ranked[3].biller.billerId)
        assertEquals(com.example.merchant247.BbpsBillerTier.STANDARD, ranked[3].tier)
        assertTrue(ranked.subList(4, 7).all { it.tier == com.example.merchant247.BbpsBillerTier.RARE })
    }

    @Test
    fun hubPayBillsSeeMore_expandsRareCategoriesWithIconsAndOpensBbps() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_hub_more"
        )
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/categories") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[
                      {"id":99,"slug":"rare-civic-service","name":"Rare Civic Service","is_active":true},
                      {"id":30,"slug":"donations","name":"Donations","is_active":true},
                      {"id":9,"slug":"electricity","name":"Electricity","is_active":true}
                    ]}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"billers":[
                      {"biller_id":"DON001","biller_name":"National Relief Trust","category_name":"Donations","biller_coverage":"IND"}
                    ]}}
                """.trimIndent()
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9493833887",
                    userName = "Test User",
                    onBack = {},
                    viewModel = vm
                )
            }
        }

        val t1 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsCategories.size < 3 && System.currentTimeMillis() < t1) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_pay_bills_see_more_btn"))
        composeTestRule.onNodeWithTag("m247_pay_bills_see_more_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_more_billers_section_heading"))
        composeTestRule.onNodeWithTag("m247_more_billers_section_heading").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_education"))
        composeTestRule.onNodeWithTag("m247_bill_education").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_donations"))
        composeTestRule.onNodeWithTag("m247_bill_donations").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_live_99"))
        composeTestRule.onNodeWithTag("m247_bill_live_99").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_donations"))
        composeTestRule.onNodeWithTag("m247_bill_donations").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
    }

    @Test
    fun bbpsScreen_showsPopularBillersGridFirstAndRareBillersLastWithIcons() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_ranked_ui"
        )
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/categories") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[
                      {"id":30,"slug":"donations","name":"Donations","is_active":true},
                      {"id":9,"slug":"electricity","name":"Electricity","is_active":true}
                    ]}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"billers":[
                      {"biller_id":"RARE_COOP_1","biller_name":"A.P. Rural Cooperative Power","category_name":"Electricity","biller_coverage":"AP"},
                      {"biller_id":"RARE_SOC_2","biller_name":"Zonal Society Utility","category_name":"Electricity","biller_coverage":"KA"},
                      {"biller_id":"STD_MEGH_1","biller_name":"Meghalaya State Power","category_name":"Electricity","biller_coverage":"Meghalaya"},
                      {"biller_id":"POP_MSEDCL","biller_name":"MSEDCL Maharashtra","category_name":"Electricity","biller_coverage":"Maharashtra"},
                      {"biller_id":"POP_BESCOM","biller_name":"BESCOM Bangalore","category_name":"Electricity","biller_coverage":"Karnataka"},
                      {"biller_id":"POP_TATA","biller_name":"Tata Power Mumbai","category_name":"Electricity","biller_coverage":"Maharashtra"},
                      {"biller_id":"THEN00000TELPR","biller_name":"TGSPDCL Telangana","category_name":"Electricity","biller_coverage":"Telangana"}
                    ]}}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers/info") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{
                      "billerId":"RARE_COOP_1","billerName":"A.P. Rural Cooperative Power",
                      "billerFetchRequiremet":"MANDATORY","billerAdhoc":false,
                      "billerInputParams":{"paramInfo":[{"paramName":"Service No","dataType":"NUMERIC"}]}
                    }}
                """.trimIndent()
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.openService(Merchant247ServiceType.BBPS)

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9493833887",
                    userName = "John Doe",
                    onBack = {},
                    viewModel = vm
                )
            }
        }

        val t1 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillers.size < 7 && System.currentTimeMillis() < t1) {
            ShadowLooper.idleMainLooper(); Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        assertEquals("Electricity", vm.uiState.value.selectedBbpsCategory?.name)

        composeTestRule.onNodeWithTag("m247_bbps_popular_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_biller_THEN00000TELPR").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_biller_POP_BESCOM").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_biller_POP_TATA").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_all_section"))
        composeTestRule.onNodeWithTag("m247_bbps_all_section").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_rare_section"))
        composeTestRule.onNodeWithTag("m247_bbps_rare_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_biller_RARE_COOP_1"))
        composeTestRule.onNodeWithTag("m247_biller_RARE_COOP_1").assertIsDisplayed()

        // Negative search: unmatched query displays graceful fallback
        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_search_input"))
        composeTestRule.onNodeWithTag("m247_bbps_search_input").performTextInput("NonExistentXYZ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No loaded biller matched \"NonExistentXYZ\".").assertIsDisplayed()

        // Positive search for a rare biller finds & selects it immediately
        composeTestRule.onNodeWithTag("m247_bbps_search_input").performTextReplacement("Rural Cooperative")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_biller_RARE_COOP_1").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("RARE_COOP_1", vm.uiState.value.selectedBbpsBiller?.billerId)
    }

    @Test
    fun proxyAuth_handlesSanitizedTokenFirebaseRefreshStaleTokenFallbackAndSignedOutGuard() = runBlocking {
        // 1. Positive: sanitizes accidental quotes and leading "Bearer " prefix in MERCHANT247_PROXY_TOKEN
        val quotedCfg = Merchant247Config(
            baseUrl = "https://finmoney-git-581728202990.asia-south1.run.app/api/v1/external/",
            proxyToken = "  \"Bearer clean_secret_99\"  "
        )
        assertEquals("clean_secret_99", quotedCfg.normalizedProxyToken)
        assertFalse(Merchant247Config.isRealSecret("replace_with_long_random_token"))
        assertFalse(Merchant247Config.isRealSecret("\"your_merchant247_proxy_token\""))

        // 2. Positive: Firebase ID token expires (401) -> auto-refreshes with forceRefresh=true and succeeds
        val sentHeaders = mutableListOf<String>()
        val refreshFlags = mutableListOf<Boolean>()
        val firebaseOnlyCfg = Merchant247Config(
            baseUrl = "https://finmoney-git-581728202990.asia-south1.run.app/api/v1/external/",
            proxyToken = "your_merchant247_proxy_token"
        )
        val refreshClient = buildMockClient { req, _ ->
            val auth = req.header("Authorization").orEmpty()
            sentHeaders += auth
            if (auth == "Bearer fresh_firebase_jwt") {
                200 to """{"status_code":200,"status":true,"message":"OK","data":[{"id":1,"name":"Jio","type":"prepaid"}]}"""
            } else {
                401 to """{"status_code":401,"status":false,"message":"Unauthorized proxy request.","data":null}"""
            }
        }
        val refreshRepo = Merchant247Repository(
            config = firebaseOnlyCfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, refreshClient) },
            proxyBearerTokenProvider = { forceRefresh ->
                refreshFlags += forceRefresh
                if (forceRefresh) "fresh_firebase_jwt" else "expired_firebase_jwt"
            }
        )
        val opRes = refreshRepo.getMobileOperators()
        assertTrue("Expected success after Firebase ID token refresh, got $opRes", opRes is Merchant247Result.Success)
        assertEquals(listOf(false, true), refreshFlags)
        assertEquals(listOf("Bearer expired_firebase_jwt", "Bearer fresh_firebase_jwt"), sentHeaders)

        // 3. Positive: stale static MERCHANT247_PROXY_TOKEN gets 401 -> falls back to live Firebase ID token and succeeds
        val fallbackHeaders = mutableListOf<String>()
        val staleStaticCfg = Merchant247Config(
            baseUrl = "https://finmoney-git-581728202990.asia-south1.run.app/api/v1/external/",
            proxyToken = "stale_shared_secret"
        )
        val fallbackClient = buildMockClient { req, _ ->
            val auth = req.header("Authorization").orEmpty()
            fallbackHeaders += auth
            if (auth == "Bearer live_firebase_jwt_fallback") {
                200 to """{"status_code":200,"status":true,"message":"OK","data":[{"id":9,"slug":"electricity","name":"Electricity"}]}"""
            } else {
                401 to """{"status_code":401,"status":false,"message":"Unauthorized proxy request.","data":null}"""
            }
        }
        val fallbackRepo = Merchant247Repository(
            config = staleStaticCfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, fallbackClient) },
            proxyBearerTokenProvider = { _ -> "live_firebase_jwt_fallback" }
        )
        val catRes = fallbackRepo.getBbpsCategories()
        assertTrue("Expected success after Firebase fallback, got $catRes", catRes is Merchant247Result.Success)
        assertEquals(listOf("Bearer stale_shared_secret", "Bearer live_firebase_jwt_fallback"), fallbackHeaders)

        // 4. Negative: signed-out user with placeholder proxyToken does NOT send fake "Bearer proxy-session"
        var networkCallsWhenSignedOut = 0
        val signedOutClient = buildMockClient { _, _ ->
            networkCallsWhenSignedOut++
            401 to """{"status_code":401,"status":false,"message":"Unauthorized proxy request."}"""
        }
        val signedOutRepo = Merchant247Repository(
            config = firebaseOnlyCfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, signedOutClient) },
            proxyBearerTokenProvider = { null }
        )
        val signedOutRes = signedOutRepo.getMobileOperators()
        assertTrue(signedOutRes is Merchant247Result.Error)
        assertEquals(0, networkCallsWhenSignedOut)
        assertTrue((signedOutRes as Merchant247Result.Error).message.contains("sign in", ignoreCase = true))
    }

    @Test
    fun upcomingPaymentsAndYourBillers_appearOnlyAfterLiveBbpsOrMerchant247ApiResponses() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "live_api_only_tok"
        )
        val txStore = InMemoryMerchant247TransactionStore()
        var currentBillAmount = "0"
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/categories") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"id":9,"slug":"electricity","name":"Electricity"}]}"""
                req.url.encodedPath.endsWith("/bbps/billers/info") ->
                    200 to """
                        {"status_code":200,"status":true,"message":"OK","data":{"biller":{
                          "billerId":"THEN00000TELPR","billerName":"TGSPDCL Telangana","billerFetchRequiremet":"MANDATORY",
                          "billerInputParams":{"paramInfo":[{"paramName":"Unique Service Number","isOptional":false,"minLength":6,"maxLength":12}]}
                        }}}
                    """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/fetch") ->
                    200 to """
                        {"status_code":200,"status":true,"message":"Fetched","data":{
                          "request_id":"REQ_LIVE_99",
                          "biller_id":"THEN00000TELPR",
                          "billerResponse":{
                            "billAmount":"$currentBillAmount",
                            "customerName":"Amaresh",
                            "dueDate":"2026-12-20",
                            "billNumber":"BN9901"
                          }
                        }}
                    """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/bill/pay") ->
                    200 to """
                        {"status_code":200,"status":true,"message":"Paid","data":{
                          "transaction":{"id":"BBPS_PAID_99","request_id":"REQ_LIVE_99","transaction_status":"success"}
                        }}
                    """.trimIndent()
                req.url.encodedPath.endsWith("/mobile-recharge/operators") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"operator_id":1,"operator_name":"Jio"}]}"""
                req.url.encodedPath.endsWith("/mobile-recharge/payment") ->
                    200 to """{"status_code":200,"status":true,"message":"Success","data":{"transaction_id":"MREC_99","partner_reference":"REF_99","transaction_status":"success"}}"""
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(cfg, txStore, apiProvider = { Merchant247ApiService.create(it, client) })
        // Pre-seed stale legacy local-history record that must be ignored & purged
        val staleHistory = SavedBillerRecord(
            id = "hist_elec_stale",
            nickname = "Old Local Ledger Bill",
            categoryLabel = "Electricity",
            accountNumber = "11112222",
            brand = SavedBillerBrand.ELECTRICITY,
            fromHistory = true,
            verifiedFromApi = false
        )
        val billerStore = InMemoryMerchant247SavedBillerStore(listOf(staleHistory))
        val vm = Merchant247ViewModel(app, repo, billerStore)

        val localDebits = listOf(
            DebitItem(
                id = 101L,
                category = "Electricity",
                title = "Local Ledger Power",
                amount = 2400.0,
                notes = "USN 11112222",
                isPaid = false,
                month = 12,
                year = 2026
            )
        )
        val localUpcoming = listOf(
            UpcomingBillUiItem(
                id = "local_101",
                dueLabel = "Due 20 Dec",
                categoryLabel = "Electricity",
                title = "11112222",
                subtitle = "Local ledger",
                amount = 2400.0,
                brand = SavedBillerBrand.ELECTRICITY,
                bbpsCategoryHint = "Electricity",
                accountNumber = "11112222"
            )
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    upcomingBills = localUpcoming,
                    userMobile = "9876543210",
                    userName = "Amaresh",
                    historicalDebits = localDebits,
                    onBack = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()

        // NEGATIVE 1: Before any BBPS / Merchant247 API fetch, BOTH sections MUST NOT exist even with local ledger data
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertDoesNotExist()
        assertTrue("Stale local-history records must be purged", vm.savedBillers.value.isEmpty())

        // NEGATIVE 2: Live BBPS fetch returns ₹0 due -> Your Billers appears (verified from BBPS), Upcoming Payments stays hidden
        vm.selectBbpsBiller(BbpsBiller("THEN00000TELPR", "TGSPDCL Telangana", "Electricity"))
        val infoDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillerInfo == null && System.currentTimeMillis() < infoDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        vm.fetchBbpsBill("9876543210", mapOf("Unique Service Number" to "16757640"))
        val zeroDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsFetchResult == null && System.currentTimeMillis() < zeroDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        assertTrue(vm.uiState.value.prefetchedBills.isEmpty())
        assertEquals(1, vm.savedBillers.value.size)
        assertTrue(vm.savedBillers.value.first().isFromMerchant247Api)
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_your_billers_section"))
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertIsDisplayed()

        // POSITIVE 1: Live BBPS fetch returns ₹3,966 due -> BOTH Upcoming Payments & Your Billers appear
        currentBillAmount = "396600" // 3966.00 rupees in paise per BBPS contract
        vm.fetchBbpsBill("9876543210", mapOf("Unique Service Number" to "16757640"))
        val dueDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.prefetchedBills.isEmpty() && System.currentTimeMillis() < dueDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        assertEquals(1, vm.uiState.value.prefetchedBills.size)
        assertEquals(3966.0, vm.uiState.value.prefetchedBills.first().billAmount, 0.01)
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_upcoming_payments_section"))
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_your_billers_section"))
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertIsDisplayed()

        // POSITIVE 2: Paying that live BBPS bill removes it from Upcoming Payments while keeping Your Billers
        vm.payBbpsBill(
            mobileNumber = "9876543210",
            amountText = "3966.00",
            customerPan = null,
            params = mapOf("Unique Service Number" to "16757640")
        )
        val payDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.prefetchedBills.isNotEmpty() && System.currentTimeMillis() < payDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_your_billers_section"))
        composeTestRule.onNodeWithTag("m247_your_billers_section").assertIsDisplayed()

        // POSITIVE 3: Completing a real Merchant247 Mobile Recharge adds that verified prepaid operator to Your Billers
        vm.selectOperator(MobileOperator(operatorId = 1, operatorName = "Jio"))
        vm.submitMobileRecharge("9247204856", "299")
        val recDeadline = System.currentTimeMillis() + 3000L
        while (vm.savedBillers.value.size < 2 && System.currentTimeMillis() < recDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        assertEquals(2, vm.savedBillers.value.size)
        assertTrue(vm.savedBillers.value.all { it.isFromMerchant247Api })
        assertTrue(vm.savedBillers.value.any { it.brand == SavedBillerBrand.JIO && it.accountNumber == "9247204856" })
    }

    @Test
    fun hubBentoRedesign_showsFourPerRowServicesAndHandlesPositiveNegativeSearchFiltering() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "bento_ui_test_tok"
        )
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/bbps/categories") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"id":9,"slug":"electricity","name":"Electricity"},{"id":12,"slug":"fastag","name":"FASTag"}]}"""
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9876543210",
                    userName = "Amaresh",
                    onBack = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()

        // Positive 1: Floating pill search bar & editorial title visible at top
        composeTestRule.onNodeWithTag("m247_hub_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_bills_recharges_title").assertIsDisplayed()

        // Positive 2: All 4 Recharge bento services are present in 1 row
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_recharge_fastag"))
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.MOBILE_RECHARGE.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_recharge_dth").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_recharge_fastag").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_service_${Merchant247ServiceType.CIBIL_REPORT.id}"))
        composeTestRule.onNodeWithTag("m247_service_${Merchant247ServiceType.CIBIL_REPORT.id}").assertIsDisplayed()

        // Positive 3: Airtel-inspired 3-column Pay Bills animated showcase rows render & scroll cleanly
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_credit_card"))
        composeTestRule.onNodeWithTag("m247_bill_credit_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_electricity"))
        composeTestRule.onNodeWithTag("m247_bill_electricity").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_lpg"))
        composeTestRule.onNodeWithTag("m247_bill_lpg").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_postpaid"))
        composeTestRule.onNodeWithTag("m247_bill_postpaid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_bill_broadband").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_subscriptions"))
        composeTestRule.onNodeWithTag("m247_bill_subscriptions").assertIsDisplayed()

        // Negative: Unmatched query displays graceful empty state with Browse All Billers CTA
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_hub_search_input"))
        composeTestRule.onNodeWithTag("m247_hub_search_input").performTextInput("ZzzNoSuchUtility")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_search_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_search_browse_all_btn").assertIsDisplayed()

        // Positive 4: Clear search restores default hub; valid query filters & opens exact service
        composeTestRule.onNodeWithTag("m247_hub_search_clear_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_search_empty_card").assertDoesNotExist()

        composeTestRule.onNodeWithTag("m247_hub_search_input").performTextInput("FASTag")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_search_results_heading").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_recharge_fastag").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(Merchant247ServiceType.BBPS, vm.uiState.value.activeService)
        assertEquals("FASTag", vm.uiState.value.pendingBbpsCategoryHint)
    }

    @Test
    fun bbpsBrandLogoResolver_normalizesPartnerRelativeAndProtocolRelativeUrls() {
        val base = "https://live.merchant247.in/api/v1/external/"
        assertEquals(
            "https://live.merchant247.in/assets/billers/jio.png",
            com.example.merchant247.BbpsBrandLogoResolver.normalizePartnerLogoUrl("/assets/billers/jio.png", base)
        )
        assertEquals(
            "https://cdn.partner.in/hdfc.svg",
            com.example.merchant247.BbpsBrandLogoResolver.normalizePartnerLogoUrl("//cdn.partner.in/hdfc.svg", base)
        )
        assertEquals(
            "",
            com.example.merchant247.BbpsBrandLogoResolver.pickPartnerLogoUrl("//cdn.partner.in/hdfc.svg")
        )
        assertEquals(
            "https://cdn.partner.in/hdfc.png",
            com.example.merchant247.BbpsBrandLogoResolver.pickPartnerLogoUrl("//cdn.partner.in/hdfc.png")
        )
        assertEquals(
            "jio.com",
            com.example.ui.screens.merchant247.resolveOfficialBrandDomain("Reliance Jio Prepaid", "Mobile Prepaid")
        )
        assertEquals(
            "Tata Play",
            com.example.ui.screens.merchant247.enrichBrandNameForLogoLookup(
                name = "DTH",
                categoryHint = "DTH",
                brandDisplayName = "DTH"
            )
        )
    }

    @Test
    fun originalBrandLogos_resolveAllProvidersAndParseApiLogoUrlsAndRenderUi() {
        // 1. Positive resolution across FASTag, Electricity Boards, Banks/Cards, Telecom, DTH, Gas, Insurance, OTT & Civic
        assertEquals(R.drawable.brand_fastag_nhai, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("FASTag"))
        assertEquals(R.drawable.brand_hdfc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("HDFC Bank FASTag", "FASTag"))
        assertEquals(R.drawable.brand_icici, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("ICICI FASTag", "FASTag"))
        assertEquals(R.drawable.brand_idbi, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("IDBI Bank FASTag", "FASTag"))
        assertEquals(R.drawable.brand_indian_bank, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Indian Bank FASTag", "FASTag"))
        assertEquals(R.drawable.brand_bom, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Bank of Maharashtra FASTag", "FASTag"))
        assertEquals(R.drawable.brand_bandhan, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Bandhan Bank FASTag", "FASTag"))
        assertEquals(R.drawable.brand_cub, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("CUB FASTag", "FASTag"))
        assertEquals(R.drawable.brand_equitas, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Equitas Small Finance Bank FASTag", "FASTag"))
        assertEquals(R.drawable.brand_eroute, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("EROUTE (Omnicard)", "FASTag"))
        assertEquals(R.drawable.brand_blackbuck, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("BlackBuck FASTag", "FASTag"))

        assertEquals(R.drawable.brand_bescom, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("BESCOM Bangalore", "Electricity"))
        assertEquals(R.drawable.brand_msedcl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("MSEDCL Mahavitaran", "Electricity"))
        assertEquals(R.drawable.brand_tgspdcl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("TGSPDCL Telangana", "Electricity"))
        assertEquals(R.drawable.brand_tgnpdcl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("TGNPDCL Northern Power", "Electricity"))
        assertEquals(R.drawable.brand_tata_power, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Tata Power Mumbai", "Electricity"))
        assertEquals(R.drawable.brand_adani_electricity, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Adani Electricity", "Electricity"))
        assertEquals(R.drawable.brand_bses, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("BSES Rajdhani", "Electricity"))
        assertEquals(R.drawable.brand_torrent_power, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Torrent Power", "Electricity"))
        assertEquals(R.drawable.brand_cesc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("CESC Limited", "Electricity"))
        assertEquals(R.drawable.brand_tangedco, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("TANGEDCO", "Electricity"))
        assertEquals(R.drawable.brand_kseb, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("KSEB Kerala", "Electricity"))
        assertEquals(R.drawable.brand_uppcl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("UPPCL", "Electricity"))

        assertEquals(R.drawable.brand_hdfc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("HDFC Credit Card"))
        assertEquals(R.drawable.brand_sbi, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("SBI Card"))
        assertEquals(R.drawable.brand_axis, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Axis Bank"))
        assertEquals(R.drawable.brand_kotak, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Kotak Mahindra Bank"))
        assertEquals(R.drawable.brand_idfc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("IDFC First Bank"))
        assertEquals(R.drawable.brand_indusind, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("IndusInd Bank"))
        assertEquals(R.drawable.brand_yes_bank, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Yes Bank"))
        assertEquals(R.drawable.brand_au_bank, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("AU Small Finance Bank"))
        assertEquals(R.drawable.brand_rbl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("RBL Bank"))
        assertEquals(R.drawable.brand_hsbc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("HSBC Credit Card"))
        assertEquals(R.drawable.brand_amex, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("American Express"))
        assertEquals(R.drawable.brand_onecard, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("OneCard"))
        assertEquals(R.drawable.brand_muthoot, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Muthoot Finance"))
        assertEquals(R.drawable.brand_tata_capital, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Tata Capital"))

        assertEquals(R.drawable.brand_jio, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Jio"))
        assertEquals(R.drawable.brand_airtel, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Airtel"))
        assertEquals(R.drawable.brand_vi, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Vi"))
        assertEquals(R.drawable.brand_bsnl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("BSNL"))
        assertEquals(R.drawable.brand_tata_play, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Tata Play DTH"))
        assertEquals(R.drawable.brand_dish_tv, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Dish TV"))
        assertEquals(R.drawable.brand_sun_direct, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Sun Direct"))
        assertEquals(R.drawable.brand_d2h, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("d2h"))
        assertEquals(R.drawable.brand_act_fibernet, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("ACT Fibernet", "Broadband"))
        assertEquals(R.drawable.brand_hathway, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Hathway Broadband"))

        assertEquals(R.drawable.brand_iocl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Indane Gas"))
        assertEquals(R.drawable.brand_hpcl_crisp, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("HP Gas"))
        assertEquals(R.drawable.brand_bharatgas, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Bharat Gas (BPCL)"))
        assertEquals(R.drawable.brand_bpcl_crisp, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Bharat Gas (BPCL) - Commercial"))
        assertEquals(R.drawable.brand_igl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Indraprastha Gas"))
        assertEquals(R.drawable.brand_mgl, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("MGL Mahanagar Gas"))
        assertEquals(R.drawable.brand_gujarat_gas, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Gujarat Gas"))
        assertEquals(R.drawable.brand_lic, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("LIC of India"))
        assertEquals(R.drawable.brand_star_health, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Star Health Insurance"))
        assertEquals(R.drawable.brand_max_life, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Max Life Insurance"))
        assertEquals(R.drawable.brand_max_life, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Axis Max Life Insurance"))
        assertEquals(R.drawable.brand_netflix, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Netflix"))
        assertEquals(R.drawable.brand_prime_video, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Amazon Prime Video"))
        assertEquals(R.drawable.brand_hotstar, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("JioHotstar"))
        assertEquals(R.drawable.brand_hotstar, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Novi Digital Entertainment"))
        assertEquals(R.drawable.brand_microsoft_365, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Microsoft 365"))
        assertEquals(R.drawable.brand_quickheal, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Quickheal"))
        assertEquals(R.drawable.brand_zee5, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Zee5"))
        assertEquals(R.drawable.brand_metro, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Delhi Metro"))
        assertEquals(R.drawable.brand_parivahan, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Parivahan eChallan"))
        assertEquals(R.drawable.brand_water_board, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Water Board"))

        // 1b. Newly mapped bundled commerce / quick-commerce / food / mobility / health drawables
        assertEquals(R.drawable.brand_ajio, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Ajio"))
        assertEquals(R.drawable.brand_bigbasket, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("BigBasket"))
        assertEquals(R.drawable.brand_blinkit, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Blinkit"))
        assertEquals(R.drawable.brand_croma, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Croma"))
        assertEquals(R.drawable.brand_dmart, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("DMart"))
        assertEquals(R.drawable.brand_dominos, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Domino's Pizza"))
        assertEquals(R.drawable.brand_dunzo, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Dunzo"))
        assertEquals(R.drawable.brand_instamart, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Swiggy Instamart"))
        assertEquals(R.drawable.brand_jiomart, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("JioMart"))
        assertEquals(R.drawable.brand_kfc, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("KFC"))
        assertEquals(R.drawable.brand_mcdonalds, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("McDonald's"))
        assertEquals(R.drawable.brand_meesho, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Meesho"))
        assertEquals(R.drawable.brand_myntra, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Myntra"))
        assertEquals(R.drawable.brand_namma_yatri, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Namma Yatri"))
        assertEquals(R.drawable.brand_nykaa, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Nykaa"))
        assertEquals(R.drawable.brand_orange, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Orange Health"))
        assertEquals(R.drawable.brand_reliance_digital, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Reliance Digital"))
        assertEquals(R.drawable.brand_starbucks, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Starbucks"))
        assertEquals(R.drawable.brand_tatacliq, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Tata CLiQ"))
        assertEquals(R.drawable.brand_zepto, com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Zepto"))

        // 2. Negative resolution checks: generic or unrelated regional entities must NOT hijack another brand's logo
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Unknown Village Coop", "Electricity"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Activline", "Broadband"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("DTH", "DTH"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Saraswat Cooperative FASTag", "FASTag"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Credible Services"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Ideal Broadband"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Clearwater Cafe"))

        // 2a. Collision-safety checks for subsidiaries and similarly named brands
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("JioSaavn", "Subscription"))
        assertEquals("jiosaavn.com", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("JioSaavn", "Subscription"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("CESC Mysore", "Electricity"))
        assertEquals("cescmysore.karnataka.gov.in", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("CESC Mysore", "Electricity"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Canara HSBC Life Insurance", "Insurance"))
        assertEquals("canarahsbclife.com", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("Canara HSBC Life Insurance", "Insurance"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Ageas Federal Life Insurance", "Insurance"))
        assertEquals("ageasfederal.com", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("Ageas Federal Life Insurance", "Insurance"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("Manipal Cigna Health Insurance", "Insurance"))
        assertEquals("manipalcigna.com", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("Manipal Cigna Health Insurance", "Insurance"))
        assertNull(com.example.ui.screens.merchant247.resolveOriginalBrandDrawable("TVS Credit Services", "Loan"))
        assertEquals("tvscredit.com", com.example.ui.screens.merchant247.resolveOfficialBrandDomain("TVS Credit Services", "Loan"))

        // Dedicated insurance/gas subsidiaries must NOT inherit parent bank or electricity marks
        mapOf(
            "ICICI Prudential Life Insurance Renewal" to "iciciprulife.com",
            "ICICI Lombard General Insurance" to "icicilombard.com",
            "HDFC Life Insurance" to "hdfclife.com",
            "HDFC ERGO General Insurance" to "hdfcergo.com",
            "SBI Life Insurance" to "sbilife.co.in",
            "SBI General Insurance" to "sbigeneral.in",
            "Kotak Mahindra Life Insurance" to "kotaklife.com",
            "Kotak General Insurance" to "kotakgeneral.com",
            "Bajaj Allianz General Insurance" to "bajajallianz.com",
            "Tata AIA Life Insurance" to "tataaia.com",
            "Tata AIG General Insurance" to "tataaig.com",
            "Adani Total Gas" to "adanigas.com"
        ).forEach { (subsidiary, expectedDomain) ->
            assertNull("Expected null local bank/utility drawable for $subsidiary", com.example.ui.screens.merchant247.resolveOriginalBrandDrawable(subsidiary))
            assertEquals("Expected $expectedDomain for $subsidiary", expectedDomain, com.example.ui.screens.merchant247.resolveOfficialBrandDomain(subsidiary))
        }

        // Transaction BrandType collision safety (BrandLogoView.identifyBrand)
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.VI, com.example.ui.components.identifyBrand("Ravi Kumar"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.CRED, com.example.ui.components.identifyBrand("HDFC Credit Card"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.CRED, com.example.ui.components.identifyBrand("KreditBee Loan"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.OLA, com.example.ui.components.identifyBrand("Cholamandalam Investment"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.GPAY, com.example.ui.components.identifyBrand("5paisa Capital"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.AXIS, com.example.ui.components.identifyBrand("Axis Max Life Insurance"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.ICICI, com.example.ui.components.identifyBrand("ICICI Prudential Life Insurance"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.BOB, com.example.ui.components.identifyBrand("Kebab Express"))
        org.junit.Assert.assertNotEquals(com.example.ui.components.BrandType.ELECTRICITY_BESCOM, com.example.ui.components.identifyBrand("Power Finance Corporation"))

        // 2b. Major Indian BBPS brands without bundled drawables resolve to verified official logo URLs
        mapOf(
            "APEPDCL Eastern Power" to "apepdcl.com",
            "APSPDCL Andhra Southern Power" to "apspdcl.in",
            "WBSEDCL West Bengal" to "wbsedcl.in",
            "NBPDCL North Bihar" to "nbpdcl.co.in",
            "PGVCL Gujarat" to "pgvcl.com",
            "TPDDL Tata Power Delhi" to "tatapower-ddl.com",
            "PSPCL Punjab" to "pspcl.in",
            "JVVNL Jaipur Vidyut" to "energy.rajasthan.gov.in",
            "NPCL Noida Power" to "noidapower.com",
            "BEST Undertaking Mumbai" to "bestundertaking.com",
            "TPCODL Odisha" to "tpcentralodisha.com",
            "APDCL Assam" to "apdcl.org",
            "Excitel Broadband" to "excitel.com",
            "GTPL Hathway Cable" to "gtpl.net",
            "Asianet Broadband" to "asianetbroadband.in",
            "RailWire" to "railwire.co.in",
            "DEN Networks" to "dennetworks.com",
            "Siti Cable" to "sitinetworks.com",
            "GAIL Gas Limited" to "gailgas.com",
            "MNGL Pune" to "mngl.in",
            "CUGL Kanpur" to "cugl.co.in",
            "Think Gas" to "think-gas.com",
            "Delhi Jal Board" to "delhijalboard.nic.in",
            "BWSSB Bangalore" to "bwssb.gov.in",
            "HMWSSB Hyderabad" to "hyderabadwater.gov.in",
            "Shriram Finance" to "shriramfinance.in",
            "L&T Finance" to "ltfs.com",
            "Mahindra Finance" to "mahindrafinance.com",
            "IIFL Finance" to "iifl.com",
            "Aditya Birla Capital" to "adityabirlacapital.com",
            "Cholamandalam Finance" to "cholamandalam.com",
            "Hero FinCorp" to "herofincorp.com",
            "HDB Financial Services" to "hdbfs.com",
            "SMFG India Credit" to "smfgindiacredit.com",
            "New India Assurance" to "newindia.co.in",
            "Care Health Insurance" to "careinsurance.com",
            "Niva Bupa Health Insurance" to "nivabupa.com",
            "Acko General Insurance" to "acko.com",
            "Go Digit Insurance" to "godigit.com",
            "PNB MetLife" to "pnbmetlife.com",
            "Park+ FASTag" to "parkplus.io",
            "Indian Overseas Bank" to "iob.in",
            "Aha Video" to "aha.video",
            "Hoichoi" to "hoichoi.tv",
            "Discovery+" to "discoveryplus.in",
            "CIBIL Score" to "cibil.com"
        ).forEach { (billerName, expectedDomain) ->
            assertEquals(
                "Expected $expectedDomain for $billerName",
                expectedDomain,
                com.example.ui.screens.merchant247.resolveOfficialBrandDomain(billerName)
            )
            assertEquals(
                "https://www.google.com/s2/favicons?domain=$expectedDomain&sz=128",
                com.example.ui.screens.merchant247.resolveOfficialBrandLogoUrl(billerName)
            )
        }
        assertNull(com.example.ui.screens.merchant247.resolveOfficialBrandLogoUrl("Unknown Village Coop", "Electricity"))
        assertNull(com.example.ui.screens.merchant247.resolveOfficialBrandLogoUrl("Activline", "Broadband"))
        assertNull(com.example.ui.screens.merchant247.resolveOfficialBrandLogoUrl("DTH", "DTH"))

        // 2c. SavedBillerStore preserves logoUrl and billerName on merge/upsert
        val savedStore = InMemoryMerchant247SavedBillerStore()
        savedStore.upsert(
            SavedBillerRecord(
                id = "b_1",
                nickname = "My Power",
                categoryLabel = "Electricity",
                accountNumber = "USN990011",
                brand = SavedBillerBrand.ELECTRICITY,
                billerId = "TGNP00000TELPR",
                billerName = "Northern Power Distribution Company",
                logoUrl = "https://cdn.example.com/tgnpdcl.png",
                verifiedFromApi = true
            )
        )
        savedStore.upsert(
            SavedBillerRecord(
                id = "b_1",
                nickname = "My Power",
                categoryLabel = "Electricity",
                accountNumber = "USN990011",
                brand = SavedBillerBrand.ELECTRICITY,
                billerId = "TGNP00000TELPR",
                billerName = "",
                logoUrl = "",
                verifiedFromApi = true
            )
        )
        val mergedRecord = savedStore.billers.value.first()
        assertEquals("Northern Power Distribution Company", mergedRecord.billerName)
        assertEquals("https://cdn.example.com/tgnpdcl.png", mergedRecord.logoUrl)

        // 3. Every BBPS category showcase returns curated original brands & CIBIL resolves cleanly
        assertEquals(
            com.example.ui.screens.merchant247.BillTileIconType.CIBIL_SCORE,
            com.example.ui.screens.merchant247.resolveBillTileIconType("CIBIL Score")
        )
        com.example.ui.screens.merchant247.BillTileIconType.entries.forEach { catType ->
            assertTrue(
                "Expected non-empty original brands for $catType",
                com.example.ui.screens.merchant247.categoryOriginalBrandDrawables(catType).isNotEmpty()
            )
        }

        // 3b. Expense tags & other Brand categories resolve bundled brand drawables across utilities, insurance, OTT & banks
        assertEquals(
            R.drawable.brand_tata_power,
            com.example.ui.components.resolveExpenseTagVisual("Tata Power", com.example.data.model.DebitCategory.ELECTRICITY.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_tgspdcl,
            com.example.ui.components.resolveExpenseTagVisual("Southern Power Distribution Company Telangana", com.example.data.model.DebitCategory.ELECTRICITY.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_lic,
            com.example.ui.components.resolveExpenseTagVisual("LIC of India", com.example.data.model.DebitCategory.EMI.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_star_health,
            com.example.ui.components.resolveExpenseTagVisual("Star Health", com.example.data.model.DebitCategory.GENERAL.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_act_fibernet,
            com.example.ui.components.resolveExpenseTagVisual("ACT Fibernet", com.example.data.model.DebitCategory.INTERNET.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_zee5,
            com.example.ui.components.resolveExpenseTagVisual("ZEE5", com.example.data.model.DebitCategory.OTT.name)?.brandIconRes
        )
        assertEquals(
            R.drawable.brand_idfc,
            com.example.ui.components.resolveExpenseTagVisual("IDFC First Bank", com.example.data.model.DebitCategory.SELF_TRANSFER.name)?.brandIconRes
        )
        assertTrue(
            com.example.ui.components.expenseTagsForDebitCategory(com.example.data.model.DebitCategory.ELECTRICITY.name)
                .any { it.brandIconRes == R.drawable.brand_bescom }
        )
        assertTrue(
            com.example.ui.components.expenseTagsForDebitCategory(com.example.data.model.DebitCategory.EMI.name)
                .any { it.brandIconRes == R.drawable.brand_lic }
        )

        // 4. Repository parses optional logo_url across mobile operators, online BBPS billers, biller info & offline BBPS providers
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "brand_tok")
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/mobile-recharge/operators") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":[
                      {"operator_id":1,"operator_name":"Jio","logo_url":"https://cdn.example.com/jio.png"},
                      {"operator_id":2,"operator_name":"Airtel","logo":"null"},
                      {"operator_id":3,"operator_name":"Vi","brand_logo":"//cdn.example.com/vi.png"},
                      {"operator_id":4,"operator_name":"BSNL","media":{"logo":{"url":"https://cdn.example.com/bsnl.png"}}}
                    ]}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers/info") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"biller":{
                      "billerId":"APEP00000ANDPR","billerName":"APEPDCL","billerFetchRequirement":"MANDATORY","billerLogoUrl":"https://cdn.example.com/apepdcl.png","inputParams":[]
                    }}}
                """.trimIndent()
                req.url.encodedPath.endsWith("/bbps/billers") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"billers":[
                      {"biller_id":"POP_BESCOM","biller_name":"BESCOM Bangalore","category_name":"Electricity","biller_logo":"https://cdn.example.com/bescom.png"},
                      {"biller_id":"APEP00000ANDPR","biller_name":"APEPDCL","category_name":"Electricity","billerLogo":"https://cdn.example.com/apepdcl-list.png"}
                    ]}}
                """.trimIndent()
                req.url.encodedPath.endsWith("/offline-bbps/providers") -> 200 to """
                    {"status_code":200,"status":true,"message":"OK","data":{"providers":[
                      {"id":10,"name":"Tata Power Mumbai","category_name":"Electricity","icon_url":"https://cdn.example.com/tatapower.png"}
                    ]}}
                """.trimIndent()
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, client) })

        runBlocking {
            val ops = (repo.getMobileOperators() as Merchant247Result.Success).data
            assertEquals("https://cdn.example.com/jio.png", ops.first().logoUrl)
            assertEquals("", ops[1].logoUrl)
            assertEquals("https://cdn.example.com/vi.png", ops[2].logoUrl)
            assertEquals("https://cdn.example.com/bsnl.png", ops[3].logoUrl)

            val billers = (repo.getBbpsBillers(9) as Merchant247Result.Success).data
            assertEquals("https://cdn.example.com/bescom.png", billers.first().logoUrl)
            assertEquals("https://cdn.example.com/apepdcl-list.png", billers[1].logoUrl)

            val info = (repo.getBbpsBillerInfo("APEP00000ANDPR") as Merchant247Result.Success).data
            assertEquals("https://cdn.example.com/apepdcl.png", info.logoUrl)

            val offlineProviders = (repo.getOfflineBbpsProviders(1) as Merchant247Result.Success).data
            assertEquals("https://cdn.example.com/tatapower.png", offlineProviders.first().logoUrl)
        }

        // 5. Render MobileRechargeScreen with operators bearing original brand chips
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.openService(Merchant247ServiceType.MOBILE_RECHARGE)
        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(viewModel = vm)
            }
        }
        val opDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.operators.size < 4 && System.currentTimeMillis() < opDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_operator_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_operator_2").assertIsDisplayed()
    }

    @Test
    fun billsHub_legacyPrefsAndAllBrandDrawables_doNotCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Seed legacy JSON without newly added `logoUrl` field under a user-scoped key (exact scenario on existing user devices)
        val legacyUid = "legacy_test_uid"
        val savedPrefs = app.getSharedPreferences("finmoney_merchant247_saved_billers", android.content.Context.MODE_PRIVATE)
        savedPrefs.edit().putString(
            "saved_billers_v2_$legacyUid",
            """[
              {"id":"leg_elec_1","nickname":"Northern Power","categoryLabel":"Electricity","accountNumber":"100234567","brand":"ELECTRICITY","bbpsCategoryHint":"Electricity","billerId":"TGNP00000TELPR","billerName":"Northern Power Distribution Company","verifiedFromApi":true},
              {"id":"leg_fast_1","nickname":"IDFC FASTag","categoryLabel":"FASTag","accountNumber":"MH12AB1234","brand":"FASTAG","billerId":"IDFCFASTAG01","billerName":"IDFC FIRST Bank FASTag","verifiedFromApi":true},
              {"id":"leg_tx_1","nickname":"Airtel Mobile","categoryLabel":"Prepaid","accountNumber":"9876543210","brand":"AIRTEL","operatorName":"Airtel","verifiedFromApi":true}
            ]""".trimIndent()
        ).commit()

        val txPrefs = app.getSharedPreferences("finmoney_merchant247_tx", android.content.Context.MODE_PRIVATE)
        txPrefs.edit().putString(
            "transactions_v2_$legacyUid",
            """[
              {"id":"tx1","serviceType":"BBPS","title":"TGNPDCL Electricity","subtitle":"100234567","amount":1250.0,"status":"SUCCESS","createdAtEpochMs":1700000000000,"lastUpdatedEpochMs":1700000000000}
            ]""".trimIndent()
        ).commit()

        val gmailPrefs = app.getSharedPreferences("finmoney_gmail_statement_sync_v1", android.content.Context.MODE_PRIVATE)
        gmailPrefs.edit()
            .putBoolean("connected", true)
            .putString("email", "user@example.com")
            .putString(
                "bills_json",
                """[
                  {"id":"g1","billType":"CREDIT_CARD","issuerName":"HDFC Bank","maskedAccount":"XX1234","categoryLabel":"Credit Card","bbpsCategoryHint":"Credit Card","brand":"CREDIT_CARD","totalAmountDue":4500.0}
                ]""".trimIndent()
            )
            .commit()

        val billerStore = com.example.merchant247.SharedPrefsMerchant247SavedBillerStore(app) { legacyUid }
        val txStore = com.example.merchant247.SharedPrefsMerchant247TransactionStore(app) { legacyUid }
        val cfg = Merchant247Config(baseUrl = "", proxyToken = "")
        val repo = Merchant247Repository(cfg, txStore)
        val vm = Merchant247ViewModel(app, repo, billerStore)

        // Ensure every bundled brand drawable inflates cleanly without XML/Vector exceptions
        val allBrandDrawables = listOf(
            R.drawable.brand_act_fibernet, R.drawable.brand_adani_electricity, R.drawable.brand_air_india,
            R.drawable.brand_airtel, R.drawable.brand_ajio, R.drawable.brand_amazon, R.drawable.brand_amex,
            R.drawable.brand_apollo, R.drawable.brand_apple, R.drawable.brand_au_bank, R.drawable.brand_axis,
            R.drawable.brand_bajaj, R.drawable.brand_bandhan, R.drawable.brand_bescom, R.drawable.brand_bharat_connect,
            R.drawable.brand_bharatgas, R.drawable.brand_bigbasket, R.drawable.brand_blackbuck, R.drawable.brand_blinkit,
            R.drawable.brand_bob, R.drawable.brand_boi, R.drawable.brand_bom, R.drawable.brand_bpcl,
            R.drawable.brand_bpcl_crisp, R.drawable.brand_bses, R.drawable.brand_bsnl, R.drawable.brand_byjus,
            R.drawable.brand_canara, R.drawable.brand_cbi, R.drawable.brand_cesc, R.drawable.brand_cred,
            R.drawable.brand_croma, R.drawable.brand_cub, R.drawable.brand_d2h, R.drawable.brand_dish_tv,
            R.drawable.brand_dmart, R.drawable.brand_dominos, R.drawable.brand_dunzo, R.drawable.brand_equitas,
            R.drawable.brand_eroute, R.drawable.brand_fastag_nhai, R.drawable.brand_federal, R.drawable.brand_flipkart,
            R.drawable.brand_fortis, R.drawable.brand_goibibo, R.drawable.brand_google_play, R.drawable.brand_googlepay,
            R.drawable.brand_gujarat_gas, R.drawable.brand_hathway, R.drawable.brand_hdfc, R.drawable.brand_hotstar,
            R.drawable.brand_hpcl, R.drawable.brand_hpcl_crisp, R.drawable.brand_hsbc, R.drawable.brand_icici,
            R.drawable.brand_idbi, R.drawable.brand_idfc, R.drawable.brand_igl, R.drawable.brand_indian_bank,
            R.drawable.brand_indigo, R.drawable.brand_indusind, R.drawable.brand_instamart, R.drawable.brand_iocl,
            R.drawable.brand_irctc, R.drawable.brand_jio, R.drawable.brand_jiomart, R.drawable.brand_jk_bank,
            R.drawable.brand_karnataka_bank, R.drawable.brand_kfc, R.drawable.brand_kotak, R.drawable.brand_kseb,
            R.drawable.brand_kvb, R.drawable.brand_lic, R.drawable.brand_livquik, R.drawable.brand_makemytrip,
            R.drawable.brand_manipal, R.drawable.brand_max, R.drawable.brand_max_life, R.drawable.brand_mcdonalds,
            R.drawable.brand_medplus, R.drawable.brand_meesho, R.drawable.brand_metro, R.drawable.brand_mgl,
            R.drawable.brand_microsoft_365, R.drawable.brand_msedcl, R.drawable.brand_muthoot, R.drawable.brand_myntra,
            R.drawable.brand_namma_yatri, R.drawable.brand_netflix, R.drawable.brand_netmeds, R.drawable.brand_nykaa,
            R.drawable.brand_ola, R.drawable.brand_onecard, R.drawable.brand_orange, R.drawable.brand_parivahan,
            R.drawable.brand_paytm, R.drawable.brand_pharmeasy, R.drawable.brand_phonepe, R.drawable.brand_pnb,
            R.drawable.brand_prime_video, R.drawable.brand_quickheal, R.drawable.brand_rapido, R.drawable.brand_rbl,
            R.drawable.brand_redbus, R.drawable.brand_reliance_digital, R.drawable.brand_restaurant, R.drawable.brand_sbi,
            R.drawable.brand_scb, R.drawable.brand_shell, R.drawable.brand_sib, R.drawable.brand_sonyliv,
            R.drawable.brand_spotify, R.drawable.brand_star_health, R.drawable.brand_starbucks,
            R.drawable.brand_sun_direct, R.drawable.brand_swiggy, R.drawable.brand_tangedco,
            R.drawable.brand_tata_1mg, R.drawable.brand_tata_capital, R.drawable.brand_tata_play,
            R.drawable.brand_tata_power, R.drawable.brand_tatacliq, R.drawable.brand_tgnpdcl,
            R.drawable.brand_tgspdcl, R.drawable.brand_torrent_power, R.drawable.brand_uber,
            R.drawable.brand_uco_bank, R.drawable.brand_unacademy, R.drawable.brand_union_bank,
            R.drawable.brand_uppcl, R.drawable.brand_vi, R.drawable.brand_water_board,
            R.drawable.brand_yes_bank, R.drawable.brand_youtube, R.drawable.brand_zee5,
            R.drawable.brand_zepto, R.drawable.brand_zomato
        )
        allBrandDrawables.forEach { resId ->
            assertNotNull("Drawable $resId failed to inflate", androidx.core.content.ContextCompat.getDrawable(app, resId))
        }

        // 2. Render Merchant247HubScreen with legacy records loaded from SharedPrefs & scroll all categories
        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9876543210",
                    userName = "Test User",
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_hub_list").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_pay_bills_see_more_btn"))
        composeTestRule.onNodeWithTag("m247_pay_bills_see_more_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bill_donations"))
        composeTestRule.onNodeWithTag("m247_bill_donations").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasText("TGNPDCL Electricity"))
        composeTestRule.onNodeWithText("TGNPDCL Electricity").assertIsDisplayed()

        savedPrefs.edit().clear().commit()
        txPrefs.edit().clear().commit()
        gmailPrefs.edit().clear().commit()
    }

    @Test
    fun sentinelDateFiltering_autoFetchAllAndSortByDueDate_andHiddenBanners() {
        // 1. Sentinel/placeholder dates like 1900-01-01 must be stripped; valid dates stay intact
        listOf(
            "1900-01-01",
            "01-01-1900",
            "01/01/1900",
            "1900-01-01T00:00:00Z",
            "1970-01-01",
            "0001-01-01",
            "0000-00-00",
            "N/A",
            "null",
            "--",
            ""
        ).forEach { bad ->
            assertEquals("Expected '$bad' to be sanitized empty", "", Merchant247Validators.sanitizeBillDate(bad))
            assertNull("Expected '$bad' epoch to be null", Merchant247Validators.parseBillDueDateEpochMs(bad))
        }
        assertEquals("2026-12-28", Merchant247Validators.sanitizeBillDate("2026-12-28"))
        assertEquals("28 Dec 2026", Merchant247Validators.sanitizeBillDate("28 Dec 2026"))
        assertEquals("28/12/2026", Merchant247Validators.sanitizeBillDate("28/12/2026"))

        // 2. Auto-fetch processes ALL 5 eligible billers (> old cap of 4), strips 1900-01-01, and sorts by due date ascending
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "sort_tok")
        val mockClient = buildMockClient { req, body ->
            when {
                req.url.encodedPath.endsWith("/bbps/bill/fetch") -> {
                    when {
                        body.contains("WATER_1") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_W1","billerId":"BWSSB_W","billerResponse":{"customerName":"Gajawad Srinivas","billAmount":"100","dueDate":"1900-01-01"}}}"""
                        body.contains("ELEC_2") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_E2","billerId":"TGNPDCL","billerResponse":{"customerName":"User","billAmount":"1200","dueDate":"2026-12-30"}}}"""
                        body.contains("CARD_3") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_C3","billerId":"HDFC_CC","billerResponse":{"customerName":"User","billAmount":"4500","dueDate":"2026-12-26"}}}"""
                        body.contains("GAS_4") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_G4","billerId":"IGL_GAS","billerResponse":{"customerName":"User","billAmount":"850","dueDate":"2026-12-28"}}}"""
                        body.contains("BROAD_5") -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_B5","billerId":"ACT_BB","billerResponse":{"customerName":"User","billAmount":"999","dueDate":"2026-12-24"}}}"""
                        else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":{"request_id":"REQ_X","billerResponse":{"billAmount":"0"}}}"""
                    }
                }
                req.url.encodedPath.endsWith("/wallet/balance") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"available_balance":5000}}"""
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val savedStore = InMemoryMerchant247SavedBillerStore().apply {
            listOf(
                SavedBillerRecord("s_ft", "IDFC FASTag", "FASTag", "FASTAG_1", SavedBillerBrand.FASTAG, billerId = "IDFC_FT", billerName = "IDFC FIRST Bank FASTag", paramName = "Vehicle Number", customerMobile = "9876543210", verifiedFromApi = true),
                SavedBillerRecord("s1", "BWSSB Water", "Water", "WATER_1", SavedBillerBrand.WATER, billerId = "BWSSB_W", billerName = "BWSSB Water", paramName = "RR Number", customerMobile = "9876543210", verifiedFromApi = true),
                SavedBillerRecord("s2", "TGNPDCL", "Electricity", "ELEC_2", SavedBillerBrand.ELECTRICITY, billerId = "TGNPDCL", billerName = "TGNPDCL", paramName = "USN", customerMobile = "9876543210", verifiedFromApi = true),
                SavedBillerRecord("s3", "HDFC Card", "Credit Card", "CARD_3", SavedBillerBrand.CREDIT_CARD, billerId = "HDFC_CC", billerName = "HDFC Bank Credit Card", paramName = "Card", customerMobile = "9876543210", verifiedFromApi = true),
                SavedBillerRecord("s4", "IGL Gas", "Gas", "GAS_4", SavedBillerBrand.GAS, billerId = "IGL_GAS", billerName = "IGL Gas", paramName = "BP", customerMobile = "9876543210", verifiedFromApi = true),
                SavedBillerRecord("s5", "ACT Fiber", "Broadband", "BROAD_5", SavedBillerBrand.BROADBAND, billerId = "ACT_BB", billerName = "ACT Fibernet", paramName = "Account", customerMobile = "9876543210", verifiedFromApi = true)
            ).forEach(::upsert)
        }
        val repo = Merchant247Repository(cfg, InMemoryMerchant247TransactionStore(), apiProvider = { Merchant247ApiService.create(it, mockClient) })
        val vm = Merchant247ViewModel(app, repo, savedStore)
        vm.prefetchSavedBillsIfEligible(force = true)

        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.prefetchedBills.size < 5 && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        val ordered = vm.uiState.value.prefetchedBills
        assertEquals(5, ordered.size)
        // Prepaid FASTag is excluded; earliest due dates first; sentinel 1900-01-01 bill placed last with empty dueDate
        assertFalse(ordered.any { it.billerRecordId == "s_ft" })
        assertEquals(listOf("s5", "s3", "s4", "s2", "s1"), ordered.map { it.billerRecordId })
        assertEquals("", ordered.last().dueDate)

        // 3. Hub UI hides Gmail 1-Tap card, hides 1-Click Bills card, and omits due-date badge for invalid 1900-01-01 dates
        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9876543210",
                    userName = "Gajawad Srinivas",
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Connect Gmail in 1 Tap")).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("1-Click Bills & Recharges")).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Due 1900-01-01")).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Bill Due Now")).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_prefetched_s5"))
        composeTestRule.onNodeWithText("Due 2026-12-24").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_prefetched_s1"))
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Due 1900-01-01")).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Bill Due Now")).fetchSemanticsNodes().size)
    }

    @Test
    fun iciciPrudentialInsurance_renewalFirstAndOneTapSwitchFlow_worksEndToEndWithRealData() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "icici_ins_tok"
        )
        var capturedFetchBody = ""
        var capturedPayBody = ""
        val client = buildMockClient { req, body ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/wallet/balance") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"available_balance":50000}}"""
                path.endsWith("/bbps/categories") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"id":5,"slug":"insurance","name":"Insurance"}]}"""
                path.endsWith("/bbps/billers") -> 200 to """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "OK",
                      "data": [
                        {"biller_id":"ICIC00000NATF1","biller_name":"ICICI Prudential Life Insurance First Premium","category_name":"Insurance","biller_coverage":"IND"},
                        {"biller_id":"ICIC00000NATR1","biller_name":"ICICI Prudential Life Insurance Renewal","category_name":"Insurance","biller_coverage":"IND"},
                        {"biller_id":"HDFC00000NATF1","biller_name":"HDFC Life Insurance First Premium","category_name":"Insurance","biller_coverage":"IND"},
                        {"biller_id":"HDFC00000NATR1","biller_name":"HDFC Life Insurance Renewal","category_name":"Insurance","biller_coverage":"IND"}
                      ]
                    }
                """.trimIndent()
                path.endsWith("/bbps/billers/info") && req.url.queryParameter("biller_id") == "ICIC00000NATF1" -> 200 to """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "OK",
                      "data": {
                        "billerId": "ICIC00000NATF1",
                        "billerName": "ICICI Prudential Life Insurance First Premium",
                        "billerFetchRequiremet": "MANDATORY",
                        "billerPaymentExactness": "Exact",
                        "billerAdhoc": false,
                        "billerInputParams": {
                          "paramInfo": [
                            {"paramName":"Application Number","dataType":"ALPHANUMERIC","isOptional":false,"minLength":10,"maxLength":15},
                            {"paramName":"Date of Birth","dataType":"ALPHANUMERIC","isOptional":false,"minLength":10,"maxLength":10}
                          ]
                        }
                      }
                    }
                """.trimIndent()
                path.endsWith("/bbps/billers/info") && req.url.queryParameter("biller_id") == "ICIC00000NATR1" -> 200 to """
                    {
                      "status_code": 200,
                      "status": true,
                      "message": "OK",
                      "data": {
                        "billerId": "ICIC00000NATR1",
                        "billerName": "ICICI Prudential Life Insurance Renewal",
                        "billerFetchRequiremet": "MANDATORY",
                        "billerPaymentExactness": "Exact",
                        "billerAdhoc": false,
                        "billerInputParams": {
                          "paramInfo": [
                            {"paramName":"Policy Number","dataType":"ALPHANUMERIC","isOptional":false,"minLength":8,"maxLength":16,"regEx":"^[A-Z0-9]{8,16}$"},
                            {"paramName":"DOB (DD-MMM-YYYY)","dataType":"ALPHANUMERIC","isOptional":false,"minLength":11,"maxLength":11}
                          ]
                        }
                      }
                    }
                """.trimIndent()
                path.endsWith("/bbps/bill/fetch") -> {
                    capturedFetchBody = body
                    200 to """
                        {
                          "status_code": 200,
                          "status": true,
                          "message": "Bill fetched",
                          "data": {
                            "request_id": "REQ_ICICI_POL_1",
                            "billerId": "ICIC00000NATR1",
                            "billerResponse": {
                              "customerName": "SRINIVAS GAJAWAD",
                              "billAmount": "12450.00",
                              "dueDate": "2027-01-15",
                              "billNumber": "POL-F4500739",
                              "billDate": "2026-12-20",
                              "billPeriod": "Annual"
                            },
                            "additionalInfo": {
                              "info": [{"infoName": "Policy Status", "infoValue": "In Force"}]
                            }
                          }
                        }
                    """.trimIndent()
                }
                path.endsWith("/bbps/bill/pay") -> {
                    capturedPayBody = body
                    200 to """
                        {
                          "status_code": 200,
                          "status": true,
                          "message": "Payment successful",
                          "data": {"id":"TX_ICICI_1","transaction_status":"success"}
                        }
                    """.trimIndent()
                }
                else -> 200 to """{"status_code":200,"status":true,"message":"OK","data":[]}"""
            }
        }
        val repo = Merchant247Repository(
            cfg,
            InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.syncUserContextAndHistory("9493833887", "Srinivas Gajawad", emptyList())
        vm.openBbpsCategory("Insurance")

        val t1 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillers.size < 4 && System.currentTimeMillis() < t1) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }

        val state by lazy { vm.uiState.value }
        assertEquals(4, state.bbpsBillers.size)

        composeTestRule.setContent {
            FinMoneyTheme {
                val ui by vm.uiState.collectAsState()
                com.example.ui.screens.merchant247.BbpsBillPayScreen(
                    uiState = ui,
                    onBack = {},
                    onSelectCategory = { vm.selectBbpsCategory(it) },
                    onSearchBillers = { vm.loadBbpsBillers(search = it) },
                    onSelectBiller = { vm.selectBbpsBiller(it) },
                    onFetchBill = { mobile, params -> vm.fetchBbpsBill(mobile, params) },
                    onPayBill = { mobile, amount, pan, params, reqId ->
                        vm.payBbpsBill(mobile, amount, pan, params, reqId)
                    },
                    onDismissAlert = { vm.clearAlerts() },
                    onChangeBiller = { vm.clearSelectedBbpsBiller() },
                    onSwitchToBiller = { target, mobile, currentParams ->
                        vm.switchToBbpsBillerPreservingInputs(target, mobile, currentParams)
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Popular Billers Grid visibly shows Renewal & 1st Premium variant badges (not truncated identically)
        composeTestRule.onNodeWithTag("m247_biller_ICIC00000NATR1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_biller_ICIC00000NATF1").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Renewal")).fetchSemanticsNodes().size >= 2)
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("1st Premium")).fetchSemanticsNodes().size >= 2)

        // Even if user taps First Premium and enters Policy Number F4500739 + DOB 18/08/1992...
        composeTestRule.onNodeWithTag("m247_biller_ICIC00000NATF1").performClick()
        val t2 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillerInfo?.billerId != "ICIC00000NATF1" && System.currentTimeMillis() < t2) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_bbps_param_0").performTextInput("F4500739")
        composeTestRule.onNodeWithTag("m247_bbps_param_1").performTextInput("18/08/1992")
        composeTestRule.onNodeWithTag("m247_bbps_switch_to_renewal_btn").assertIsDisplayed().performClick()

        val t3 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsBillerInfo?.billerId != "ICIC00000NATR1" && System.currentTimeMillis() < t3) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        // Switching to Renewal automatically carries over F4500739 and converts 18/08/1992 -> 18-Aug-1992!
        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_fetch_btn"))
        composeTestRule.onNodeWithTag("m247_bbps_fetch_btn").performClick()
        val t4 = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.bbpsFetchResult == null && System.currentTimeMillis() < t4) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        composeTestRule.waitForIdle()

        assertNull("Unexpected error: ${vm.uiState.value.errorMessage}", vm.uiState.value.errorMessage)
        assertNotNull("Expected bbpsFetchResult; isLoading=${vm.uiState.value.isLoading}", vm.uiState.value.bbpsFetchResult)
        val fetchJson = JsonParser.parseString(capturedFetchBody).asJsonObject
        val fetchParams = fetchJson.getAsJsonObject("params")
        assertEquals("ICIC00000NATR1", fetchJson.get("biller_id").asString)
        assertEquals("9493833887", fetchJson.get("mobile_number").asString)
        assertEquals("F4500739", fetchParams.get("Policy Number").asString)
        assertEquals("18-Aug-1992", fetchParams.get("DOB (DD-MMM-YYYY)").asString)
        assertEquals(12450.0, vm.uiState.value.bbpsFetchResult?.billAmount ?: 0.0, 0.01)

        // Complete insurance payment
        composeTestRule.onNodeWithTag("m247_bbps_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("m247_bbps_pay_btn"))
        composeTestRule.onNodeWithTag("m247_bbps_pay_btn").performClick()
        val t5 = System.currentTimeMillis() + 3000L
        while (capturedPayBody.isBlank() && System.currentTimeMillis() < t5) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        val payJson = JsonParser.parseString(capturedPayBody).asJsonObject
        assertEquals("12450.00", payJson.get("amount").asString)
        assertEquals("REQ_ICICI_POL_1", payJson.get("request_id").asString)
        assertEquals("F4500739", payJson.getAsJsonObject("params").get("Policy Number").asString)
        assertEquals("18-Aug-1992", payJson.getAsJsonObject("params").get("DOB (DD-MMM-YYYY)").asString)
        assertTrue(payJson.has("biller_response"))
        assertTrue(payJson.has("additional_info"))
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastBbpsPaymentResult?.status)
    }
}
