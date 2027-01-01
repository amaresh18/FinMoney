package com.example.ui.screens.merchant247

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.merchant247.BbpsBillHelpers
import com.example.merchant247.BbpsBiller
import com.example.merchant247.BbpsBillerTier
import com.example.merchant247.BbpsCatalogOrganizer
import com.example.merchant247.BbpsCategory
import com.example.merchant247.BbpsFieldCatalog
import com.example.merchant247.Merchant247UiState
import com.example.merchant247.Merchant247Validators
import com.example.merchant247.OfflineBbpsCategory
import com.example.merchant247.OfflineBbpsProvider
import com.example.merchant247.RankedBbpsBiller
import com.example.ui.theme.IndAmber
import com.example.ui.theme.IndAmberLight
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndBlueLight
import com.example.ui.theme.IndBorder
import com.example.ui.theme.IndGreen
import com.example.ui.theme.IndGreenDark
import com.example.ui.theme.IndGreenLight
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndRed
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
    onDismissAlert: () -> Unit,
    onLoadMoreBillers: (String?) -> Unit = {},
    onChangeBiller: () -> Unit = {},
    onSwitchToBiller: (BbpsBiller, String, Map<String, String>) -> Unit = { target, _, _ -> onSelectBiller(target) },
    savedBillerIds: Set<String> = emptySet()
) {
    val defaultMobile = uiState.prefillMobileNumber.ifBlank { uiState.userDefaultMobile }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var mobileNumber by rememberSaveable(defaultMobile) { mutableStateOf(defaultMobile) }
    var amountText by rememberSaveable(uiState.prefillAmountText) { mutableStateOf(uiState.prefillAmountText) }
    var customerPan by rememberSaveable { mutableStateOf("") }
    val paramValues = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(defaultMobile) {
        if (mobileNumber.isBlank() && defaultMobile.isNotBlank()) {
            mobileNumber = defaultMobile
        }
    }

    LaunchedEffect(uiState.selectedBbpsBiller?.billerId) {
        paramValues.clear()
        if (uiState.bbpsFetchResult == null) {
            amountText = uiState.prefillAmountText
        }
    }

    LaunchedEffect(
        uiState.bbpsBillerInfo?.billerId,
        uiState.prefillConsumerNumber,
        uiState.prefillSavedParams,
        defaultMobile
    ) {
        val specs = uiState.bbpsBillerInfo?.inputParams.orEmpty()
        val categoryName = uiState.selectedBbpsBiller?.categoryName.orEmpty()
            .ifBlank { uiState.selectedBbpsCategory?.name.orEmpty() }
        val billerName = uiState.selectedBbpsBiller?.billerName.orEmpty()
        val mapped = BbpsBillHelpers.buildBbpsParams(
            specs = specs,
            savedParams = uiState.prefillSavedParams,
            primaryAccount = uiState.prefillConsumerNumber,
            mobileNumber = defaultMobile,
            categoryHint = categoryName,
            billerName = billerName
        )
        mapped.forEach { (key, value) ->
            if (value.isNotBlank() && paramValues[key].isNullOrBlank()) {
                paramValues[key] = value
            }
        }
    }

    LaunchedEffect(uiState.bbpsFetchResult) {
        uiState.bbpsFetchResult?.billAmount?.let { fetched ->
            if (fetched > 0.0) {
                amountText = String.format(Locale.US, "%.2f", fetched)
            } else if (fetched == 0.0) {
                amountText = "0.00"
            }
        }
    }

    fun collectActiveParams(): Map<String, String> {
        val specs = uiState.bbpsBillerInfo?.inputParams.orEmpty()
        if (specs.isEmpty()) {
            return paramValues.filterValues { it.isNotBlank() }
        }
        val activeCategory = uiState.selectedBbpsBiller?.categoryName.orEmpty()
            .ifBlank { uiState.selectedBbpsCategory?.name.orEmpty() }
        val billerName = uiState.selectedBbpsBiller?.billerName.orEmpty()
        val normalized = BbpsFieldCatalog.normalizeParams(
            specs = specs,
            params = paramValues.toMap(),
            categoryHint = activeCategory,
            billerName = billerName
        )
        normalized.forEach { (k, v) ->
            if (paramValues[k] != v) {
                paramValues[k] = v
            }
        }
        return normalized
    }

    val sortedCategories = remember(uiState.bbpsCategories, uiState.selectedBbpsCategory?.id) {
        val base = BbpsCatalogOrganizer.sortCategoriesByPopularity(uiState.bbpsCategories)
        val selectedId = uiState.selectedBbpsCategory?.id
        if (selectedId == null) {
            base
        } else {
            val selectedItem = base.firstOrNull { it.id == selectedId }
            if (selectedItem != null) listOf(selectedItem) + base.filterNot { it.id == selectedId } else base
        }
    }
    val selectedCategoryHint = uiState.selectedBbpsCategory?.name.orEmpty()
    val categoryRowState = rememberLazyListState()
    LaunchedEffect(uiState.selectedBbpsCategory?.id, sortedCategories.firstOrNull()?.id) {
        if (uiState.selectedBbpsCategory != null && sortedCategories.isNotEmpty()) {
            categoryRowState.animateScrollToItem(0)
        }
    }

    val filteredBillers = remember(uiState.bbpsBillers, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            uiState.bbpsBillers
        } else {
            uiState.bbpsBillers.filter { biller ->
                biller.billerName.contains(q, ignoreCase = true) ||
                    biller.billerId.contains(q, ignoreCase = true) ||
                    biller.coverage.contains(q, ignoreCase = true)
            }
        }
    }

    // Rank all billers: saved & popular first, standard regional middle, rare/specialized at bottom (100% preserved)
    val rankedBillers = remember(filteredBillers, savedBillerIds) {
        BbpsCatalogOrganizer.sortBillersByPopularity(filteredBillers, savedBillerIds)
    }
    val popularRanked = remember(rankedBillers) {
        rankedBillers.filter { it.tier == BbpsBillerTier.SAVED || it.tier == BbpsBillerTier.POPULAR }
    }
    val standardRanked = remember(rankedBillers) {
        rankedBillers.filter { it.tier == BbpsBillerTier.STANDARD }
    }
    val rareRanked = remember(rankedBillers) {
        rankedBillers.filter { it.tier == BbpsBillerTier.RARE }
    }

    val billerInfo = uiState.bbpsBillerInfo
    val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0
    val panMandatory = parsedAmount > Merchant247Validators.BBPS_PAN_THRESHOLD_AMOUNT
    val isFetchSupported = billerInfo?.isFetchSupported != false
    val isFetchMandatory = billerInfo?.isFetchMandatory == true
    val isExactAmountLocked = billerInfo?.isExactAmountOnly == true &&
        (uiState.bbpsFetchResult?.billAmount ?: 0.0) > 0.0
    val showPaySection = uiState.bbpsFetchResult != null || !isFetchMandatory || parsedAmount > 0.0

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val sidePad = when {
            maxWidth > 840.dp -> (maxWidth - 840.dp) / 2 + 16.dp
            maxWidth < 360.dp -> 12.dp
            else -> 16.dp
        }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("m247_bbps_screen"),
        contentPadding = PaddingValues(horizontal = sidePad, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Pay Bills",
                subtitle = if (selectedCategoryHint.isNotBlank()) {
                    "$selectedCategoryHint • Bharat Connect • FREE via UPI"
                } else {
                    "Bharat Connect • FREE (₹0 fee) via UPI & Wallet"
                },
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

        if (sortedCategories.isNotEmpty()) {
            item {
                Text(
                    text = "Select Category",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    state = categoryRowState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sortedCategories, key = { it.id }) { cat ->
                        val isSelected = uiState.selectedBbpsCategory?.id == cat.id
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                searchQuery = ""
                                onSelectCategory(cat)
                            },
                            leadingIcon = {
                                BbpsCategoryMiniIcon(
                                    categoryName = cat.name,
                                    slug = cat.slug,
                                    size = 18.dp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndBlueLight,
                                selectedLabelColor = IndNavyHeader
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                selectedBorderColor = IndBlue,
                                selectedBorderWidth = 1.5.dp
                            ),
                            label = {
                                Text(
                                    text = cat.name,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isSelected) IndNavyHeader else IndTextPrimary
                                )
                            },
                            modifier = Modifier.testTag("m247_bbps_category_${cat.id}")
                        )
                    }
                }
            }
        }

        if (uiState.selectedBbpsBiller == null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search your provider") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchBillers(searchQuery) }),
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

            if (uiState.isLoading && uiState.bbpsBillers.isEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Loading billers...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = IndTextSecondary
                        )
                    }
                }
            } else if (rankedBillers.isNotEmpty()) {
                // 1) Most Popular & Saved Billers at the top (Amazon Pay 4-column icon grid when browsing)
                if (popularRanked.isNotEmpty()) {
                    item(key = "section_popular_header") {
                        BbpsBillerSectionHeader(
                            title = "Popular Billers",
                            count = popularRanked.size,
                            subtitle = "Most used providers",
                            testTag = "m247_bbps_popular_section"
                        )
                    }

                    if (searchQuery.isBlank() && popularRanked.size >= 2) {
                        val gridRows = popularRanked.chunked(4)
                        items(
                            items = gridRows,
                            key = { row -> "popular_grid_${row.first().biller.billerId}" }
                        ) { rowItems ->
                            PopularBillerGridRow(
                                items = rowItems,
                                categoryHint = selectedCategoryHint,
                                onSelectBiller = onSelectBiller
                            )
                        }
                    } else {
                        items(popularRanked, key = { it.biller.billerId }) { ranked ->
                            BbpsBillerListCard(
                                ranked = ranked,
                                categoryHint = selectedCategoryHint,
                                badgeLabel = if (ranked.tier == BbpsBillerTier.SAVED) "Saved" else "Popular",
                                onSelectBiller = onSelectBiller
                            )
                        }
                    }
                }

                // 2) Standard Pan-India & State Billers in the middle
                if (standardRanked.isNotEmpty()) {
                    item(key = "section_all_header") {
                        BbpsBillerSectionHeader(
                            title = "All Billers",
                            count = standardRanked.size,
                            subtitle = "State & national providers",
                            testTag = "m247_bbps_all_section"
                        )
                    }
                    items(standardRanked, key = { it.biller.billerId }) { ranked ->
                        BbpsBillerListCard(
                            ranked = ranked,
                            categoryHint = selectedCategoryHint,
                            badgeLabel = null,
                            onSelectBiller = onSelectBiller
                        )
                    }
                }

                // 3) Rare, Local & Specialized Billers at the bottom — all shown with icons
                if (rareRanked.isNotEmpty()) {
                    item(key = "section_rare_header") {
                        BbpsBillerSectionHeader(
                            title = "More & Regional Billers",
                            count = rareRanked.size,
                            subtitle = "Local, cooperative & specialized providers",
                            testTag = "m247_bbps_rare_section"
                        )
                    }
                    items(rareRanked, key = { it.biller.billerId }) { ranked ->
                        BbpsBillerListCard(
                            ranked = ranked,
                            categoryHint = selectedCategoryHint,
                            badgeLabel = null,
                            onSelectBiller = onSelectBiller
                        )
                    }
                }

                if (uiState.bbpsBillersNextCursor != null) {
                    item(key = "bbps_load_more") {
                        OutlinedButton(
                            onClick = { onLoadMoreBillers(searchQuery.trim().takeIf { it.isNotBlank() }) },
                            enabled = !uiState.isLoadingMoreBbpsBillers && !uiState.isLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("m247_bbps_load_more_btn")
                        ) {
                            if (uiState.isLoadingMoreBbpsBillers) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Loading more billers...")
                            } else {
                                Text("Load More Billers")
                            }
                        }
                    }
                }
            } else if (!uiState.isLoading && uiState.bbpsCategories.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, IndBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "No loaded biller matched \"$searchQuery\"."
                                } else {
                                    "No billers loaded for this category."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = IndTextPrimary
                            )
                            Text(
                                text = "Tap the Search button to query all Bharat Connect billers directly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = IndTextSecondary
                            )
                        }
                    }
                }
            }
        } else {
            val selectedBiller = uiState.selectedBbpsBiller
            item {
                val renewalCounterpart = remember(selectedBiller, uiState.bbpsBillers) {
                    BbpsCatalogOrganizer.findRenewalCounterpart(selectedBiller, uiState.bbpsBillers)
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = IndBlueLight),
                    border = BorderStroke(1.dp, IndBlue)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            BbpsBillerBrandIcon(
                                biller = selectedBiller,
                                categoryHint = selectedCategoryHint,
                                size = 44.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Selected Biller",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = selectedBiller.billerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndTextPrimary
                                )
                                val subtitle = listOfNotNull(
                                    selectedBiller.categoryName.takeIf { it.isNotBlank() }
                                        ?: uiState.selectedBbpsCategory?.name,
                                    selectedBiller.coverage.takeIf { it.isNotBlank() }
                                ).joinToString(" • ")
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndTextSecondary
                                    )
                                }
                            }
                            TextButton(
                                onClick = onChangeBiller,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("m247_bbps_change_biller_btn")
                            ) {
                                Text("Change", fontWeight = FontWeight.Bold, color = IndBlue)
                            }
                        }

                        if (renewalCounterpart != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndAmberLight,
                                border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Paying an existing policy instead of a new proposal?",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndNavyHeader,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            onSwitchToBiller(
                                                renewalCounterpart,
                                                mobileNumber,
                                                paramValues.toMap()
                                            )
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("m247_bbps_switch_to_renewal_btn")
                                    ) {
                                        Text(
                                            text = "Switch to Renewal",
                                            fontWeight = FontWeight.ExtraBold,
                                            color = IndBlue
                                        )
                                    }
                                }
                            }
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
                        val paramSpecs = billerInfo?.inputParams.orEmpty()
                        if (billerInfo == null && uiState.isLoading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Loading biller input fields...",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = IndTextSecondary
                                )
                            }
                        } else if (billerInfo == null && !uiState.isLoading) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndAmberLight,
                                border = BorderStroke(1.dp, IndAmber.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Could not load input fields for ${selectedBiller.billerName}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndNavyHeader
                                    )
                                    Text(
                                        text = "Tap Retry to reload required details (such as registered mobile number and card last 4 digits).",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = IndTextSecondary
                                    )
                                    OutlinedButton(
                                        onClick = { onSelectBiller(selectedBiller) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("m247_bbps_retry_biller_info_btn")
                                    ) {
                                        Text("Retry Loading Fields", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else if (paramSpecs.isEmpty()) {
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
                            val activeCategory = selectedBiller.categoryName.ifBlank { selectedCategoryHint }
                            paramSpecs.forEachIndexed { index, spec ->
                                val resolved = remember(spec, activeCategory, selectedBiller.billerName) {
                                    BbpsFieldCatalog.resolveField(
                                        spec = spec,
                                        categoryHint = activeCategory,
                                        billerName = selectedBiller.billerName
                                    )
                                }
                                BbpsDynamicParamField(
                                    resolved = resolved,
                                    value = paramValues[spec.paramName].orEmpty(),
                                    index = index,
                                    onValueChange = { updated ->
                                        paramValues[spec.paramName] = updated
                                    }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = mobileNumber,
                            onValueChange = { mobileNumber = it.filter(Char::isDigit).take(10) },
                            label = { Text("Your Mobile Number (for receipt)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("m247_bbps_mobile_input")
                        )

                        if (isFetchSupported) {
                            val emphasizeFetch = isFetchMandatory && uiState.bbpsFetchResult == null
                            if (emphasizeFetch) {
                                Button(
                                    onClick = { onFetchBill(mobileNumber, collectActiveParams()) },
                                    enabled = !uiState.isLoading,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndBlue),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("m247_bbps_fetch_btn")
                                ) {
                                    if (uiState.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Text("Fetch Bill Amount", fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onFetchBill(mobileNumber, collectActiveParams()) },
                                    enabled = !uiState.isLoading && billerInfo != null,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("m247_bbps_fetch_btn")
                                ) {
                                    Text(if (uiState.bbpsFetchResult != null) "Refresh Bill" else "Fetch Bill Amount")
                                }
                            }
                        }

                        if (!showPaySection && isFetchMandatory) {
                            Text(
                                text = "Fetch your bill first to view your due amount and proceed to payment.",
                                style = MaterialTheme.typography.labelSmall,
                                color = IndTextSecondary
                            )
                        }
                    }
                }
            }

            uiState.bbpsFetchResult?.let { fetched ->
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IndGreenLight,
                        border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m247_bbps_fetch_summary")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if ((fetched.billAmount ?: 0.0) > 0.0) {
                                        "Bill Ready to Pay"
                                    } else {
                                        "No Pending Due"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = IndGreenDark
                                )
                                fetched.billAmount?.let { amt ->
                                    Text(
                                        text = "₹${String.format(Locale.US, "%.2f", amt)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = IndNavyHeader
                                    )
                                }
                            }
                            if (fetched.customerName.isNotBlank()) {
                                Text(
                                    text = fetched.customerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndNavyHeader
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (fetched.billNumber.isNotBlank()) {
                                    Text(
                                        text = "Bill #${fetched.billNumber}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IndTextSecondary
                                    )
                                }
                                val safeDueDate = Merchant247Validators.sanitizeBillDate(fetched.dueDate)
                                if (safeDueDate.isNotBlank()) {
                                    Text(
                                        text = "Due $safeDueDate",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = IndRed
                                    )
                                }
                            }
                            val safeBillDate = Merchant247Validators.sanitizeBillDate(fetched.billDate)
                            val datePeriodRow = listOfNotNull(
                                safeBillDate.takeIf { it.isNotBlank() }?.let { "Bill Date: $it" },
                                fetched.billPeriod.takeIf { it.isNotBlank() }?.let { "Period: $it" }
                            ).joinToString(" • ")
                            if (datePeriodRow.isNotBlank()) {
                                Text(
                                    text = datePeriodRow,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndTextSecondary
                                )
                            }
                            if (fetched.additionalInfoItems.isNotEmpty()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = IndGreen.copy(alpha = 0.2f)
                                )
                                fetched.additionalInfoItems.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IndTextSecondary
                                        )
                                        Text(
                                            text = item.value,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = IndTextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showPaySection) {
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
                                value = amountText,
                                onValueChange = { if (!isExactAmountLocked) amountText = it },
                                readOnly = isExactAmountLocked,
                                label = { Text("Bill Amount (₹)") },
                                supportingText = if (isExactAmountLocked) {
                                    { Text("Exact bill amount required by biller", style = MaterialTheme.typography.labelSmall) }
                                } else null,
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
                                        text = "PAN is required by RBI/NPCI for bill payments above ₹50,000.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IndAmber,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                                OutlinedTextField(
                                    value = customerPan,
                                    onValueChange = { customerPan = it.uppercase().take(10) },
                                    label = { Text("Your PAN Number (e.g. ABCDE1234F)") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("m247_bbps_pan_input")
                                )
                            }

                            val walletAvail = uiState.walletBalance?.availableAmount ?: 0.0
                            val walletCovers = parsedAmount > 0.0 && walletAvail + 0.001 >= parsedAmount
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = IndGreenLight,
                                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.25f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (walletCovers) {
                                        "✓ Wallet balance covers this bill • FREE (₹0 convenience fee)"
                                    } else {
                                        "FREE (₹0 fee) via UPI • Card & NetBanking fees shown next"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndGreenDark,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }

                            Button(
                                onClick = {
                                    onPayBill(
                                        mobileNumber,
                                        amountText,
                                        customerPan.takeIf { it.isNotBlank() },
                                        collectActiveParams(),
                                        ""
                                    )
                                },
                                enabled = !uiState.isLoading && parsedAmount > 0.0,
                                colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("m247_bbps_pay_btn")
                            ) {
                                if (uiState.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(
                                        text = if (parsedAmount > 0.0) {
                                            "Pay ₹${String.format(Locale.US, "%.2f", parsedAmount)} Now"
                                        } else {
                                            "Pay Bill Now"
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("m247_bbps_payment_receipt"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = bg)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Payment ${result.status.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
                        Text("Ref: ${result.transactionId}", style = MaterialTheme.typography.bodySmall, color = fg)
                        Text("Amount: ₹${String.format(Locale.US, "%.2f", result.amount)}", style = MaterialTheme.typography.bodySmall, color = fg)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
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
    val paramValues = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(uiState.selectedOfflineProvider?.id) {
        paramValues.clear()
        amountText = ""
    }

    LaunchedEffect(uiState.offlineFetchResult) {
        uiState.offlineFetchResult?.billAmount?.let { fetched ->
            if (fetched > 0.0) amountText = String.format(Locale.US, "%.2f", fetched)
        }
    }

    fun collectOrderedParams(): List<Pair<String, String>> {
        val specs = uiState.offlineProviderParams?.customerParams.orEmpty()
        if (specs.isEmpty()) {
            return paramValues.entries.map { it.key to it.value }
        }
        val selProv = uiState.selectedOfflineProvider
        val catHint = selProv?.categoryName.orEmpty().ifBlank { uiState.selectedOfflineCategory?.name.orEmpty() }
        val billerName = selProv?.name.orEmpty()
        return specs.map { spec ->
            val inputSpec = spec.toBbpsInputParamSpec()
            val resolved = BbpsFieldCatalog.resolveField(inputSpec, catHint, billerName)
            val raw = paramValues[spec.name].orEmpty()
            val converted = if (raw.isNotBlank() && resolved.controlType == com.example.merchant247.BbpsFieldControlType.DATE) {
                BbpsFieldCatalog.normalizeDateValue(raw, resolved)
            } else {
                raw.trim()
            }
            if (converted.isNotBlank() && paramValues[spec.name] != converted) {
                paramValues[spec.name] = converted
            }
            spec.name to converted
        }
    }

    val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val sidePad = when {
            maxWidth > 840.dp -> (maxWidth - 840.dp) / 2 + 16.dp
            maxWidth < 360.dp -> 12.dp
            else -> 16.dp
        }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("m247_offline_bbps_screen"),
        contentPadding = PaddingValues(horizontal = sidePad, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ServiceTopHeader(
                title = "Express Bill Pay",
                subtitle = "Fast local utility & municipal bill payments",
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
                val orderedOfflineCategories = remember(
                    uiState.offlineCategories,
                    uiState.selectedOfflineCategory?.id
                ) {
                    val selectedId = uiState.selectedOfflineCategory?.id
                    if (selectedId == null) {
                        uiState.offlineCategories
                    } else {
                        val selectedItem = uiState.offlineCategories.firstOrNull { it.id == selectedId }
                        if (selectedItem != null) {
                            listOf(selectedItem) + uiState.offlineCategories.filterNot { it.id == selectedId }
                        } else uiState.offlineCategories
                    }
                }
                val offlineCategoryRowState = rememberLazyListState()
                LaunchedEffect(uiState.selectedOfflineCategory?.id) {
                    if (uiState.selectedOfflineCategory != null && orderedOfflineCategories.isNotEmpty()) {
                        offlineCategoryRowState.animateScrollToItem(0)
                    }
                }
                Text(
                    text = "Select Category",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    state = offlineCategoryRowState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(orderedOfflineCategories, key = { it.id }) { cat ->
                        val isSelected = uiState.selectedOfflineCategory?.id == cat.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectCategory(cat) },
                            leadingIcon = {
                                BbpsCategoryMiniIcon(
                                    categoryName = cat.name,
                                    slug = cat.slug,
                                    size = 18.dp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndGreenLight,
                                selectedLabelColor = IndNavyHeader
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                selectedBorderColor = IndGreen,
                                selectedBorderWidth = 1.5.dp
                            ),
                            label = {
                                Text(
                                    text = cat.name,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isSelected) IndNavyHeader else IndTextPrimary
                                )
                            }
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
                    label = { Text("Search your utility provider") },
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
                    text = "Choose Provider",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextPrimary
                )
            }
            items(uiState.offlineProviders, key = { it.id }) { provider ->
                val selected = uiState.selectedOfflineProvider?.id == provider.id
                val catHint = provider.categoryName.ifBlank { uiState.selectedOfflineCategory?.name.orEmpty() }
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OriginalBrandImageBadge(
                            name = provider.name,
                            categoryHint = catHint,
                            logoUrl = provider.logoUrl,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = IndTextPrimary
                            )
                            if (catHint.isNotBlank()) {
                                Text(
                                    text = catHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.selectedOfflineProvider != null) {
            item {
                val selProv = uiState.selectedOfflineProvider
                val selCatHint = selProv.categoryName.ifBlank { uiState.selectedOfflineCategory?.name.orEmpty() }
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OriginalBrandImageBadge(
                                name = selProv.name,
                                categoryHint = selCatHint,
                                logoUrl = selProv.logoUrl,
                                size = 36.dp
                            )
                            Text(
                                text = selProv.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndTextPrimary
                            )
                        }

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
                            specs.forEachIndexed { index, spec ->
                                val resolved = remember(spec, selCatHint, selProv.name) {
                                    BbpsFieldCatalog.resolveField(
                                        spec = spec.toBbpsInputParamSpec(),
                                        categoryHint = selCatHint,
                                        billerName = selProv.name
                                    )
                                }
                                BbpsDynamicParamField(
                                    resolved = resolved,
                                    value = paramValues[spec.name].orEmpty(),
                                    index = index,
                                    onValueChange = { updated ->
                                        paramValues[spec.name] = updated
                                    }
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
                                color = IndGreenLight,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Bill Ready", fontWeight = FontWeight.Bold, color = IndGreenDark)
                                    if (fetched.customerName.isNotBlank()) {
                                        Text(fetched.customerName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    }
                                    val safeOfflineDue = Merchant247Validators.sanitizeBillDate(fetched.dueDate)
                                    if (safeOfflineDue.isNotBlank()) {
                                        Text("Due: $safeOfflineDue", style = MaterialTheme.typography.bodySmall, color = IndRed)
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

                        val walletAvail = uiState.walletBalance?.availableAmount ?: 0.0
                        val walletCovers = parsedAmount > 0.0 && walletAvail + 0.001 >= parsedAmount
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = IndGreenLight,
                            border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (walletCovers) {
                                    "✓ Wallet balance covers this bill • FREE (₹0 convenience fee)"
                                } else {
                                    "FREE (₹0 fee) via UPI • Card & NetBanking fees shown next"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndGreenDark,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }

                        Button(
                            onClick = { onPayBill(collectOrderedParams(), amountText, "17.3850", "78.4867") },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = IndGreen),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("m247_offline_pay_btn")
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = if (parsedAmount > 0.0) {
                                        "Pay ₹${String.format(Locale.US, "%.2f", parsedAmount)} Now"
                                    } else {
                                        "Pay Bill Now"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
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
                            text = "Payment ${res.status.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg
                        )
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

@Composable
private fun BbpsBillerSectionHeader(
    title: String,
    count: Int,
    subtitle: String,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = IndTextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = IndTextSecondary
            )
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = IndBlueLight
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = IndBlue,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun PopularBillerGridRow(
    items: List<RankedBbpsBiller>,
    categoryHint: String,
    onSelectBiller: (BbpsBiller) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, IndBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items.forEach { ranked ->
                val biller = ranked.biller
                val variantBadge = BbpsCatalogOrganizer.billerVariantBadge(biller.billerName)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectBiller(biller) }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .testTag("m247_biller_${biller.billerId}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier.height(54.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        BbpsBillerBrandIcon(
                            biller = biller,
                            categoryHint = categoryHint,
                            size = 50.dp
                        )
                        if (ranked.tier == BbpsBillerTier.SAVED) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = IndNavyHeader,
                                modifier = Modifier.align(Alignment.TopCenter)
                            ) {
                                Text(
                                    text = "SAVED",
                                    color = Color.White,
                                    fontSize = 7.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 8.5.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    if (!variantBadge.isNullOrBlank()) {
                        val isRenewalBadge = variantBadge == "Renewal"
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (isRenewalBadge) IndGreenLight else IndAmberLight
                        ) {
                            Text(
                                text = variantBadge,
                                color = if (isRenewalBadge) IndGreenDark else IndAmber,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 10.sp,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = biller.billerName,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        lineHeight = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = IndTextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            repeat((4 - items.size).coerceAtLeast(0)) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BbpsBillerListCard(
    ranked: RankedBbpsBiller,
    categoryHint: String,
    badgeLabel: String?,
    onSelectBiller: (BbpsBiller) -> Unit
) {
    val biller = ranked.biller
    val variantBadge = BbpsCatalogOrganizer.billerVariantBadge(biller.billerName)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectBiller(biller) }
            .testTag("m247_biller_${biller.billerId}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, IndBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BbpsBillerBrandIcon(
                biller = biller,
                categoryHint = categoryHint,
                size = 44.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = biller.billerName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IndTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val metaLine = listOfNotNull(
                    biller.categoryName.takeIf { it.isNotBlank() } ?: categoryHint.takeIf { it.isNotBlank() },
                    biller.coverage.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = IndTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!variantBadge.isNullOrBlank()) {
                val isRenewalBadge = variantBadge == "Renewal"
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isRenewalBadge) IndGreenLight else IndAmberLight
                ) {
                    Text(
                        text = variantBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isRenewalBadge) IndGreenDark else IndAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            } else if (!badgeLabel.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (ranked.tier == BbpsBillerTier.SAVED) IndGreenLight else IndBlueLight
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (ranked.tier == BbpsBillerTier.SAVED) IndGreenDark else IndBlue,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
