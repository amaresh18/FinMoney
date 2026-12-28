package com.example

import android.app.Activity
import android.app.Application
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.gmail.CardNetwork
import com.example.gmail.GmailApiService
import com.example.gmail.GmailBillStatementParser
import com.example.gmail.GmailBillType
import com.example.gmail.GmailStatementRepository
import com.example.gmail.GmailSyncOutcome
import com.example.gmail.GmailSyncViewModel
import com.example.gmail.InMemoryGmailStatementStore
import com.example.gmail.RawGmailMessage
import com.example.merchant247.InMemoryMerchant247SavedBillerStore
import com.example.merchant247.InMemoryMerchant247TransactionStore
import com.example.merchant247.Merchant247Config
import com.example.merchant247.Merchant247Repository
import com.example.merchant247.Merchant247ServiceType
import com.example.merchant247.Merchant247ViewModel
import com.example.service.BankNotificationListenerService
import com.example.service.BankSyncManager
import com.example.ui.components.NotificationAccessRequestDialog
import com.example.ui.screens.merchant247.GmailOneTapConsentBannerCard
import com.example.ui.screens.merchant247.Merchant247HubScreen
import com.example.ui.theme.FinMoneyTheme
import com.example.util.NotificationAccessIntentBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GmailAndNotificationAccessTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildMockClient(handler: (Request) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    private fun b64Url(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    // --- Enhancement 1: Direct 1-Tap Notification Access Deep-Linking ---

    @Test
    fun notificationAccessIntent_deepLinksDirectlyOnApi30PlusAndFallsBackGracefullyOnOlderOrOemDevices() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val expectedComponent = NotificationAccessIntentBuilder.listenerComponentName(app).flattenToString()
        assertTrue(expectedComponent.contains(BankNotificationListenerService::class.java.simpleName))

        // Positive 1: Android 11+ (API 30+) when detail screen resolves -> direct 1-tap toggle deep-link!
        val api34Direct = NotificationAccessIntentBuilder.buildDirectNotificationListenerIntent(
            context = app,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            canResolve = { true }
        )
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, api34Direct.action)
        assertEquals(
            expectedComponent,
            api34Direct.getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME)
        )

        // Positive 2: OEM device where detail screen doesn't resolve -> highlighted settings list fallback
        val oemFallback = NotificationAccessIntentBuilder.buildDirectNotificationListenerIntent(
            context = app,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            canResolve = { false }
        )
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, oemFallback.action)
        assertEquals(expectedComponent, oemFallback.getStringExtra(NotificationAccessIntentBuilder.EXTRA_FRAGMENT_ARG_KEY))
        val argsBundle = oemFallback.getBundleExtra(NotificationAccessIntentBuilder.EXTRA_SHOW_FRAGMENT_ARGUMENTS)
        assertNotNull(argsBundle)
        assertEquals(expectedComponent, argsBundle?.getString(NotificationAccessIntentBuilder.EXTRA_FRAGMENT_ARG_KEY))

        // Positive 3: Pre-Android 11 (API 29) -> highlighted settings list intent
        val api29Intent = NotificationAccessIntentBuilder.buildDirectNotificationListenerIntent(
            context = app,
            sdkInt = Build.VERSION_CODES.Q,
            canResolve = { true }
        )
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, api29Intent.action)
        assertEquals(expectedComponent, api29Intent.getStringExtra(NotificationAccessIntentBuilder.EXTRA_FRAGMENT_ARG_KEY))

        // Positive 4: Restricted settings unlock intent targets App Info for this package
        val appInfoIntent = NotificationAccessIntentBuilder.buildAppDetailsIntent(app)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appInfoIntent.action)
        assertEquals("package:${app.packageName}", appInfoIntent.data.toString())

        // Positive 5: BankSyncManager helper delegates cleanly with and without context
        val syncIntent = BankSyncManager.createNotificationSettingsIntent(app)
        assertTrue(
            syncIntent.action == Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS ||
                syncIntent.action == Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
        )
    }

    @Test
    fun notificationAccessDialog_displaysOneTapAllowAndHelpGuide() {
        composeTestRule.setContent {
            FinMoneyTheme {
                NotificationAccessRequestDialog(
                    onDismiss = {},
                    onGrantClicked = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notification_access_request_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("enable_notification_access_btn").assertIsDisplayed()
        composeTestRule.onNodeWithText("Allow in 1 Tap").assertIsDisplayed()
    }

    // --- Enhancement 2: CRED-Style Gmail Statement Parser (Positive & Negative) ---

    @Test
    fun gmailParser_extractsIndianCreditCardsUtilitiesReconcilesPaymentsAndFiltersSpamOtpSwipes() {
        val t1 = 1_765_000_000_000L
        val t2 = t1 + 86_400_000L // 1 day later

        val messages = listOf(
            // Positive 1: HDFC Regalia Gold Credit Card Statement (HTML email)
            RawGmailMessage(
                messageId = "msg_hdfc_1",
                from = "Emailstatements.cards@hdfcbank.net",
                subject = "Your HDFC Bank Regalia Gold Credit Card Statement - Dec 2026",
                bodyText = """
                    <html><body>
                    <p>Dear Customer, your HDFC Bank Regalia Gold VISA Credit Card ending 1407 statement is ready.</p>
                    <table>
                      <tr><td>Statement Date:</td><td>02 Dec 2026</td></tr>
                      <tr><td>Payment Due Date:</td><td>22 Dec 2026</td></tr>
                      <tr><td>Total Amount Due:</td><td>Rs. 42,850.50</td></tr>
                      <tr><td>Minimum Amount Due:</td><td>Rs. 2,145.00</td></tr>
                      <tr><td>Total Credit Limit:</td><td>Rs. 4,50,000.00</td></tr>
                    </table>
                    </body></html>
                """.trimIndent(),
                internalDateMs = t1
            ),
            // Positive 2: ICICI Amazon Pay Credit Card Statement
            RawGmailMessage(
                messageId = "msg_icici_1",
                from = "credit_cards@icicibank.com",
                subject = "ICICI Bank Amazon Pay Credit Card e-Statement XX6725",
                bodyText = "Your Mastercard Credit Card ending with 6725 statement generated on 01 Dec 2026. Total Amount Due: INR 8,920.00. Minimum Amount Due: INR 450.00. Payment Due Date: 19 Dec 2026.",
                internalDateMs = t1
            ),
            // Positive 3: Newer Payment Confirmation for ICICI XX6725 -> MUST mark ICICI as PAID!
            RawGmailMessage(
                messageId = "msg_icici_paid",
                from = "credit_cards@icicibank.com",
                subject = "Thank you for your payment towards ICICI Bank Credit Card XX6725",
                bodyText = "We have received a payment of Rs. 8,920.00 credited to your card ending 6725.",
                internalDateMs = t2
            ),
            // Positive 4: SBI Card Statement with ₹0.00 due -> auto-marked Paid (not in upcoming due)
            RawGmailMessage(
                messageId = "msg_sbi_zero",
                from = "statements@sbicard.com",
                subject = "SBI Card SimplyCLICK Monthly Statement",
                bodyText = "Your SBI Card ending 3319 Statement Summary. Total Amount Due: Rs. 0.00. Payment Due Date: 25 Dec 2026.",
                internalDateMs = t1
            ),
            // Positive 5: TGSPDCL Electricity Utility e-Bill
            RawGmailMessage(
                messageId = "msg_elec_1",
                from = "billing@tgspdcl.in",
                subject = "Your TGSPDCL Electricity Bill is generated",
                bodyText = "Dear Consumer, USN: 16757640. Current Bill Amount: ₹3,966.00. Due Date: 18 Dec 2026.",
                internalDateMs = t1
            ),
            // Negative 1: OTP Email -> MUST BE IGNORED
            RawGmailMessage(
                messageId = "msg_otp",
                from = "alerts@hdfcbank.net",
                subject = "One Time Password for HDFC Credit Card ending 1407",
                bodyText = "Your OTP is 482910 for Rs. 5,000 transaction. Do not share OTP.",
                internalDateMs = t2
            ),
            // Negative 2: Single Transaction Swipe Alert -> MUST BE IGNORED
            RawGmailMessage(
                messageId = "msg_swipe",
                from = "alerts@hdfcbank.net",
                subject = "Transaction Alert on HDFC Credit Card XX1407",
                bodyText = "Rs. 649 has been spent on your HDFC Bank Credit Card ending 1407 at Swiggy.",
                internalDateMs = t2
            ),
            // Negative 3: Promotional Credit Card Offer -> MUST BE IGNORED
            RawGmailMessage(
                messageId = "msg_promo",
                from = "offers@axisbank.com",
                subject = "Pre-approved Axis Magnus Credit Card offer just for you!",
                bodyText = "Apply now and get up to Rs. 10,000 cashback! Limited period offer.",
                internalDateMs = t2
            )
        )

        val bills = GmailBillStatementParser.reconcileMessages(messages)
        assertEquals(4, bills.size)

        // 1. HDFC unpaid credit card
        val hdfc = bills.first { it.id == "gmail_cc_hdfc_1407" }
        assertEquals(GmailBillType.CREDIT_CARD, hdfc.billType)
        assertEquals("HDFC Bank", hdfc.issuerName)
        assertEquals("Regalia Gold", hdfc.cardVariant)
        assertEquals("1407", hdfc.cardLast4)
        assertEquals(CardNetwork.VISA, hdfc.cardNetwork)
        assertEquals(42850.50, hdfc.totalAmountDue, 0.01)
        assertEquals(2145.0, hdfc.minimumAmountDue ?: 0.0, 0.01)
        assertEquals(450000.0, hdfc.creditLimit ?: 0.0, 0.01)
        assertEquals("22 Dec 2026", hdfc.dueDateText)
        assertTrue(hdfc.hasUnpaidDue)

        // 2. ICICI reconciled as PAID via newer payment confirmation email
        val icici = bills.first { it.id == "gmail_cc_icici_6725" }
        assertTrue(icici.isPaid)
        assertFalse(icici.hasUnpaidDue)
        assertEquals(CardNetwork.MASTERCARD, icici.cardNetwork)

        // 3. SBI Card ₹0 statement -> paid
        val sbi = bills.first { it.id == "gmail_cc_sbi_3319" }
        assertTrue(sbi.isPaid)
        assertFalse(sbi.hasUnpaidDue)

        // 4. TGSPDCL utility e-bill -> unpaid due
        val elec = bills.first { it.billType == GmailBillType.UTILITY_BILL }
        assertEquals("TGSPDCL Electricity", elec.issuerName)
        assertEquals("16757640", elec.maskedAccount)
        assertEquals(3966.0, elec.totalAmountDue, 0.01)
        assertTrue(elec.hasUnpaidDue)

        // Ensure NO Axis promo / OTP / swipe sneaked in
        assertFalse(bills.any { it.issuerName.contains("Axis", ignoreCase = true) })
    }

    @Test
    fun gmailRepository_handlesAuthErrorsEmptyInboxAndLiveSync() = runBlocking {
        // Negative 1: Blank access token -> NeedsReauth without hitting network
        var calls = 0
        val errClient = buildMockClient { req ->
            calls++
            when {
                req.header("Authorization") == "Bearer expired_tok" -> 401 to """{"error":{"code":401}}"""
                req.header("Authorization") == "Bearer forbidden_tok" -> 403 to """{"error":{"code":403}}"""
                req.url.encodedPath.endsWith("/profile") -> 200 to """{"emailAddress":"empty@gmail.com"}"""
                else -> 200 to """{}"""
            }
        }
        val store = InMemoryGmailStatementStore()
        val repo = GmailStatementRepository(store, GmailApiService.create(okHttpClient = errClient))

        val blankRes = repo.syncStatementsFromGmail("   ")
        assertTrue(blankRes is GmailSyncOutcome.NeedsReauth)
        assertEquals(0, calls)

        // Negative 2: HTTP 401 -> NeedsReauth
        val unauthRes = repo.syncStatementsFromGmail("expired_tok")
        assertTrue(unauthRes is GmailSyncOutcome.NeedsReauth)

        // Negative 3: HTTP 403 -> Error
        val forbiddenRes = repo.syncStatementsFromGmail("forbidden_tok")
        assertTrue(forbiddenRes is GmailSyncOutcome.Error)

        // Positive: Valid token with empty inbox -> connected with 0 bills
        val emptyRes = repo.syncStatementsFromGmail("valid_empty_tok") as GmailSyncOutcome.Success
        assertEquals("empty@gmail.com", emptyRes.emailAddress)
        assertTrue(emptyRes.bills.isEmpty())
        assertTrue(store.state.value.isConnected)
    }

    @Test
    fun credGmailFlow_connectsSyncsCardsShowsUpcomingDuePaysMarksPaidAndDisconnects() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val hdfcBody = b64Url(
            "HDFC Bank Regalia Gold VISA Credit Card ending 1407. Statement Date: 02 Dec 2026. " +
                "Payment Due Date: 22 Dec 2026. Total Amount Due: Rs. 42,850.50. Minimum Amount Due: Rs. 2,145.00."
        )
        val iciciBody = b64Url(
            "ICICI Bank Amazon Pay Mastercard Credit Card ending 6725. Total Amount Due: Rs. 0.00. Payment Due Date: 19 Dec 2026."
        )
        val otpBody = b64Url("Your One Time Password OTP is 918273 for HDFC Credit Card.")

        val mockGmailClient = buildMockClient { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/users/me/profile") ->
                    200 to """{"emailAddress":"g.amaresh18@gmail.com"}"""
                path.endsWith("/users/me/messages") ->
                    200 to """{"messages":[{"id":"m1"},{"id":"m2"},{"id":"m3"}]}"""
                path.endsWith("/users/me/messages/m1") ->
                    200 to """{
                        "id":"m1","internalDate":"1765000000000",
                        "payload":{
                          "mimeType":"text/plain",
                          "headers":[
                            {"name":"From","value":"Emailstatements.cards@hdfcbank.net"},
                            {"name":"Subject","value":"HDFC Bank Regalia Gold Credit Card Statement"}
                          ],
                          "body":{"data":"$hdfcBody"}
                        }
                    }"""
                path.endsWith("/users/me/messages/m2") ->
                    200 to """{
                        "id":"m2","internalDate":"1765000000000",
                        "payload":{
                          "mimeType":"text/plain",
                          "headers":[
                            {"name":"From","value":"credit_cards@icicibank.com"},
                            {"name":"Subject","value":"ICICI Bank Amazon Pay Credit Card Statement"}
                          ],
                          "body":{"data":"$iciciBody"}
                        }
                    }"""
                path.endsWith("/users/me/messages/m3") ->
                    200 to """{
                        "id":"m3","internalDate":"1765000000000",
                        "payload":{
                          "mimeType":"text/plain",
                          "headers":[
                            {"name":"From","value":"alerts@hdfcbank.net"},
                            {"name":"Subject","value":"OTP for transaction"}
                          ],
                          "body":{"data":"$otpBody"}
                        }
                    }"""
                else -> 404 to "{}"
            }
        }

        val gmailStore = InMemoryGmailStatementStore()
        val gmailRepo = GmailStatementRepository(gmailStore, GmailApiService.create(okHttpClient = mockGmailClient))
        val gmailVm = GmailSyncViewModel(app, gmailRepo)

        val m247Repo = Merchant247Repository(
            config = Merchant247Config(baseUrl = "https://your-merchant247-proxy.example.com/api/v1/external/"),
            transactionStore = InMemoryMerchant247TransactionStore()
        )
        val m247Vm = Merchant247ViewModel(app, m247Repo, InMemoryMerchant247SavedBillerStore())

        // Negative: Cancelled Google OAuth consent stays disconnected with clean status message
        gmailVm.handleAuthorizationResult(app, Activity.RESULT_CANCELED, null)
        assertFalse(gmailVm.uiState.value.isConnected)
        assertNotNull(gmailVm.uiState.value.statusMessage)
        gmailVm.clearAlerts()

        composeTestRule.setContent {
            FinMoneyTheme {
                Merchant247HubScreen(
                    userMobile = "9876543210",
                    userName = "Amaresh",
                    viewModel = m247Vm,
                    gmailViewModel = gmailVm
                )
            }
        }
        composeTestRule.waitForIdle()

        // Before Gmail sync: 1-tap connect card is NOT cluttering Bills Hub; Upcoming Payments & Credit Cards stay hidden
        composeTestRule.onNodeWithTag("gmail_connect_one_tap_btn").assertDoesNotExist()
        composeTestRule.onNodeWithTag("cred_credit_cards_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()

        // Positive: Sync via real Gmail REST API response
        gmailVm.syncWithAccessToken("live_in_memory_oauth_token")
        val deadline = System.currentTimeMillis() + 3000L
        while (gmailVm.uiState.value.bills.isEmpty() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        assertTrue(gmailVm.uiState.value.isConnected)
        assertEquals("g.amaresh18@gmail.com", gmailVm.uiState.value.connectedEmail)
        assertEquals(2, gmailVm.uiState.value.creditCards.size)
        assertEquals(1, gmailVm.uiState.value.upcomingDueBills.size)

        // Upcoming Payment (unpaid HDFC only!) and CRED Credit Card Carousel render!
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(hasTestTag("m247_gmail_due_gmail_cc_hdfc_1407"))
        composeTestRule.onNodeWithTag("m247_gmail_due_gmail_cc_hdfc_1407").assertIsDisplayed()
        // Paid ICICI card MUST NOT appear in Upcoming Payments
        composeTestRule.onNodeWithTag("m247_gmail_due_gmail_cc_icici_6725").assertDoesNotExist()

        // CRED metallic card carousel displays the card & opens statement breakdown modal on click
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(hasTestTag("cred_credit_cards_section"))
        composeTestRule.onNodeWithTag("cred_card_gmail_cc_hdfc_1407").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Pay Total Due from modal -> launches Bharat Connect BBPS Credit Card prefilled!
        composeTestRule.onNodeWithTag("cred_dialog_pay_total_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals(Merchant247ServiceType.BBPS, m247Vm.uiState.value.activeService)
        assertEquals("Credit Card", m247Vm.uiState.value.pendingBbpsCategoryHint)
        assertEquals("1407", m247Vm.uiState.value.prefillConsumerNumber)
        assertEquals("42850.50", m247Vm.uiState.value.prefillAmountText)

        // Return to hub, mark HDFC bill as paid -> Upcoming Payments hides while Credit Cards stays visible!
        m247Vm.closeService()
        composeTestRule.waitForIdle()
        gmailVm.markBillPaid("gmail_cc_hdfc_1407")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("m247_upcoming_payments_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(hasTestTag("cred_credit_cards_section"))
        composeTestRule.onNodeWithTag("cred_credit_cards_section").assertIsDisplayed()

        // Disconnect Gmail from carousel header -> wipes all synced statements
        composeTestRule.onNodeWithTag("m247_hub_list")
            .performScrollToNode(hasTestTag("cred_cards_disconnect_btn"))
        composeTestRule.onNodeWithTag("cred_cards_disconnect_btn").performClick()
        composeTestRule.waitForIdle()

        assertFalse(gmailVm.uiState.value.isConnected)
        assertTrue(gmailVm.uiState.value.bills.isEmpty())
        assertNull(gmailVm.uiState.value.errorMessage)
        composeTestRule.onNodeWithTag("cred_credit_cards_section").assertDoesNotExist()
    }

    @Test
    fun gmailOneTapBannerCard_rendersConsentConnectedAndDisconnectStates() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val hdfcBody = Base64.encodeToString(
            "HDFC Bank Regalia Gold Credit Card XX1407 Statement: Total Amount Due Rs. 42,850.50. Min Due Rs. 2,145.00. Payment Due Date 10-01-2027.".toByteArray(),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val mockGmailClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val json = when {
                    url.endsWith("/gmail/v1/users/me/profile") -> """{"emailAddress":"user@example.com"}"""
                    url.contains("/gmail/v1/users/me/messages?") -> """{"messages":[{"id":"msg_1"}]}"""
                    url.endsWith("/gmail/v1/users/me/messages/msg_1?format=full") -> """
                        {
                          "id": "msg_1",
                          "internalDate": "${System.currentTimeMillis()}",
                          "snippet": "HDFC Credit Card Statement XX1407",
                          "payload": {
                            "headers": [
                              {"name": "From", "value": "HDFC Bank <alerts@hdfcbank.net>"},
                              {"name": "Subject", "value": "HDFC Bank Regalia Gold Credit Card Statement XX1407"}
                            ],
                            "body": { "data": "$hdfcBody" }
                          }
                        }
                    """.trimIndent()
                    else -> """{}"""
                }
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val gmailVm = GmailSyncViewModel(
            app,
            GmailStatementRepository(InMemoryGmailStatementStore(), GmailApiService.create(okHttpClient = mockGmailClient))
        )

        ShadowLooper.idleMainLooper()
        composeTestRule.setContent {
            val state by gmailVm.uiState.collectAsState()
            FinMoneyTheme {
                GmailOneTapConsentBannerCard(
                    gmailState = state,
                    onConnectOneTap = {},
                    onSyncNow = {},
                    onDisconnect = { gmailVm.disconnectGmail() },
                    onDismissAlert = { gmailVm.clearAlerts() }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gmail_connect_one_tap_btn").assertIsDisplayed()

        gmailVm.syncWithAccessToken("live_banner_token")
        val deadline = System.currentTimeMillis() + 3000L
        while (!gmailVm.uiState.value.isConnected && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gmail_connected_status_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gmail_disconnect_btn").performClick()
        composeTestRule.waitForIdle()

        assertFalse(gmailVm.uiState.value.isConnected)
        composeTestRule.onNodeWithTag("gmail_connect_one_tap_btn").assertIsDisplayed()
    }
}
