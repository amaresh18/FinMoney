@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.screens

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.banksathi.BankSathiConfig
import com.example.banksathi.BankSathiServiceType
import com.example.banksathi.BankSathiTrackedLead
import com.example.banksathi.BankSathiViewModel
import com.example.data.model.UserProfile
import com.example.ui.FinMoneyViewModel
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBackground
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueDark
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
import com.example.ui.theme.IndRedLight
import com.example.ui.theme.IndSurface
import com.example.ui.theme.IndTextMuted
import com.example.ui.theme.IndTextPrimary
import com.example.ui.theme.IndTextSecondary
import com.example.ui.theme.StatusApprovedBg
import com.example.ui.theme.StatusApprovedText
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusRejectedBg
import com.example.ui.theme.StatusRejectedText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BankSathiServicesScreen(
    finMoneyViewModel: FinMoneyViewModel,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val bankSathiViewModel: BankSathiViewModel = viewModel(
        factory = remember(application) { BankSathiViewModel.Factory(application) }
    )
    val userProfile by finMoneyViewModel.userProfile.collectAsStateWithLifecycle()

    BankSathiServicesContent(
        viewModel = bankSathiViewModel,
        userProfile = userProfile,
        onBack = onBack,
        onLaunchExternalUrl = { url -> openSafeExternalUrl(context, url) }
    )
}

@Composable
fun BankSathiServicesContent(
    viewModel: BankSathiViewModel,
    userProfile: UserProfile?,
    onBack: () -> Unit = {},
    onLaunchExternalUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val selectedService by viewModel.selectedService.collectAsStateWithLifecycle()
    val trackedLeads by viewModel.trackedLeads.collectAsStateWithLifecycle()
    val refreshingLeadCode by viewModel.refreshingLeadCode.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBannerMessage.collectAsStateWithLifecycle()

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            Toast.makeText(context, statusBanner, Toast.LENGTH_SHORT).show()
            viewModel.clearStatusBanner()
        }
    }

    if (selectedService != null) {
        BackHandler {
            viewModel.closeServiceDetail()
        }
    } else {
        BackHandler {
            onBack()
        }
    }

    Crossfade(
        targetState = selectedService,
        label = "BankSathiScreenTransition"
    ) { activeService ->
        if (activeService != null) {
            BankSathiServiceDetailScreen(
                service = activeService,
                viewModel = viewModel,
                userProfile = userProfile,
                onBack = { viewModel.closeServiceDetail() },
                onLaunchExternalUrl = onLaunchExternalUrl
            )
        } else {
            BankSathiHubScreen(
                config = viewModel.config,
                trackedLeads = trackedLeads,
                refreshingLeadCode = refreshingLeadCode,
                portalUrl = viewModel.buildAdvisorWidgetUrl(
                    customerName = userProfile?.name,
                    customerMobile = userProfile?.phoneNumber,
                    customerEmail = userProfile?.email
                ),
                onServiceClick = { service ->
                    viewModel.openService(
                        service = service,
                        customerName = userProfile?.name,
                        customerMobile = userProfile?.phoneNumber,
                        customerEmail = userProfile?.email
                    )
                },
                onRefreshLeadStatus = { leadCode -> viewModel.refreshLeadStatus(leadCode) },
                onLaunchExternalUrl = onLaunchExternalUrl
            )
        }
    }
}

