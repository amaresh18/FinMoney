@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.entry

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CustomExpenseTag
import com.example.data.model.DebitCategory
import com.example.data.model.IncomeCategory
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.CategoryMeta
import com.example.ui.components.customCategoryTint
import com.example.ui.components.getAlignedTagsForCategory
import com.example.ui.theme.*

@Composable
internal fun EntrySectionCard(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = IndSurface,
        border = BorderStroke(1.dp, IndBorderSubtle),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = IndNavyHeader
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = IndTextSecondary
                        )
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
internal fun EntryTypeSegmentedControl(
    selectedType: CommonEntryType,
    onSelectType: (CommonEntryType) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            EntryTypePill(
                label = stringResource(R.string.common_entry_type_expense),
                icon = Icons.Filled.ArrowUpward,
                selected = selectedType == CommonEntryType.EXPENSE,
                selectedContainer = Color.White,
                selectedContent = IndNavyHeader,
                modifier = Modifier
                    .weight(1f)
                    .testTag("entry_type_expense_tab"),
                onClick = { onSelectType(CommonEntryType.EXPENSE) }
            )
            EntryTypePill(
                label = stringResource(R.string.common_entry_type_income),
                icon = Icons.Filled.ArrowDownward,
                selected = selectedType == CommonEntryType.INCOME,
                selectedContainer = IndGreen,
                selectedContent = Color.White,
                modifier = Modifier
                    .weight(1f)
                    .testTag("entry_type_income_tab"),
                onClick = { onSelectType(CommonEntryType.INCOME) }
            )
        }
    }
}

@Composable
private fun EntryTypePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(11.dp),
        color = if (selected) selectedContainer else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) selectedContent else Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (selected) selectedContent else Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ExpenseCategorySelectorSection(
    selectedCategoryKey: String,
    selectedCustomName: String,
    allCategories: List<CategoryMeta>,
    frequentCategories: List<CategoryMeta>,
    showAllCategories: Boolean,
    categoryError: String?,
    onToggleShowAll: () -> Unit,
    onSelectCategory: (key: String, customName: String) -> Unit,
    onOpenAddCustomCategory: () -> Unit
) {
    val displayedCategories = if (showAllCategories) {
        allCategories
    } else {
        val currentMeta = allCategories.find { cat ->
            if (selectedCategoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true)) {
                cat.isCustom && cat.customName.equals(selectedCustomName, ignoreCase = true)
            } else {
                !cat.isCustom && cat.key.equals(selectedCategoryKey, ignoreCase = true)
            }
        }
        val base = frequentCategories.ifEmpty { allCategories.take(10) }
        if (currentMeta != null && base.none { it.key == currentMeta.key && it.customName == currentMeta.customName }) {
            listOf(currentMeta) + base
        } else {
            base
        }
    }

    EntrySectionCard(
        title = stringResource(R.string.common_entry_category_label),
        subtitle = if (showAllCategories) "All ${allCategories.size} expense categories" else "Frequent & essential categories",
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TextButton(
                    onClick = onOpenAddCustomCategory,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("common_entry_add_custom_category_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Custom", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                TextButton(
                    onClick = onToggleShowAll,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("common_entry_toggle_all_categories"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (showAllCategories) "Less" else "All (${allCategories.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = IndNavyHeader
                    )
                }
            }
        }
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            displayedCategories.forEach { cat ->
                val isSelected = if (cat.isCustom) {
                    selectedCategoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true) &&
                        selectedCustomName.equals(cat.customName, ignoreCase = true)
                } else {
                    !selectedCategoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true) &&
                        selectedCategoryKey.equals(cat.key, ignoreCase = true)
                }
                val tagSuffix = if (cat.isCustom) "CUSTOM_${cat.customName}" else cat.key
                SelectableCategoryChip(
                    label = cat.displayName,
                    iconKey = if (cat.isCustom) cat.customName else cat.key,
                    customColorHex = if (cat.isCustom) cat.colorHex else null,
                    storedIconName = cat.iconName.takeIf { it.isNotBlank() },
                    selected = isSelected,
                    accentColor = IndNavyHeader,
                    selectedBg = IndNavyHeader.copy(alpha = 0.08f),
                    modifier = Modifier.testTag("expense_category_$tagSuffix"),
                    onClick = { onSelectCategory(cat.key, cat.customName) }
                )
            }
        }

        if (!categoryError.isNullOrBlank()) {
            InlineErrorBanner(message = categoryError)
        }
    }
}

