package com.example.util

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.service.FinMoneyAuthService
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status

/**
 * Extracts a 6-digit (or specified length) OTP code cleanly from SMS content
 * delivered by Google Play Services SMS User Consent / Retriever or Firebase Auth.
 */
fun extractOtpCodeFromSms(message: String?, otpLength: Int = 6): String? {
    if (message.isNullOrBlank()) return null
    val cleaned = message.trim()

    // 1. High-precision OTP/code context matches first
    val contextualPatterns = listOf(
        Regex("""(?:otp|code|pin|password|verification)[^\d]{0,20}(\d{$otpLength})\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(\d{$otpLength})\s+(?:is\s+(?:your|the)\s+(?:otp|verification|security|login|one[- ]?time))""", RegexOption.IGNORE_CASE)
    )
    for (regex in contextualPatterns) {
        val hit = regex.find(cleaned)?.groupValues?.getOrNull(1)
        if (!hit.isNullOrBlank() && hit.length == otpLength) {
            return hit
        }
    }

    // 2. Fallback standalone N-digit token (ignoring decimal amounts like 100000.00)
    val fallback = Regex("""(?<!\.)\b(\d{$otpLength})\b(?!\.\d)""").find(cleaned)?.groupValues?.getOrNull(1)
    return fallback?.takeIf { it.length == otpLength }
}

/**
 * Composable side-effect that automatically reads & fills incoming OTP codes when active:
 * 1. Collects Firebase [FinMoneyAuthService.AutoVerificationEvent] (instant verification / smsCode).
 * 2. Starts Google Play Services SMS User Consent API (`SmsRetriever.getClient(...).startSmsUserConsent(null)`),
 *    requiring zero `READ_SMS` permission and presenting Android's native one-tap autofill sheet
 *    for any incoming OTP SMS.
 */
@Composable
fun SmsOtpAutoFillEffect(
    active: Boolean,
    onOtpDetected: (String) -> Unit,
    onInstantVerified: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val latestOnOtp by rememberUpdatedState(onOtpDetected)
    val latestOnVerified by rememberUpdatedState(onInstantVerified)

    // 1. Firebase Auth auto-retrieval events
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        FinMoneyAuthService.autoVerificationEvents.collect { event ->
            when (event) {
                is FinMoneyAuthService.AutoVerificationEvent.CodeReceived -> {
                    val digits = event.smsCode.filter { it.isDigit() }.take(6)
                    if (digits.length == 6) {
                        latestOnOtp(digits)
                    }
                }
                is FinMoneyAuthService.AutoVerificationEvent.Verified -> {
                    latestOnVerified?.invoke()
                }
            }
        }
    }

    // 2. Play Services SMS User Consent API launcher
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val smsMessage = result.data?.getStringExtra(SmsRetriever.EXTRA_SMS_MESSAGE)
            val code = extractOtpCodeFromSms(smsMessage, otpLength = 6)
            if (!code.isNullOrBlank()) {
                latestOnOtp(code)
            }
        }
    }

    DisposableEffect(active, context) {
        if (!active) {
            return@DisposableEffect onDispose {}
        }

        var registered = false
        var launchedConsent = false
        var deliveredCode = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != SmsRetriever.SMS_RETRIEVED_ACTION) return
                val extras = intent.extras ?: return
                val status = IntentCompat.getParcelableExtra(
                    intent,
                    SmsRetriever.EXTRA_STATUS,
                    Status::class.java
                ) ?: return

                when (status.statusCode) {
                    CommonStatusCodes.SUCCESS -> {
                        // Case A: Consent intent (SMS User Consent API)
                        val consentIntent = IntentCompat.getParcelableExtra(
                            intent,
                            SmsRetriever.EXTRA_CONSENT_INTENT,
                            Intent::class.java
                        )
                        if (consentIntent != null) {
                            if (launchedConsent || deliveredCode) return
                            val hostActivity = context as? Activity
                            if (hostActivity != null && (hostActivity.isFinishing || hostActivity.isDestroyed)) return
                            launchedConsent = true
                            try {
                                consentLauncher.launch(consentIntent)
                            } catch (e: Exception) {
                                launchedConsent = false
                                Log.w("SmsOtpAutoFill", "Could not launch SMS consent sheet: ${e.message}")
                            }
                            return
                        }
                        // Case B: Direct message (SMS Retriever API fallback)
                        if (deliveredCode) return
                        val message = extras.getString(SmsRetriever.EXTRA_SMS_MESSAGE)
                        val code = extractOtpCodeFromSms(message, otpLength = 6)
                        if (!code.isNullOrBlank()) {
                            deliveredCode = true
                            latestOnOtp(code)
                        }
                    }
                    CommonStatusCodes.TIMEOUT -> {
                        Log.d("SmsOtpAutoFill", "SMS consent listener timed out; user can enter OTP manually.")
                    }
                }
            }
        }

        try {
            val filter = IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION)
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                SmsRetriever.SEND_PERMISSION,
                null,
                ContextCompat.RECEIVER_EXPORTED
            )
            registered = true

            SmsRetriever.getClient(context)
                .startSmsUserConsent(null)
                .addOnSuccessListener {
                    Log.d("SmsOtpAutoFill", "SMS User Consent listener active.")
                }
                .addOnFailureListener { e ->
                    Log.w("SmsOtpAutoFill", "SMS User Consent unavailable on device: ${e.message}")
                }
        } catch (e: Exception) {
            Log.w("SmsOtpAutoFill", "Failed to register SMS auto-read listener: ${e.message}")
        }

        onDispose {
            if (registered) {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: Exception) {}
            }
        }
    }
}
