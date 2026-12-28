package com.example.gmail

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Orchestrates 1-click Google Identity [AuthorizationClient] Gmail read-only consent
 * and CRED-style credit card / utility statement syncing.
 *
 * SECURITY: Short-lived OAuth access tokens stay strictly in memory and are never persisted or logged.
 */
class GmailSyncViewModel(
    application: Application,
    private val repository: GmailStatementRepository
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(repository.persistedState.value)
    val uiState: StateFlow<GmailSyncState> = _uiState.asStateFlow()

    private var currentAuthUid: String = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    }.getOrDefault("")

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        val nextUid = auth.currentUser?.uid.orEmpty()
        if (nextUid != currentAuthUid) {
            switchToUser(nextUid)
        }
    }

    init {
        runCatching {
            FirebaseAuth.getInstance().addAuthStateListener(authStateListener)
        }
        viewModelScope.launch {
            repository.persistedState.collect { persisted ->
                _uiState.update { current ->
                    current.copy(
                        isConnected = persisted.isConnected,
                        connectedEmail = persisted.connectedEmail,
                        lastSyncedEpochMs = persisted.lastSyncedEpochMs,
                        scannedMessagesCount = persisted.scannedMessagesCount,
                        bills = persisted.bills
                    )
                }
            }
        }
    }

    fun switchToUser(userId: String) {
        currentAuthUid = userId
        repository.reloadForUser(userId)
        _uiState.value = repository.persistedState.value
    }

    override fun onCleared() {
        runCatching {
            FirebaseAuth.getInstance().removeAuthStateListener(authStateListener)
        }
        super.onCleared()
    }

    /**
     * Initiates 1-tap Gmail read-only OAuth consent via Google Play Services Identity AuthorizationClient.
     * - If the user has ALREADY consented previously, returns a fresh access token silently (0 taps!)
     *   and syncs Gmail statements immediately.
     * - If first-time consent is needed, invokes [onResolutionNeeded] with the native 1-tap consent IntentSender.
     */
    fun requestOneTapGmailConsentAndSync(
        context: Context,
        onResolutionNeeded: (IntentSender) -> Unit
    ) {
        if (_uiState.value.isSyncing) return
        _uiState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = null) }

        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GmailApiService.SCOPE_GMAIL_READONLY)))
            .build()

        Identity.getAuthorizationClient(context)
            .authorize(authRequest)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent != null) {
                        _uiState.update { it.copy(isSyncing = false) }
                        onResolutionNeeded(pendingIntent.intentSender)
                    } else {
                        _uiState.update {
                            it.copy(
                                isSyncing = false,
                                errorMessage = "Unable to open Google consent prompt. Please try again."
                            )
                        }
                    }
                } else {
                    val token = result.accessToken
                    if (!token.isNullOrBlank()) {
                        syncWithAccessToken(token)
                    } else {
                        _uiState.update {
                            it.copy(
                                isSyncing = false,
                                errorMessage = "No Gmail access token returned. Please tap Connect Gmail again."
                            )
                        }
                    }
                }
            }
            .addOnFailureListener { err ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = friendlyAuthError(err)
                    )
                }
            }
    }

    /**
     * Processes the result from Google's native 1-tap consent sheet.
     */
    fun handleAuthorizationResult(
        context: Context,
        resultCode: Int,
        data: Intent?
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    statusMessage = "Gmail consent cancelled. Connect anytime with 1 tap."
                )
            }
            return
        }

        try {
            val authResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val accessToken = authResult.accessToken
            if (!accessToken.isNullOrBlank()) {
                syncWithAccessToken(accessToken)
            } else {
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = "Could not complete Gmail sign-in. Please try again."
                    )
                }
            }
        } catch (e: ApiException) {
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    errorMessage = friendlyAuthError(e)
                )
            }
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    errorMessage = "Gmail authorization failed: ${e.message ?: "Unknown error"}"
                )
            }
        }
    }

    /**
     * Syncs real credit card & utility statements from Gmail using the in-memory OAuth token.
     */
    fun syncWithAccessToken(accessToken: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = null) }
            when (val outcome = repository.syncStatementsFromGmail(accessToken)) {
                is GmailSyncOutcome.Success -> {
                    val dueCount = outcome.bills.count { it.hasUnpaidDue }
                    val cardCount = outcome.bills.count { it.billType == GmailBillType.CREDIT_CARD }
                    val msg = when {
                        dueCount > 0 && cardCount > 0 ->
                            "Found $cardCount card${if (cardCount == 1) "" else "s"} & $dueCount unpaid due bill${if (dueCount == 1) "" else "s"} from Gmail."
                        outcome.bills.isNotEmpty() ->
                            "Synced ${outcome.bills.size} statement${if (outcome.bills.size == 1) "" else "s"} — all bills are caught up."
                        else ->
                            "Gmail connected. No recent credit card or utility statements found in the last 60 days."
                    }
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = null,
                            statusMessage = msg
                        )
                    }
                }
                is GmailSyncOutcome.NeedsReauth -> {
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = outcome.message
                        )
                    }
                }
                is GmailSyncOutcome.Error -> {
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    fun markBillPaid(billId: String) {
        repository.markBillPaid(billId)
        _uiState.update { it.copy(statusMessage = "Bill marked as paid.", errorMessage = null) }
    }

    fun disconnectGmail() {
        repository.disconnectAndClear()
        _uiState.update {
            GmailSyncState(statusMessage = "Gmail disconnected and synced statements cleared.")
        }
    }

    fun clearAlerts() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    private fun friendlyAuthError(err: Throwable): String {
        val raw = err.message.orEmpty()
        return when {
            raw.contains("16:") || raw.contains("CANCELED", ignoreCase = true) ->
                "Gmail access wasn't granted. Tap Connect Gmail whenever you're ready."
            raw.contains("10:") || raw.contains("DEVELOPER_ERROR", ignoreCase = true) ->
                "Google Play Services OAuth client mismatch. Sign in with Google first and retry."
            raw.contains("7:") || raw.contains("NETWORK", ignoreCase = true) ->
                "No internet connection. Check your network and try again."
            else -> "Could not connect Gmail right now. Please try again."
        }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val store = SharedPrefsGmailStatementStore(application)
            val repo = GmailStatementRepository(store = store)
            return GmailSyncViewModel(application, repo) as T
        }
    }
}
