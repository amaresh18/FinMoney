package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.merchant247.CibilFetchRequest
import com.example.merchant247.InMemoryMerchant247TransactionStore
import com.example.merchant247.Merchant247ApiService
import com.example.merchant247.Merchant247Config
import com.example.merchant247.Merchant247Repository
import com.example.merchant247.Merchant247Result
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.Merchant247ViewModel
import com.example.ui.screens.merchant247.CibilReportScreen
import com.example.ui.screens.merchant247.Merchant247HubScreen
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
}
