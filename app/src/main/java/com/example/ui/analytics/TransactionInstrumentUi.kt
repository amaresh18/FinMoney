package com.example.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.components.BrandLogoView
import com.example.ui.theme.*
import kotlin.math.abs

private val INSTRUMENT_PEER_GRADIENTS = listOf(
    listOf(Color(0xFF059669), Color(0xFF0D9488)),
    listOf(Color(0xFF2563EB), Color(0xFF4F46E5)),
    listOf(Color(0xFF9333EA), Color(0xFFDB2777)),
    listOf(Color(0xFFD97706), Color(0xFFEA580C)),
    listOf(Color(0xFF0284C7), Color(0xFF0369A1))
)

fun instrumentAccentColors(type: TransactionInstrumentType): Pair<Color, Color> = when (type) {
    TransactionInstrumentType.BANK_ACCOUNT -> Color(0xFFEAF2FF) to Color(0xFF0F4C81)
    TransactionInstrumentType.CREDIT_CARD -> Color(0xFFF3E8FF) to Color(0xFF6B21A8)
    TransactionInstrumentType.DEBIT_CARD -> Color(0xFFE0F2FE) to Color(0xFF0369A1)
    TransactionInstrumentType.PEER_TRANSFER -> Color(0xFFECFDF5) to Color(0xFF047857)
}

fun instrumentTypeIcon(type: TransactionInstrumentType): ImageVector = when (type) {
    TransactionInstrumentType.BANK_ACCOUNT -> Icons.Filled.AccountBalance
    TransactionInstrumentType.CREDIT_CARD -> Icons.Filled.CreditCard
    TransactionInstrumentType.DEBIT_CARD -> Icons.Filled.Payments
    TransactionInstrumentType.PEER_TRANSFER -> Icons.Filled.Person
}

@Composable
fun InstrumentMiniLogo(
    type: TransactionInstrumentType,
    name: String,
    sizeDp: Int = 18
) {
    if (type == TransactionInstrumentType.PEER_TRANSFER) {
        val label = name.trim().ifBlank { "P" }
        val initials = remember(label) {
            label.split(Regex("""\s+"""))
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "P" }
        }
        val grad = remember(label) {
            INSTRUMENT_PEER_GRADIENTS[abs(label.hashCode()) % INSTRUMENT_PEER_GRADIENTS.size]
        }
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(grad)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                fontSize = (sizeDp * 0.44f).sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1
            )
        }
    } else {
        BrandLogoView(
            name = name.ifBlank { type.label },
            badgeSize = sizeDp.dp,
            shape = CircleShape,
            fallbackCategory = type.label
        )
    }
}

/**
 * Compact interactive pill showing authentic Bank/Card/Peer logo + instrument label
 * on every individual transaction row. Tapping opens [ReassignInstrumentDialog].
 */
