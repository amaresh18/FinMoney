@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.banksathi.BankSathiLeadRequest
import com.example.banksathi.BankSathiLeadSubmissionState
import com.example.banksathi.BankSathiProductDetail
import com.example.banksathi.BankSathiProductDetailUiState
import com.example.banksathi.BankSathiProductSummary
import com.example.banksathi.BankSathiServiceDetailUiState
import com.example.banksathi.BankSathiServiceType
import com.example.banksathi.BankSathiViewModel
import com.example.data.model.UserProfile
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueDark
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndCardSecondary
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedDark
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary

@Composable
fun BankSathiServiceDetailScreen(
    service: BankSathiServiceType,
    viewModel: BankSathiViewModel,
    userProfile: UserProfile?,
    onBack: () -> Unit,
    onLaunchExternalUrl: (String) -> Unit
) {
    val detailState by viewModel.serviceDetailState.collectAsStateWithLifecycle()
    val productDetailState by viewModel.productDetailState.collectAsStateWithLifecycle()
    val leadSubmissionState by viewModel.leadSubmissionState.collectAsStateWithLifecycle()

    var productFilter by remember(service) { mutableStateOf("") }
    var leadFormProduct by remember(service) { mutableStateOf<BankSathiProductSummary?>(null) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .testTag("banksathi_detail_root_${service.id}"),
        contentAlignment = Alignment.TopCenter
    ) {
        val width = maxWidth
        val horizontalPadding = when {
            width < 360.dp -> 12.dp
            width < 600.dp -> 16.dp
            else -> 24.dp
        }
        val productColumns = if (width >= 720.dp) 2 else 1

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 920.dp),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 12.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "detail_header") {
                ServiceDetailHeaderCard(
                    service = service,
                    compact = width < 360.dp,
                    onBack = onBack,
                    onRefresh = {
                        viewModel.openService(
                            service = service,
                            forceRefresh = true,
                            customerName = userProfile?.name,
                            customerMobile = userProfile?.phoneNumber,
                            customerEmail = userProfile?.email
                        )
                    }
                )
            }

            when (val state = detailState) {
                is BankSathiServiceDetailUiState.Idle,
                is BankSathiServiceDetailUiState.Loading -> {
                    item(key = "loading_state") {
                        ServiceLoadingCard(service = service)
                    }
                }

                is BankSathiServiceDetailUiState.SetupRequired -> {
                    item(key = "setup_required_state") {
                        SetupRequiredCard(
                            service = service,
                            missingSecrets = state.missingSecrets,
                            advisorWidgetUrl = state.advisorWidgetUrl,
                            onLaunchExternalUrl = onLaunchExternalUrl
                        )
                    }
                }

                is BankSathiServiceDetailUiState.Error -> {
                    item(key = "error_state") {
                        ServiceErrorCard(
                            title = state.title,
                            message = state.message,
                            isAuthOrWhitelistIssue = state.isAuthOrWhitelistIssue,
                            advisorWidgetUrl = state.advisorWidgetUrl,
                            onRetry = {
                                viewModel.openService(
                                    service = service,
                                    forceRefresh = true,
                                    customerName = userProfile?.name,
                                    customerMobile = userProfile?.phoneNumber,
                                    customerEmail = userProfile?.email
                                )
                            },
                            onLaunchExternalUrl = onLaunchExternalUrl
                        )
                    }
                }

                is BankSathiServiceDetailUiState.Empty -> {
                    item(key = "empty_state") {
                        ServiceEmptyCard(
                            service = service,
                            message = state.message,
                            advisorWidgetUrl = state.advisorWidgetUrl,
                            onRefresh = {
                                viewModel.openService(
                                    service = service,
                                    forceRefresh = true,
                                    customerName = userProfile?.name,
                                    customerMobile = userProfile?.phoneNumber,
                                    customerEmail = userProfile?.email
                                )
                            },
                            onLaunchExternalUrl = onLaunchExternalUrl
                        )
                    }
                }

                is BankSathiServiceDetailUiState.Success -> {
                    val filteredProducts = state.products.filter { prod ->
                        val q = productFilter.trim().lowercase()
                        q.isBlank() ||
                            prod.name.lowercase().contains(q) ||
                            prod.bankOrPartnerName.lowercase().contains(q) ||
                            prod.highlights.any { it.lowercase().contains(q) }
                    }

                    item(key = "offers_toolbar") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${state.resolvedCategoryName} Offers",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = IndNavyHeader,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    color = IndGreenLight,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "${filteredProducts.size} Live",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndGreenDark,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (state.products.size > 3) {
                                OutlinedTextField(
                                    value = productFilter,
                                    onValueChange = { productFilter = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("Filter ${service.title.lowercase()} by bank or feature...") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Search, contentDescription = null, tint = IndTextSecondary)
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = IndSurface,
                                        unfocusedContainerColor = IndSurface,
                                        focusedBorderColor = IndBlue,
                                        unfocusedBorderColor = IndBorder
                                    )
                                )
                            }
                        }
                    }

                    val rows = filteredProducts.chunked(productColumns)
                    items(
                        items = rows,
                        key = { row -> row.joinToString("_") { it.id } }
                    ) { rowProducts ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowProducts.forEach { product ->
                                BankSathiProductCard(
                                    service = service,
                                    product = product,
                                    onViewDetails = { viewModel.openProductDetail(service, product) },
                                    onApplyNow = {
                                        viewModel.resetLeadSubmissionState()
                                        leadFormProduct = product
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(productColumns - rowProducts.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (productDetailState !is BankSathiProductDetailUiState.Idle) {
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissProductDetail() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IndSurface
        ) {
            ProductDetailSheetContent(
                service = service,
                state = productDetailState,
                onApplyNow = { productSummary ->
                    viewModel.dismissProductDetail()
                    viewModel.resetLeadSubmissionState()
                    leadFormProduct = productSummary
                }
            )
        }
    }

    val activeLeadProduct = leadFormProduct
    if (activeLeadProduct != null) {
        ModalBottomSheet(
            onDismissRequest = {
                leadFormProduct = null
                viewModel.resetLeadSubmissionState()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IndSurface
        ) {
            LeadSubmissionSheetContent(
                service = service,
                product = activeLeadProduct,
                userProfile = userProfile,
                submissionState = leadSubmissionState,
                onSubmit = { request -> viewModel.submitLead(request) },
                onOpenCampaignUrl = { url -> onLaunchExternalUrl(url) },
                onClose = {
                    leadFormProduct = null
                    viewModel.resetLeadSubmissionState()
                }
            )
        }
    }
}

@Composable
private fun ServiceDetailHeaderCard(
    service: BankSathiServiceType,
    compact: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = com.example.ui.theme.MidnightHeroGradient
                    )
                )
                .padding(if (compact) 14.dp else 18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .testTag("banksathi_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to Services",
                            tint = Color.White
                        )
                    }

                    Surface(
                        color = service.accentColor.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                    ) {
                        Text(
                            text = "BankSathi • ${service.badgeLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .testTag("banksathi_detail_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Offers",
                            tint = Color.White
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (compact) 48.dp else 56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(service.containerColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = service.icon,
                            contentDescription = service.title,
                            tint = service.accentColor,
                            modifier = Modifier.size(if (compact) 26.dp else 30.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = service.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = service.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f),
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceLoadingCard(service: BankSathiServiceType) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_loading_card")
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(
                color = service.accentColor,
                strokeWidth = 3.dp
            )
            Text(
                text = "Fetching live ${service.title} from BankSathi...",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = IndTextPrimary
            )
            Text(
                text = "Retrieving partner offers, eligibility criteria, fees, and commission tracking links.",
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary
            )
        }
    }
}

@Composable
private fun SetupRequiredCard(
    service: BankSathiServiceType,
    missingSecrets: List<String>,
    advisorWidgetUrl: String?,
    onLaunchExternalUrl: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_setup_required_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(IndAmberLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = IndAmber,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.banksathi_setup_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary
                    )
                    Text(
                        text = "Live ${service.title} API integration ready",
                        style = MaterialTheme.typography.labelMedium,
                        color = IndTextSecondary
                    )
                }
            }

            Text(
                text = stringResource(R.string.banksathi_setup_body),
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary,
                lineHeight = 19.sp
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = IndCardSecondary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Secrets to configure in AI Studio Secrets panel:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader
                    )
                    missingSecrets.forEach { secretName ->
                        Text(
                            text = "• $secretName",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = IndBlue
                        )
                    }
                    Text(
                        text = "• BANKSATHI_BASE_URL (optional HTTPS proxy or BankSathi B2B URL)",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextSecondary
                    )
                }
            }

            if (!advisorWidgetUrl.isNullOrBlank()) {
                Button(
                    onClick = { onLaunchExternalUrl(advisorWidgetUrl) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = IndGreen,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("banksathi_setup_open_portal_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open ${service.shortTitle} Partner Portal", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ServiceErrorCard(
    title: String,
    message: String,
    isAuthOrWhitelistIssue: Boolean,
    advisorWidgetUrl: String?,
    onRetry: () -> Unit,
    onLaunchExternalUrl: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndRed.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_error_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(IndRedLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = IndRedDark,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary,
                lineHeight = 19.sp
            )

            if (isAuthOrWhitelistIssue) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndAmberLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tip: BankSathi B2B requires IP whitelisting. In production, route BANKSATHI_BASE_URL through a static-IP backend proxy.",
                        style = MaterialTheme.typography.labelSmall,
                        color = IndNavyHeader,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banksathi_retry_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.banksathi_retry), fontWeight = FontWeight.Bold)
                }

                if (!advisorWidgetUrl.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { onLaunchExternalUrl(advisorWidgetUrl) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.banksathi_open_widget))
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceEmptyCard(
    service: BankSathiServiceType,
    message: String,
    advisorWidgetUrl: String?,
    onRefresh: () -> Unit,
    onLaunchExternalUrl: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_empty_card")
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "No Active ${service.title} Offers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = IndTextSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Refresh")
                }
                if (!advisorWidgetUrl.isNullOrBlank()) {
                    Button(
                        onClick = { onLaunchExternalUrl(advisorWidgetUrl) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndGreen, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.banksathi_open_widget), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun BankSathiProductCard(
    service: BankSathiServiceType,
    product: BankSathiProductSummary,
    onViewDetails: () -> Unit,
    onApplyNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, IndBorder),
        modifier = modifier.testTag("banksathi_product_${product.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(service.containerColor)
                        .border(1.dp, IndBorder, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!product.logoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = product.logoUrl,
                            contentDescription = product.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                        )
                    } else {
                        Icon(
                            imageVector = service.icon,
                            contentDescription = product.name,
                            tint = service.accentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = product.bankOrPartnerName,
                        style = MaterialTheme.typography.labelMedium,
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!product.commissionLabel.isNullOrBlank()) {
                    Surface(
                        color = IndGreenLight,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = product.commissionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndGreenDark,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            val chips = buildList {
                product.interestRate?.let { add("Rate: $it") }
                product.joiningFee?.let { add("Joining: $it") }
                product.annualFee?.let { add("Annual: $it") }
                product.approvalTime?.let { add("TAT: $it") }
            }
            if (chips.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chips.forEach { label ->
                        Surface(
                            color = IndCardSecondary,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = IndNavyHeader,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (product.highlights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    product.highlights.take(3).forEach { point ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = IndGreen,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(14.dp)
                            )
                            Text(
                                text = point,
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onViewDetails,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, IndBlue),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("banksathi_view_details_${product.id}")
                ) {
                    Text(
                        text = stringResource(R.string.banksathi_view_details),
                        color = IndBlue,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onApplyNow,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = IndBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("banksathi_apply_${product.id}")
                ) {
                    Text(
                        text = stringResource(R.string.banksathi_apply_now),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ProductDetailSheetContent(
    service: BankSathiServiceType,
    state: BankSathiProductDetailUiState,
    onApplyNow: (BankSathiProductSummary) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (state) {
            is BankSathiProductDetailUiState.Idle,
            is BankSathiProductDetailUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = service.accentColor)
                        Text(
                            text = "Fetching full product details from BankSathi...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = IndTextSecondary
                        )
                    }
                }
            }

            is BankSathiProductDetailUiState.Error -> {
                Text(
                    text = state.fallbackSummary.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = IndNavyHeader
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = IndRedLight,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = IndRedDark,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Button(
                    onClick = { onApplyNow(state.fallbackSummary) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Proceed to Apply & Track", fontWeight = FontWeight.Bold)
                }
            }

            is BankSathiProductDetailUiState.Success -> {
                val detail: BankSathiProductDetail = state.detail
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(service.containerColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!detail.logoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = detail.logoUrl,
                                contentDescription = detail.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp)
                            )
                        } else {
                            Icon(service.icon, contentDescription = null, tint = service.accentColor)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = detail.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = IndNavyHeader
                        )
                        Text(
                            text = detail.bankOrPartnerName,
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary
                        )
                    }
                }

                if (detail.description.isNotBlank()) {
                    Text(
                        text = detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IndTextPrimary,
                        lineHeight = 20.sp
                    )
                }

                val metrics = listOfNotNull(
                    detail.commissionLabel?.let { "Partner Payout" to it },
                    detail.interestRate?.let { "Interest / APR" to it },
                    detail.joiningFee?.let { "Joining / Processing" to it },
                    detail.annualFee?.let { "Annual / Renewal" to it },
                    detail.tenureRange?.let { "Tenure" to it },
                    detail.minIncomeOrEligibility?.let { "Eligibility" to it }
                )
                if (metrics.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        metrics.forEach { (k, v) ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndCardSecondary
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(k, style = MaterialTheme.typography.labelSmall, color = IndTextMuted)
                                    Text(v, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = IndNavyHeader)
                                }
                            }
                        }
                    }
                }

                DetailBulletSection("Key Benefits & Features", detail.features)
                DetailBulletSection("Eligibility Criteria", detail.eligibilityCriteria)
                DetailBulletSection("Required Documents", detail.requiredDocuments)
                DetailBulletSection("How to Apply", detail.stepsToApply)

                if (!detail.termsSummary.isNullOrBlank()) {
                    HorizontalDivider(color = IndBorder)
                    Text(
                        text = detail.termsSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextMuted
                    )
                }

                Button(
                    onClick = {
                        onApplyNow(
                            BankSathiProductSummary(
                                id = detail.productId,
                                categoryId = detail.categoryId,
                                name = detail.name,
                                bankOrPartnerName = detail.bankOrPartnerName,
                                logoUrl = detail.logoUrl,
                                commissionLabel = detail.commissionLabel,
                                directCampaignUrl = detail.directCampaignUrl
                            )
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("banksathi_detail_sheet_apply_button")
                ) {
                    Text("Apply & Track Commission", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DetailBulletSection(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = IndNavyHeader
        )
        items.forEach { item ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = IndGreen,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(15.dp)
                )
                Text(
                    text = item,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextPrimary,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun LeadSubmissionSheetContent(
    service: BankSathiServiceType,
    product: BankSathiProductSummary,
    userProfile: UserProfile?,
    submissionState: BankSathiLeadSubmissionState,
    onSubmit: (BankSathiLeadRequest) -> Unit,
    onOpenCampaignUrl: (String) -> Unit,
    onClose: () -> Unit
) {
    var fullName by remember(product.id) { mutableStateOf(userProfile?.name.orEmpty().takeIf { it != "Signed Out" }.orEmpty()) }
    var mobile by remember(product.id) { mutableStateOf(userProfile?.phoneNumber.orEmpty()) }
    var email by remember(product.id) { mutableStateOf(userProfile?.email.orEmpty()) }
    var pan by remember(product.id) { mutableStateOf("") }
    var pincode by remember(product.id) { mutableStateOf("") }
    var loanAmountText by remember(product.id) { mutableStateOf(if (service.requiresLoanAmount) "100000" else "") }

    val fieldErrors = (submissionState as? BankSathiLeadSubmissionState.ValidationError)?.fieldErrors.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Apply for ${product.name}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = IndNavyHeader
        )
        Text(
            text = "Creates a verified BankSathi partner lead so your application and commission are tracked automatically.",
            style = MaterialTheme.typography.bodySmall,
            color = IndTextSecondary
        )

        if (submissionState is BankSathiLeadSubmissionState.Success) {
            val lead = submissionState.lead
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = IndGreenLight,
                border = BorderStroke(1.dp, IndGreen),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("banksathi_lead_success_banner")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Lead Created Successfully",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndGreenDark
                    )
                    Text(
                        text = "Tracking Code: ${lead.leadCode}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = IndNavyHeader
                    )
                    Text(
                        text = "Complete your application on the partner portal to finalize verification and commission tracking.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextPrimary
                    )
                }
            }

            Button(
                onClick = { onOpenCampaignUrl(lead.campaignUrl) },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = IndGreen, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("banksathi_open_campaign_url_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Continue to Partner Application", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onClose,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Done")
            }
            return
        }

        if (submissionState is BankSathiLeadSubmissionState.Error) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = IndRedLight,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = submissionState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndRedDark,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it },
            label = { Text("Full Name *") },
            isError = fieldErrors.containsKey("fullName"),
            supportingText = fieldErrors["fullName"]?.let { err -> { Text(err) } },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("banksathi_lead_name_input")
        )

        OutlinedTextField(
            value = mobile,
            onValueChange = { mobile = it.filter { ch -> ch.isDigit() || ch == '+' }.take(13) },
            label = { Text("10-Digit Mobile Number *") },
            isError = fieldErrors.containsKey("mobileNumber"),
            supportingText = fieldErrors["mobileNumber"]?.let { err -> { Text(err) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("banksathi_lead_mobile_input")
        )

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email Address *") },
            isError = fieldErrors.containsKey("email"),
            supportingText = fieldErrors["email"]?.let { err -> { Text(err) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("banksathi_lead_email_input")
        )

        if (service.requiresLoanAmount) {
            OutlinedTextField(
                value = loanAmountText,
                onValueChange = { loanAmountText = it.filter { ch -> ch.isDigit() }.take(9) },
                label = { Text("Required Loan Amount (₹) *") },
                isError = fieldErrors.containsKey("requiredAmount"),
                supportingText = fieldErrors["requiredAmount"]?.let { err -> { Text(err) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("banksathi_lead_amount_input")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = pan,
                onValueChange = { pan = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(10) },
                label = { Text("PAN (Optional)") },
                isError = fieldErrors.containsKey("panNumber"),
                supportingText = fieldErrors["panNumber"]?.let { err -> { Text(err) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = pincode,
                onValueChange = { pincode = it.filter { ch -> ch.isDigit() }.take(6) },
                label = { Text("Pincode") },
                isError = fieldErrors.containsKey("pincode"),
                supportingText = fieldErrors["pincode"]?.let { err -> { Text(err) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
        }

        val isSubmitting = submissionState is BankSathiLeadSubmissionState.Submitting
        Button(
            onClick = {
                onSubmit(
                    BankSathiLeadRequest(
                        fullName = fullName,
                        mobileNumber = mobile,
                        email = email,
                        panNumber = pan,
                        pincode = pincode,
                        requiredAmount = loanAmountText.toLongOrNull() ?: 0L,
                        productId = product.id,
                        categoryId = product.categoryId,
                        productName = product.name,
                        serviceType = service
                    )
                )
            },
            enabled = !isSubmitting,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndBlue, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("banksathi_submit_lead_button")
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
                Spacer(Modifier.width(10.dp))
                Text("Creating Tracked Lead...", fontWeight = FontWeight.Bold)
            } else {
                Text("Submit & Open Partner Offer", fontWeight = FontWeight.Bold)
            }
        }
    }
}
