package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.FinMoneyViewModel
import com.example.ui.screens.merchant247.Merchant247HubScreen

/**
 * Consumer Bills & Recharges hub (Tab 3).
 * Passes only the logged-in user's mobile/name for convenience prefill.
 * Upcoming Payments and Your Billers are populated strictly from live BBPS / Merchant247 APIs,
 * never from local FinMoney expense/debit ledger records.
 * BankSathi UI remains hidden for now while keeping its code and tests intact.
 */
@Composable
fun ServicesHubScreen(
    finMoneyViewModel: FinMoneyViewModel,
    onBack: () -> Unit,
    @Suppress("UNUSED_PARAMETER") initialSection: Int = 0
) {
    val userProfile by finMoneyViewModel.userProfile.collectAsStateWithLifecycle()

    BackHandler {
        onBack()
    }

    Merchant247HubScreen(
        modifier = Modifier.fillMaxSize(),
        userMobile = userProfile?.phoneNumber.orEmpty(),
        userName = userProfile?.name.orEmpty(),
        onBack = onBack
    )
}
