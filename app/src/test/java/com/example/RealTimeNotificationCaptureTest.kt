package com.example

import com.example.service.BankNotificationListenerService
import com.example.service.NotificationTransactionGate
import com.example.service.TransactionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealTimeNotificationCaptureTest {

    @Test
    fun buildNotificationEventKey_sameThreadKeyNewMessage_generatesDistinctKey() {
        val sharedKey = "0|com.google.android.apps.messaging|101|HDFCBK|1001"
        val t0 = 1_767_225_600_000L

        val otpKey = BankNotificationListenerService.buildNotificationEventKey(
            sbnKey = sharedKey,
            title = "HDFCBK",
            body = "OTP is 123456 for your login.",
            postTimeMs = t0
        )
        val debitKey = BankNotificationListenerService.buildNotificationEventKey(
            sbnKey = sharedKey,
            title = "HDFCBK",
            body = "Rs. 450.00 debited from A/c XX0989 at Swiggy. UPI Ref 123456789012.",
            postTimeMs = t0 + 4_000L
        )
        val duplicateDebitKey = BankNotificationListenerService.buildNotificationEventKey(
            sbnKey = sharedKey,
            title = "HDFCBK",
            body = "Rs. 450.00 debited from A/c XX0989 at Swiggy. UPI Ref 123456789012.",
            postTimeMs = t0 + 5_000L
        )
        val laterSameAmountKey = BankNotificationListenerService.buildNotificationEventKey(
            sbnKey = sharedKey,
            title = "HDFCBK",
            body = "Rs. 450.00 debited from A/c XX0989 at Swiggy. UPI Ref 123456789012.",
            postTimeMs = t0 + 120_000L
        )

        assertNotEquals("Follow-up transaction sharing sbn.key must not be dropped", otpKey, debitKey)
        assertEquals("Rapid duplicate re-post in same time bucket should deduplicate", debitKey, duplicateDebitKey)
        assertNotEquals("Identical payment posted minutes later must be distinct", debitKey, laterSameAmountKey)
    }

    @Test
    fun emailApps_areMonitoredAndDetected() {
        assertTrue(BankNotificationListenerService.isEmailPackage("com.google.android.gm"))
        assertTrue(BankNotificationListenerService.isEmailPackage("com.microsoft.office.outlook"))
        assertTrue(BankNotificationListenerService.isEmailPackage("com.yahoo.mobile.client.android.mail"))
        assertTrue(BankNotificationListenerService.isEmailPackage("ch.protonmail.android"))
        assertFalse(BankNotificationListenerService.isEmailPackage("com.google.android.apps.messaging"))

        assertTrue(BankNotificationListenerService.isMonitoredFinancialPackage("com.google.android.gm"))
        assertTrue(BankNotificationListenerService.isMonitoredFinancialPackage("com.microsoft.office.outlook"))
    }

    @Test
    fun settledVerbCheck_recognizesCommonRealTimeBankAndUpiAlerts() {
        assertTrue(BankNotificationListenerService.hasStrictSettledTransactionVerb("paid ₹250 to chai point"))
        assertTrue(BankNotificationListenerService.hasStrictSettledTransactionVerb("rs 1,200 auto-debited from a/c xx1234"))
        assertTrue(BankNotificationListenerService.hasStrictSettledTransactionVerb("received ₹500 from amit"))
        assertTrue(BankNotificationListenerService.hasStrictSettledTransactionVerb("inr 3,400 spent on hdfc card xx4321"))
        assertFalse(BankNotificationListenerService.hasStrictSettledTransactionVerb("flat 50% off on your next food order"))
    }

    @Test
    fun notificationTransactionGate_allowsSettledAlertsWithCommonBankFooters() {
        val alerts = listOf(
            "HDFC Bank" to "Alert: Rs 1,250.00 spent on HDFC Bank Card XX1234 at SWIGGY on 01-Jan-27. Convert to EMI / SmartEMI. Not you? Click here.",
            "ICICI Bank" to "INR 2,500.00 debited from A/c XX0989 at Amazon. Earn 50 reward points. T&C apply.",
            "Axis Bank" to "Rs 999.00 charged to your Axis Card ending 4321 at NETFLIX. Know more."
        )
        for ((sender, body) in alerts) {
            val parsed = TransactionParser.parse(body, sender)
            val decision = NotificationTransactionGate.evaluate(sender, body, parsed, parsed.toParsedBankTransaction())
            assertEquals("Expected REQUEST_USER_APPROVAL for '$body' (reason=${decision.reason}, amount=${parsed.amount}, fin=${parsed.isFinancialNotification})", NotificationTransactionGate.Action.REQUEST_USER_APPROVAL, decision.action)
        }
    }
}
