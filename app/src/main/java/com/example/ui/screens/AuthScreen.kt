package com.example.ui.screens

import android.app.Activity
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.CloudSyncRestoreOverlay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.BuildConfig
import com.example.R
import com.example.identity.UserIdentityBindingEngine.BindPhase
import com.example.service.FinMoneyAuthService
import com.example.ui.FinMoneyViewModel
import com.example.ui.components.FinMoneyAppLogo
import com.example.ui.components.FinMoneyWordmarkRow
import com.example.ui.components.FinOtpCodeInput
import com.example.ui.theme.*
import com.example.util.SimDetectionHelper
import com.example.util.SmsOtpAutoFillEffect
import com.example.util.launchCatching
import kotlinx.coroutines.CoroutineScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class FinAuthSlide(
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val highlightStat: String
)

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AuthScreen(
    viewModel: FinMoneyViewModel,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    FinAuthTheme {
        val cloudSync by viewModel.cloudSyncUi.collectAsStateWithLifecycle()
        Box(modifier = modifier.fillMaxSize()) {
            AuthScreenContent(
                viewModel = viewModel,
                onContinue = onContinue,
                modifier = Modifier.fillMaxSize()
            )
            if (cloudSync.isRunning && cloudSync.showFullscreenOverlay) {
                CloudSyncRestoreOverlay(
                    state = cloudSync,
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(20f)
                )
            }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun AuthScreenContent(
    viewModel: FinMoneyViewModel,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val currentUser by viewModel.userProfile.collectAsState()

    // Form States persisted across activity recreation (e.g., Chrome reCAPTCHA / Messages app switch)
    var nameInput by rememberSaveable { mutableStateOf("") }
    var phoneInput by rememberSaveable { mutableStateOf("") }
    var emailInput by rememberSaveable { mutableStateOf("") }
    var profilePicUri by rememberSaveable { mutableStateOf("") }

    var otpInput by rememberSaveable { mutableStateOf("") }
    var phoneVerificationId by rememberSaveable { mutableStateOf("") }
    var isSendingOtp by remember { mutableStateOf(false) }
    var isVerifyingOtp by remember { mutableStateOf(false) }
    var isPhoneVerified by rememberSaveable { mutableStateOf(false) }
    var isEmailVerificationPending by rememberSaveable { mutableStateOf(false) }
    var isGoogleSignedIn by rememberSaveable { mutableStateOf(false) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    // Onboarding Step State:
    // 0 = Feature Highlights Carousel / Landing
    // 1 = Phone Number Entry
    // 2 = OTP Verification
    // 3 = Profile Personalization
    // 4 = Email verification (Firebase)
    var currentStep by rememberSaveable { mutableStateOf(0) }
    var termsAccepted by rememberSaveable { mutableStateOf(true) }
    var hasDispatchedContinue by rememberSaveable { mutableStateOf(false) }
    var lastAutoSubmittedOtp by remember { mutableStateOf("") }

    fun skipToTestOtpStep() {
        if (!BuildConfig.DEBUG) return
        val digits = phoneInput.filter { it.isDigit() }.takeLast(10)
        if (digits.length < 10) {
            errorText = "Enter a 10-digit number first."
            return
        }
        if (!termsAccepted) {
            errorText = "Please accept the Terms of Service and Privacy Policy to continue."
            return
        }
        errorText = null
        otpInput = ""
        phoneVerificationId = ""
        statusMessage =
            "Dev mode: use OTP 123456 only if this number is added as a Firebase test phone (Console → Phone → test numbers)."
        currentStep = 2
    }

    fun triggerOtpDispatch(phoneNumber: String, forceResend: Boolean = false) {
        val digits = phoneNumber.filter { it.isDigit() }.takeLast(10)
        if (digits.length < 10) {
            errorText = "Please enter a valid 10-digit mobile number."
            return
        }
        val activity = context as? ComponentActivity
        if (activity == null) {
            errorText = "Unable to start phone verification on this device."
            return
        }
        if (!termsAccepted) {
            errorText = "Please accept the Terms of Service and Privacy Policy to continue."
            return
        }

        isSendingOtp = true
        errorText = null
        statusMessage = null
        otpInput = ""
        lastAutoSubmittedOtp = ""
        phoneVerificationId = ""
        coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
            try {
                val collision = viewModel.validateIdentifierOwnership(phone = digits, email = emailInput.trim())
                if (collision.isFailure) {
                    errorText = collision.exceptionOrNull()?.message
                    return@launchCatching
                }

                val dispatch = viewModel.sendLoginPhoneOtp(activity, digits, forceResend)
                if (dispatch.isFailure) {
                    errorText = FinMoneyAuthService.userMessageForPhoneAuthError(dispatch.exceptionOrNull(), context)
                    return@launchCatching
                }

                val result = dispatch.getOrNull() ?: return@launchCatching
                if (result.instantSignIn) {
                    val reserve = viewModel.reservePhoneAfterVerification(digits)
                    if (reserve.isFailure) {
                        errorText = reserve.exceptionOrNull()?.message
                        return@launchCatching
                    }
                    isPhoneVerified = true
                    statusMessage = "Mobile number verified successfully! ✓"
                    if (!hasDispatchedContinue) {
                        hasDispatchedContinue = true
                        onContinue()
                    }
                    return@launchCatching
                }

                phoneVerificationId = result.verificationId ?: ""
                if (phoneVerificationId.isBlank()) {
                    errorText = "Could not start OTP verification. Please try again."
                    return@launchCatching
                }
                statusMessage = "OTP sent via SMS to +91 ${digits.takeLast(10)}."
                currentStep = 2
            } catch (e: Exception) {
                Log.e("AuthScreen", "OTP dispatch crashed", e)
                errorText = e.localizedMessage ?: e.message ?: "Could not send OTP. Please try again."
            } finally {
                isSendingOtp = false
            }
        }
    }

    fun verifySubmittedOtp(codeOverride: String? = null) {
        val cleanOtp = (codeOverride ?: otpInput).filter { it.isDigit() }
        if (cleanOtp.length != 6) {
            errorText = "Please enter the complete 6-digit OTP."
            return
        }
        if (isVerifyingOtp) return
        isVerifyingOtp = true
        errorText = null
        coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
                isVerifyingOtp = false
            }
        ) {
            try {
                val cleanPhone = phoneInput.filter { it.isDigit() }.takeLast(10)
                val confirm = viewModel.confirmLoginPhoneOtp(phoneVerificationId, cleanOtp, cleanPhone)
                if (confirm.isSuccess) {
                    isPhoneVerified = true
                    statusMessage = "Mobile number verified successfully! ✓"
                    errorText = null
                    if (!hasDispatchedContinue) {
                        hasDispatchedContinue = true
                        onContinue()
                    }
                    return@launchCatching
                }
                lastAutoSubmittedOtp = ""
                errorText = confirm.exceptionOrNull()?.localizedMessage
                    ?: "Invalid OTP. Enter the 6-digit code from SMS."
            } finally {
                isVerifyingOtp = false
            }
        }
    }

    SmsOtpAutoFillEffect(
        active = currentStep == 2 && !isPhoneVerified,
        onOtpDetected = { code ->
            if (isVerifyingOtp || isPhoneVerified || code == lastAutoSubmittedOtp) return@SmsOtpAutoFillEffect
            lastAutoSubmittedOtp = code
            otpInput = code
            statusMessage = "OTP detected automatically from SMS. Verifying..."
            errorText = null
            verifySubmittedOtp(code)
        },
        onInstantVerified = {
            if (isVerifyingOtp || isPhoneVerified || hasDispatchedContinue) return@SmsOtpAutoFillEffect
            isVerifyingOtp = true
            coroutineScope.launchCatching(
                tag = "AuthScreen",
                onError = { e ->
                    Log.e("AuthScreen", "Auto-verification error", e)
                    errorText = e.localizedMessage ?: "Verification failed. Please retry."
                    isVerifyingOtp = false
                }
            ) {
                try {
                    val cleanPhone = phoneInput.filter { it.isDigit() }.takeLast(10)
                    if (cleanPhone.isNotBlank()) {
                        val reserve = viewModel.reservePhoneAfterVerification(cleanPhone)
                        if (reserve.isFailure) {
                            errorText = reserve.exceptionOrNull()?.message
                            return@launchCatching
                        }
                    }
                    isPhoneVerified = true
                    statusMessage = "Mobile number verified via SMS! ✓"
                    errorText = null
                    if (!hasDispatchedContinue) {
                        hasDispatchedContinue = true
                        onContinue()
                    }
                } finally {
                    isVerifyingOtp = false
                }
            }
        }
    )

    LaunchedEffect(Unit) {
        try {
            viewModel.syncVerificationStatusFromFirebase(runCloudSync = false)
        } catch (e: Exception) {
            Log.w("AuthScreen", "Verification sync skipped: ${e.message}")
        }
    }

    // Resume INDmoney-style verification if user dropped off mid onboarding
    LaunchedEffect(
        currentUser?.userId,
        currentUser?.isOtpVerified,
        currentUser?.isEmailVerified,
        currentUser?.phoneNumber,
        currentUser?.email
    ) {
        if (isSendingOtp || isVerifyingOtp || hasDispatchedContinue) return@LaunchedEffect
        val profile = currentUser ?: return@LaunchedEffect
        val isPlaceholder = profile.userId == "user_default" &&
            profile.phoneNumber.isBlank() &&
            profile.email.isBlank()
        if (isPlaceholder) return@LaunchedEffect

        if (profile.name.isNotBlank() && profile.name != "Signed Out" && (profile.email.isNotBlank() || Firebase.auth.currentUser != null)) {
            hasDispatchedContinue = true
            onContinue()
            return@LaunchedEffect
        }
    }

    fun routeAfterIdentityProviders(name: String, email: String, phoneDigits: String) {
        coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
            viewModel.syncVerificationStatusFromFirebase()
            statusMessage = "Signed in as $name ✓"
            onContinue()
        }
    }

    var activeCarouselIndex by remember { mutableStateOf(0) }
    var resendTimerSeconds by remember { mutableStateOf(30) }

    var isPickingPhoneHint by remember { mutableStateOf(false) }

    // Auto-advance resend timer
    LaunchedEffect(currentStep, isPhoneVerified) {
        if (currentStep == 2 && !isPhoneVerified) {
            resendTimerSeconds = 30
            while (resendTimerSeconds > 0) {
                delay(1000)
                resendTimerSeconds--
            }
        }
    }

    val phoneNumberHintLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedPhone = SimDetectionHelper.extractPhoneNumberFromHintIntent(context as Activity, result.data)
            if (!selectedPhone.isNullOrBlank()) {
                phoneInput = selectedPhone
                isPhoneVerified = false
                statusMessage = "Number selected. Tap Get OTP to verify via SMS."
                errorText = null
            }
        }
    }

    fun requestPhoneNumberFromDevice() {
        val activity = context as? ComponentActivity
        if (activity == null) {
            errorText = "Cannot open number picker on this device."
            return
        }
        isPickingPhoneHint = true
        SimDetectionHelper.requestPhoneNumberHint(
            activity = activity,
            onSuccess = { pendingIntent ->
                isPickingPhoneHint = false
                phoneNumberHintLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
            },
            onFailure = { e ->
                isPickingPhoneHint = false
                Log.w("AuthScreen", "Phone hint unavailable: ${e.message}")
                errorText = "Could not open the number picker. Type your 10-digit mobile number manually."
            }
        )
    }

    // Google Sign-In logic
    fun performGoogleSignIn() {
        isGoogleLoading = true
        errorText = null
        statusMessage = null

        val webClientIdRes = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        val clientId = if (webClientIdRes != 0) context.getString(webClientIdRes) else ""

        val credentialManager = CredentialManager.create(context)
        val signInOption = if (clientId.isNotBlank()) {
            GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        } else null

        coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
            try {
                if (signInOption == null) {
                    val fbUser = Firebase.auth.currentUser
                    val fbEmail = fbUser?.email?.takeIf { it.isNotBlank() }
                    if (fbUser != null && fbEmail != null) {
                        val gName = fbUser.displayName ?: nameInput.ifBlank { "FinMoney User" }
                        val gEmail = fbEmail
                        val gPhoto = fbUser.photoUrl?.toString()
                        nameInput = gName
                        emailInput = gEmail
                        profilePicUri = gPhoto ?: ""
                        isGoogleSignedIn = true

                        val cleanPhone = phoneInput.filter { it.isDigit() }
                        val phoneDigits = FinMoneyAuthService.phoneDigitsFromFirebase(fbUser).ifBlank { cleanPhone.takeLast(10) }
                        val regResult = viewModel.registerOrAuthenticateUser(
                            name = gName,
                            email = gEmail,
                            phone = phoneDigits,
                            profilePicUri = gPhoto,
                            isOtpVerified = FinMoneyAuthService.isPhoneLinkedOnFirebase(fbUser),
                            isEmailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(fbUser)
                        )
                        if (regResult.isSuccess) {
                            statusMessage = "Signed in as $gName ✓"
                            onContinue()
                        } else {
                            errorText = regResult.exceptionOrNull()?.message
                        }
                    } else {
                        errorText = "Google Sign-In is unavailable. Please sign in using Mobile Number OTP."
                    }
                    return@launchCatching
                }

                val hostActivity = context as? ComponentActivity
                if (hostActivity == null) {
                    errorText = "Google Sign-In is unavailable on this screen."
                    return@launchCatching
                }
                val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
                val result = credentialManager.getCredential(hostActivity, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data)
                    val idToken = googleIdToken.idToken
                    val linkResult = viewModel.linkGoogleIdToken(idToken)
                    if (linkResult.isFailure) {
                        errorText = linkResult.exceptionOrNull()?.localizedMessage ?: "Google sign-in failed."
                        return@launchCatching
                    }

                    val gUser = Firebase.auth.currentUser
                    val detectedName = gUser?.displayName ?: googleIdToken.displayName ?: nameInput.ifBlank { "FinMoney User" }
                    val detectedEmail = gUser?.email ?: googleIdToken.id ?: emailInput
                    val detectedPhoto = gUser?.photoUrl?.toString() ?: googleIdToken.profilePictureUri?.toString() ?: profilePicUri

                    nameInput = detectedName
                    emailInput = detectedEmail
                    profilePicUri = detectedPhoto
                    isGoogleSignedIn = true

                    val cleanPhone = phoneInput.filter { it.isDigit() }
                    val phoneDigits = FinMoneyAuthService.phoneDigitsFromFirebase(gUser).ifBlank { cleanPhone.takeLast(10) }
                    if (phoneDigits.isNotBlank()) phoneInput = phoneDigits

                    val googleBindCheck = viewModel.validateIdentifierOwnership(
                        phoneDigits,
                        detectedEmail,
                        BindPhase.PRE_EMAIL_BIND
                    )
                    if (googleBindCheck.isFailure) {
                        errorText = googleBindCheck.exceptionOrNull()?.message
                        return@launchCatching
                    }

                    val regResult = viewModel.registerOrAuthenticateUser(
                        name = detectedName,
                        email = detectedEmail,
                        phone = phoneDigits,
                        profilePicUri = detectedPhoto,
                        isOtpVerified = FinMoneyAuthService.isPhoneLinkedOnFirebase(gUser),
                        isEmailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(gUser)
                    )

                    if (regResult.isSuccess) {
                        statusMessage = "Signed in as $detectedName ✓"
                        viewModel.syncVerificationStatusFromFirebase()
                        onContinue()
                    } else {
                        errorText = regResult.exceptionOrNull()?.message
                    }
                } else {
                    errorText = "Invalid Google credential returned. Please try again."
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("AuthScreen", "Google Sign-In cancelled: ${e.message}")
                statusMessage = "Google Sign-In cancelled."
            } catch (e: Exception) {
                Log.e("AuthScreen", "Google Sign-In exception: ${e.message}", e)
                val fbUser = Firebase.auth.currentUser
                val fbEmail = fbUser?.email?.takeIf { it.isNotBlank() }
                if (fbUser != null && fbEmail != null) {
                    val gName = fbUser.displayName ?: "FinMoney User"
                    val gEmail = fbEmail
                    val cleanPhone = phoneInput.filter { it.isDigit() }
                    val phoneDigits = FinMoneyAuthService.phoneDigitsFromFirebase(fbUser).ifBlank { cleanPhone.takeLast(10) }
                    val regResult = viewModel.registerOrAuthenticateUser(
                        name = gName,
                        email = gEmail,
                        phone = phoneDigits,
                        isOtpVerified = FinMoneyAuthService.isPhoneLinkedOnFirebase(fbUser),
                        isEmailVerified = FinMoneyAuthService.isEmailVerifiedOnFirebase(fbUser)
                    )
                    if (regResult.isSuccess) {
                        routeAfterIdentityProviders(gName, gEmail, phoneDigits)
                        return@launchCatching
                    }
                }
                errorText = "Google Sign-In failed: ${e.localizedMessage ?: "Unknown error"}. Please sign in with Mobile Number."
            } finally {
                isGoogleLoading = false
            }
        }
    }

    fun performDemoReviewerSignIn() {
        val reviewerName = "Play Store Reviewer"
        val reviewerEmail = "demo.reviewer@finmoney.app"
        val reviewerPhone = "9876543210"
        nameInput = reviewerName
        emailInput = reviewerEmail
        phoneInput = reviewerPhone
        isPhoneVerified = true
        isGoogleSignedIn = true
        coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
            val result = viewModel.registerOrAuthenticateUser(
                name = reviewerName,
                email = reviewerEmail,
                phone = reviewerPhone,
                isOtpVerified = true,
                isEmailVerified = true
            )
            if (result.isSuccess) {
                statusMessage = "Logged in as Play Store Reviewer ✓"
                onContinue()
            } else {
                errorText = result.exceptionOrNull()?.message
            }
        }
    }

    val featureSlides = remember {
        listOf(
            FinAuthSlide(
                title = "Automated Salary & Income Tracker",
                subtitle = "Auto-detect salary credits, organize monthly earnings & optimize your flexible cash flow.",
                badgeText = "💵 SMART SALARY TRACKING",
                highlightStat = "100% Automated Income",
                icon = Icons.Filled.AccountBalance
            ),
            FinAuthSlide(
                title = "Smart Salary Utility & Dues",
                subtitle = "Automatically detect salary credits, manage EMIs, recurring bill debits, and split loans.",
                badgeText = "📊 AUTOMATED FINMONEY",
                highlightStat = "100% Zero Manual Dues",
                icon = Icons.Filled.AccountBalanceWallet
            ),
            FinAuthSlide(
                title = "Khaata Peer Ledger & QR",
                subtitle = "Seamlessly record borrowing/lending with contacts and settle up over UPI in 1-tap.",
                badgeText = "🤝 MUTUAL KHAATA SYNC",
                highlightStat = "Zero Interest Ledger",
                icon = Icons.Filled.QrCodeScanner
            )
        )
    }

    val scrollState = rememberScrollState()

    BackHandler(enabled = currentStep in 1..3) {
        errorText = null
        statusMessage = null
        currentStep--
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(FinAuthDarkBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header Navigation & Brand Wordmark (Shown only when in onboarding steps 1..3)
            if (currentStep in 1..3) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                errorText = null
                                statusMessage = null
                                currentStep--
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(FinAuthCardBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = FinAuthTextPrimary)
                            }
                        }

                        FinMoneyWordmarkRow(
                            iconSize = 32.dp,
                            titleColor = FinAuthTextPrimary
                        )

                        // Step Indicator Pill
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = FinAuthCardBg,
                            border = androidx.compose.foundation.BorderStroke(1.dp, FinAuthCardBorder)
                        ) {
                            Text(
                                text = "$currentStep/3",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Step Progress Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (i in 1..3) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(if (i <= currentStep) IndBlue else FinAuthCardBorder)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Animated Screen Step Content
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally { width -> width } + fadeIn()).togetherWith(slideOutHorizontally { width -> -width } + fadeOut())
                    } else {
                        (slideInHorizontally { width -> -width } + fadeIn()).togetherWith(slideOutHorizontally { width -> width } + fadeOut())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { step ->
                when (step) {
                    0 -> OnboardingScreen(
                        onGoogleSignIn = { performGoogleSignIn() },
                        onMobileSignIn = { currentStep = 1 },
                        onReviewerDemoSignIn = { performDemoReviewerSignIn() },
                        isGoogleLoading = isGoogleLoading,
                        modifier = Modifier.fillMaxSize()
                    )

                    1 -> FinAuthMobileInputStep(
                        linkedGoogleEmail = Firebase.auth.currentUser?.email?.takeIf { it.isNotBlank() },
                        phoneInput = phoneInput,
                        onPhoneChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            phoneInput = when {
                                digits.length > 10 && digits.startsWith("91") -> digits.takeLast(10)
                                digits.length > 10 -> digits.takeLast(10)
                                else -> digits
                            }
                        },
                        isPickingPhoneHint = isPickingPhoneHint,
                        onPickPhoneFromDevice = { requestPhoneNumberFromDevice() },
                        onSendOtp = {
                            if (!isSendingOtp) triggerOtpDispatch(phoneInput)
                        },
                        onDevTestOtp = { skipToTestOtpStep() },
                        isSendingOtp = isSendingOtp,
                        onGoogleSignIn = { performGoogleSignIn() },
                        isGoogleLoading = isGoogleLoading,
                        errorText = errorText,
                        statusMessage = statusMessage,
                        termsAccepted = termsAccepted,
                        onTermsChange = { termsAccepted = it }
                    )

                    2 -> FinAuthOtpVerificationStep(
                        phoneNumber = phoneInput,
                        otpInput = otpInput,
                        onOtpChange = { otpInput = it },
                        resendTimerSeconds = resendTimerSeconds,
                        onResendOtp = {
                            val digits = phoneInput.filter { it.isDigit() }
                            triggerOtpDispatch(digits, forceResend = true)
                            resendTimerSeconds = 30
                        },
                        onVerifyOtp = { verifySubmittedOtp() },
                        onEditPhone = { currentStep = 1 },
                        isVerifyingOtp = isVerifyingOtp,
                        errorText = errorText,
                        statusMessage = statusMessage
                    )

                    3 -> FinAuthProfileSetupStep(
                        nameInput = nameInput,
                        onNameChange = { nameInput = it },
                        emailInput = emailInput,
                        onEmailChange = { emailInput = it },
                        termsAccepted = termsAccepted,
                        onTermsChange = { termsAccepted = it },
                        onSubmitProfile = {
                            if (nameInput.trim().isBlank()) {
                                errorText = "Please enter your full name."
                                return@FinAuthProfileSetupStep
                            }
                            if (!termsAccepted) {
                                errorText = "Please accept the terms to proceed."
                                return@FinAuthProfileSetupStep
                            }
                            val cleanEmail = emailInput.trim().lowercase()
                            if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
                                errorText = "Please enter a valid email address."
                                return@FinAuthProfileSetupStep
                            }
                            val cleanPhone = phoneInput.filter { it.isDigit() }.takeLast(10)
                            if (!isPhoneVerified) {
                                errorText = "Verify your mobile number before continuing."
                                currentStep = 1
                                return@FinAuthProfileSetupStep
                            }
                            coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
                                val collision = viewModel.validateIdentifierOwnership(
                                    cleanPhone,
                                    cleanEmail,
                                    BindPhase.PRE_EMAIL_BIND
                                )
                                if (collision.isFailure) {
                                    errorText = collision.exceptionOrNull()?.message
                                    return@launchCatching
                                }
                                val bind = viewModel.bindEmailAndSendVerification(cleanEmail)
                                if (bind.isFailure) {
                                    errorText = bind.exceptionOrNull()?.localizedMessage ?: "Could not send verification email."
                                    return@launchCatching
                                }
                                val emailVerifiedNow = viewModel.refreshEmailVerificationStatus().getOrDefault(false)
                                val result = viewModel.registerOrAuthenticateUser(
                                    name = nameInput.trim(),
                                    email = cleanEmail,
                                    phone = cleanPhone,
                                    profilePicUri = profilePicUri,
                                    isOtpVerified = true,
                                    isEmailVerified = emailVerifiedNow
                                )
                                if (result.isFailure) {
                                    errorText = result.exceptionOrNull()?.message ?: "Registration failed."
                                    return@launchCatching
                                }
                                errorText = null
                                if (emailVerifiedNow) {
                                    viewModel.syncVerificationStatusFromFirebase().getOrNull()
                                    onContinue()
                                } else {
                                    isEmailVerificationPending = true
                                    statusMessage = "Verification link sent to $cleanEmail"
                                    currentStep = 4
                                }
                            }
                        },
                        errorText = errorText
                    )

                    4 -> FinAuthEmailVerificationStep(
                        email = emailInput.trim(),
                        statusMessage = statusMessage,
                        errorText = errorText,
                        onResendEmail = {
                            coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
                                val resend = viewModel.bindEmailAndSendVerification(emailInput.trim())
                                statusMessage = if (resend.isSuccess) {
                                    "Verification email resent."
                                } else {
                                    null
                                }
                                errorText = resend.exceptionOrNull()?.localizedMessage
                            }
                        },
                        onRefreshVerified = {
                            coroutineScope.launchCatching(
            tag = "AuthScreen",
            onError = { e ->
                Log.e("AuthScreen", "Auth flow error", e)
                errorText = e.localizedMessage ?: e.message ?: "Something went wrong. Please try again."
            }
        ) {
                                val verified = viewModel.refreshEmailVerificationStatus().getOrDefault(false)
                                if (!verified) {
                                    errorText = "Email not verified yet. Open the link in your inbox, then tap again."
                                    return@launchCatching
                                }
                                val cleanPhone = phoneInput.filter { it.isDigit() }.takeLast(10)
                                viewModel.registerOrAuthenticateUser(
                                    name = nameInput.trim(),
                                    email = emailInput.trim(),
                                    phone = cleanPhone,
                                    profilePicUri = profilePicUri,
                                    isOtpVerified = true,
                                    isEmailVerified = true
                                )
                                viewModel.syncVerificationStatusFromFirebase()
                                errorText = null
                                onContinue()
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Footer Security Badge (Only shown on steps 1..3)
            if (currentStep in 1..3) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = FinAuthTextSecondary, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Encrypted Connection",
                        fontSize = 11.sp,
                        color = FinAuthTextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

    }
}

