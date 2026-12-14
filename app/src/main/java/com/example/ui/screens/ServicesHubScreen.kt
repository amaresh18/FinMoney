package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.FinMoneyViewModel
import com.example.ui.screens.merchant247.Merchant247HubScreen
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndTextSecondary

/**
 * Unified Services tab combining:
 * - Tab 0: Merchant247 Partner Services (BBPS, High Commission BBPS, Mobile Recharge, CIBIL Report)
 * - Tab 1: BankSathi Financial Products (Credit Cards, Loans, Insurance, Demat)
 */
@Composable
fun ServicesHubScreen(
    finMoneyViewModel: FinMoneyViewModel,
    onBack: () -> Unit,
    initialSection: Int = 0
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(initialSection) }

    BackHandler {
        if (selectedSection != 0) {
            selectedSection = 0
        } else {
            onBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .statusBarsPadding()
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, IndBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ServicesSegmentPill(
                    label = stringResource(R.string.services_tab_bills_recharge),
                    selected = selectedSection == 0,
                    onClick = { selectedSection = 0 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("services_tab_merchant247")
                )
                ServicesSegmentPill(
                    label = stringResource(R.string.services_tab_loans_cards),
                    selected = selectedSection == 1,
                    onClick = { selectedSection = 1 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("services_tab_banksathi")
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedSection) {
                0 -> Merchant247HubScreen(modifier = Modifier.fillMaxSize())
                else -> BankSathiServicesScreen(
                    finMoneyViewModel = finMoneyViewModel,
                    onBack = { selectedSection = 0 }
                )
            }
        }
    }
}

@Composable
private fun ServicesSegmentPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) IndBlue else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else IndTextSecondary
        )
    }
}
