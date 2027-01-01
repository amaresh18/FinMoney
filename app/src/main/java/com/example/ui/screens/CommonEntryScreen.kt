@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.model.BankTransactionRecord
import com.example.data.model.CustomCategory
import com.example.data.model.CustomExpenseTag
import com.example.data.model.DebitCategory
import com.example.data.model.DebitItem
import com.example.data.model.IncomeCategory
import com.example.data.model.IncomeSource
import com.example.data.model.LearnedTransactionRule
import com.example.data.model.getDisplayTitle
import com.example.learning.AdaptiveLearningEngine
import com.example.ui.analytics.AnalyticsAccountsAndP2pOverview
import com.example.ui.analytics.ReassignInstrumentDialog
import com.example.ui.analytics.ResolvedTransactionInstrument
import com.example.ui.analytics.TransactionInstrumentLogoBadge
import com.example.ui.analytics.TransactionInstrumentType
import com.example.ui.components.AddCustomExpenseTagDialog
import com.example.ui.components.CategoryMeta
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.entry.*
import com.example.ui.theme.*

@Composable
fun CommonEntryScreen(
    currencySymbol: String,
    month: Int,
    year: Int,
    initialEntryType: CommonEntryType = CommonEntryType.EXPENSE,
    customCategories: List<CustomCategory> = emptyList(),
    customExpenseTags: List<CustomExpenseTag> = emptyList(),
    allHistoricalDebits: List<DebitItem> = emptyList(),
    learnedRules: List<LearnedTransactionRule> = emptyList(),
    pendingCustomCategoryName: String? = null,
    onPendingCustomCategoryApplied: () -> Unit = {},
    onOpenAddCustomCategory: () -> Unit = {},
    onSaveCustomExpenseTag: (name: String, iconName: String, colorHex: String) -> Unit = { _, _, _ -> },
    onSaveExpense: (DebitItem) -> Unit,
    onSaveIncome: (CommonIncomePayload) -> Unit,
    editingDebit: DebitItem? = null,
    editingIncome: IncomeSource? = null,
    accountsOverview: AnalyticsAccountsAndP2pOverview = AnalyticsAccountsAndP2pOverview(),
    initialLinkedBankTx: BankTransactionRecord? = null,
    onUpdateIncome: ((id: String, payload: CommonIncomePayload) -> Unit)? = null,
    onDeleteExpense: ((DebitItem) -> Unit)? = null,
    onDeleteIncome: ((IncomeSource) -> Unit)? = null,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    val isEditMode = editingDebit != null || editingIncome != null

    val allExpenseCategories = remember(customCategories) {
        CommonEntryValidator.standardExpenseCategories(customCategories)
    }

    val frequentExpenseCategories = remember(allHistoricalDebits, allExpenseCategories) {
        val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000L)
        val recent = allHistoricalDebits.filter { it.createdAt >= thirtyDaysAgo }
        val customMetas = allExpenseCategories.filter { it.isCustom }
        val defaults = listOf(
            DebitCategory.GROCERIES.name,
            DebitCategory.OUTSIDE_FOOD.name,
            DebitCategory.FUEL.name,
            DebitCategory.RENT.name,
            DebitCategory.EMI.name,
            DebitCategory.ELECTRICITY.name,
            DebitCategory.SHOPPING.name,
            DebitCategory.TRAVEL.name,
            DebitCategory.CHIT.name,
            DebitCategory.INVESTMENT.name
        ).mapNotNull { key -> allExpenseCategories.find { !it.isCustom && it.key == key } }

        val ranked = if (recent.isNotEmpty()) {
            recent.groupBy { debit ->
                if (debit.category.equals(DebitCategory.CUSTOM.name, ignoreCase = true)) {
                    "CUSTOM_${debit.customCategoryName.trim().lowercase()}"
                } else debit.category
            }.entries.sortedByDescending { it.value.size }.mapNotNull { (key, _) ->
                if (key.startsWith("CUSTOM_")) {
                    val cname = key.removePrefix("CUSTOM_")
                    allExpenseCategories.find { it.isCustom && it.customName.trim().equals(cname, ignoreCase = true) }
                } else {
                    allExpenseCategories.find { !it.isCustom && it.key == key }
                }
            }
        } else emptyList()

        (customMetas + ranked + defaults)
            .distinctBy { if (it.isCustom) "CUSTOM_${it.customName.lowercase()}" else it.key }
            .take(10)
    }

    var formState by remember(initialEntryType, month, year, editingDebit?.id, editingIncome?.id, initialLinkedBankTx?.id) {
        mutableStateOf(
            when {
                editingDebit != null -> CommonEntryValidator.fromDebitItem(editingDebit, linkedBankTx = initialLinkedBankTx)
                editingIncome != null -> CommonEntryValidator.fromIncomeSource(editingIncome, month, year, linkedBankTx = initialLinkedBankTx)
                else -> CommonEntryFormState(
                    entryType = initialEntryType,
                    selectedDateMillis = CommonEntryValidator.defaultDateMillisForMonthYear(month, year)
                )
            }
        )
    }
    var validationErrors by remember { mutableStateOf(CommonEntryValidationErrors()) }
    var showAllCategories by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showInstrumentPicker by remember { mutableStateOf(false) }
    var showAddCustomTagDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var savedCountInSession by remember { mutableIntStateOf(0) }
    var lastSavedBanner by remember { mutableStateOf<String?>(null) }
    var categoryManuallySelected by remember(editingDebit?.id, editingIncome?.id) {
        mutableStateOf(isEditMode)
    }
    var autoCategorySource by remember(editingDebit?.id, editingIncome?.id) {
        mutableStateOf<String?>(null)
    }

    // Apply newly created custom category automatically
    LaunchedEffect(pendingCustomCategoryName, customCategories) {
        val name = pendingCustomCategoryName?.trim()?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val matched = customCategories.find { it.name.equals(name, ignoreCase = true) }
        val resolvedName = matched?.name ?: name
        categoryManuallySelected = true
        autoCategorySource = null
        formState = formState.copy(
            entryType = CommonEntryType.EXPENSE,
            expenseCategoryKey = DebitCategory.CUSTOM.name,
            customCategoryName = resolvedName
        )
        validationErrors = validationErrors.copy(categoryError = null)
        onPendingCustomCategoryApplied()
    }

    val isIncome = formState.entryType == CommonEntryType.INCOME
    val ctaColor by animateColorAsState(
        targetValue = if (isIncome) IndGreen else IndNavyHeader,
        label = "CommonEntryCtaColor"
    )
    val heroGradient = if (isIncome) {
        listOf(Color(0xFF064E3B), Color(0xFF047857), IndGreen)
    } else {
        MidnightHeroGradient
    }

    fun submitEntry(addAnother: Boolean) {
        when (val result = CommonEntryValidator.validateAndBuild(formState, editingDebit = editingDebit)) {
            is CommonEntryBuildResult.Invalid -> {
                validationErrors = result.errors
                lastSavedBanner = null
            }
            is CommonEntryBuildResult.ValidExpense -> {
                validationErrors = CommonEntryValidationErrors()
                onSaveExpense(result.item)
                if (addAnother && !isEditMode) {
                    savedCountInSession += 1
                    lastSavedBanner = "Saved expense \"${result.item.title}\" ($currencySymbol${formatCompactAmount(result.item.amount)})"
                    categoryManuallySelected = false
                    autoCategorySource = null
                    formState = CommonEntryValidator.resetAfterSaveKeepContext(formState)
                } else {
                    onClose()
                }
            }
            is CommonEntryBuildResult.ValidIncome -> {
                validationErrors = CommonEntryValidationErrors()
                if (editingIncome != null && onUpdateIncome != null) {
                    onUpdateIncome(editingIncome.id, result.payload)
                } else {
                    onSaveIncome(result.payload)
                }
                if (addAnother && !isEditMode) {
                    savedCountInSession += 1
                    lastSavedBanner = "Saved income \"${result.payload.title}\" ($currencySymbol${formatCompactAmount(result.payload.amount)})"
                    formState = CommonEntryValidator.resetAfterSaveKeepContext(formState)
                } else {
                    onClose()
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("common_entry_screen"),
        color = IndBackground
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 600.dp
            val horizontalPad = if (isWide) 24.dp else 16.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                // Hero Top Section (Midnight Navy / Jewel Emerald)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(heroGradient))
                        .statusBarsPadding(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .padding(horizontal = horizontalPad, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Top Navigation Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(
                                    onClick = onClose,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .testTag("common_entry_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back",
                                        tint = Color.White
                                    )
                                }
                                Column {
                                    Text(
                                        text = when {
                                            editingDebit != null -> stringResource(R.string.common_entry_edit_expense_title)
                                            editingIncome != null -> stringResource(R.string.common_entry_edit_income_title)
                                            else -> stringResource(R.string.common_entry_title)
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            editingDebit != null -> stringResource(R.string.common_entry_edit_expense_subtitle)
                                            editingIncome != null -> stringResource(R.string.common_entry_edit_income_subtitle)
                                            else -> stringResource(R.string.common_entry_subtitle)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            val canDelete = (editingDebit != null && onDeleteExpense != null) ||
                                (editingIncome != null && onDeleteIncome != null)
                            if (canDelete) {
                                IconButton(
                                    onClick = { showDeleteConfirmDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .testTag("common_entry_delete_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = if (isIncome) "Delete income" else "Delete expense",
                                        tint = Color.White
                                    )
                                }
                            } else if (savedCountInSession > 0) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.White.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = "+$savedCountInSession saved",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        // Expense / Income Segmented Switcher (add mode only)
                        if (!isEditMode) {
                            EntryTypeSegmentedControl(
                                selectedType = formState.entryType,
                                onSelectType = { newType ->
                                    formState = CommonEntryValidator.switchEntryType(formState, newType)
                                    validationErrors = CommonEntryValidationErrors()
                                    lastSavedBanner = null
                                }
                            )
                        }
                    }
                }

                // Scrollable Dynamic Form Body
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = horizontalPad, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Hero Amount Input Card (first card in scroll body for keyboard/compact-screen ergonomics)
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = IndSurface,
                            border = BorderStroke(
                                1.2.dp,
                                if (isIncome) IndGreen.copy(alpha = 0.35f) else IndNavyHeader.copy(alpha = 0.16f)
                            ),
                            shadowElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (isIncome) "INCOME AMOUNT" else "EXPENSE AMOUNT",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isIncome) IndGreenDark else IndTextSecondary,
                                        letterSpacing = 0.8.sp
                                    )
                                    Text(
                                        text = if (isIncome) "Credit (+)" else "Debit (-)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isIncome) IndGreenDark else IndRed
                                    )
                                }

                                OutlinedTextField(
                                    value = formState.amountText,
                                    onValueChange = { raw ->
                                        formState = formState.copy(
                                            amountText = CommonEntryValidator.sanitizeDecimalInput(raw)
                                        )
                                        if (validationErrors.amountError != null) {
                                            validationErrors = validationErrors.copy(amountError = null)
                                        }
                                    },
                                    placeholder = {
                                        Text(
                                            text = "0.00",
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = IndTextMuted
                                        )
                                    },
                                    prefix = {
                                        Text(
                                            text = "$currencySymbol ",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isIncome) IndGreenDark else IndNavyHeader
                                        )
                                    },
                                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isIncome) IndGreenDark else IndNavyHeader
                                    ),
                                    isError = validationErrors.amountError != null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Next
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = if (isIncome) IndGreen else IndNavyHeader,
                                        unfocusedBorderColor = IndBorderSubtle,
                                        focusedContainerColor = IndCardSecondary.copy(alpha = 0.4f),
                                        unfocusedContainerColor = IndCardSecondary.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("common_entry_amount_input")
                                )

                                // Quick Amount Shortcuts
                                val quickAmounts = if (isIncome) {
                                    listOf(5000, 10000, 25000, 50000)
                                } else {
                                    listOf(100, 500, 1000, 2000)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    quickAmounts.forEach { presetAmt ->
                                        Surface(
                                            onClick = {
                                                val current = formState.parsedAmount
                                                val next = current + presetAmt
                                                formState = formState.copy(
                                                    amountText = formatCompactAmount(next)
                                                )
                                                validationErrors = validationErrors.copy(amountError = null)
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isIncome) IndGreenLight else IndCardSecondary,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isIncome) IndGreen.copy(alpha = 0.2f) else IndBorderSubtle
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 36.dp)
                                                .testTag("quick_amount_$presetAmt")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "+$currencySymbol${if (presetAmt >= 1000) "${presetAmt / 1000}K" else "$presetAmt"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isIncome) IndGreenDark else IndNavyHeader,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!validationErrors.amountError.isNullOrBlank()) {
                                    InlineErrorBanner(message = validationErrors.amountError!!)
                                }
                            }
                        }

                        if (!lastSavedBanner.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndGreenLight,
                                border = BorderStroke(1.dp, IndGreen.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("common_entry_saved_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = IndGreenDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = lastSavedBanner!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndGreenDark,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        // 1. Title / Source + Income Quick Presets
                        EntryTitleFieldSection(
                            state = formState,
                            titleError = validationErrors.titleError,
                            onTitleChange = { next ->
                                var updated = formState.copy(titleText = next)
                                if (!isEditMode && !categoryManuallySelected) {
                                    if (updated.entryType == CommonEntryType.EXPENSE) {
                                        val suggestion = AdaptiveLearningEngine.suggestCategoryForTitleInput(
                                            title = next,
                                            notes = updated.expenseNotes,
                                            learnedRules = learnedRules,
                                            historicalDebits = allHistoricalDebits
                                        )
                                        if (suggestion != null) {
                                            val isCustomValid = !suggestion.categoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true) ||
                                                allExpenseCategories.any {
                                                    it.isCustom && it.customName.equals(suggestion.customCategoryName, ignoreCase = true)
                                                }
                                            val isStdValid = suggestion.categoryKey.equals(DebitCategory.CUSTOM.name, ignoreCase = true) ||
                                                allExpenseCategories.any { !it.isCustom && it.key.equals(suggestion.categoryKey, ignoreCase = true) }
                                            if (isCustomValid && isStdValid) {
                                                val isAutoRec = suggestion.categoryKey.equals(DebitCategory.EMI.name, ignoreCase = true) ||
                                                    suggestion.categoryKey.equals(DebitCategory.CHIT.name, ignoreCase = true)
                                                val suggestedTags = if (updated.expenseTags.isEmpty() && suggestion.tags.isNotEmpty()) {
                                                    suggestion.tags
                                                } else {
                                                    updated.expenseTags
                                                }
                                                updated = updated.copy(
                                                    expenseCategoryKey = suggestion.categoryKey,
                                                    customCategoryName = suggestion.customCategoryName,
                                                    expenseTags = suggestedTags,
                                                    isRecurring = if (isAutoRec) true else updated.isRecurring
                                                )
                                                autoCategorySource = suggestion.sourceLabel
                                            }
                                        } else {
                                            autoCategorySource = null
                                        }
                                    } else {
                                        val learnedIncCat = AdaptiveLearningEngine.inferLearnedIncomeCategory(
                                            title = next,
                                            currentCategory = IncomeCategory.OTHER.name
                                        )
                                        val matchedIncomeCat = com.example.data.model.IncomeCategory.entries.find {
                                            it.name.equals(learnedIncCat, ignoreCase = true)
                                        }
                                        if (matchedIncomeCat != null && matchedIncomeCat != com.example.data.model.IncomeCategory.OTHER) {
                                            updated = updated.copy(incomeCategory = matchedIncomeCat)
                                        }
                                    }
                                }
                                formState = updated
                                if (validationErrors.titleError != null) {
                                    validationErrors = validationErrors.copy(titleError = null)
                                }
                            },
                            onApplyIncomePreset = { preset ->
                                categoryManuallySelected = true
                                autoCategorySource = null
                                formState = formState.copy(
                                    titleText = preset.label,
                                    incomeCategory = preset.category,
                                    isRecurring = preset.defaultRecurring
                                )
                                validationErrors = validationErrors.copy(titleError = null)
                            }
                        )

                        // 2. Dynamic Category Picker (Expense Categories vs Income Categories)
                        if (isIncome) {
                            IncomeCategorySelectorSection(
                                selectedCategory = formState.incomeCategory,
                                onSelectCategory = { cat ->
                                    categoryManuallySelected = true
                                    formState = formState.copy(incomeCategory = cat)
                                }
                            )
                        } else {
                            if (!autoCategorySource.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                        .testTag("common_entry_auto_category_badge"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = IndBlue,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Auto-selected from $autoCategorySource",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndBlueDark
                                    )
                                }
                            }
                            ExpenseCategorySelectorSection(
                                selectedCategoryKey = formState.expenseCategoryKey,
                                selectedCustomName = formState.customCategoryName,
                                allCategories = allExpenseCategories,
                                frequentCategories = frequentExpenseCategories,
                                showAllCategories = showAllCategories,
                                categoryError = validationErrors.categoryError,
                                onToggleShowAll = { showAllCategories = !showAllCategories },
                                onSelectCategory = { key, customName ->
                                    categoryManuallySelected = true
                                    autoCategorySource = null
                                    val isAutoRecurring = key.equals(DebitCategory.EMI.name, ignoreCase = true) ||
                                        key.equals(DebitCategory.CHIT.name, ignoreCase = true)
                                    formState = formState.copy(
                                        expenseCategoryKey = key,
                                        customCategoryName = customName,
                                        isRecurring = if (isAutoRecurring) true else formState.isRecurring
                                    )
                                    validationErrors = validationErrors.copy(categoryError = null, emiError = null)
                                },
                                onOpenAddCustomCategory = onOpenAddCustomCategory
                            )
                        }

                        // 3. Expense-Only: Subcategory Tags
                        AnimatedVisibility(
                            visible = !isIncome,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            ExpenseTagsSection(
                                categoryKey = formState.expenseCategoryKey,
                                selectedTags = formState.expenseTags,
                                customExpenseTags = customExpenseTags,
                                onToggleTag = { tag ->
                                    val exists = formState.expenseTags.any { it.equals(tag, ignoreCase = true) }
                                    val updated = if (exists) {
                                        formState.expenseTags.filterNot { it.equals(tag, ignoreCase = true) }
                                    } else {
                                        formState.expenseTags + tag
                                    }
                                    formState = formState.copy(expenseTags = updated)
                                },
                                onOpenAddCustomTag = { showAddCustomTagDialog = true }
                            )
                        }

                        // 4. Date, Status, Payment Method (Expense-Only), and Recurring
                        val dateFieldLabel = when {
                            isIncome && formState.incomeIsReceived -> "Received Date"
                            isIncome -> "Expected Date"
                            formState.isDueDateExpense -> "Due Date"
                            else -> "Transaction Date"
                        }

                        EntrySectionCard(
                            title = "Schedule & Status",
                            subtitle = if (isIncome) "Track when this credit lands in your account"
                            else "Choose date, payment status, and method"
                        ) {
                            // Date Picker Row
                            Surface(
                                onClick = { showDatePicker = true },
                                shape = RoundedCornerShape(12.dp),
                                color = IndCardSecondary,
                                border = BorderStroke(1.dp, IndBorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 54.dp)
                                    .testTag("common_entry_date_button")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CalendarMonth,
                                            contentDescription = null,
                                            tint = if (isIncome) IndGreenDark else IndNavyHeader,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = dateFieldLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = IndTextSecondary,
                                                modifier = Modifier.testTag("common_entry_date_label")
                                            )
                                            Text(
                                                text = CommonEntryValidator.formatDateDisplay(formState.selectedDateMillis),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = IndTextPrimary
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Change",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isIncome) IndGreenDark else IndBlue
                                    )
                                }
                            }

                            // Status Toggle (Paid / Yet to Pay OR Received / Pending)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.common_entry_status_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndTextSecondary
                                )
                                if (isIncome) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SegmentedOptionPill(
                                            label = "Received",
                                            icon = Icons.Filled.CheckCircle,
                                            selected = formState.incomeIsReceived,
                                            selectedContainer = IndGreenLight,
                                            selectedContent = IndGreenDark,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("income_status_received"),
                                            onClick = { formState = formState.copy(incomeIsReceived = true) }
                                        )
                                        SegmentedOptionPill(
                                            label = "Pending",
                                            icon = Icons.Filled.HourglassTop,
                                            selected = !formState.incomeIsReceived,
                                            selectedContainer = IndAmberLight,
                                            selectedContent = Color(0xFFB45309),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("income_status_pending"),
                                            onClick = { formState = formState.copy(incomeIsReceived = false) }
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SegmentedOptionPill(
                                            label = "Paid",
                                            icon = Icons.Filled.CheckCircle,
                                            selected = formState.expenseIsPaid,
                                            selectedContainer = IndGreenLight,
                                            selectedContent = IndGreenDark,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("expense_status_paid"),
                                            onClick = { formState = formState.copy(expenseIsPaid = true) }
                                        )
                                        SegmentedOptionPill(
                                            label = "Yet to Pay",
                                            icon = Icons.Filled.Schedule,
                                            selected = !formState.expenseIsPaid,
                                            selectedContainer = IndAmberLight,
                                            selectedContent = Color(0xFFB45309),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("expense_status_unpaid"),
                                            onClick = { formState = formState.copy(expenseIsPaid = false) }
                                        )
                                    }
                                }
                            }

                            // Expense-Only: Payment Method
                            AnimatedVisibility(
                                visible = !isIncome,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.testTag("expense_payment_method_section")
                                ) {
                                    Text(
                                        text = stringResource(R.string.common_entry_payment_method),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IndTextSecondary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SegmentedOptionPill(
                                            label = "Bank / UPI",
                                            icon = Icons.Filled.AccountBalance,
                                            selected = formState.paymentMethod == ExpensePaymentMethod.BANK_OR_UPI,
                                            selectedContainer = IndBlueLight,
                                            selectedContent = IndNavyHeader,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("payment_method_bank"),
                                            onClick = {
                                                formState = formState.copy(
                                                    paymentMethod = ExpensePaymentMethod.BANK_OR_UPI,
                                                    instrumentType = if (formState.hasExplicitInstrument) TransactionInstrumentType.BANK_ACCOUNT else formState.instrumentType
                                                )
                                            }
                                        )
                                        SegmentedOptionPill(
                                            label = "Credit Card",
                                            icon = Icons.Filled.CreditCard,
                                            selected = formState.paymentMethod == ExpensePaymentMethod.CREDIT_CARD,
                                            selectedContainer = IndPurpleLight,
                                            selectedContent = IndPurple,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("payment_method_credit_card"),
                                            onClick = {
                                                formState = formState.copy(
                                                    paymentMethod = ExpensePaymentMethod.CREDIT_CARD,
                                                    instrumentType = if (formState.hasExplicitInstrument) TransactionInstrumentType.CREDIT_CARD else formState.instrumentType
                                                )
                                            }
                                        )
                                        SegmentedOptionPill(
                                            label = "Debit Card",
                                            icon = Icons.Filled.Payment,
                                            selected = formState.paymentMethod == ExpensePaymentMethod.DEBIT_CARD,
                                            selectedContainer = IndCyanLight,
                                            selectedContent = IndCyan,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("payment_method_debit_card"),
                                            onClick = {
                                                formState = formState.copy(
                                                    paymentMethod = ExpensePaymentMethod.DEBIT_CARD,
                                                    instrumentType = if (formState.hasExplicitInstrument) TransactionInstrumentType.DEBIT_CARD else formState.instrumentType
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            // Linked Account / Card / Peer Picker (Both Expense & Income)
                            val previewInstrument = remember(
                                formState.instrumentType,
                                formState.instrumentName,
                                formState.instrumentLast4,
                                formState.paymentMethod,
                                formState.hasExplicitInstrument
                            ) {
                                val fallbackType = when {
                                    isIncome -> TransactionInstrumentType.BANK_ACCOUNT
                                    formState.paymentMethod == ExpensePaymentMethod.CREDIT_CARD -> TransactionInstrumentType.CREDIT_CARD
                                    formState.paymentMethod == ExpensePaymentMethod.DEBIT_CARD -> TransactionInstrumentType.DEBIT_CARD
                                    else -> TransactionInstrumentType.BANK_ACCOUNT
                                }
                                val resolvedType = formState.instrumentType ?: fallbackType
                                ResolvedTransactionInstrument(
                                    type = resolvedType,
                                    name = formState.instrumentName.ifBlank { resolvedType.label },
                                    last4 = if (resolvedType == TransactionInstrumentType.PEER_TRANSFER) "" else formState.instrumentLast4,
                                    isExplicitOverride = formState.hasExplicitInstrument
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Linked Account / Card / Peer",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndTextSecondary
                                )
                                Surface(
                                    onClick = { showInstrumentPicker = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = IndCardSecondary,
                                    border = BorderStroke(1.dp, IndBorderSubtle),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("common_entry_instrument_button")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        TransactionInstrumentLogoBadge(
                                            instrument = previewInstrument,
                                            onClick = { showInstrumentPicker = true },
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Change",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isIncome) IndGreenDark else IndBlue
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = IndBorderSubtle)

                            // Recurring Toggle (Applies to both Expense and Income)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        formState = formState.copy(isRecurring = !formState.isRecurring)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Repeat,
                                        contentDescription = null,
                                        tint = if (formState.isRecurring) IndGreenDark else IndTextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = if (isIncome) stringResource(R.string.common_entry_recurring_income)
                                            else stringResource(R.string.common_entry_recurring_expense),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = IndTextPrimary
                                        )
                                        Text(
                                            text = if (!isIncome && (formState.isLoanOrEmiExpense || formState.expenseCategoryKey == DebitCategory.CHIT.name)) {
                                                "Loan/EMI and Chit entries repeat automatically each month"
                                            } else {
                                                "Auto-prefill when starting a new month"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IndTextSecondary
                                        )
                                    }
                                }
                                Switch(
                                    checked = formState.isRecurring,
                                    onCheckedChange = { formState = formState.copy(isRecurring = it) },
                                    modifier = Modifier.testTag("common_entry_recurring_switch"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = IndGreen
                                    )
                                )
                            }
                        }

                        // 5. Expense-Only: Loan / EMI Details (shown dynamically for EMI/Loan categories)
                        LoanEmiDetailsSection(
                            visible = formState.isLoanOrEmiExpense,
                            currencySymbol = currencySymbol,
                            principalText = formState.principalAmountText,
                            interestRateText = formState.interestRateText,
                            totalTenureText = formState.totalTenureMonthsText,
                            currentMonthText = formState.currentMonthTenureText,
                            emiError = validationErrors.emiError,
                            onPrincipalChange = {
                                formState = formState.copy(principalAmountText = it)
                                validationErrors = validationErrors.copy(emiError = null)
                            },
                            onInterestRateChange = {
                                formState = formState.copy(interestRateText = it)
                                validationErrors = validationErrors.copy(emiError = null)
                            },
                            onTotalTenureChange = {
                                formState = formState.copy(totalTenureMonthsText = it)
                                validationErrors = validationErrors.copy(emiError = null)
                            },
                            onCurrentMonthChange = {
                                formState = formState.copy(currentMonthTenureText = it)
                                validationErrors = validationErrors.copy(emiError = null)
                            }
                        )

                        // 6. Expense-Only: Notes
                        AnimatedVisibility(
                            visible = !isIncome,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            EntrySectionCard(
                                title = stringResource(R.string.common_entry_notes_label),
                                subtitle = "Add receipt reference, bill number, or remark"
                            ) {
                                OutlinedTextField(
                                    value = formState.expenseNotes,
                                    onValueChange = { formState = formState.copy(expenseNotes = it) },
                                    placeholder = { Text("Add any optional details...") },
                                    minLines = 2,
                                    maxLines = 4,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        imeAction = ImeAction.Done
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("common_entry_notes_input")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }

                // Sticky Bottom Action Bar
                Surface(
                    color = IndSurface,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, IndBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 680.dp)
                                .padding(horizontal = horizontalPad, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isEditMode) {
                                    OutlinedButton(
                                        onClick = onClose,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("common_entry_cancel_button"),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.2.dp, ctaColor.copy(alpha = 0.5f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ctaColor),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.common_entry_cancel),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { submitEntry(addAnother = true) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("common_entry_save_another_button"),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.2.dp, ctaColor.copy(alpha = 0.5f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ctaColor),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.common_entry_save_and_another),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Button(
                                    onClick = { submitEntry(addAnother = false) },
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .heightIn(min = 50.dp)
                                        .testTag("common_entry_save_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ctaColor,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when {
                                            editingIncome != null -> stringResource(R.string.common_entry_update_income)
                                            editingDebit != null -> stringResource(R.string.common_entry_update_expense)
                                            isIncome -> stringResource(R.string.common_entry_save_income)
                                            else -> stringResource(R.string.common_entry_save_expense)
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = formState.selectedDateMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            formState = formState.copy(selectedDateMillis = millis)
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("common_entry_date_confirm_button")
                ) {
                    Text("Select", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showAddCustomTagDialog) {
        AddCustomExpenseTagDialog(
            onDismiss = { showAddCustomTagDialog = false },
            onSave = { name, icon, color ->
                onSaveCustomExpenseTag(name, icon, color)
                val cleaned = name.trim()
                if (cleaned.isNotBlank() && formState.expenseTags.none { it.equals(cleaned, ignoreCase = true) }) {
                    formState = formState.copy(expenseTags = formState.expenseTags + cleaned)
                }
                showAddCustomTagDialog = false
            }
        )
    }

    if (showDeleteConfirmDialog) {
        if (editingDebit != null && onDeleteExpense != null) {
            ConfirmDeleteDialog(
                title = "Delete expense?",
                message = "Remove \"${editingDebit.getDisplayTitle()}\"? This cannot be undone.",
                onDismiss = { showDeleteConfirmDialog = false },
                onConfirm = {
                    showDeleteConfirmDialog = false
                    onDeleteExpense(editingDebit)
                    onClose()
                }
            )
        } else if (editingIncome != null && onDeleteIncome != null) {
            ConfirmDeleteDialog(
                title = "Delete income?",
                message = "Remove \"${editingIncome.title.ifBlank { editingIncome.name }}\" from this month? This cannot be undone.",
                onDismiss = { showDeleteConfirmDialog = false },
                onConfirm = {
                    showDeleteConfirmDialog = false
                    onDeleteIncome(editingIncome)
                    onClose()
                }
            )
        }
    }

    if (showInstrumentPicker) {
        val fallbackType = when {
            isIncome -> TransactionInstrumentType.BANK_ACCOUNT
            formState.paymentMethod == ExpensePaymentMethod.CREDIT_CARD -> TransactionInstrumentType.CREDIT_CARD
            formState.paymentMethod == ExpensePaymentMethod.DEBIT_CARD -> TransactionInstrumentType.DEBIT_CARD
            else -> TransactionInstrumentType.BANK_ACCOUNT
        }
        val currentType = formState.instrumentType ?: fallbackType
        val initialInst = ResolvedTransactionInstrument(
            type = currentType,
            name = formState.instrumentName.ifBlank { currentType.label },
            last4 = if (currentType == TransactionInstrumentType.PEER_TRANSFER) "" else formState.instrumentLast4,
            isExplicitOverride = formState.hasExplicitInstrument
        )
        ReassignInstrumentDialog(
            txTitle = formState.titleText.trim().ifBlank { if (isIncome) "Income Entry" else "Expense Entry" },
            txAmountText = if (formState.parsedAmount > 0) "$currencySymbol${formatCompactAmount(formState.parsedAmount)}" else "",
            isCredit = isIncome,
            initialInstrument = initialInst,
            overview = accountsOverview,
            onConfirm = { pickedType, pickedName, pickedLast4 ->
                val cleanLast4 = if (pickedType == TransactionInstrumentType.PEER_TRANSFER) "" else pickedLast4.filter { it.isDigit() }.takeLast(4)
                val syncedPaymentMethod = when (pickedType) {
                    TransactionInstrumentType.CREDIT_CARD -> ExpensePaymentMethod.CREDIT_CARD
                    TransactionInstrumentType.DEBIT_CARD -> ExpensePaymentMethod.DEBIT_CARD
                    TransactionInstrumentType.BANK_ACCOUNT,
                    TransactionInstrumentType.PEER_TRANSFER -> ExpensePaymentMethod.BANK_OR_UPI
                }
                formState = formState.copy(
                    instrumentType = pickedType,
                    instrumentName = pickedName.trim(),
                    instrumentLast4 = cleanLast4,
                    hasExplicitInstrument = true,
                    paymentMethod = if (!isIncome) syncedPaymentMethod else formState.paymentMethod,
                    expenseCategoryKey = if (!isIncome && pickedType == TransactionInstrumentType.PEER_TRANSFER) {
                        DebitCategory.PEER_TRANSFER.name
                    } else {
                        formState.expenseCategoryKey
                    }
                )
                showInstrumentPicker = false
            },
            onDismiss = { showInstrumentPicker = false }
        )
    }
}

private fun formatCompactAmount(value: Double): String {
    if (value <= 0.0) return ""
    return if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        "%.2f".format(value).trimEnd('0').trimEnd('.')
    }
}
