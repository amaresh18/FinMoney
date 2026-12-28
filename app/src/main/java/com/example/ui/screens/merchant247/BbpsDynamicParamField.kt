package com.example.ui.screens.merchant247

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.merchant247.BbpsFieldCatalog
import com.example.merchant247.BbpsFieldControlType
import com.example.merchant247.BbpsResolvedFieldSpec
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndNavyHeader
import com.example.ui.theme.IndTextSecondary
import java.util.Calendar
import java.util.TimeZone

/**
 * Renders a single BBPS input parameter using the right native Android control:
 * - ExposedDropdownMenuBox for discrete choices (e.g., NPS Tier I / Tier II, Ward, Distributor, Mode)
 * - DatePickerDialog for DOB / Date fields formatted to the biller's exact pattern (with auto-conversion on blur)
 * - Decimal ₹ Amount input for Contribution / Premium / EMI amount fields
 * - Uppercase alphanumeric input for Vehicle Registration Number (VRN) / PAN
 * - Proper numeric/email/text keyboards & clear placeholders for all other categories
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BbpsDynamicParamField(
    resolved: BbpsResolvedFieldSpec,
    value: String,
    index: Int,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = resolved.spec
    val labelText = spec.paramName + if (spec.isOptional) " (Optional)" else ""
    val testTag = "m247_bbps_param_$index"

    when (resolved.controlType) {
        BbpsFieldControlType.DROPDOWN -> {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded },
                modifier = modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(labelText, fontWeight = FontWeight.SemiBold) },
                    placeholder = {
                        Text(
                            text = resolved.placeholder,
                            color = IndTextSecondary
                        )
                    },
                    supportingText = if (resolved.helperText.isNotBlank()) {
                        {
                            Text(
                                text = resolved.helperText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = IndTextSecondary
                            )
                        }
                    } else null,
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                    },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                        .testTag(testTag)
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    resolved.dropdownOptions.forEach { option ->
                        val isSelected = value.equals(option, ignoreCase = true)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isSelected) IndBlue else IndNavyHeader
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = IndBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                onValueChange(option)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }

        BbpsFieldControlType.DATE -> {
            var showDatePicker by remember { mutableStateOf(false) }
            var hadFocus by remember { mutableStateOf(false) }
            val dateKeyboardType = if (resolved.dateFormatPattern.contains("MMM")) {
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii
                )
            } else {
                KeyboardOptions(keyboardType = KeyboardType.Number)
            }
            OutlinedTextField(
                value = value,
                onValueChange = { raw ->
                    onValueChange(BbpsFieldCatalog.sanitizeInput(raw, resolved))
                },
                label = { Text(labelText, fontWeight = FontWeight.SemiBold) },
                placeholder = {
                    Text(resolved.placeholder, color = IndTextSecondary)
                },
                supportingText = if (resolved.helperText.isNotBlank()) {
                    {
                        Text(
                            text = resolved.helperText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = IndTextSecondary
                        )
                    }
                } else null,
                trailingIcon = {
                    IconButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.testTag("${testTag}_date_picker_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = "Pick ${spec.paramName}",
                            tint = IndBlue
                        )
                    }
                },
                keyboardOptions = dateKeyboardType,
                singleLine = true,
                modifier = modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            hadFocus = true
                        } else if (hadFocus) {
                            hadFocus = false
                            val converted = BbpsFieldCatalog.normalizeDateValue(value, resolved)
                            if (converted.isNotBlank() && converted != value) {
                                onValueChange(converted)
                            }
                        }
                    }
                    .testTag(testTag)
            )

            if (showDatePicker) {
                val initialMillis = remember(value, resolved.dateFormatPattern) {
                    parseDateToUtcMillis(value, resolved)
                }
                val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
                DatePickerDialog(
                    onDismissRequest = { showDatePicker = false },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                datePickerState.selectedDateMillis?.let { millis ->
                                    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                        timeInMillis = millis
                                    }
                                    val formatted = BbpsFieldCatalog.formatDateForPattern(
                                        year = cal.get(Calendar.YEAR),
                                        month1Based = cal.get(Calendar.MONTH) + 1,
                                        dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                                        pattern = resolved.dateFormatPattern,
                                        monthCasing = resolved.dateMonthCasing,
                                        regex = resolved.spec.regex
                                    )
                                    onValueChange(formatted)
                                }
                                showDatePicker = false
                            }
                        ) {
                            Text("Select", fontWeight = FontWeight.Bold, color = IndBlue)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDatePicker = false }) {
                            Text("Cancel", color = IndTextSecondary)
                        }
                    }
                ) {
                    DatePicker(state = datePickerState)
                }
            }
        }

        BbpsFieldControlType.AMOUNT -> {
            OutlinedTextField(
                value = value,
                onValueChange = { raw ->
                    onValueChange(BbpsFieldCatalog.sanitizeInput(raw, resolved))
                },
                label = { Text(labelText, fontWeight = FontWeight.SemiBold) },
                placeholder = { Text(resolved.placeholder, color = IndTextSecondary) },
                prefix = {
                    Text(
                        text = "₹ ",
                        fontWeight = FontWeight.ExtraBold,
                        color = IndNavyHeader
                    )
                },
                supportingText = if (resolved.helperText.isNotBlank()) {
                    {
                        Text(
                            text = resolved.helperText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = IndTextSecondary
                        )
                    }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
        }

        else -> {
            val keyboardOptions = when (resolved.controlType) {
                BbpsFieldControlType.MOBILE,
                BbpsFieldControlType.CARD_LAST4,
                BbpsFieldControlType.CARD_NUMBER,
                BbpsFieldControlType.PRAN_OR_MOBILE,
                BbpsFieldControlType.NUMERIC_ID -> KeyboardOptions(keyboardType = KeyboardType.Number)
                BbpsFieldControlType.EMAIL -> KeyboardOptions(keyboardType = KeyboardType.Email)
                BbpsFieldControlType.VEHICLE_NUMBER,
                BbpsFieldControlType.PAN -> KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii
                )
                else -> KeyboardOptions(keyboardType = KeyboardType.Text)
            }
            OutlinedTextField(
                value = value,
                onValueChange = { raw ->
                    onValueChange(BbpsFieldCatalog.sanitizeInput(raw, resolved))
                },
                label = { Text(labelText, fontWeight = FontWeight.SemiBold) },
                placeholder = if (resolved.placeholder.isNotBlank()) {
                    { Text(resolved.placeholder, color = IndTextSecondary) }
                } else null,
                supportingText = if (resolved.helperText.isNotBlank()) {
                    {
                        Text(
                            text = resolved.helperText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = IndTextSecondary
                        )
                    }
                } else null,
                keyboardOptions = keyboardOptions,
                singleLine = true,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
        }
    }
}

private fun parseDateToUtcMillis(raw: String, resolved: BbpsResolvedFieldSpec): Long? {
    val parsed = BbpsFieldCatalog.parseDateComponents(raw, resolved.dateFormatPattern) ?: return null
    val (year, month1, day) = parsed
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(year, month1 - 1, day)
    }.timeInMillis
}
