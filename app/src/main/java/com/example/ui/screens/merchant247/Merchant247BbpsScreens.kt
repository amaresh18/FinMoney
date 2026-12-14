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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.merchant247.BbpsBiller
import com.example.merchant247.BbpsCategory
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.OfflineBbpsCategory
import com.example.merchant247.OfflineBbpsProvider
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import java.util.Locale

@Composable
fun BbpsBillPayScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onSelectCategory: (BbpsCategory) -> Unit,
    onSearchBillers: (String) -> Unit,
    onSelectBiller: (BbpsBiller) -> Unit,
    onFetchBill: (String, Map<String, String>) -> Unit,
    onPayBill: (String, String, String?, Map<String, String>, String) -> Unit,
    onDismissAlert: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var mobileNumber by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var customerPan by rememberSaveable { mutableStateOf("") }
    var manualRequestId by rememberSaveable { mutableStateOf("") }
    val paramValues = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(uiState.bbpsFetchResult) {
        uiState.bbpsFetchResult?.billAmount?.let { fetched ->
            if (fetched > 0.0) amountText = String.format(Locale.US, "%.2f", fetched)
        }
    }

    val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0
    val panMandatory = parsedAmount > Merchant247Validators.BBPS_PAN_THRESHOLD_AMOUNT

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("m247_bbps_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "BBPS Bill Pay",
                subtitle = "NPCI Online Bharat Bill Payment (Commission)",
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

        if (uiState.bbpsCategories.isNotEmpty()) {
            item {
                Text(
                    text = "1. Select Category",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uiState.bbpsCategories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = uiState.selectedBbpsCategory?.id == cat.id,
                            onClick = { onSelectCategory(cat) },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search biller") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("m247_bbps_search_input")
                )
                Button(
                    onClick = { onSearchBillers(searchQuery) },
                    enabled = !uiState.isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("m247_bbps_search_btn")
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search billers")
                }
            }
        }

        if (uiState.bbpsBillers.isNotEmpty()) {
            item {
                Text(
                    text = "2. Choose Biller (${uiState.bbpsBillers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
            }
            items(uiState.bbpsBillers.take(12), key = { it.billerId }) { biller ->
                val selected = uiState.selectedBbpsBiller?.billerId == biller.billerId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectBiller(biller) }
                        .testTag("m247_biller_${biller.billerId}"),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) IndBlueLight else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, if (selected) IndBlue else IndBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = biller.billerName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndTextPrimary
                        )
                        Text(
                            text = "ID: ${biller.billerId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndTextSecondary
                        )
                    }
                }
            }
        }

        if (uiState.selectedBbpsBiller != null) {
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
                        Text(
                            text = "3. Bill Details — ${uiState.selectedBbpsBiller.billerName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )

                        OutlinedTextField(
                            value = mobileNumber,
                            onValueChange = { mobileNumber = it.filter(Char::isDigit).take(10) },
                            label = { Text("Customer Mobile Number (10 digits)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("m247_bbps_mobile_input")
                        )

                        val paramSpecs = uiState.bbpsBillerInfo?.inputParams.orEmpty()
                        if (paramSpecs.isEmpty()) {
                            OutlinedTextField(
                                value = paramValues["Consumer Number"].orEmpty(),
                                onValueChange = { paramValues["Consumer Number"] = it },
                                label = { Text("Consumer / Account Number") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("m247_bbps_consumer_input")
                            )
                        } else {
                            paramSpecs.forEach { spec ->
                                OutlinedTextField(
                                    value = paramValues[spec.paramName].orEmpty(),
                                    onValueChange = { paramValues[spec.paramName] = it },
                                    label = {
                                        Text(spec.paramName + if (spec.isOptional) " (Optional)" else " *")
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { onFetchBill(mobileNumber, paramValues.toMap()) },
                            enabled = !uiState.isLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("m247_bbps_fetch_btn")
                        ) {
                            Text("Fetch Live Bill")
                        }

                        uiState.bbpsFetchResult?.let { fetched ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = IndBlueLight,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Fetched Bill Summary",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = IndBlue
                                    )
                                    if (fetched.customerName.isNotBlank()) {
                                        Text("Customer: ${fetched.customerName}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (fetched.billNumber.isNotBlank()) {
                                        Text("Bill No: ${fetched.billNumber}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (fetched.dueDate.isNotBlank()) {
                                        Text("Due Date: ${fetched.dueDate}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text("Request ID: ${fetched.requestId}", style = MaterialTheme.typography.labelSmall, color = IndTextSecondary)
                                }
                            }
                        }

                        if (uiState.bbpsFetchResult == null) {
                            OutlinedTextField(
                                value = manualRequestId,
                                onValueChange = { manualRequestId = it },
                                label = { Text("Request ID (auto-filled after bill fetch)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            label = { Text("Amount (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("m247_bbps_amount_input")
                        )

                        if (panMandatory || customerPan.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndAmberLight,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "PAN is mandatory for BBPS bill payments above ₹50,000 (omitted automatically for lower amounts).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndAmber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            OutlinedTextField(
                                value = customerPan,
                                onValueChange = { customerPan = it.uppercase().take(10) },
                                label = { Text("Customer PAN (e.g. ABCDE1234F)") },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("m247_bbps_pan_input")
                            )
                        }

                        Button(
                            onClick = {
                                onPayBill(
                                    mobileNumber,
                                    amountText,
                                    customerPan.takeIf { it.isNotBlank() },
                                    paramValues.toMap(),
                                    manualRequestId
                                )
                            },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("m247_bbps_pay_btn")
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Pay BBPS Bill", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        uiState.lastBbpsPaymentResult?.let { result ->
            item {
                val (bg, fg) = statusColors(result.status)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "BBPS Payment ${result.status.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        Text("Transaction ID: ${result.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        Text("Amount: ₹${String.format(Locale.US, "%.2f", result.amount)}", style = MaterialTheme.typography.bodySmall, color = fg)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
}

@Composable
fun HighCommissionBbpsScreen(
    uiState: Merchant247UiState,
    onBack: () -> Unit,
    onSelectCategory: (OfflineBbpsCategory) -> Unit,
    onSearchProviders: (String) -> Unit,
    onSelectProvider: (OfflineBbpsProvider) -> Unit,
    onFetchBill: (List<Pair<String, String>>) -> Unit,
    onPayBill: (List<Pair<String, String>>, String, String, String) -> Unit,
    onDismissAlert: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var latitude by rememberSaveable { mutableStateOf("17.3850") }
    var longitude by rememberSaveable { mutableStateOf("78.4867") }
    val paramValues = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(uiState.offlineFetchResult) {
        uiState.offlineFetchResult?.billAmount?.let { fetched ->
            if (fetched > 0.0) amountText = String.format(Locale.US, "%.2f", fetched)
        }
    }

    fun collectOrderedParams(): List<Pair<String, String>> {
        val specs = uiState.offlineProviderParams?.customerParams.orEmpty()
        return if (specs.isEmpty()) {
            paramValues.entries.map { it.key to it.value }
        } else {
            specs.map { it.name to paramValues[it.name].orEmpty() }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("m247_offline_bbps_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "High Commission BBPS",
                subtitle = "Offline BBPS Bill Payments (High Commission)",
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

        if (uiState.offlineCategories.isNotEmpty()) {
            item {
                Text(
                    text = "1. Select Category",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uiState.offlineCategories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = uiState.selectedOfflineCategory?.id == cat.id,
                            onClick = { onSelectCategory(cat) },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search provider") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onSearchProviders(searchQuery) },
                    enabled = !uiState.isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                    modifier = Modifier.height(54.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search providers")
                }
            }
        }

        if (uiState.offlineProviders.isNotEmpty()) {
            item {
                Text(
                    text = "2. Choose Provider (${uiState.offlineProviders.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
            }
            items(uiState.offlineProviders.take(12), key = { it.id }) { provider ->
                val selected = uiState.selectedOfflineProvider?.id == provider.id
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProvider(provider) }
                        .testTag("m247_offline_provider_${provider.id}"),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) IndBlueLight else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, if (selected) IndBlue else IndBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndTextPrimary
                        )
                        Text(
                            text = "Provider ID: ${provider.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndTextSecondary
                        )
                    }
                }
            }
        }

        if (uiState.selectedOfflineProvider != null) {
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
                        Text(
                            text = "3. Payment Details — ${uiState.selectedOfflineProvider.name}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary
                        )

                        val specs = uiState.offlineProviderParams?.customerParams.orEmpty()
                        if (specs.isEmpty()) {
                            OutlinedTextField(
                                value = paramValues["consumer_number"].orEmpty(),
                                onValueChange = { paramValues["consumer_number"] = it },
                                label = { Text("Consumer / Account Number") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            specs.forEach { spec ->
                                OutlinedTextField(
                                    value = paramValues[spec.name].orEmpty(),
                                    onValueChange = { paramValues[spec.name] = it },
                                    label = { Text(spec.displayName + if (spec.required) " *" else "") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        if (uiState.offlineProviderParams?.fetchRequired != false) {
                            OutlinedButton(
                                onClick = { onFetchBill(collectOrderedParams()) },
                                enabled = !uiState.isLoading,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("m247_offline_fetch_btn")
                            ) {
                                Text("Fetch Bill")
                            }
                        }

                        uiState.offlineFetchResult?.let { fetched ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = IndBlueLight,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Fetched Bill", fontWeight = FontWeight.Bold, color = IndBlue)
                                    if (fetched.customerName.isNotBlank()) {
                                        Text("Customer: ${fetched.customerName}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (fetched.dueDate.isNotBlank()) {
                                        Text("Due Date: ${fetched.dueDate}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            label = { Text("Amount (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("m247_offline_amount_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = latitude,
                                onValueChange = { latitude = it },
                                label = { Text("Latitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = longitude,
                                onValueChange = { longitude = it },
                                label = { Text("Longitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = { onPayBill(collectOrderedParams(), amountText, latitude, longitude) },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("m247_offline_pay_btn")
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Pay High-Commission Bill", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        uiState.lastOfflinePaymentResult?.let { res ->
            item {
                val (bg, fg) = statusColors(res.status)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Offline BBPS ${res.status.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        Text("Client ID: ${res.clientId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        if (res.transactionId.isNotBlank()) {
                            Text("Transaction ID: ${res.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
}

@Composable
internal fun ServiceTopHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(48.dp)
                .testTag("m247_service_back_btn")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.m247_back),
                tint = IndTextPrimary
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary
            )
        }
    }
}