@Composable
internal fun IncomeCategorySelectorSection(
    selectedCategory: IncomeCategory,
    onSelectCategory: (IncomeCategory) -> Unit
) {
    EntrySectionCard(
        title = stringResource(R.string.common_entry_category_label),
        subtitle = "Classify this credit for accurate income analytics"
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            IncomeCategory.entries.forEach { cat ->
                val isSelected = selectedCategory == cat
                SelectableCategoryChip(
                    label = CommonEntryValidator.incomeCategoryLabel(cat),
                    iconKey = cat.name,
                    customColorHex = null,
                    storedIconName = null,
                    selected = isSelected,
                    accentColor = IndGreenDark,
                    selectedBg = IndGreenLight,
                    modifier = Modifier.testTag("income_category_${cat.name}"),
                    onClick = { onSelectCategory(cat) }
                )
            }
        }
    }
}

@Composable
private fun SelectableCategoryChip(
    label: String,
    iconKey: String,
    customColorHex: String?,
    storedIconName: String?,
    selected: Boolean,
    accentColor: Color,
    selectedBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) selectedBg else IndCardSecondary,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else IndBorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CategoryIconBadge(
                categoryKey = iconKey,
                badgeSize = 26.dp,
                iconSize = 15.dp,
                customColor = customColorHex?.let { customCategoryTint(it) },
                storedIconName = storedIconName
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) accentColor else IndTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
internal fun ExpenseTagsSection(
    categoryKey: String,
    selectedTags: List<String>,
    customExpenseTags: List<CustomExpenseTag>,
    onToggleTag: (String) -> Unit,
    onOpenAddCustomTag: () -> Unit
) {
    val suggestedTags = (
        selectedTags.map { it.removePrefix("#").trim() } +
            customExpenseTags.map { it.name.trim() } +
            getAlignedTagsForCategory(categoryKey)
        ).filter { it.isNotBlank() }.distinctBy { it.lowercase() }

    EntrySectionCard(
        title = "Subcategory Tags",
        subtitle = "Optional tags help group & auto-identify spending",
        trailing = {
            TextButton(
                onClick = onOpenAddCustomTag,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("common_entry_add_custom_tag_button"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(2.dp))
                Text("Tag", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            suggestedTags.forEach { tag ->
                val isSelected = selectedTags.any { it.equals(tag, ignoreCase = true) }
                FilterChip(
                    selected = isSelected,
                    onClick = { onToggleTag(tag) },
                    label = {
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("expense_tag_chip_$tag"),
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IndNavyHeader,
                        selectedLabelColor = Color.White,
                        containerColor = IndCardSecondary,
                        labelColor = IndTextPrimary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = IndBorderSubtle,
                        selectedBorderColor = IndNavyHeader
                    )
                )
            }
        }
    }
}

@Composable
internal fun LoanEmiDetailsSection(
    visible: Boolean,
    currencySymbol: String,
    principalText: String,
    interestRateText: String,
    totalTenureText: String,
    currentMonthText: String,
    emiError: String?,
    onPrincipalChange: (String) -> Unit,
    onInterestRateChange: (String) -> Unit,
    onTotalTenureChange: (String) -> Unit,
    onCurrentMonthChange: (String) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        EntrySectionCard(
            title = stringResource(R.string.common_entry_loan_details),
            subtitle = "Track principal, interest rate, and remaining EMI tenure",
            modifier = Modifier.testTag("common_entry_loan_section")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = principalText,
                    onValueChange = { onPrincipalChange(CommonEntryValidator.sanitizeDecimalInput(it)) },
                    label = { Text("Principal ($currencySymbol)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emi_principal_input")
                )
                OutlinedTextField(
                    value = interestRateText,
                    onValueChange = { onInterestRateChange(CommonEntryValidator.sanitizeDecimalInput(it)) },
                    label = { Text("Interest (%)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emi_interest_rate_input")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = totalTenureText,
                    onValueChange = { onTotalTenureChange(CommonEntryValidator.sanitizeIntegerInput(it, 3)) },
                    label = { Text("Total Months", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emi_total_tenure_input")
                )
                OutlinedTextField(
                    value = currentMonthText,
                    onValueChange = { onCurrentMonthChange(CommonEntryValidator.sanitizeIntegerInput(it, 3)) },
                    label = { Text("Current EMI #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emi_current_month_input")
                )
            }
            if (!emiError.isNullOrBlank()) {
                InlineErrorBanner(message = emiError)
            }
        }
    }
}

@Composable
internal fun SegmentedOptionPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) selectedContainer else IndCardSecondary,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) selectedContent.copy(alpha = 0.6f) else IndBorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) selectedContent else IndTextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) selectedContent else IndTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun InlineErrorBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("common_entry_error_banner"),
        shape = RoundedCornerShape(10.dp),
        color = IndRedLight,
        border = BorderStroke(1.dp, IndRed.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = IndRed,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = IndRedDark
            )
        }
    }
}

