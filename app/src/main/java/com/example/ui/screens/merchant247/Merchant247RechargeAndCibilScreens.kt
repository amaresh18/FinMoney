package com.example.ui.screens.merchant247

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.merchant247.CibilFetchRequest
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.MobileOperator
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndPurple
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

@Composable
fun MobileRechargeScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onRefreshOperators: () -> Unit,
    onSelectOperator: (MobileOperator) -> Unit,
    onFetchPlans: (String) -> Unit,
    onSubmitRecharge: (String, String, String?) -> Unit,
    onDismissAlert: () -> Unit
) {
    var mobileNumber by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var regionCode by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("m247_recharge_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Mobile Recharge",
                subtitle = "Prepaid Operators, Circle Plans & Instant Recharge",
                onBack = onBack
            )
        }

        item {
            Merchant247FeedbackBanners(
                errorMessage = uiState.errorMessage,
                bannerMessage = uiState.bannerMessage,
                onDismiss = onDismissAlert
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, IndBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Operator",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )
                        IconButton(onClick = onRefreshOperators, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh operators", tint = IndBlue)
                        }
                    }

                    if (uiState.operators.isEmpty()) {
                        Text(
                            text = "No operators loaded yet. Connect Merchant247 gateway and tap refresh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(uiState.operators, key = { it.operatorId }) { op ->
                                FilterChip(
                                    selected = uiState.selectedOperator?.operatorId == op.operatorId,
                                    onClick = { onSelectOperator(op) },
                                    label = { Text(op.operatorName) },
                                    modifier = Modifier.testTag("m247_operator_${op.operatorId}")
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = mobileNumber,
                        onValueChange = { mobileNumber = it.filter(Char::isDigit).take(10) },
                        label = { Text("10-Digit Mobile Number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_recharge_number_input")
                    )

                    OutlinedButton(
                        onClick = { onFetchPlans(mobileNumber) },
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("m247_recharge_plans_btn")
                    ) {
                        Text("Browse Plans for Number")
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Recharge Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_recharge_amount_input")
                    )

                    Button(
                        onClick = {
                            onSubmitRecharge(
                                mobileNumber,
                                amountText,
                                regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                            )
                        },
                        enabled = !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = IndPurple),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("m247_recharge_pay_btn")
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Proceed to Recharge", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val plans = uiState.mobilePlansResult?.plans.orEmpty()
        if (plans.isNotEmpty()) {
            item {
                Text(
                    text = "Available Plans (${plans.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
            }
            items(plans.take(20)) { plan ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            amountText = String.format(Locale.US, "%.0f", plan.amount)
                            plan.regionCode?.let { regionCode = it }
                        },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, IndBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = IndBlueLight
                        ) {
                            Text(
                                text = "₹${String.format(Locale.US, "%.0f", plan.amount)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndBlue,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = plan.validity,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = IndTextPrimary
                            )
                            Text(
                                text = plan.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                        }
                    }
                }
            }
        }

        uiState.lastRechargeResult?.let { res ->
            item {
                val (bg, fg) = statusColors(res.status)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Recharge ${res.status.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        Text("Number: ${res.number} • ₹${String.format(Locale.US, "%.2f", res.amount)}", style = MaterialTheme.typography.bodySmall, color = fg)
                        if (res.transactionId.isNotBlank()) {
                            Text("Transaction ID: ${res.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        }
                        Text("Partner Ref: ${res.partnerReference}", style = MaterialTheme.typography.labelSmall, color = fg)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
}

@Composable
fun CibilReportScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onRefreshQuote: () -> Unit,
    onSubmitFetch: (CibilFetchRequest) -> Unit,
    onPollStatus: (String) -> Unit,
    onDismissAlert: () -> Unit
) {
    var fullName by rememberSaveable { mutableStateOf("") }
    var dob by rememberSaveable { mutableStateOf("") }
    var pan by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var pincode by rememberSaveable { mutableStateOf("") }
    var consentAccepted by rememberSaveable { mutableStateOf(false) }

    val quote = uiState.cibilQuote
    val consentVersion = quote?.consentVersion ?: Merchant247Validators.REQUIRED_CIBIL_CONSENT_VERSION
    val consentText = quote?.consentText
        ?: "I hereby authorize FinMoney and its bureau partner to fetch my CIBIL credit report using the PAN, DOB, and mobile number provided above."

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("m247_cibil_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "CIBIL Credit Report",
                subtitle = "Live Quote, cibil-v2 Consent & Bureau Score",
                onBack = onBack
            )
        }

        item {
            Merchant247FeedbackBanners(
                errorMessage = uiState.errorMessage,
                bannerMessage = uiState.bannerMessage,
                onDismiss = onDismissAlert
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = IndAmberLight),
                border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CIBIL Report Fee (Charge)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndAmber
                        )
                        Text(
                            text = quote?.let { "₹${String.format(Locale.US, "%.2f", it.totalDebitAmountRupees)} • $consentVersion" }
                                ?: "Tap refresh to fetch live quote ($consentVersion)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )
                    }
                    IconButton(onClick = onRefreshQuote, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh CIBIL quote", tint = IndAmber)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, IndBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Full Name (as per PAN)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_name")
                    )
                    OutlinedTextField(
                        value = dob,
                        onValueChange = { dob = it.take(10) },
                        label = { Text("Date of Birth (YYYY-MM-DD)") },
                        placeholder = { Text("1995-08-15") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_dob")
                    )
                    OutlinedTextField(
                        value = pan,
                        onValueChange = { pan = it.uppercase().take(10) },
                        label = { Text("PAN Number (e.g. ABCDE1234F)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_pan")
                    )
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it.filter(Char::isDigit).take(10) },
                        label = { Text("Mobile Number (10 digits)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_mobile")
                    )
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Full Residential Address") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_address")
                    )
                    OutlinedTextField(
                        value = pincode,
                        onValueChange = { pincode = it.filter(Char::isDigit).take(6) },
                        label = { Text("6-Digit Pincode") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_cibil_pincode")
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = IndBlueLight,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { consentAccepted = !consentAccepted }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Checkbox(
                                checked = consentAccepted,
                                onCheckedChange = { consentAccepted = it },
                                modifier = Modifier.testTag("m247_cibil_consent_checkbox")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = consentText,
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextPrimary,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onSubmitFetch(
                                CibilFetchRequest(
                                    fullName = fullName,
                                    dob = dob,
                                    pan = pan,
                                    mobile = mobile,
                                    address = address,
                                    pincode = pincode,
                                    consent = consentAccepted,
                                    consentVersion = consentVersion
                                )
                            )
                        },
                        enabled = !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("m247_cibil_submit_btn")
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Fetch CIBIL Report", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        uiState.lastCibilResult?.let { result ->
            item {
                val (bg, fg) = statusColors(result.status)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "CIBIL Status: ${result.status.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        result.creditScore?.let { score ->
                            Text(
                                text = "Credit Score: $score / 900",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = fg
                            )
                        }
                        Text(result.reportSummary, style = MaterialTheme.typography.bodySmall, color = fg)
                        if (result.transactionId.isNotBlank()) {
                            Text("Transaction ID: ${result.transactionId}", style = MaterialTheme.typography.labelSmall, color = fg)
                            if (!result.status.isTerminal) {
                                OutlinedButton(
                                    onClick = { onPollStatus(result.transactionId) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Poll CIBIL Status")
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
}