@Composable
private fun BankSathiHubScreen(
    config: BankSathiConfig,
    trackedLeads: List<BankSathiTrackedLead>,
    refreshingLeadCode: String?,
    portalUrl: String?,
    onServiceClick: (BankSathiServiceType) -> Unit,
    onRefreshLeadStatus: (String) -> Unit,
    onLaunchExternalUrl: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredServices = remember(searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) {
            BankSathiServiceType.entries
        } else {
            BankSathiServiceType.entries.filter { svc ->
                svc.title.lowercase().contains(q) ||
                    svc.tagline.lowercase().contains(q) ||
                    svc.badgeLabel.lowercase().contains(q) ||
                    svc.matchKeywords.any { it.contains(q) }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(IndBackground)
            .testTag("banksathi_hub_root"),
        contentAlignment = Alignment.TopCenter
    ) {
        val width = maxWidth
        val horizontalPadding = when {
            width < 360.dp -> 12.dp
            width < 600.dp -> 16.dp
            else -> 24.dp
        }
        val columns = when {
            width < 540.dp -> 2
            width < 780.dp -> 3
            else -> 4
        }
        val gridSpacing = if (width < 360.dp) 10.dp else 12.dp
        val iconBadgeSize = if (width < 360.dp) 42.dp else 48.dp
        val chunkedRows = remember(filteredServices, columns) {
            filteredServices.chunked(columns)
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 920.dp),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 14.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "hero_banner") {
                BankSathiHeroBanner(
                    config = config,
                    trackedLeadsCount = trackedLeads.size,
                    portalUrl = portalUrl,
                    compact = width < 360.dp,
                    onLaunchExternalUrl = onLaunchExternalUrl
                )
            }

            item(key = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("banksathi_search_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.banksathi_search_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = IndTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search Services",
                            tint = IndTextSecondary
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("banksathi_search_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear Search",
                                    tint = IndTextSecondary
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = IndSurface,
                        unfocusedContainerColor = IndSurface,
                        focusedBorderColor = IndBlue,
                        unfocusedBorderColor = IndBorder,
                        focusedTextColor = IndTextPrimary,
                        unfocusedTextColor = IndTextPrimary
                    )
                )
            }

            item(key = "services_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.banksathi_all_services_heading),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = IndBlueLight,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "${filteredServices.size} Categories",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = IndBlue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (chunkedRows.isEmpty()) {
                item(key = "empty_search") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = IndSurface,
                        border = BorderStroke(1.dp, IndBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No matching BankSathi service found",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = IndTextPrimary
                            )
                            Text(
                                text = "Try searching for Personal Loans, Credit Cards, Bank Accounts, Insurance, Investments, or Demat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                            TextButton(onClick = { searchQuery = "" }) {
                                Text("Show All Services", color = IndBlue, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                items(
                    items = chunkedRows,
                    key = { row -> row.joinToString("_") { it.id } }
                ) { rowServices ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(gridSpacing)
                    ) {
                        rowServices.forEach { service ->
                            BankSathiServiceCard(
                                service = service,
                                iconBadgeSize = iconBadgeSize,
                                compact = width < 360.dp,
                                onClick = { onServiceClick(service) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                        repeat(columns - rowServices.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (trackedLeads.isNotEmpty()) {
                item(key = "leads_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.banksathi_tracked_leads_heading),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IndNavyHeader,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${trackedLeads.size} Active",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = IndGreenDark
                        )
                    }
                }

                items(
                    items = trackedLeads,
                    key = { it.leadCode }
                ) { lead ->
                    TrackedLeadCard(
                        lead = lead,
                        isRefreshing = refreshingLeadCode == lead.leadCode,
                        onRefreshStatus = { onRefreshLeadStatus(lead.leadCode) },
                        onOpenLink = { onLaunchExternalUrl(lead.campaignUrl) }
                    )
                }
            }

            item(key = "partner_disclosure") {
                PartnerDisclosureCard()
            }
        }
    }
}

@Composable
private fun BankSathiHeroBanner(
    config: BankSathiConfig,
    trackedLeadsCount: Int,
    portalUrl: String?,
    compact: Boolean,
    onLaunchExternalUrl: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_hero_banner")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(IndNavyHeader, IndBlueDark, IndBlue)
                    )
                )
                .padding(horizontal = if (compact) 16.dp else 20.dp, vertical = if (compact) 16.dp else 20.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = Color(0xFFFDE68A),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "BankSathi Partner Hub",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val statusColor = if (config.isAnyIntegrationConfigured) IndGreen else IndAmber
                    val statusLabel = when {
                        config.isB2bApiConfigured -> "Live API Ready"
                        config.isAdvisorWidgetConfigured -> "Portal Ready"
                        else -> "Setup Pending"
                    }
                    Surface(
                        color = statusColor.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.banksathi_hub_title),
                        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Explore loans, credit cards, bank accounts, insurance, investments & demat with tracked BankSathi commissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        lineHeight = 18.sp
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMetricPill(label = "${BankSathiServiceType.entries.size} Services")
                    HeroMetricPill(label = "Commission Tracked")
                    if (trackedLeadsCount > 0) {
                        HeroMetricPill(label = "$trackedLeadsCount Leads")
                    }
                }

                if (!portalUrl.isNullOrBlank()) {
                    Button(
                        onClick = { onLaunchExternalUrl(portalUrl) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IndGreen,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("banksathi_open_portal_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.banksathi_open_widget),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricPill(label: String) {
    Surface(
        color = Color.White.copy(alpha = 0.13f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun BankSathiServiceCard(
    service: BankSathiServiceType,
    iconBadgeSize: Dp,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = IndSurface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, IndBorder),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("banksathi_service_${service.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 12.dp else 15.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .size(iconBadgeSize)
                            .clip(RoundedCornerShape(14.dp))
                            .background(service.containerColor)
                            .border(1.dp, service.accentColor.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = service.icon,
                            contentDescription = service.title,
                            tint = service.accentColor,
                            modifier = Modifier.size(if (compact) 22.dp else 26.dp)
                        )
                    }

                    Surface(
                        color = service.containerColor.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = service.badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = service.accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = service.title,
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = IndTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = service.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = IndTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "View Offers",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = service.accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(service.containerColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Open ${service.title}",
                        tint = service.accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackedLeadCard(
    lead: BankSathiTrackedLead,
    isRefreshing: Boolean,
    onRefreshStatus: () -> Unit,
    onOpenLink: () -> Unit
) {
    val (badgeBg, badgeText) = when (lead.status.uppercase()) {
        "APPROVED", "DISBURSED", "COMPLETED", "SUCCESS" -> StatusApprovedBg to StatusApprovedText
        "REJECTED", "DECLINED", "FAILED" -> StatusRejectedBg to StatusRejectedText
        else -> StatusPendingBg to StatusPendingText
    }
    val service = BankSathiServiceType.fromId(lead.serviceId)
    val dateLabel = remember(lead.lastUpdatedEpochMs) {
        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(lead.lastUpdatedEpochMs))
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banksathi_lead_${lead.leadCode}")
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
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(service?.containerColor ?: IndBlueLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = service?.icon ?: Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = service?.accentColor ?: IndBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = lead.productName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Lead #${lead.leadCode} • ${lead.customerName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = lead.status.replace("_", " "),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeText,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Updated $dateLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = IndTextMuted
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = onRefreshStatus,
                        enabled = !isRefreshing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = IndBlue
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = IndBlue,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.banksathi_refresh_status),
                            style = MaterialTheme.typography.labelMedium,
                            color = IndBlue
                        )
                    }
                    if (BankSathiConfig.isSafeExternalUrl(lead.campaignUrl)) {
                        TextButton(
                            onClick = onOpenLink,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = IndGreenDark,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Open Link",
                                style = MaterialTheme.typography.labelMedium,
                                color = IndGreenDark
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PartnerDisclosureCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = "Partner Disclosure",
                tint = IndTextSecondary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Partner & Regulatory Disclosure",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Text(
                    text = stringResource(R.string.banksathi_partner_disclosure),
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

internal fun openSafeExternalUrl(context: Context, url: String) {
    if (!BankSathiConfig.isSafeExternalUrl(url)) {
        Toast.makeText(context, "Blocked unsafe or invalid partner link.", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser app available to open this link.", Toast.LENGTH_SHORT).show()
    }
}
