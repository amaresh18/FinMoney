package com.example

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.merchant247.BbpsBiller
import com.example.merchant247.CheckoutPaymentMethod
import com.example.merchant247.ConvenienceFeeCatalog
import com.example.merchant247.InMemoryMerchant247SavedBillerStore
import com.example.merchant247.InMemoryMerchant247TransactionStore
import com.example.merchant247.Merchant247ApiService
import com.example.merchant247.Merchant247Config
import com.example.merchant247.Merchant247Repository
import com.example.merchant247.Merchant247Result
import com.example.merchant247.Merchant247TxStatus
import com.example.merchant247.Merchant247ViewModel
import com.example.merchant247.MobileOperator
import com.example.merchant247.PendingProviderPayment
import com.example.merchant247.UpiCallbackResult
import com.example.merchant247.UpiCheckoutStage
import com.example.merchant247.UpiPaymentOrder
import com.example.merchant247.UpiWalletCheckoutSession
import com.example.ui.screens.merchant247.UpiWalletCheckoutSheetContent
import com.example.ui.theme.FinMoneyTheme
import com.razorpay.Checkout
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class UpiWalletIntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val jsonMediaType = "application/json".toMediaType()

    private fun waitUntil(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
    }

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

    @Test
    fun repository_detectsInsufficientWalletBalanceErrorsAccurately() {
        val repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "t"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        assertTrue(repo.isInsufficientWalletBalanceError("Wallet balance is zero.", 400))
        assertTrue(repo.isInsufficientWalletBalanceError("Insufficient balance in your partner wallet", 422))
        assertTrue(repo.isInsufficientWalletBalanceError("Low wallet balance; please recharge wallet", 400))
        assertFalse(repo.isInsufficientWalletBalanceError("Invalid 10-digit mobile number", 422))
    }

    @Test
    fun repository_failsClosedWhenRazorpayIsUnconfiguredOrReturns503() = runBlocking {
        // 1. Direct mode without proxy returns config-missing error
        val unconfiguredRepo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://live.merchant247.in/api/v1/external/"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val directErr = unconfiguredRepo.initiateWalletUpiTopUp(299.0, "mobile_recharge", "Test")
        assertTrue(directErr is Merchant247Result.Error)
        assertTrue((directErr as Merchant247Result.Error).isConfigMissing)

        // 2. Backend proxy returning 503 fails closed without falling back to personal UPI or Cashfree
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/upi/initiate") ->
                    503 to """{"status_code":503,"status":false,"message":"Razorpay is not configured on this server."}"""
                else -> 404 to "{}"
            }
        }
        val proxyRepo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok"),
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val proxyErr = proxyRepo.initiateWalletUpiTopUp(299.0, "mobile_recharge", "Test")
        assertTrue(proxyErr is Merchant247Result.Error)
        proxyErr as Merchant247Result.Error
        assertTrue(proxyErr.isConfigMissing)
        assertEquals(503, proxyErr.httpCode)
        assertTrue(proxyErr.message.contains("Razorpay", ignoreCase = true))

        // 3. Non-Razorpay response payload is rejected
        val missingRzpClient = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/upi/initiate") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"txn_ref":"FMUPI_X","gateway_provider":"razorpay","amount":299.0}}"""
                else -> 404 to "{}"
            }
        }
        val missingRzpRepo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://proxy.finmoney.in/api/v1/external/", proxyToken = "tok"),
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, missingRzpClient) }
        )
        val missingRes = missingRzpRepo.initiateWalletUpiTopUp(299.0, "mobile_recharge", "Test")
        assertTrue(missingRes is Merchant247Result.Error)
    }

    @Test
    fun viewModel_zeroWalletPreFlightOpensRazorpaySheetAndAutoCompletesRechargeOnSuccess() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_123"
        )

        var currentWalletBalance = 0.0
        var rechargeCalls = 0
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") -> {
                    val amtStr = String.format(java.util.Locale.US, "%.2f", currentWalletBalance)
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"$amtStr","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"$amtStr"}}"""
                }
                req.url.encodedPath.endsWith("/mobile-recharge/operators") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":[{"operator_id":1,"operator_name":"Jio"}]}"""
                req.url.encodedPath.endsWith("/wallet/upi/confirm") -> {
                    currentWalletBalance = 399.0
                    200 to """{"status_code":200,"status":true,"message":"Wallet funded","data":{"txn_ref":"order_Rzp1","gateway_provider":"razorpay","payment_verified":true,"wallet_funded":true,"utr":"RRN12345","available_balance":399.0,"wallet":{"balance":"399.00","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"399.00"}}}"""
                }
                req.url.encodedPath.endsWith("/mobile-recharge/payment") -> {
                    rechargeCalls++
                    200 to """{"status_code":200,"status":true,"message":"Recharge complete","data":{"transaction_id":"TX_RECH_RZP_1","partner_reference":"MREC_RZP_1","transaction_status":"success","operator_ref":"OP7788"}}"""
                }
                else -> 404 to "{}"
            }
        }

        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.selectOperator(MobileOperator(1, "Jio"))
        vm.submitMobileRecharge("9876543210", "299", "AP")
        waitUntil { vm.uiState.value.upiCheckoutSession != null }

        assertEquals(0, rechargeCalls)
        assertEquals(UpiCheckoutStage.SELECTING_APP, vm.uiState.value.upiCheckoutSession?.stage)
        assertEquals(299.0, vm.uiState.value.upiCheckoutSession?.shortfallAmount ?: 0.0, 0.01)

        val order = UpiPaymentOrder(
            txnRef = "order_Rzp1",
            payeeName = "FinMoney Pay",
            amount = 399.0,
            note = "Wallet Load • Jio Prepaid",
            createdOnServer = true,
            gatewayProvider = "razorpay",
            razorpayOrderId = "order_Rzp1",
            razorpayKeyId = "rzp_test_123",
            amountPaise = 39900L
        )
        vm.handleRazorpayCheckoutSuccess(
            order = order,
            razorpayPaymentId = "pay_Rzp1",
            razorpayOrderId = "order_Rzp1",
            razorpaySignature = "sig_valid"
        )
        waitUntil { rechargeCalls > 0 && vm.uiState.value.lastRechargeResult != null }

        assertEquals(1, rechargeCalls)
        assertNull(vm.uiState.value.upiCheckoutSession)
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastRechargeResult?.status)
    }

    @Test
    fun viewModel_zeroWalletOnBbpsAwaitsSettlementAndRetriesWithoutFakingPayment() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_123"
        )

        var bbpsPayAttempts = 0
        var walletAmt = 0.0
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") -> {
                    val str = String.format(java.util.Locale.US, "%.2f", walletAmt)
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"$str","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"$str"}}"""
                }
                req.url.encodedPath.endsWith("/bbps/bill/pay") -> {
                    bbpsPayAttempts++
                    if (walletAmt < 500.0) {
                        400 to """{"status_code":400,"status":false,"message":"Wallet balance is zero. Please top up wallet.","data":null}"""
                    } else {
                        200 to """{"status_code":200,"status":true,"message":"Bill Paid","data":{"transaction":{"id":"BBPS_TX_90","status":"success"}}}"""
                    }
                }
                req.url.encodedPath.endsWith("/wallet/upi/confirm") ->
                    200 to """{"status_code":200,"status":true,"message":"Awaiting settlement","data":{"txn_ref":"order_RzpBbps","gateway_provider":"razorpay","payment_verified":true,"wallet_funded":false,"available_balance":0.0}}"""
                else -> 404 to "{}"
            }
        }

        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())

        vm.selectBbpsBiller(BbpsBiller(billerId = "BESCOM01", billerName = "BESCOM", categoryName = "Electricity"))
        waitUntil { vm.uiState.value.selectedBbpsBiller?.billerId == "BESCOM01" }
        vm.payBbpsBill(
            mobileNumber = "9876543210",
            amountText = "500",
            customerPan = null,
            params = mapOf("Consumer Number" to "12345678"),
            manualRequestId = "REQ_BBPS_1"
        )
        waitUntil { vm.uiState.value.upiCheckoutSession != null }

        val order = UpiPaymentOrder(
            txnRef = "order_RzpBbps",
            amount = 500.0,
            note = "BESCOM",
            createdOnServer = true,
            gatewayProvider = "razorpay",
            razorpayOrderId = "order_RzpBbps",
            razorpayKeyId = "rzp_test_123",
            amountPaise = 50000L
        )
        vm.handleRazorpayCheckoutSuccess(order, "pay_RzpBbps", "order_RzpBbps", "sig_valid")
        waitUntil(timeoutMs = 7000L) {
            vm.uiState.value.upiCheckoutSession?.stage == UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT
        }

        assertEquals(0, bbpsPayAttempts)
        assertEquals(UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT, vm.uiState.value.upiCheckoutSession?.stage)
        assertNull(vm.uiState.value.lastBbpsPaymentResult)

        walletAmt = 500.0
        vm.retryPendingProviderPayment()
        waitUntil { bbpsPayAttempts > 0 && vm.uiState.value.lastBbpsPaymentResult != null }

        assertEquals(1, bbpsPayAttempts)
        assertNull(vm.uiState.value.upiCheckoutSession)
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastBbpsPaymentResult?.status)
    }

    @Test
    fun viewModel_razorpayOrderRecoversWhenCheckoutCanceledButServerConfirmsPaid() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_123"
        )

        var walletAmt = 0.0
        var rechargeCalls = 0
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") -> {
                    val str = String.format(java.util.Locale.US, "%.2f", walletAmt)
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"$str","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"$str"}}"""
                }
                req.url.encodedPath.endsWith("/wallet/upi/status/order_RzpRec1") ||
                    req.url.encodedPath.endsWith("/wallet/upi/confirm") -> {
                    walletAmt = 299.0
                    200 to """{"status_code":200,"status":true,"message":"PAID","data":{"gateway_provider":"razorpay","order_id":"order_RzpRec1","txn_ref":"order_RzpRec1","order_status":"PAID","utr":"RRN778899","payment_verified":true,"gateway_paid":true,"wallet_funded":true,"available_balance":299.0,"wallet":{"balance":"299.00","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"299.00"}}}"""
                }
                req.url.encodedPath.endsWith("/mobile-recharge/payment") -> {
                    rechargeCalls++
                    200 to """{"status_code":200,"status":true,"message":"Recharge complete","data":{"transaction_id":"TX_RZP_REC","partner_reference":"MREC_RZP_REC","transaction_status":"success"}}"""
                }
                else -> 404 to "{}"
            }
        }

        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.selectOperator(MobileOperator(1, "Jio"))
        vm.submitMobileRecharge("9876543210", "299", "AP")
        waitUntil { vm.uiState.value.upiCheckoutSession != null }

        val order = UpiPaymentOrder(
            txnRef = "order_RzpRec1",
            amount = 299.0,
            note = "Jio Prepaid",
            createdOnServer = true,
            gatewayProvider = "razorpay",
            razorpayOrderId = "order_RzpRec1",
            razorpayKeyId = "rzp_test_123",
            amountPaise = 29900L
        )
        vm.handleRazorpayCheckoutError(order, Checkout.PAYMENT_CANCELED, "Checkout dismissed")
        waitUntil(timeoutMs = 7000L) { rechargeCalls > 0 && vm.uiState.value.lastRechargeResult != null }

        assertEquals(1, rechargeCalls)
        assertNull(vm.uiState.value.upiCheckoutSession)
        assertEquals(Merchant247TxStatus.SUCCESS, vm.uiState.value.lastRechargeResult?.status)
    }

    @Test
    fun viewModel_razorpayUnpaidOrderDoesNotExecuteRecharge() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_123"
        )

        var rechargeCalls = 0
        val client = buildMockClient { req, _ ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"0.00","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"0.00"}}"""
                req.url.encodedPath.endsWith("/wallet/upi/confirm") ->
                    200 to """{"status_code":200,"status":true,"message":"Still created","data":{"gateway_provider":"razorpay","order_id":"order_RzpUnpaid","txn_ref":"order_RzpUnpaid","order_status":"created","payment_verified":false,"gateway_paid":false,"wallet_funded":false,"available_balance":0.0}}"""
                req.url.encodedPath.endsWith("/mobile-recharge/payment") -> {
                    rechargeCalls++
                    200 to """{"status_code":200,"status":true,"message":"Recharge complete","data":{"transaction_id":"TX_BAD"}}"""
                }
                else -> 404 to "{}"
            }
        }

        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())
        vm.selectOperator(MobileOperator(1, "Jio"))
        vm.submitMobileRecharge("9876543210", "299", "AP")
        waitUntil { vm.uiState.value.upiCheckoutSession != null }

        val order = UpiPaymentOrder(
            txnRef = "order_RzpUnpaid",
            amount = 299.0,
            note = "Jio Prepaid",
            createdOnServer = true,
            gatewayProvider = "razorpay",
            razorpayOrderId = "order_RzpUnpaid",
            razorpayKeyId = "rzp_test_123",
            amountPaise = 29900L
        )
        vm.handleRazorpayCheckoutSuccess(order, "pay_unpaid", "order_RzpUnpaid", "sig_pending")
        waitUntil(timeoutMs = 7000L) {
            vm.uiState.value.upiCheckoutSession?.stage == UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT
        }

        assertEquals(0, rechargeCalls)
        assertNull(vm.uiState.value.lastRechargeResult)
        assertEquals(UpiCheckoutStage.AWAITING_WALLET_SETTLEMENT, vm.uiState.value.upiCheckoutSession?.stage)
    }

    @Test
    fun upiCheckoutSheet_displaysRazorpayStandardCheckoutAndTriggersCallback() {
        var payClicked = false
        val session = UpiWalletCheckoutSession(
            pendingPayment = PendingProviderPayment.MobileRecharge(
                operatorId = 1,
                operatorName = "Jio",
                operatorLogoUrl = "",
                number = "9876543210",
                amount = 299.0,
                regionCode = "AP"
            ),
            currentWalletBalance = 0.0,
            shortfallAmount = 299.0,
            selectedTopUpAmount = 299.0
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                Surface {
                    UpiWalletCheckoutSheetContent(
                        session = session,
                        isBusyStage = false,
                        onSelectTopUpAmount = {},
                        onPayWithRazorpay = { payClicked = true },
                        onRetryVerification = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_razorpay_checkout_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("UPI • Cards • NetBanking • Wallets").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("SECURED BY RAZORPAY").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("UPI IS FREE").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Pay ₹299 FREE via UPI").assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_upi_pay_cta_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertTrue(payClicked)
    }

    @Test
    fun convenienceFeeCatalog_calculatesExactFeesAndBlocksCreditCardOnCreditCardBill() {
        val upi = ConvenienceFeeCatalog.calculate(1000.0, CheckoutPaymentMethod.UPI)
        assertTrue(upi.isFree)
        assertEquals(0.0, upi.totalFee, 0.001)
        assertEquals(1000.0, upi.totalPayable, 0.001)

        val debit = ConvenienceFeeCatalog.calculate(1000.0, CheckoutPaymentMethod.DEBIT_CARD)
        assertFalse(debit.isFree)
        assertEquals(9.0, debit.baseFee, 0.001)
        assertEquals(1.62, debit.gstAmount, 0.001)
        assertEquals(10.62, debit.totalFee, 0.001)
        assertEquals(1010.62, debit.totalPayable, 0.001)

        val credit = ConvenienceFeeCatalog.calculate(1000.0, CheckoutPaymentMethod.CREDIT_CARD)
        assertFalse(credit.isFree)
        assertEquals(20.0, credit.baseFee, 0.001)
        assertEquals(3.60, credit.gstAmount, 0.001)
        assertEquals(23.60, credit.totalFee, 0.001)
        assertEquals(1023.60, credit.totalPayable, 0.001)

        val netBanking = ConvenienceFeeCatalog.calculate(1000.0, CheckoutPaymentMethod.NETBANKING)
        assertEquals(15.0, netBanking.baseFee, 0.001)
        assertEquals(2.70, netBanking.gstAmount, 0.001)
        assertEquals(17.70, netBanking.totalFee, 0.001)
        assertEquals(1017.70, netBanking.totalPayable, 0.001)

        val ccBillPending = PendingProviderPayment.BbpsBill(
            billerAdhoc = true,
            billerId = "HDFC001",
            billerName = "HDFC Bank Credit Card",
            categoryHintName = "Credit Card",
            billerLogoUrl = "",
            mobileNumber = "9876543210",
            requestId = "REQ_CC_1",
            amount = 5000.0,
            customerPan = null,
            params = emptyMap()
        )
        assertTrue(ConvenienceFeeCatalog.isMethodBlockedForPayment(CheckoutPaymentMethod.CREDIT_CARD, ccBillPending))
        assertFalse(ConvenienceFeeCatalog.isMethodBlockedForPayment(CheckoutPaymentMethod.UPI, ccBillPending))
        assertFalse(ConvenienceFeeCatalog.isMethodBlockedForPayment(CheckoutPaymentMethod.DEBIT_CARD, ccBillPending))

        val insurancePending = PendingProviderPayment.BbpsBill(
            billerAdhoc = false,
            billerId = "ICICIPRU",
            billerName = "ICICI Prudential Life",
            categoryHintName = "Insurance",
            billerLogoUrl = "",
            mobileNumber = "9876543210",
            requestId = "REQ_INS_1",
            amount = 5000.0,
            customerPan = null,
            params = emptyMap()
        )
        assertFalse(ConvenienceFeeCatalog.isMethodBlockedForPayment(CheckoutPaymentMethod.CREDIT_CARD, insurancePending))
    }

    @Test
    fun viewModel_selectCheckoutPaymentMethod_sendsFeeMetadataAndPreservesWalletCreditAmount() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = Merchant247Config(
            baseUrl = "https://proxy.finmoney.in/api/v1/external/",
            proxyToken = "proxy_tok_123"
        )
        var capturedInitiateBody = ""
        val client = buildMockClient { req, bodyText ->
            when {
                req.url.encodedPath.endsWith("/wallet/balance") ->
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"balance":"0.00","reserved_balance":"0.00","lien_amount":"0.00","available_balance":"0.00"}}"""
                req.url.encodedPath.endsWith("/wallet/upi/initiate") -> {
                    capturedInitiateBody = bodyText
                    200 to """{"status_code":200,"status":true,"message":"OK","data":{"txn_ref":"FMFEE1","razorpay_order_id":"order_Fee1","razorpay_key_id":"rzp_test_fee","amount_paise":102360,"amount":1000.0,"payment_method":"CREDIT_CARD","convenience_fee":20.0,"fee_gst":3.6,"total_fee":23.6,"total_payable_amount":1023.6,"gateway_provider":"razorpay"}}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = Merchant247Repository(
            config = cfg,
            transactionStore = InMemoryMerchant247TransactionStore(),
            apiProvider = { Merchant247ApiService.create(it, client) }
        )
        val vm = Merchant247ViewModel(app, repo, InMemoryMerchant247SavedBillerStore())

        vm.openWalletAddMoneySheet(suggestedAmount = 1000.0)
        waitUntil { vm.uiState.value.upiCheckoutSession != null }
        assertEquals(CheckoutPaymentMethod.UPI, vm.uiState.value.upiCheckoutSession?.selectedPaymentMethod)
        assertEquals(0.0, vm.uiState.value.upiCheckoutSession?.feeBreakdown?.totalFee ?: -1.0, 0.001)

        vm.selectCheckoutPaymentMethod(CheckoutPaymentMethod.CREDIT_CARD)
        val updatedSession = vm.uiState.value.upiCheckoutSession
        assertNotNull(updatedSession)
        assertEquals(CheckoutPaymentMethod.CREDIT_CARD, updatedSession?.selectedPaymentMethod)
        assertEquals(23.60, updatedSession?.feeBreakdown?.totalFee ?: 0.0, 0.001)
        assertEquals(1023.60, updatedSession?.feeBreakdown?.totalPayable ?: 0.0, 0.001)

        vm.launchUpiWalletPayment()
        waitUntil { vm.uiState.value.upiCheckoutSession?.activeOrder != null }

        assertTrue(capturedInitiateBody.contains("\"payment_method\":\"CREDIT_CARD\""))
        assertTrue(capturedInitiateBody.contains("\"amount\":1000"))
        assertTrue(capturedInitiateBody.contains("\"total_fee\":23.6"))
        assertTrue(capturedInitiateBody.contains("\"payable_amount\":1023.6"))
        val order = vm.uiState.value.upiCheckoutSession?.activeOrder
        assertNotNull(order)
        assertEquals(1000.0, order!!.amount, 0.001)
        assertEquals(1023.6, order.effectivePayableRupees, 0.001)
        assertEquals(CheckoutPaymentMethod.CREDIT_CARD, order.paymentMethod)
    }

    @Test
    fun upiCheckoutSheet_highlightsFreeUpiAndUpdatesTotalPayableWhenCardSelected() {
        val initialSession = UpiWalletCheckoutSession(
            pendingPayment = PendingProviderPayment.BbpsBill(
                billerAdhoc = false,
                billerId = "ICICIINS",
                billerName = "ICICI Prudential Life",
                categoryHintName = "Insurance",
                billerLogoUrl = "",
                mobileNumber = "9876543210",
                requestId = "REQ_INS_UI",
                amount = 1000.0,
                customerPan = null,
                params = emptyMap()
            ),
            currentWalletBalance = 0.0,
            shortfallAmount = 1000.0,
            selectedTopUpAmount = 1000.0
        )

        composeTestRule.setContent {
            FinMoneyTheme {
                Surface {
                    var session by remember { mutableStateOf(initialSession) }
                    UpiWalletCheckoutSheetContent(
                        session = session,
                        isBusyStage = false,
                        onSelectTopUpAmount = { amt -> session = session.copy(selectedTopUpAmount = amt) },
                        onSelectPaymentMethod = { method -> session = session.copy(selectedPaymentMethod = method) },
                        onPayWithRazorpay = {},
                        onRetryVerification = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("FREE • ₹0").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pay ₹1000 FREE via UPI").assertIsDisplayed()

        composeTestRule.onNodeWithTag("m247_pay_method_CREDIT_CARD").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_upi_convenience_fee_row").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("m247_upi_total_payable_text").performScrollTo().assertTextEquals("₹1023.60")
        composeTestRule.onNodeWithText("Fee ₹20 + 18% GST ₹3.60").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Pay ₹1023.60 via Credit Card").assertIsDisplayed()
    }
}
