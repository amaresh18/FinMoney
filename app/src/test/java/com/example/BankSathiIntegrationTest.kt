package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.banksathi.BankSathiApiService
import com.example.banksathi.BankSathiConfig
import com.example.banksathi.BankSathiLeadRequest
import com.example.banksathi.BankSathiLeadSubmissionState
import com.example.banksathi.BankSathiProductDetailUiState
import com.example.banksathi.BankSathiProductSummary
import com.example.banksathi.BankSathiRepository
import com.example.banksathi.BankSathiServiceDetailUiState
import com.example.banksathi.BankSathiServiceType
import com.example.banksathi.BankSathiViewModel
import com.example.banksathi.InMemoryBankSathiLeadStore
import com.example.data.model.UserProfile
import com.example.ui.screens.BankSathiServicesContent
import com.example.ui.theme.FinMoneyTheme
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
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
import retrofit2.Response
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BankSathiIntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun jsonResponse(body: String, code: Int = 200): Response<ResponseBody> {
        return if (code in 200..299) {
            Response.success(code, body.toResponseBody(jsonType))
        } else {
            Response.error(code, body.toResponseBody(jsonType))
        }
    }

    private fun configuredProdConfig(
        advisorCode: String = "ENC_AGENT_9988"
    ) = BankSathiConfig(
        apiKey = "live_partner_api_key_abc123",
        ivKey = "live_partner_iv_xyz789",
        baseUrl = "https://leadapi.banksathi.com/api/b2b",
        advisorCode = advisorCode,
        widgetBaseUrl = "https://app.banksathi.com"
    )

    private fun unconfiguredConfig() = BankSathiConfig(
        apiKey = "your_banksathi_api_key",
        ivKey = "your_banksathi_iv_key",
        baseUrl = "https://leadapi.banksathi.com/api/b2b/",
        advisorCode = "your_banksathi_advisor_code",
        widgetBaseUrl = "https://app.banksathi.com/"
    )

    // ==================== CONFIG & SECURITY TESTS ====================

    @Test
    fun configDetectsPlaceholdersAndBuildsSafeEncodedAdvisorWidgetUrl() {
        val placeholder = unconfiguredConfig()
        assertFalse(placeholder.isB2bApiConfigured)
        assertFalse(placeholder.isAdvisorWidgetConfigured)
        assertFalse(placeholder.isAnyIntegrationConfigured)
        assertNull(placeholder.buildAdvisorWidgetUrl(BankSathiServiceType.CREDIT_CARD))
        assertTrue(placeholder.missingSecretNames.contains("BANKSATHI_API_KEY"))
        assertTrue(placeholder.missingSecretNames.contains("BANKSATHI_IV_KEY"))

        val live = configuredProdConfig()
        assertTrue(live.isB2bApiConfigured)
        assertTrue(live.isAdvisorWidgetConfigured)
        assertEquals("https://leadapi.banksathi.com/api/b2b/", live.normalizedBaseUrl)

        val widgetUrl = live.buildAdvisorWidgetUrl(
            serviceType = BankSathiServiceType.PERSONAL_LOAN,
            customerName = "Ravi Kumar",
            customerMobile = "+91 98765 43210",
            customerEmail = "ravi@example.com"
        )
        assertNotNull(widgetUrl)
        assertTrue(widgetUrl!!.startsWith("https://app.banksathi.com/?"))
        assertTrue(widgetUrl.contains("hkg=ENC_AGENT_9988"))
        assertTrue(widgetUrl.contains("category=personal-loan"))
        assertTrue(widgetUrl.contains("name=Ravi+Kumar"))
        assertTrue(widgetUrl.contains("mobile=9876543210"))
        assertTrue(widgetUrl.contains("email=ravi%40example.com"))
    }

    @Test
    fun externalUrlValidatorBlocksUnsafeSchemes() {
        assertTrue(BankSathiConfig.isSafeExternalUrl("https://digital.huntlead.org/c?o=17041005&sub_aff_id=L1296099"))
        assertFalse(BankSathiConfig.isSafeExternalUrl("http://digital.huntlead.org/c?o=1"))
        assertFalse(BankSathiConfig.isSafeExternalUrl("javascript:alert(1)"))
        assertFalse(BankSathiConfig.isSafeExternalUrl("intent://scan/#Intent;end"))
        assertFalse(BankSathiConfig.isSafeExternalUrl("file:///etc/passwd"))
        assertFalse(BankSathiConfig.isSafeExternalUrl(""))
        assertFalse(BankSathiConfig.isSafeExternalUrl("   "))
    }

    @Test
    fun okHttpInterceptorAttachesRequiredBankSathiAuthHeaders() {
        var capturedRequest: Request? = null
        val interceptingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                capturedRequest = chain.request()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"status":true,"data":[],"message":"ok"}""".toResponseBody(jsonType))
                    .build()
            }
            .build()

        val config = configuredProdConfig()
        val service = BankSathiApiService.create(config, interceptingClient)
        runBlocking {
            service.getProductsByCategory("2")
        }

        assertNotNull(capturedRequest)
        assertEquals("live_partner_api_key_abc123", capturedRequest?.header("x-api-key"))
        assertEquals("live_partner_iv_xyz789", capturedRequest?.header("iv"))
        assertEquals("application/json", capturedRequest?.header("Accept"))
    }

    // ==================== POSITIVE REPOSITORY FLOWS ====================

    @Test
    fun fetchServiceCatalogMatchesCategoryAndParsesProducts() = runBlocking {
        val fakeApi = FakeBankSathiApiService(
            categoryJson = """
                {
                  "status": true,
                  "data": [
                    {"id": "101", "title": "Credit Cards"},
                    {"id": "202", "title": "Personal Loan"}
                  ],
                  "message": "Categories fetched"
                }
            """.trimIndent(),
            productsJson = """
                {
                  "status": true,
                  "data": [
                    {
                      "product_id": "PL_55",
                      "category_id": "202",
                      "title": "HDFC Xpress Personal Loan",
                      "bank_name": "HDFC Bank",
                      "payout": "2500",
                      "interest_rate": "10.75% p.a.",
                      "approval_time": "10 mins",
                      "highlights": ["100% digital KYC", "Flexible 12-60 month tenure"]
                    }
                  ],
                  "message": "Success"
                }
            """.trimIndent()
        )
        val repo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { fakeApi }
        )

        val state = repo.fetchServiceCatalogAndProducts(BankSathiServiceType.PERSONAL_LOAN)
        assertTrue(state is BankSathiServiceDetailUiState.Success)
        val success = state as BankSathiServiceDetailUiState.Success
        assertEquals("202", success.resolvedCategoryId)
        assertEquals("202", fakeApi.lastRequestedCategoryId)
        assertEquals(1, success.products.size)
        val prod = success.products.first()
        assertEquals("PL_55", prod.id)
        assertEquals("HDFC Xpress Personal Loan", prod.name)
        assertEquals("Earn ₹2500", prod.commissionLabel)
        assertEquals("10.75% p.a.", prod.interestRate)
        assertEquals(2, prod.highlights.size)
    }

    @Test
    fun fetchProductDetailRoutesCreditCardVsDirectEndpointCorrectly() = runBlocking {
        val fakeApi = FakeBankSathiApiService(
            ccDetailJson = """
                {
                  "status": true,
                  "data": {
                    "product_id": "CC_9",
                    "title": "Axis Ace Credit Card",
                    "bank_name": "Axis Bank",
                    "joining_fee": "₹499",
                    "annual_fee": "₹499 (waived on ₹2L spend)",
                    "features": ["5% cashback on utility bills", "4 domestic lounge visits"],
                    "eligibility": ["Age 21-65", "CIBIL 720+"],
                    "documents": ["PAN Card", "Aadhaar eKYC"]
                  },
                  "message": "OK"
                }
            """.trimIndent(),
            directDetailJson = """
                {
                  "status": true,
                  "data": {
                    "product_id": "INS_7",
                    "title": "Care Supreme Health Plan",
                    "bank_name": "Care Health",
                    "features": ["Cashless at 11,000+ hospitals"],
                    "steps": ["Select cover", "Complete medical declaration"]
                  },
                  "message": "OK"
                }
            """.trimIndent()
        )
        val repo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { fakeApi }
        )

        val ccState = repo.fetchProductDetail(
            serviceType = BankSathiServiceType.CREDIT_CARD,
            summary = BankSathiProductSummary("CC_9", "1", "Axis Ace Credit Card", "Axis Bank")
        )
        assertTrue(ccState is BankSathiProductDetailUiState.Success)
        assertTrue(fakeApi.calledCcDetails)
        val ccDetail = (ccState as BankSathiProductDetailUiState.Success).detail
        assertEquals(2, ccDetail.features.size)
        assertEquals(2, ccDetail.eligibilityCriteria.size)

        val insState = repo.fetchProductDetail(
            serviceType = BankSathiServiceType.INSURANCE,
            summary = BankSathiProductSummary("INS_7", "6", "Care Supreme Health Plan", "Care Health")
        )
        assertTrue(insState is BankSathiProductDetailUiState.Success)
        assertTrue(fakeApi.calledDirectDetails)
        assertEquals(2, (insState as BankSathiProductDetailUiState.Success).detail.stepsToApply.size)
    }

    @Test
    fun submitLeadCreatesCustomerGeneratesLeadPersistsAndRefreshesStatus() = runBlocking {
        val fakeApi = FakeBankSathiApiService(
            checkCustomerJson = """{"status":false,"data":{},"message":"Customer not found"}""",
            createCustomerJson = """{"status":true,"data":{"customer_id":"ENC_CUST_777"},"message":"Created"}""",
            createLeadJson = """
                {
                  "status": true,
                  "data": {
                    "lead_code": "L1296099",
                    "campaign_url": "https://digital.huntlead.org/c?o=17041005&sub_aff_id=L1296099"
                  },
                  "message": "Lead Created"
                }
            """.trimIndent(),
            leadStatusJson = """{"status":true,"data":{"lead_status":"APPROVED"},"message":"Lead status available"}"""
        )
        val leadStore = InMemoryBankSathiLeadStore()
        val repo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = leadStore,
            apiProvider = { fakeApi }
        )

        val result = repo.submitLead(
            BankSathiLeadRequest(
                fullName = "Anita Sharma",
                mobileNumber = "+91 9876543210",
                email = "anita@example.com",
                panNumber = "ABCDE1234F",
                pincode = "560001",
                requiredAmount = 250000L,
                productId = "PL_55",
                categoryId = "202",
                productName = "HDFC Xpress Personal Loan",
                serviceType = BankSathiServiceType.PERSONAL_LOAN
            )
        )

        assertTrue(result is BankSathiLeadSubmissionState.Success)
        val lead = (result as BankSathiLeadSubmissionState.Success).lead
        assertEquals("L1296099", lead.leadCode)
        assertEquals("******3210", lead.customerMobileMasked)
        assertEquals(1, leadStore.leads.value.size)

        val refresh = repo.refreshLeadStatus("L1296099")
        assertTrue(refresh.isSuccess)
        assertEquals("APPROVED", refresh.getOrNull())
        assertEquals("APPROVED", leadStore.leads.value.first().status)
    }

    // ==================== NEGATIVE & EDGE-CASE TESTS ====================

    @Test
    fun unconfiguredSecretsReturnSetupRequiredWithoutNetworkCalls() = runBlocking {
        val fakeApi = FakeBankSathiApiService()
        val repo = BankSathiRepository(
            config = unconfiguredConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { fakeApi }
        )

        val state = repo.fetchServiceCatalogAndProducts(BankSathiServiceType.CREDIT_CARD)
        assertTrue(state is BankSathiServiceDetailUiState.SetupRequired)
        assertEquals(0, fakeApi.totalCalls)
    }

    @Test
    fun http403AndLogicalMissingHeadersMapToAuthOrWhitelistError() = runBlocking {
        val authFailApi = FakeBankSathiApiService(
            productsHttpCode = 403,
            productsJson = """{"status":false,"message":"IP not whitelisted"}"""
        )
        val repo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { authFailApi }
        )

        val state = repo.fetchServiceCatalogAndProducts(BankSathiServiceType.BANK_ACCOUNT)
        assertTrue(state is BankSathiServiceDetailUiState.Error)
        val err = state as BankSathiServiceDetailUiState.Error
        assertTrue(err.isAuthOrWhitelistIssue)
        assertTrue(err.message.contains("IP not whitelisted"))

        val missingHeaderApi = FakeBankSathiApiService(
            productsHttpCode = 200,
            productsJson = """{"status":false,"data":[],"message":"Headers are missing, please contact banksathi support"}"""
        )
        val repo2 = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { missingHeaderApi }
        )
        val state2 = repo2.fetchServiceCatalogAndProducts(BankSathiServiceType.DEMAT_ACCOUNT)
        assertTrue(state2 is BankSathiServiceDetailUiState.Error)
        assertTrue((state2 as BankSathiServiceDetailUiState.Error).isAuthOrWhitelistIssue)
    }

    @Test
    fun malformedJsonEmptyListAndNetworkTimeoutHandledGracefully() = runBlocking {
        val malformedRepo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { FakeBankSathiApiService(productsJson = "<html>Bad Gateway</html>") }
        )
        val malformedState = malformedRepo.fetchServiceCatalogAndProducts(BankSathiServiceType.INVESTMENT)
        assertTrue(malformedState is BankSathiServiceDetailUiState.Error)

        val emptyRepo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { FakeBankSathiApiService(productsJson = """{"status":true,"data":[],"message":"No offers"}""") }
        )
        val emptyState = emptyRepo.fetchServiceCatalogAndProducts(BankSathiServiceType.BUSINESS_LOAN)
        assertTrue(emptyState is BankSathiServiceDetailUiState.Empty)

        val timeoutRepo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { FakeBankSathiApiService(throwIoOnProducts = true) }
        )
        val timeoutState = timeoutRepo.fetchServiceCatalogAndProducts(BankSathiServiceType.CREDIT_LINE)
        assertTrue(timeoutState is BankSathiServiceDetailUiState.Error)
    }

    @Test
    fun leadValidationRejectsInvalidInputsAndBlocksUnsafeCampaignUrl() = runBlocking {
        val fakeApi = FakeBankSathiApiService(
            checkCustomerJson = """{"status":true,"data":{"customer_id":"C1"},"message":"ok"}""",
            createLeadJson = """{"status":true,"data":{"lead_code":"L99","campaign_url":"http://insecure.example/c"},"message":"ok"}"""
        )
        val leadStore = InMemoryBankSathiLeadStore()
        val repo = BankSathiRepository(
            config = configuredProdConfig(),
            leadStore = leadStore,
            apiProvider = { fakeApi }
        )

        val invalidResult = repo.submitLead(
            BankSathiLeadRequest(
                fullName = "A",
                mobileNumber = "5123456789", // invalid start digit
                email = "not-an-email",
                panNumber = "BADPAN",
                pincode = "012345",
                requiredAmount = 0L, // mandatory for PERSONAL_LOAN
                productId = "P1",
                categoryId = "2",
                productName = "Loan",
                serviceType = BankSathiServiceType.PERSONAL_LOAN
            )
        )
        assertTrue(invalidResult is BankSathiLeadSubmissionState.ValidationError)
        val errors = (invalidResult as BankSathiLeadSubmissionState.ValidationError).fieldErrors
        assertTrue(errors.containsKey("fullName"))
        assertTrue(errors.containsKey("mobileNumber"))
        assertTrue(errors.containsKey("email"))
        assertTrue(errors.containsKey("panNumber"))
        assertTrue(errors.containsKey("pincode"))
        assertTrue(errors.containsKey("requiredAmount"))
        assertEquals(0, fakeApi.totalCalls)

        // Valid input for non-loan vertical (amount 0 allowed), but API returns non-HTTPS redirect URL -> blocked!
        val unsafeUrlResult = repo.submitLead(
            BankSathiLeadRequest(
                fullName = "Priya Verma",
                mobileNumber = "9876543210",
                email = "priya@example.com",
                requiredAmount = 0L,
                productId = "CC_1",
                categoryId = "1",
                productName = "Rewards Card",
                serviceType = BankSathiServiceType.CREDIT_CARD
            )
        )
        assertTrue(unsafeUrlResult is BankSathiLeadSubmissionState.Error)
        assertTrue((unsafeUrlResult as BankSathiLeadSubmissionState.Error).message.contains("HTTPS", ignoreCase = true))
        assertTrue(leadStore.leads.value.isEmpty())
    }

    // ==================== COMPOSE UI CUJ TEST ====================

    @Test
    fun hubDisplaysServicesFiltersBySearchAndOpensServiceDetail() {
        val repo = BankSathiRepository(
            config = unconfiguredConfig(),
            leadStore = InMemoryBankSathiLeadStore(),
            apiProvider = { FakeBankSathiApiService() }
        )
        val vm = BankSathiViewModel(repo)

        composeTestRule.setContent {
            FinMoneyTheme {
                BankSathiServicesContent(
                    viewModel = vm,
                    userProfile = UserProfile(name = "Rohan", phoneNumber = "9876543210", email = "rohan@example.com"),
                    onLaunchExternalUrl = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("banksathi_hub_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("banksathi_service_personal_loan").assertIsDisplayed()
        composeTestRule.onNodeWithTag("banksathi_service_credit_card").assertIsDisplayed()

        // Search filter narrows grid to Insurance
        composeTestRule.onNodeWithTag("banksathi_search_input").performTextInput("Insurance")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("banksathi_service_insurance").assertIsDisplayed()

        // Tapping Insurance navigates to its detail screen and shows honest SetupRequired state
        composeTestRule.onNodeWithTag("banksathi_service_insurance").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("banksathi_detail_root_insurance").assertIsDisplayed()
        composeTestRule.onNodeWithTag("banksathi_setup_required_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect Production BankSathi Credentials").assertIsDisplayed()
    }

    private inner class FakeBankSathiApiService(
        private val categoryJson: String = """{"status":true,"data":[],"message":"ok"}""",
        private val productsJson: String = """{"status":true,"data":[],"message":"ok"}""",
        private val productsHttpCode: Int = 200,
        private val ccDetailJson: String = """{"status":true,"data":{},"message":"ok"}""",
        private val directDetailJson: String = """{"status":true,"data":{},"message":"ok"}""",
        private val checkCustomerJson: String = """{"status":false,"data":{},"message":"not found"}""",
        private val createCustomerJson: String = """{"status":true,"data":{"customer_id":"C1"},"message":"ok"}""",
        private val createLeadJson: String = """{"status":true,"data":{"lead_code":"L1","campaign_url":"https://banksathi.com/go"},"message":"ok"}""",
        private val leadStatusJson: String = """{"status":true,"data":{"lead_status":"IN_PROCESS"},"message":"ok"}""",
        private val throwIoOnProducts: Boolean = false
    ) : BankSathiApiService {
        var totalCalls = 0
        var lastRequestedCategoryId: String? = null
        var calledCcDetails = false
        var calledDirectDetails = false

        override suspend fun getByPath(relativePath: String): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(categoryJson)
        }

        override suspend fun getProductsByCategory(categoryId: String): Response<ResponseBody> {
            totalCalls++
            lastRequestedCategoryId = categoryId
            if (throwIoOnProducts) throw IOException("Simulated timeout")
            return jsonResponse(productsJson, productsHttpCode)
        }

        override suspend fun getEligibleProducts(categoryId: String, customerId: String?): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(productsJson, productsHttpCode)
        }

        override suspend fun getCreditCardProductDetails(productId: String): Response<ResponseBody> {
            totalCalls++
            calledCcDetails = true
            return jsonResponse(ccDetailJson)
        }

        override suspend fun getDirectProductDetails(productId: String): Response<ResponseBody> {
            totalCalls++
            calledDirectDetails = true
            return jsonResponse(directDetailJson)
        }

        override suspend fun checkCustomerExists(mobileNo: String, categoryId: String, pan: String?): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(checkCustomerJson)
        }

        override suspend fun createOrUpdateCustomer(body: RequestBody): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(createCustomerJson)
        }

        override suspend fun createLead(body: RequestBody): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(createLeadJson)
        }

        override suspend fun getLeadStatus(leadCode: String): Response<ResponseBody> {
            totalCalls++
            return jsonResponse(leadStatusJson)
        }
    }
}
