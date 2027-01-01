package com.example.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.*
import kotlin.math.abs

private val ReconEmeraldBg = Color(0xFFECFDF5)
private val ReconEmeraldText = Color(0xFF047857)
private val ReconRoseBg = Color(0xFFFEF2F2)
private val ReconRoseText = Color(0xFFDC2626)
private val ReconAmberBg = Color(0xFFFFFBEB)
private val ReconAmberBorder = Color(0xFFFCD34D)
private val ReconAmberText = Color(0xFFB45309)
private val ReconSlateBg = Color(0xFFF1F5F9)
private val ReconSlateBorder = Color(0xFFCBD5E1)

@Composable
internal fun CompactStartEndStrip(
    startLabel: String,
    endLabel: String,
    startValue: Double,
    endValue: Double,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    isCreditCard: Boolean = false,
    isInferred: Boolean = false,
    isManual: Boolean = false,
    reconciliationDiff: Double? = null,
    onDarkSurface: Boolean = false,
    modifier: Modifier = Modifier
) {
    val endHealthy = if (isCreditCard) endValue <= 0.5 else endValue >= -0.01
    val startTextColor = if (onDarkSurface) Color.White.copy(alpha = 0.85f) else IndTextSecondary
    val endTextColor = when {
        onDarkSurface -> if (endHealthy) Color(0xFF6EE7B7) else Color(0xFFFDE68A)
        else -> if (endHealthy) ReconEmeraldText else ReconRoseText
    }
    val hasDiff = reconciliationDiff != null && abs(reconciliationDiff) > 0.5
    val isMatched = reconciliationDiff != null && !hasDiff

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = "$startLabel ${formatSignedCompact(startValue, currencySymbol, isPrivacyVisible)}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum"
            ),
            color = startTextColor,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "→",
            fontSize = 10.sp,
            color = if (onDarkSurface) Color.White.copy(alpha = 0.55f) else IndTextMuted
        )
        Text(
            text = "$endLabel ${formatSignedCompact(endValue, currencySymbol, isPrivacyVisible)}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = endTextColor,
            maxLines = 1,
            softWrap = false
        )
        when {
            isMatched && !onDarkSurface -> {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Balanced",
                    tint = ReconEmeraldText,
                    modifier = Modifier.size(13.dp)
                )
            }
            hasDiff && !onDarkSurface -> {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ReconAmberBg
                ) {
                    Text(
                        text = "Diff",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ReconAmberText,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            isManual && !onDarkSurface -> {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ReconSlateBg
                ) {
                    Text(
                        text = "Edited",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = IndTextSecondary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            isInferred && !onDarkSurface -> {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = IndBlue.copy(alpha = 0.10f)
                ) {
                    Text(
                        text = "Auto",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = IndBlue,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReconciliationEquationCard(
    startTitle: String,
    endTitle: String,
    creditLabel: String,
    debitLabel: String,
    startingBalance: Double,
    totalCredits: Double,
    totalDebits: Double,
    endingBalance: Double,
    isCreditCard: Boolean,
    isInferred: Boolean,
    isManual: Boolean,
    latestAlertBalance: Double?,
    reconciliationDiff: Double?,
    currencySymbol: String,
    isPrivacyVisible: Boolean,
    onEditStartClick: (() -> Unit)?,
    onMatchAlertClick: (() -> Unit)?
) {
    val endHealthy = if (isCreditCard) endingBalance <= 0.5 else endingBalance >= -0.01
    val endBg = if (endHealthy) ReconEmeraldBg else ReconRoseBg
    val endBorder = if (endHealthy) ReconEmeraldText.copy(alpha = 0.35f) else ReconRoseText.copy(alpha = 0.35f)
    val endColor = if (endHealthy) ReconEmeraldText else ReconRoseText
    val hasDiff = reconciliationDiff != null && abs(reconciliationDiff) > 0.5
    val isMatched = reconciliationDiff != null && !hasDiff

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFF8FAFC),
        border = BorderStroke(0.5.dp, IndBorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reconciliation_equation_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Tappable Starting Balance + Ending Balance
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { onEditStartClick?.invoke() },
                    enabled = onEditStartClick != null,
                    shape = RoundedCornerShape(12.dp),
                    color = IndSurface,
                    border = BorderStroke(0.5.dp, IndBorderSubtle),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .testTag("edit_starting_balance_tile")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = startTitle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isManual || isInferred) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isManual) IndNavyHeader.copy(alpha = 0.08f) else IndBlue.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = if (isManual) "Edited" else "Auto",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isManual) IndNavyHeader else IndBlue,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (onEditStartClick != null) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Edit starting balance",
                                    tint = IndTextSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Text(
                            text = formatSignedFull(startingBalance, currencySymbol, isPrivacyVisible),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = IndNavyHeader,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = endBg,
                    border = BorderStroke(0.5.dp, endBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .testTag("ending_balance_tile")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "= $endTitle",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = endColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = formatSignedFull(endingBalance, currencySymbol, isPrivacyVisible),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = endColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Row 2: Formula breakdown (+ Credits / - Debits)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ReconEmeraldBg,
                    border = BorderStroke(1.dp, ReconEmeraldText.copy(alpha = 0.22f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isCreditCard) "- $creditLabel" else "+ $creditLabel",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ReconEmeraldText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatUnsignedFull(totalCredits, currencySymbol, isPrivacyVisible),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReconEmeraldText,
                            maxLines = 1
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ReconRoseBg,
                    border = BorderStroke(1.dp, ReconRoseText.copy(alpha = 0.22f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isCreditCard) "+ $debitLabel" else "- $debitLabel",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ReconRoseText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatUnsignedFull(totalDebits, currencySymbol, isPrivacyVisible),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReconRoseText,
                            maxLines = 1
                        )
                    }
                }
            }

            // Row 3: Bank Alert Reconciliation Status (when SMS/alert balance exists)
            if (latestAlertBalance != null && reconciliationDiff != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isMatched) ReconEmeraldBg else ReconAmberBg,
                    border = BorderStroke(
                        1.dp,
                        if (isMatched) ReconEmeraldText.copy(alpha = 0.3f) else ReconAmberBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isMatched) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                contentDescription = if (isMatched) "Matched" else "Difference",
                                tint = if (isMatched) ReconEmeraldText else ReconAmberText,
                                modifier = Modifier.size(16.dp)
                            )
                            val statusText = if (isMatched) {
                                "Matched alert balance ${formatUnsignedFull(latestAlertBalance, currencySymbol, isPrivacyVisible)}"
                            } else {
                                "Diff ${formatSignedFull(reconciliationDiff, currencySymbol, isPrivacyVisible)} vs alert ${formatUnsignedFull(latestAlertBalance, currencySymbol, isPrivacyVisible)}"
                            }
                            Text(
                                text = statusText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isMatched) ReconEmeraldText else ReconAmberText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (hasDiff && onMatchAlertClick != null) {
                            TextButton(
                                onClick = onMatchAlertClick,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("match_alert_balance_button")
                            ) {
                                Text(
                                    text = "Match",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ReconAmberText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditStartingBalanceDialog(
    entityTitle: String,
    balanceLabel: String,
    currentStartingBalance: Double,
    autoSuggestedStart: Double?,
    isManualOverride: Boolean,
    currencySymbol: String,
    allowNegative: Boolean,
    onSave: (Double?) -> Unit,
    onDismiss: () -> Unit
) {
    var inputText by remember(entityTitle, currentStartingBalance) {
        val formatted = if (currentStartingBalance == 0.0) "0" else {
            if (currentStartingBalance % 1.0 == 0.0) currentStartingBalance.toLong().toString()
            else String.format(java.util.Locale.US, "%.2f", currentStartingBalance)
        }
        mutableStateOf(formatted)
    }
    val parsedValue = inputText.trim().replace(",", "").toDoubleOrNull()
    val isValid = parsedValue != null && (allowNegative || parsedValue >= 0.0)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = IndSurface),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(0.95f)
                .testTag("edit_starting_balance_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Edit $balanceLabel",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = IndNavyHeader
                )
                Text(
                    text = entityTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IndTextSecondary,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        val allowed = if (allowNegative) Regex("""^-?\d*\.?\d{0,2}$""") else Regex("""^\d*\.?\d{0,2}$""")
                        val cleaned = raw.replace(",", "")
                        if (cleaned.isEmpty() || cleaned == "-" || allowed.matches(cleaned)) {
                            inputText = cleaned
                        }
                    },
                    label = { Text("$balanceLabel ($currencySymbol)") },
                    prefix = { Text(currencySymbol, fontWeight = FontWeight.Bold) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (allowNegative) KeyboardType.Text else KeyboardType.Decimal
                    ),
                    supportingText = {
                        if (allowNegative) {
                            Text("Use negative if you owed at period start.", fontSize = 11.sp)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("starting_balance_input")
                )

                if (autoSuggestedStart != null) {
                    OutlinedButton(
                        onClick = {
                            onSave(null)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, IndBlue.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("auto_calculate_start_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = IndBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Auto from alert (${formatSignedFull(autoSuggestedStart, currencySymbol, true)})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndBlue
                        )
                    }
                } else if (isManualOverride) {
                    TextButton(
                        onClick = {
                            onSave(null)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Reset to ${currencySymbol}0", color = IndTextSecondary, fontWeight = FontWeight.SemiBold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Cancel", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            if (isValid && parsedValue != null) {
                                onSave(parsedValue)
                                onDismiss()
                            }
                        },
                        enabled = isValid,
                        colors = ButtonDefaults.buttonColors(containerColor = IndNavyHeader),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_starting_balance_button")
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun formatSignedCompact(amount: Double, currencySymbol: String, visible: Boolean): String {
    if (!visible) return "$currencySymbol•••"
    val absAmt = abs(amount)
    val prefix = if (amount < -0.005) "-" else ""
    return "$prefix${AnalyticsMetricsEngine.formatCompactCurrency(absAmt, currencySymbol)}"
}

private fun formatSignedFull(amount: Double, currencySymbol: String, visible: Boolean): String {
    if (!visible) return "$currencySymbol••••"
    val absAmt = abs(amount)
    val prefix = if (amount < -0.005) "-" else ""
    return "$prefix${AnalyticsMetricsEngine.formatFullCurrency(absAmt, currencySymbol)}"
}

private fun formatUnsignedFull(amount: Double, currencySymbol: String, visible: Boolean): String {
    if (!visible) return "$currencySymbol••••"
    return AnalyticsMetricsEngine.formatFullCurrency(abs(amount), currencySymbol)
}