@Composable
fun TransactionInstrumentLogoBadge(
    instrument: ResolvedTransactionInstrument,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = instrumentAccentColors(instrument.type)
    val baseModifier = if (onClick != null) {
        modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    } else {
        modifier
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.22f)),
        modifier = baseModifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            InstrumentMiniLogo(
                type = instrument.type,
                name = instrument.name,
                sizeDp = 14
            )
            Text(
                text = instrument.displayLabel,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Filled.SwapHoriz,
                    contentDescription = "Change account, card or peer",
                    tint = fg.copy(alpha = 0.7f),
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

private data class QuickInstrumentOption(
    val type: TransactionInstrumentType,
    val name: String,
    val last4: String
)

/**
 * Lets the user reclassify any individual Debit, Credit, or Bank Alert transaction as
 * Bank Account, Credit Card, Debit Card, or Peer-to-Peer (P2P) — with quick-pick chips
 * featuring bank/card/peer logos from discovered records.
 */
@Composable
fun ReassignInstrumentDialog(
    txTitle: String,
    txAmountText: String,
    isCredit: Boolean,
    initialInstrument: ResolvedTransactionInstrument,
    overview: AnalyticsAccountsAndP2pOverview,
    onConfirm: (type: TransactionInstrumentType, name: String, last4: String) -> Unit,
    onDismiss: () -> Unit,
    onRemoveLink: (() -> Unit)? = null,
    onRemoveInstrumentEntity: ((type: TransactionInstrumentType, name: String, last4: String) -> Unit)? = null
) {
    var selectedType by remember(initialInstrument) { mutableStateOf(initialInstrument.type) }
    var nameInput by remember(initialInstrument) { mutableStateOf(initialInstrument.name.takeUnless { it.equals("Bank", true) || it.equals("Credit Card", true) || it.equals("Debit Card", true) || it.equals("Peer", true) }.orEmpty()) }
    var last4Input by remember(initialInstrument) { mutableStateOf(initialInstrument.last4) }
    var isManageMode by remember { mutableStateOf(false) }
    var pendingRemoveOption by remember { mutableStateOf<QuickInstrumentOption?>(null) }

    val quickOptions = remember(overview, selectedType) {
        when (selectedType) {
            TransactionInstrumentType.BANK_ACCOUNT -> overview.bankAccounts.map {
                QuickInstrumentOption(TransactionInstrumentType.BANK_ACCOUNT, it.bankName, it.last4)
            }
            TransactionInstrumentType.CREDIT_CARD -> overview.cards
                .filter { it.kind == PaymentInstrumentKind.CREDIT_CARD }
                .map { QuickInstrumentOption(TransactionInstrumentType.CREDIT_CARD, it.issuerBank, it.last4) }
            TransactionInstrumentType.DEBIT_CARD -> overview.cards
                .filter { it.kind == PaymentInstrumentKind.DEBIT_CARD }
                .map { QuickInstrumentOption(TransactionInstrumentType.DEBIT_CARD, it.issuerBank, it.last4) }
            TransactionInstrumentType.PEER_TRANSFER -> overview.p2pTransfers.map {
                QuickInstrumentOption(TransactionInstrumentType.PEER_TRANSFER, it.displayName, "")
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.95f)
                .testTag("reassign_instrument_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Change Payment Source",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader
                        )
                        Text(
                            text = "$txTitle · ${if (isCredit) "+" else "-"}$txAmountText",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCredit) IndGreenDark else IndTextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = IndTextSecondary)
                    }
                }

                Text(
                    text = "Select Type",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = IndTextSecondary
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.BANK_ACCOUNT,
                            selected = selectedType == TransactionInstrumentType.BANK_ACCOUNT,
                            onClick = { selectedType = TransactionInstrumentType.BANK_ACCOUNT },
                            modifier = Modifier.weight(1f)
                        )
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.PEER_TRANSFER,
                            selected = selectedType == TransactionInstrumentType.PEER_TRANSFER,
                            onClick = { selectedType = TransactionInstrumentType.PEER_TRANSFER },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.CREDIT_CARD,
                            selected = selectedType == TransactionInstrumentType.CREDIT_CARD,
                            onClick = { selectedType = TransactionInstrumentType.CREDIT_CARD },
                            modifier = Modifier.weight(1f)
                        )
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.DEBIT_CARD,
                            selected = selectedType == TransactionInstrumentType.DEBIT_CARD,
                            onClick = { selectedType = TransactionInstrumentType.DEBIT_CARD },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (quickOptions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (selectedType) {
                                    TransactionInstrumentType.BANK_ACCOUNT -> "All App Bank Accounts (${quickOptions.size})"
                                    TransactionInstrumentType.CREDIT_CARD -> "All App Credit Cards (${quickOptions.size})"
                                    TransactionInstrumentType.DEBIT_CARD -> "All App Debit Cards (${quickOptions.size})"
                                    TransactionInstrumentType.PEER_TRANSFER -> "All App Peers (${quickOptions.size})"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndTextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            if (onRemoveInstrumentEntity != null) {
                                TextButton(
                                    onClick = { isManageMode = !isManageMode },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("reassign_manage_toggle")
                                ) {
                                    Text(
                                        text = if (isManageMode) "Done" else "Remove",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isManageMode) IndNavyHeader else IndRed
                                    )
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(quickOptions) { opt ->
                                val isPicked = !isManageMode && nameInput.equals(opt.name, true) && last4Input == opt.last4
                                val (bg, fg) = instrumentAccentColors(opt.type)
                                Surface(
                                    onClick = {
                                        if (isManageMode && onRemoveInstrumentEntity != null) {
                                            pendingRemoveOption = opt
                                        } else {
                                            nameInput = opt.name
                                            last4Input = opt.last4
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = when {
                                        isManageMode -> Color(0xFFFEF2F2)
                                        isPicked -> fg
                                        else -> bg
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isManageMode -> IndRed.copy(alpha = 0.45f)
                                            isPicked -> fg
                                            else -> fg.copy(alpha = 0.28f)
                                        }
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        InstrumentMiniLogo(opt.type, opt.name, sizeDp = 22)
                                        Text(
                                            text = if (opt.last4.isNotBlank()) "${opt.name} ••${opt.last4}" else opt.name,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                isManageMode -> IndRed
                                                isPicked -> Color.White
                                                else -> fg
                                            },
                                            maxLines = 1
                                        )
                                        if (isManageMode) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Remove ${opt.name}",
                                                tint = IndRed,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = {
                        Text(
                            when (selectedType) {
                                TransactionInstrumentType.PEER_TRANSFER -> "Person / Peer Name"
                                TransactionInstrumentType.BANK_ACCOUNT -> "Bank Name (e.g. HDFC Bank)"
                                else -> "Issuing Bank (e.g. ICICI Bank)"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reassign_instrument_name_input")
                )

                if (selectedType != TransactionInstrumentType.PEER_TRANSFER) {
                    OutlinedTextField(
                        value = last4Input,
                        onValueChange = { input ->
                            last4Input = input.filter { it.isDigit() }.take(4)
                        },
                        label = { Text("Last 4 Digits (Optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reassign_instrument_last4_input")
                    )
                }

                if (onRemoveLink != null) {
                    TextButton(
                        onClick = onRemoveLink,
                        colors = ButtonDefaults.textButtonColors(contentColor = IndRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("reassign_instrument_remove_link")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Remove Linked Source", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            val finalName = nameInput.trim().ifBlank {
                                if (selectedType == TransactionInstrumentType.PEER_TRANSFER) txTitle else selectedType.label
                            }
                            onConfirm(selectedType, finalName, last4Input)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("reassign_instrument_save"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    pendingRemoveOption?.let { opt ->
        val displayLabel = if (opt.last4.isNotBlank()) "${opt.name} ••${opt.last4}" else opt.name
        AlertDialog(
            onDismissRequest = { pendingRemoveOption = null },
            title = { Text("Remove $displayLabel?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This removes \"$displayLabel\" from your identified ${opt.type.label.lowercase()} list without deleting any transaction records."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveInstrumentEntity?.invoke(opt.type, opt.name, opt.last4)
                        pendingRemoveOption = null
                        if (nameInput.equals(opt.name, true) && last4Input == opt.last4) {
                            nameInput = ""
                            last4Input = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                    modifier = Modifier.testTag("confirm_remove_quick_instrument")
                ) {
                    Text("Remove", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveOption = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Lets the user edit (rename, change last 4 digits, or reclassify type) or remove
 * an entire Account, Credit Card, Debit Card, or Peer entry.
 */
@Composable
fun ManageInstrumentEntityDialog(
    initialType: TransactionInstrumentType,
    initialName: String,
    initialLast4: String,
    transactionCount: Int,
    onSave: (newType: TransactionInstrumentType, newName: String, newLast4: String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember(initialType) { mutableStateOf(initialType) }
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var last4Input by remember(initialLast4) { mutableStateOf(initialLast4) }
    var confirmRemove by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.95f)
                .testTag("manage_instrument_entity_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Edit or Remove ${initialType.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = IndNavyHeader
                        )
                        Text(
                            text = if (transactionCount > 0) {
                                "Applies to $transactionCount linked transaction${if (transactionCount == 1) "" else "s"}"
                            } else {
                                "Update details or remove this incorrect entry"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = IndTextSecondary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = IndTextSecondary)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.BANK_ACCOUNT,
                            selected = selectedType == TransactionInstrumentType.BANK_ACCOUNT,
                            onClick = { selectedType = TransactionInstrumentType.BANK_ACCOUNT },
                            modifier = Modifier.weight(1f)
                        )
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.PEER_TRANSFER,
                            selected = selectedType == TransactionInstrumentType.PEER_TRANSFER,
                            onClick = { selectedType = TransactionInstrumentType.PEER_TRANSFER },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.CREDIT_CARD,
                            selected = selectedType == TransactionInstrumentType.CREDIT_CARD,
                            onClick = { selectedType = TransactionInstrumentType.CREDIT_CARD },
                            modifier = Modifier.weight(1f)
                        )
                        InstrumentTypeTile(
                            type = TransactionInstrumentType.DEBIT_CARD,
                            selected = selectedType == TransactionInstrumentType.DEBIT_CARD,
                            onClick = { selectedType = TransactionInstrumentType.DEBIT_CARD },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = {
                        Text(
                            when (selectedType) {
                                TransactionInstrumentType.PEER_TRANSFER -> "Person / Peer Name"
                                TransactionInstrumentType.BANK_ACCOUNT -> "Bank Name"
                                else -> "Issuing Bank"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manage_instrument_name_input")
                )

                if (selectedType != TransactionInstrumentType.PEER_TRANSFER) {
                    OutlinedTextField(
                        value = last4Input,
                        onValueChange = { input -> last4Input = input.filter { it.isDigit() }.take(4) },
                        label = { Text("Last 4 Digits (Optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_instrument_last4_input")
                    )
                }

                OutlinedButton(
                    onClick = { confirmRemove = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = IndRed),
                    border = BorderStroke(1.dp, IndRed.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("manage_instrument_remove_btn")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Remove Incorrect ${initialType.label}", fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            val cleanName = nameInput.trim().ifBlank { initialName.ifBlank { selectedType.label } }
                            onSave(selectedType, cleanName, last4Input)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("manage_instrument_save_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        val displayLabel = if (initialLast4.isNotBlank() && initialType != TransactionInstrumentType.PEER_TRANSFER) {
            "$initialName ••$initialLast4"
        } else {
            initialName
        }
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove $displayLabel?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This hides \"$displayLabel\" from Accounts, Cards & P2P and quick-select pickers. Your actual transactions are kept safe."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRemove = false
                        onRemove()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndRed),
                    modifier = Modifier.testTag("manage_instrument_confirm_remove")
                ) {
                    Text("Remove", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun InstrumentTypeTile(
    type: TransactionInstrumentType,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (softBg, accent) = instrumentAccentColors(type)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent else softBg.copy(alpha = 0.72f),
        border = BorderStroke(1.2.dp, if (selected) accent else accent.copy(alpha = 0.25f)),
        modifier = modifier
            .heightIn(min = 52.dp)
            .testTag("instrument_type_${type.name}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = instrumentTypeIcon(type),
                contentDescription = type.label,
                tint = if (selected) Color.White else accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = type.label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun instrumentFilterLabel(type: TransactionInstrumentType): String = when (type) {
    TransactionInstrumentType.BANK_ACCOUNT -> "Accounts"
    TransactionInstrumentType.CREDIT_CARD -> "Credit card"
    TransactionInstrumentType.DEBIT_CARD -> "Debit card"
    TransactionInstrumentType.PEER_TRANSFER -> "P2P"
}

/**
 * Reusable horizontal filter strip allowing users to identify and filter transactions
 * by Bank Accounts, Credit Cards, Debit Cards, or Peer-to-Peer (P2P) transfers.
 */
@Composable
fun InstrumentTypeFilterRow(
    selectedType: TransactionInstrumentType?,
    counts: Map<TransactionInstrumentType, Int>,
    onSelectType: (TransactionInstrumentType?) -> Unit,
    testTagPrefix: String = "filter_instrument",
    modifier: Modifier = Modifier
) {
    val totalCount = remember(counts) { counts.values.sum() }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 2.dp)
    ) {
        item(key = "inst_all") {
            val isSelected = selectedType == null
            Surface(
                onClick = { onSelectType(null) },
                shape = RoundedCornerShape(20.dp),
                color = if (isSelected) IndNavyHeader else IndBackground,
                border = BorderStroke(1.dp, if (isSelected) IndNavyHeader else IndBorderSubtle),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${testTagPrefix}_ALL")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "All ($totalCount)",
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) Color.White else IndTextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
        items(TransactionInstrumentType.entries, key = { "inst_${it.name}" }) { type ->
            val isSelected = selectedType == type
            val (_, accent) = instrumentAccentColors(type)
            val count = counts[type] ?: 0
            Surface(
                onClick = { onSelectType(if (isSelected) null else type) },
                shape = RoundedCornerShape(20.dp),
                color = if (isSelected) accent else IndBackground,
                border = BorderStroke(1.dp, if (isSelected) accent else accent.copy(alpha = 0.28f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${testTagPrefix}_${type.name}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = instrumentTypeIcon(type),
                        contentDescription = null,
                        tint = if (isSelected) Color.White else accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "${instrumentFilterLabel(type)} ($count)",
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) Color.White else IndTextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

