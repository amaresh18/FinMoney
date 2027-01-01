package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppTheme
import com.example.ui.theme.IndBlue
import com.example.ui.theme.IndCyan
import kotlinx.coroutines.delay

/**
 * Reusable 6-digit OTP box-only input component for FinMoney.
 *
 * Visually renders ONLY the individual digit boxes (no duplicate fallback text field).
 * Tapping any box focuses the backing numeric BasicTextField and opens the soft keyboard.
 * Supports SMS auto-read value injection, paste, and auto-submit on completion.
 */
@Composable
fun FinOtpCodeInput(
    otpValue: String,
    onOtpChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    testTag: String = "auth_otp_input",
    boxBackgroundColor: Color = AppTheme.colors.cardSecondary,
    boxBorderColor: Color = AppTheme.colors.border,
    focusedBorderColor: Color = IndCyan,
    filledBorderColor: Color = IndBlue,
    digitColor: Color = AppTheme.colors.textPrimary,
    placeholderDotColor: Color = AppTheme.colors.textMuted.copy(alpha = 0.45f),
    enabled: Boolean = true,
    autoFocus: Boolean = true,
    onComplete: ((String) -> Unit)? = null
) {
    val sanitizedValue = otpValue.filter { it.isDigit() }.take(length)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var hasFocus by remember { mutableStateOf(false) }
    var lastCompletedTriggered by remember { mutableStateOf("") }

    LaunchedEffect(sanitizedValue) {
        if (sanitizedValue.length < length) {
            lastCompletedTriggered = ""
        } else if (sanitizedValue.length == length && sanitizedValue != lastCompletedTriggered) {
            lastCompletedTriggered = sanitizedValue
            onComplete?.invoke(sanitizedValue)
        }
    }

    LaunchedEffect(autoFocus, enabled) {
        if (autoFocus && enabled) {
            delay(180)
            try {
                focusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: Exception) {}
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "otpCursor")
    val cursorAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "otpCursorAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "6 digit OTP input boxes" },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .height(52.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(enabled) {
                        if (enabled) {
                            detectTapGestures {
                                try {
                                    focusRequester.requestFocus()
                                    keyboardController?.show()
                                } catch (_: Exception) {}
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (index in 0 until length) {
                    val digit = sanitizedValue.getOrNull(index)?.toString() ?: ""
                    val isActiveBox = hasFocus && (
                        index == sanitizedValue.length ||
                            (sanitizedValue.length == length && index == length - 1)
                        )
                    val borderColor = when {
                        digit.isNotEmpty() -> filledBorderColor
                        isActiveBox -> focusedBorderColor
                        else -> boxBorderColor
                    }
                    val borderWidth = if (isActiveBox || digit.isNotEmpty()) 1.75.dp else 1.25.dp

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = boxBackgroundColor,
                        border = BorderStroke(borderWidth, borderColor),
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 42.dp, max = 54.dp)
                            .height(52.dp)
                            .testTag("${testTag}_box_$index")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                digit.isNotEmpty() -> {
                                    Text(
                                        text = digit,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = digitColor
                                    )
                                }
                                isActiveBox -> {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(22.dp)
                                            .alpha(cursorAlpha)
                                            .background(focusedBorderColor)
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "•",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = placeholderDotColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Visually transparent backing BasicTextField overlaid on the 6 boxes for touch-to-type, paste, & SMS autofill
            BasicTextField(
                value = sanitizedValue,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(length)
                    onOtpChange(digits)
                },
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                cursorBrush = SolidColor(Color.Transparent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (sanitizedValue.length == length) {
                            onComplete?.invoke(sanitizedValue)
                        } else {
                            keyboardController?.hide()
                        }
                    }
                ),
                modifier = Modifier
                    .matchParentSize()
                    .focusRequester(focusRequester)
                    .onFocusChanged { hasFocus = it.isFocused }
                    .testTag(testTag)
            )
        }
    }
}
