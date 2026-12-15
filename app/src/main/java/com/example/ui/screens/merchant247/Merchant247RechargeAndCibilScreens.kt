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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

private val QUICK_RECHARGE_AMOUNTS = listOf(199, 239, 299, 349, 666)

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
    val defaultMobile = uiState.prefillMobileNumber.ifBlank { uiState.userDefaultMobile }
    var mobileNumber by rememberSaveable(defaultMobile) { mutableStateOf(defaultMobile) }
    var amountText by rememberSaveable(uiState.prefillAmountText) { mutableStateOf(uiState.prefillAmountText) }
    var regionCode by rememberSaveable { mutableStateOf("") }
    var lastAutoFetchedNumber by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(defaultMobile) {
        if (mobileNumber.isBlank() && defaultMobile.isNotBlank()) {
            mobileNumber = defaultMobile
        }
    }

    // Automatically fetch plans as soon as a valid 10-digit Indian mobile number is entered
    LaunchedEffect(mobileNumber, uiState.isConfigured) {
        if (uiState.isConfigured &&
            Merchant247Validators.isValidTenDigitMobile(mobileNumber) &&
            mobileNumber != lastAutoFetchedNumber &&
            uiState.mobilePlansResult?.number != mobileNumber
        ) {
            lastAutoFetchedNumber = mobileNumber
            onFetchPlans(mobileNumber)
        }
    }

    val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("m247_recharge_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Mobile Recharge",
                subtitle = "Instant prepaid recharge • Zero convenience fee",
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Select Operator",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )
                        IconButton(onClick = onRefreshOperators, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh operators", tint = IndBlue)
                        }
                    }

                    if (uiState.operators.isEmpty()) {
                        Text(
                            text = "Tap refresh to load mobile operators.",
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

                    // Popular quick-amount chips for effortless 1-tap selection
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(QUICK_RECHARGE_AMOUNTS) { quickAmt ->
                            FilterChip(
                                selected = amountText == quickAmt.toString(),
                                onClick = { amountText = quickAmt.toString() },
                                label = { Text("₹$quickAmt", fontWeight = FontWeight.SemiBold) }
                            )
                        }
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onFetchPlans(mobileNumber) },
                            enabled = !uiState.isLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("m247_recharge_plans_btn")
                        ) {
                            Text("Browse Plans")
                        }

                        Button(
                            onClick = {
                                onSubmitRecharge(
                                    mobileNumber,
                                    amountText,
                                    regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                )
                            },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.25f)
                                .height(50.dp)
                                .testTag("m247_recharge_pay_btn")
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = if (parsedAmount > 0.0) {
                                        "Pay ₹${String.format(Locale.US, "%.0f", parsedAmount)}"
                                    } else {
                                        "Recharge Now"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        val plans = uiState.mobilePlansResult?.plans.orEmpty()
        if (plans.isNotEmpty()) {
            item {
                Text(
                    text = "Tap Any Plan for 1-Click Recharge (${plans.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
            }
            items(plans.take(20)) { plan ->
                val amtStr = String.format(Locale.US, "%.0f", plan.amount)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            amountText = amtStr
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "₹$amtStr • ${plan.validity}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndTextPrimary
                            )
                            Text(
                                text = plan.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                        }
                        Button(
                            onClick = {
                                amountText = amtStr
                                val reg = plan.regionCode ?: regionCode.takeIf { it.isNotBlank() } ?: uiState.mobilePlansResult?.regionCode
                                onSubmitRecharge(mobileNumber, amtStr, reg)
                            },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("m247_plan_pay_$amtStr")
                        ) {
                            Text("Pay ₹$amtStr", fontWeight = FontWeight.Bold, color = Color.White)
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
                            Text("Ref: ${res.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        }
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
    var fullName by rememberSaveable(uiState.userDefaultName) { mutableStateOf(uiState.userDefaultName) }
    var dob by rememberSaveable { mutableStateOf("") }
    var pan by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable(uiState.userDefaultMobile) { mutableStateOf(uiState.userDefaultMobile) }
    var address by rememberSaveable { mutableStateOf("") }
    var pincode by rememberSaveable { mutableStateOf("") }
    var consentAccepted by rememberSaveable { mutableStateOf(false) }

    val quote = uiState.cibilQuote
    val consentVersion = quote?.consentVersion ?: Merchant247Validators.REQUIRED_CIBIL_CONSENT_VERSION
    val consentText = quote?.consentText
        ?: "I authorize FinMoney to fetch my official CIBIL credit score & report using the details entered above."

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("m247_cibil_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Credit Score Check",
                subtitle = "Official CIBIL score & detailed bureau report",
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
                            text = "Credit Report Fee",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndAmber
                        )
                        Text(
                            text = quote?.let { "₹${String.format(Locale.US, "%.2f", it.totalDebitAmountRupees)}" }
                                ?: "Tap refresh to check current fee",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )
                    }
                    IconButton(onClick = onRefreshQuote, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh credit report fee", tint = IndAmber)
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
                            Text("Check Credit Score", fontWeight = FontWeight.Bold)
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
                            text = "Report Status: ${result.status.label}",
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
                            Text("Ref: ${result.transactionId}", style = MaterialTheme.typography.labelSmall, color = fg)
                            if (!result.status.isTerminal) {
                                OutlinedButton(
                                    onClick = { onPollStatus(result.transactionId) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Refresh Report Status")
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