// ---------------------------------------------------------------------------
// Authentic 4-Color Google 'G' Symbol Vector Composable
// ---------------------------------------------------------------------------
@Composable
fun GoogleGLogoIcon(modifier: Modifier = Modifier) {
    Image(
        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_google_g),
        contentDescription = "Google Logo",
        modifier = modifier
    )
}

// ---------------------------------------------------------------------------
// OnboardingScreen Component (Top App Logo & Title + Middle Google Sign-In)
// ---------------------------------------------------------------------------
@Composable
fun OnboardingScreen(
    onGoogleSignIn: () -> Unit,
    onMobileSignIn: () -> Unit = {},
    onReviewerDemoSignIn: () -> Unit = {},
    isGoogleLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    FinAuthTheme {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF0B132B))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // TOP: Logo and FinMoney text close together right at the top
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    FinMoneyAppLogo(size = 88.dp, shape = RoundedCornerShape(22.dp))

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "FinMoney",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        letterSpacing = 0.2.sp
                    )
                }

                // MIDDLE: Google Sign-In & Mobile OTP Buttons vertically centered
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Button(
                            onClick = onGoogleSignIn,
                            enabled = !isGoogleLoading,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF0F172A),
                                disabledContainerColor = Color.White.copy(alpha = 0.7f)
                            ),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp, pressedElevation = 2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("auth_google_signin_button")
                        ) {
                            if (isGoogleLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color(0xFF0F172A), strokeWidth = 2.5.dp)
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    GoogleGLogoIcon(modifier = Modifier.size(24.dp))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Continue with Google",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF0F172A)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = Color.White.copy(alpha = 0.16f)
                            )
                            Text(
                                text = "OR",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF94A3B8),
                                letterSpacing = 0.8.sp
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = Color.White.copy(alpha = 0.16f)
                            )
                        }

                        OutlinedButton(
                            onClick = onMobileSignIn,
                            enabled = !isGoogleLoading,
                            shape = RoundedCornerShape(16.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("auth_mobile_otp_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhoneAndroid,
                                    contentDescription = "Mobile OTP sign-in",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Continue with Mobile OTP",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // BOTTOM: Clean Terms Disclaimer
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = "By continuing, you agree to our Terms of Service & Privacy Policy",
                        fontSize = 11.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Step 1: Mobile Phone Number Input Step (Screenshot 2 Style)
// ---------------------------------------------------------------------------
@Composable
private fun FinAuthMobileInputStep(
    linkedGoogleEmail: String? = null,
    phoneInput: String,
    onPhoneChange: (String) -> Unit,
    isPickingPhoneHint: Boolean,
    onPickPhoneFromDevice: () -> Unit,
    onSendOtp: () -> Unit,
    onDevTestOtp: () -> Unit = {},
    isSendingOtp: Boolean,
    onGoogleSignIn: () -> Unit,
    isGoogleLoading: Boolean,
    errorText: String?,
    statusMessage: String?,
    termsAccepted: Boolean,
    onTermsChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Hero 3D Badge Small
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(IndBlue, IndBlueDark))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.PhoneAndroid, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }

        Text(
            text = "Enter your mobile number",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = FinAuthTextPrimary,
            textAlign = TextAlign.Center
        )

        if (!linkedGoogleEmail.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = IndBlue.copy(alpha = 0.12f),
                border = androidx.compose.foundation.BorderStroke(1.dp, IndBlue.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = IndGreenDark, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Signed in with $linkedGoogleEmail — verify mobile to finish.",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FinAuthTextPrimary,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // Clean Big Phone Display Field (+91 00000 00000)
        OutlinedTextField(
            value = phoneInput,
            onValueChange = onPhoneChange,
            prefix = {
                Text(
                    text = "+91 ",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    color = IndBlue,
                    modifier = Modifier.padding(end = 6.dp)
                )
            },
            placeholder = { Text("00000 00000", fontSize = 20.sp, color = FinAuthTextSecondary) },
            textStyle = androidx.compose.ui.text.TextStyle(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = FinAuthTextPrimary
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = IndBlue,
                unfocusedBorderColor = FinAuthCardBorder,
                focusedContainerColor = FinAuthCardBg,
                unfocusedContainerColor = FinAuthCardBg
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_phone_input"),
            shape = RoundedCornerShape(16.dp)
        )

        OutlinedButton(
            onClick = onPickPhoneFromDevice,
            enabled = !isPickingPhoneHint,
            shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, IndBlue.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isPickingPhoneHint) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.ContactPhone, contentDescription = null, tint = IndCyan, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "Use number on this phone (no call permission)",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = FinAuthTextPrimary
            )
        }

        if (statusMessage != null) {
            Text(statusMessage, color = IndGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        if (errorText != null) {
            Text(errorText, color = IndRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        if (BuildConfig.DEBUG) {
            OutlinedButton(
                onClick = onDevTestOtp,
                enabled = phoneInput.filter { it.isDigit() }.length >= 10,
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, IndTextMuted.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = IndTextMuted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Proceed with test OTP (123456) — dev only",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = FinAuthTextSecondary
                )
            }
        }

        // Clean Terms & Conditions Checkbox
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onTermsChange(!termsAccepted) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Checkbox(
                checked = termsAccepted,
                onCheckedChange = onTermsChange,
                colors = CheckboxDefaults.colors(checkedColor = IndBlue, checkmarkColor = Color.White)
            )
            Text(
                text = "I agree to the Terms of Service & Privacy Policy of FinMoney.",
                fontSize = 12.sp,
                color = FinAuthTextSecondary,
                lineHeight = 16.sp
            )
        }

        Button(
            onClick = onSendOtp,
            enabled = termsAccepted && !isSendingOtp,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("auth_get_otp_button")
        ) {
            if (isSendingOtp) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Text("Get OTP", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Step 2: OTP Verification Step (Screenshot 2 Style)
// ---------------------------------------------------------------------------
@Composable
private fun FinAuthOtpVerificationStep(
    phoneNumber: String,
    otpInput: String,
    onOtpChange: (String) -> Unit,
    resendTimerSeconds: Int,
    onResendOtp: () -> Unit,
    onVerifyOtp: () -> Unit,
    onEditPhone: () -> Unit,
    isVerifyingOtp: Boolean = false,
    errorText: String?,
    statusMessage: String?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Hero 3D Badge
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(IndBlue, IndBlueDark))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }

        // Phone Subtitle with Edit Pencil
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "OTP sent to +91 ${phoneNumber.filter { it.isDigit() }.takeLast(10)}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = FinAuthTextPrimary
            )
            Icon(
                Icons.Filled.Edit,
                contentDescription = "Edit Number",
                tint = IndCyan,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(18.dp)
                    .clickable { onEditPhone() }
            )
        }

        // Box-only 6-digit OTP entry (auto-reads SMS and auto-submits once 6 digits populate)
        FinOtpCodeInput(
            otpValue = otpInput,
            onOtpChange = onOtpChange,
            onComplete = { onVerifyOtp() },
            enabled = !isVerifyingOtp,
            boxBackgroundColor = FinAuthCardBg,
            boxBorderColor = FinAuthCardBorder,
            focusedBorderColor = IndCyan,
            filledBorderColor = IndBlue,
            digitColor = IndCyan,
            placeholderDotColor = FinAuthTextSecondary.copy(alpha = 0.35f),
            testTag = "auth_otp_input"
        )

        if (statusMessage != null) {
            Text(statusMessage, color = IndGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        if (errorText != null) {
            Text(errorText, color = IndRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        // Resend Timer (Screenshot 2 Style: "Resend OTP in 00:27s")
        Text(
            text = if (resendTimerSeconds > 0) "Resend OTP in 00:${resendTimerSeconds.toString().padStart(2, '0')}s" else "Didn't receive OTP? Resend OTP",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (resendTimerSeconds == 0) IndCyan else IndAmber,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(enabled = resendTimerSeconds == 0 && !isVerifyingOtp) { onResendOtp() }
                .testTag("auth_resend_otp_button"),
            textAlign = TextAlign.Center
        )

        Button(
            onClick = onVerifyOtp,
            enabled = !isVerifyingOtp,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("auth_verify_otp_button")
        ) {
            if (isVerifyingOtp) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Text("Verify OTP", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Step 3: Profile Setup Component
// ---------------------------------------------------------------------------
@Composable
private fun FinAuthProfileSetupStep(
    nameInput: String,
    onNameChange: (String) -> Unit,
    emailInput: String,
    onEmailChange: (String) -> Unit,
    termsAccepted: Boolean,
    onTermsChange: (Boolean) -> Unit,
    onSubmitProfile: () -> Unit,
    errorText: String?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Setup Your Account Profile",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = FinAuthTextPrimary,
            textAlign = TextAlign.Center
        )

        Text(
            text = "Enter your name and email to personalize your FinMoney ledger and budget.",
            fontSize = 13.sp,
            color = FinAuthTextSecondary,
            textAlign = TextAlign.Center
        )

        OutlinedTextField(
            value = nameInput,
            onValueChange = onNameChange,
            label = { Text("Full Name", color = FinAuthTextSecondary) },
            placeholder = { Text("e.g. Rahul Sharma") },
            leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null, tint = IndBlue, modifier = Modifier.size(20.dp)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = IndBlue,
                unfocusedBorderColor = FinAuthCardBorder,
                focusedTextColor = FinAuthTextPrimary,
                unfocusedTextColor = FinAuthTextPrimary,
                focusedContainerColor = FinAuthCardBg,
                unfocusedContainerColor = FinAuthCardBg
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )

        OutlinedTextField(
            value = emailInput,
            onValueChange = onEmailChange,
            label = { Text("Email Address for Bank Statements & Reports", color = FinAuthTextSecondary) },
            placeholder = { Text("e.g. rahul.sharma@gmail.com") },
            leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null, tint = IndBlue, modifier = Modifier.size(20.dp)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = IndBlue,
                unfocusedBorderColor = FinAuthCardBorder,
                focusedTextColor = FinAuthTextPrimary,
                unfocusedTextColor = FinAuthTextPrimary,
                focusedContainerColor = FinAuthCardBg,
                unfocusedContainerColor = FinAuthCardBg
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )

        if (errorText != null) {
            Text(errorText, color = IndRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        Button(
            onClick = onSubmitProfile,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("Complete Profile & Enter App", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun FinAuthEmailVerificationStep(
    email: String,
    statusMessage: String?,
    errorText: String?,
    onResendEmail: () -> Unit,
    onRefreshVerified: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(IndBlue, IndBlueDark))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MarkEmailUnread, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }

        Text(
            text = "Verify your email",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = FinAuthTextPrimary,
            textAlign = TextAlign.Center
        )

        Text(
            text = "We sent a secure verification link to $email. Open it on this device, then return here.",
            fontSize = 13.sp,
            color = FinAuthTextSecondary,
            textAlign = TextAlign.Center
        )

        if (statusMessage != null) {
            Text(statusMessage, color = IndGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        if (errorText != null) {
            Text(errorText, color = IndRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }

        OutlinedButton(
            onClick = onResendEmail,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp)
        ) {
            Text("Resend verification email")
        }

        Button(
            onClick = onRefreshVerified,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("I've verified — Continue", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun FinBenefitRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(IndBlue.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = IndCyan, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = FinAuthTextPrimary)
            Text(subtitle, fontSize = 11.sp, color = FinAuthTextSecondary)
        }
    }
}
