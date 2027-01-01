package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.UserProfile
import com.example.ui.components.FinOtpCodeInput
import com.example.ui.theme.FinMoneyTheme
import com.example.util.extractOtpCodeFromSms
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OtpAutoFillAndBoxesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun extractOtpCodeFromSms_handlesFirebaseAndIndianBankTemplates() {
        assertEquals(
            "482910",
            extractOtpCodeFromSms("<#> 482910 is your verification code for FinMoney.\nFA+9qCX9VSu")
        )
        assertEquals(
            "739204",
            extractOtpCodeFromSms("Your OTP for FinMoney login is 739204. Do not share with anyone.")
        )
        assertEquals(
            "192837",
            extractOtpCodeFromSms("FinMoney: Use code 192837 to sign in.")
        )
        assertNull(
            extractOtpCodeFromSms("Debited Rs. 123456.00 from A/C XX4321 at Amazon")
        )
        assertNull(extractOtpCodeFromSms(null))
        assertNull(extractOtpCodeFromSms("   "))
    }

    @Test
    fun finOtpCodeInput_rendersOnlySixBoxesWithoutDuplicateFieldAndAutoSubmits() {
        var submittedOtp: String? = null
        var completeCount = 0

        composeRule.setContent {
            FinMoneyTheme {
                var otp by remember { mutableStateOf("") }
                FinOtpCodeInput(
                    otpValue = otp,
                    onOtpChange = { otp = it },
                    onComplete = { code ->
                        completeCount++
                        submittedOtp = code
                    },
                    autoFocus = false,
                    testTag = "auth_otp_input"
                )
            }
        }

        for (i in 0 until 6) {
            composeRule.onNodeWithTag("auth_otp_input_box_$i").assertIsDisplayed()
        }
        composeRule.onNodeWithText("000000").assertDoesNotExist()

        composeRule.onNodeWithTag("auth_otp_input").performTextInput("48a2910")
        composeRule.waitForIdle()

        assertEquals("482910", submittedOtp)
        assertEquals(1, completeCount)
        composeRule.onNodeWithText("4").assertIsDisplayed()
        composeRule.onNodeWithText("8").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithText("9").assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()
        composeRule.onNodeWithText("0").assertIsDisplayed()
    }

    @Test
    fun switchActiveUserProfile_atomicallyDeactivatesPreviousAndActivatesNewProfile() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.finMoneyDao()
            dao.insertOrUpdateUserProfile(
                UserProfile(
                    userId = "old_uid",
                    name = "Signed Out",
                    isCurrentActive = true
                )
            )
            dao.switchActiveUserProfile(
                UserProfile(
                    userId = "otp_uid_123",
                    name = "FinMoney Member",
                    phoneNumber = "9876543210",
                    isOtpVerified = true,
                    isCurrentActive = true
                )
            )
            val active = dao.getUserProfileDirect()
            val old = dao.getUserById("old_uid")
            assertEquals("otp_uid_123", active?.userId)
            assertTrue(active?.isOtpVerified == true)
            assertFalse(old?.isCurrentActive == true)
        } finally {
            db.close()
        }
    }
}