@Composable
internal fun IncomeQuickPresetsRow(
    selectedTitle: String,
    onApplyPreset: (IncomePreset) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("income_quick_presets_row")
    ) {
        CommonEntryValidator.defaultIncomePresets.forEach { preset ->
            val isSelected = selectedTitle.equals(preset.label, ignoreCase = true)
            AssistChip(
                onClick = { onApplyPreset(preset) },
                label = {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (isSelected) Color.White else IndGreenDark,
                        modifier = Modifier.size(14.dp)
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = if (isSelected) IndGreen else IndGreenLight,
                    labelColor = if (isSelected) Color.White else IndGreenDark
                ),
                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.25f)),
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .testTag("income_preset_${preset.category.name}")
            )
        }
    }
}

@Composable
internal fun EntryTitleFieldSection(
    state: CommonEntryFormState,
    titleError: String?,
    onTitleChange: (String) -> Unit,
    onApplyIncomePreset: (IncomePreset) -> Unit
) {
    val isIncome = state.entryType == CommonEntryType.INCOME
    EntrySectionCard(
        title = if (isIncome) stringResource(R.string.common_entry_income_title_label)
        else stringResource(R.string.common_entry_expense_title_label),
        subtitle = if (isIncome) "Tap a quick preset or enter a custom source"
        else "Leave blank to auto-name from selected tag or category"
    ) {
        OutlinedTextField(
            value = state.titleText,
            onValueChange = onTitleChange,
            placeholder = {
                Text(
                    text = if (isIncome) "e.g. Monthly Salary, Freelance Client"
                    else "e.g. D-Mart, Swiggy, House Rent"
                )
            },
            isError = !titleError.isNullOrBlank(),
            singleLine = true,
            leadingIcon = {
                Icon(
                    imageVector = if (isIncome) Icons.Filled.AccountBalanceWallet else Icons.Filled.EditNote,
                    contentDescription = null,
                    tint = if (isIncome) IndGreenDark else IndNavyHeader
                )
            },
            trailingIcon = {
                if (state.titleText.isNotEmpty()) {
                    IconButton(onClick = { onTitleChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear title", modifier = Modifier.size(18.dp))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("common_entry_title_input")
        )
        if (!titleError.isNullOrBlank()) {
            InlineErrorBanner(message = titleError)
        }
        AnimatedVisibility(
            visible = isIncome,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Quick Income Presets",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = IndTextSecondary
                )
                IncomeQuickPresetsRow(
                    selectedTitle = state.titleText,
                    onApplyPreset = onApplyIncomePreset
                )
            }
        }
    }
}
