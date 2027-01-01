package com.example.service

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.util.FirebaseProjectDiagnostics
import com.google.firebase.FirebaseApp
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Firebase-backed phone OTP, email verification, and Google account linking.
 */
object FinMoneyAuthService {

    private const val TAG = "FinMoneyAuthService"

    private val auth: FirebaseAuth
        get() = Firebase.auth

    @Volatile
    var lastForceResendingToken: PhoneAuthProvider.ForceResendingToken? = null

    sealed interface AutoVerificationEvent {
        data class Verified(val user: FirebaseUser) : AutoVerificationEvent
        data class CodeReceived(val smsCode: String) : AutoVerificationEvent
    }

    val autoVerificationEvents = MutableSharedFlow<AutoVerificationEvent>(
        extraBufferCapacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    data class PhoneOtpDispatchResult(
        val verificationId: String?,
        val instantSignIn: Boolean
    )

    suspend fun sendPhoneOtp(
        activity: Activity,
        phone10Digits: String,
        forceResend: Boolean = false
    ): Result<PhoneOtpDispatchResult> {
        val digits = phone10Digits.filter { it.isDigit() }.takeLast(10)
        if (digits.length != 10) {
            return Result.failure(IllegalArgumentException("Enter a valid 10-digit mobile number."))
        }
        val e164 = "+91$digits"

        if (activity.isFinishing || activity.isDestroyed) {
            return Result.failure(IllegalStateException("Screen closed before OTP could start. Please try again."))
        }

        if (FirebaseApp.getApps(activity.applicationContext).isEmpty()) {
            return Result.failure(
                IllegalStateException("Firebase is not configured on this build. Please reinstall from Play Store or contact support.")
            )
        }

        return withTimeoutOrNull(35_000L) {
            suspendCancellableCoroutine { cont ->
                val completed = AtomicBoolean(false)
                fun completeOnce(result: Result<PhoneOtpDispatchResult>) {
                    if (completed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(result)
                    }
                }

                val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                        val code = credential.smsCode
                        val isAlreadySignedInToPhone = runCatching {
                            val u = auth.currentUser
                            u != null && phoneDigitsFromFirebase(u) == digits
                        }.getOrDefault(false)

                        if (!code.isNullOrBlank() && !isAlreadySignedInToPhone) {
                            autoVerificationEvents.tryEmit(AutoVerificationEvent.CodeReceived(code))
                        }

                        if (!completed.get() && cont.isActive) {
                            val existing = auth.currentUser
                            val task = if (existing != null && existing.phoneNumber.isNullOrBlank()) {
                                existing.linkWithCredential(credential)
                            } else {
                                auth.signInWithCredential(credential)
                            }
                            task.addOnCompleteListener { result ->
                                if (result.isSuccessful) {
                                    completeOnce(Result.success(PhoneOtpDispatchResult(verificationId = null, instantSignIn = true)))
                                } else {
                                    completeOnce(Result.failure(result.exception ?: IllegalStateException("Phone sign-in failed")))
                                }
                            }
                        } else if (!isAlreadySignedInToPhone) {
                            // Continuation already completed (SMS arrived after onCodeSent)
                            CoroutineScope(Dispatchers.IO).launch {
                                try {
                                    val existing = auth.currentUser
                                    val user = if (existing != null && existing.phoneNumber.isNullOrBlank()) {
                                        existing.linkWithCredential(credential).await().user
                                    } else {
                                        auth.signInWithCredential(credential).await().user
                                    }
                                    if (user != null) {
                                        autoVerificationEvents.tryEmit(AutoVerificationEvent.Verified(user))
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "Background auto-verification sign-in skipped: ${e.message}")
                                }
                            }
                        }
                    }

                    override fun onVerificationFailed(e: FirebaseException) {
                        Log.e(TAG, "Phone verification failed: ${e.message}", e)
                        completeOnce(Result.failure(IllegalStateException(userMessageForPhoneAuthError(e))))
                    }

                    override fun onCodeSent(
                        verificationId: String,
                        token: PhoneAuthProvider.ForceResendingToken
                    ) {
                        lastForceResendingToken = token
                        completeOnce(Result.success(PhoneOtpDispatchResult(verificationId = verificationId, instantSignIn = false)))
                    }
                }

                val builder = PhoneAuthOptions.newBuilder(auth)
                    .setPhoneNumber(e164)
                    .setTimeout(60L, TimeUnit.SECONDS)
                    .setActivity(activity)
                    .setCallbacks(callbacks)

                if (forceResend && lastForceResendingToken != null) {
                    builder.setForceResendingToken(lastForceResendingToken!!)
                }

                try {
                    PhoneAuthProvider.verifyPhoneNumber(builder.build())
                } catch (e: Exception) {
                    Log.e(TAG, "verifyPhoneNumber failed to start: ${e.message}", e)
                    completeOnce(Result.failure(e))
                }
            }
        } ?: Result.failure(IllegalStateException("OTP request timed out. Please check your internet connection and tap Get OTP again."))
    }

    suspend fun verifyPhoneOtpCode(verificationId: String, otpCode: String, expectedPhone10: String = ""): Result<FirebaseUser> {
        val cleanExpected = expectedPhone10.filter { it.isDigit() }.takeLast(10)
        // If auto-verification already completed sign-in moments earlier, reuse the signed-in user safely.
        val existingUser = runCatching { auth.currentUser }.getOrNull()
        if (existingUser != null &&
            cleanExpected.length == 10 &&
            isPhoneLinkedOnFirebase(existingUser) &&
            phoneDigitsFromFirebase(existingUser) == cleanExpected
        ) {
            return Result.success(existingUser)
        }
        if (verificationId.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing verification session. Please resend OTP."))
        }
        val code = otpCode.filter { it.isDigit() }
        if (code.length != 6) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit OTP from SMS."))
        }
        return withTimeoutOrNull(25_000L) {
            try {
                val credential = PhoneAuthProvider.getCredential(verificationId, code)
                signInOrLinkPhoneCredential(credential, cleanExpected)
            } catch (e: Exception) {
                Log.e(TAG, "OTP confirmation failed", e)
                val recovered = runCatching { auth.currentUser }.getOrNull()
                if (recovered != null &&
                    cleanExpected.length == 10 &&
                    isPhoneLinkedOnFirebase(recovered) &&
                    phoneDigitsFromFirebase(recovered) == cleanExpected
                ) {
                    Result.success(recovered)
                } else {
                    Result.failure(e)
                }
            }
        } ?: Result.failure(IllegalStateException("OTP verification timed out. Please check your connection and retry."))
    }

    private suspend fun signInOrLinkPhoneCredential(
        credential: PhoneAuthCredential,
        expectedPhone10: String = ""
    ): Result<FirebaseUser> {
        val existing = runCatching { auth.currentUser }.getOrNull()
        return try {
            val result = if (existing != null && existing.phoneNumber.isNullOrBlank()) {
                existing.linkWithCredential(credential).await()
            } else {
                auth.signInWithCredential(credential).await()
            }
            val user = result.user ?: return Result.failure(IllegalStateException("Phone sign-in returned no user."))
            Result.success(user)
        } catch (e: Exception) {
            val recovered = runCatching { auth.currentUser }.getOrNull()
            if (recovered != null &&
                expectedPhone10.length == 10 &&
                isPhoneLinkedOnFirebase(recovered) &&
                phoneDigitsFromFirebase(recovered) == expectedPhone10
            ) {
                Result.success(recovered)
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun linkGoogleIdToken(idToken: String): Result<FirebaseUser> {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        return try {
            val existing = auth.currentUser
            val result = if (existing != null) {
                existing.linkWithCredential(credential).await()
            } else {
                auth.signInWithCredential(credential).await()
            }
            val user = result.user ?: return Result.failure(IllegalStateException("Google sign-in returned no user."))
            Result.success(user)
        } catch (e: Exception) {
            Log.e(TAG, "Google link/sign-in failed", e)
            Result.failure(e)
        }
    }

    suspend fun updateEmailAndSendVerification(email: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Sign in before adding email."))
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Enter a valid email address."))
        }
        return try {
            if (!user.email.equals(cleanEmail, ignoreCase = true)) {
                user.updateEmail(cleanEmail).await()
            }
            if (!user.isEmailVerified) {
                user.sendEmailVerification().await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Email verification dispatch failed", e)
            Result.failure(e)
        }
    }

    suspend fun reloadEmailVerified(): Result<Boolean> {
        val user = auth.currentUser ?: return Result.success(false)
        return try {
            user.reload().await()
            Result.success(auth.currentUser?.isEmailVerified == true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun currentFirebaseUser(): FirebaseUser? = auth.currentUser

    fun phoneDigitsFromFirebase(user: FirebaseUser?): String {
        val raw = user?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: user?.providerData?.firstNotNullOfOrNull { it.phoneNumber?.takeIf { p -> p.isNotBlank() } }
            ?: ""
        return raw.filter { it.isDigit() }.takeLast(10)
    }

    /** True only when Firebase Auth has a linked phone provider (SMS OTP completed). */
    fun isPhoneLinkedOnFirebase(user: FirebaseUser?): Boolean {
        if (user == null) return false
        return user.providerData.any { provider ->
            provider.providerId == PhoneAuthProvider.PROVIDER_ID
        }
    }

    fun isEmailVerifiedOnFirebase(user: FirebaseUser?): Boolean = user?.isEmailVerified == true

    fun isPhoneAuthQuotaError(error: Throwable?): Boolean {
        val root = FirebaseProjectDiagnostics.rootCause(error) ?: error
        val authEx = root as? FirebaseAuthException
        if (authEx?.errorCode == "ERROR_QUOTA_EXCEEDED") return true
        val msg = root?.message.orEmpty()
        return msg.contains("quota", ignoreCase = true) &&
            msg.contains("exceed", ignoreCase = true)
    }

    fun userMessageForPhoneAuthError(error: Throwable?, context: Context? = null): String {
        val root = FirebaseProjectDiagnostics.rootCause(error) ?: error
        if (root == null) return "Could not send OTP. Please try again."
        if (isPhoneAuthQuotaError(root)) {
            return (
                "SMS OTP quota exceeded for this Firebase project. " +
                    "To fix: Upgrade project to Blaze plan (10k free verifications/mo) or add your number under " +
                    "Firebase Console → Authentication → Sign-in method → Phone → 'Phone numbers for testing' (code: 123456)."
            )
        }
        val authEx = root as? FirebaseAuthException
        val core = when (authEx?.errorCode) {
            "ERROR_OPERATION_NOT_ALLOWED" -> (
                "Firebase Phone provider is not enabled in Firebase Console. " +
                    "Go to console.firebase.google.com → Authentication → Sign-in method → Phone → Enable and Save."
            )
            "ERROR_INVALID_PHONE_NUMBER" -> "Enter a valid 10-digit Indian mobile number."
            "ERROR_TOO_MANY_REQUESTS" -> "Too many OTP attempts from this device/number. Please wait a few minutes or verify directly."
            "ERROR_QUOTA_EXCEEDED" -> (
                "Firebase SMS quota exceeded. Add this phone number under Firebase Console → Phone → 'Phone numbers for testing' (code: 123456)."
            )
            "ERROR_APP_NOT_AUTHORIZED" -> (
                "App signing SHA fingerprint is missing in Firebase Console. " +
                    "Open 'Troubleshoot Real SMS' below to copy your SHA-1 & SHA-256 and add them to Firebase Project Settings."
            )
            "ERROR_INVALID_API_KEY" -> "Firebase API key is invalid in google-services.json."
            else -> {
                val msg = root.message.orEmpty()
                when {
                    msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                        msg.contains("sign-in provider is disabled", ignoreCase = true) -> (
                        "Firebase Phone provider is not enabled. Go to Firebase Console → Authentication → Sign-in method → Phone → Enable."
                    )
                    msg.contains("not authorized", ignoreCase = true) -> (
                        "App is not authorized for Firebase SMS. Add your SHA-1 & SHA-256 in Firebase Console Project Settings."
                    )
                    else -> root.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: msg.ifBlank { "Could not send OTP. Please try again." }
                }
            }
        }
        return core
    }
}
