package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.localization.AppStrings
import com.example.security.EmailSendResult
import com.example.security.EmailVerificationService
import com.example.security.EmailVerifyResult
import com.example.ui.theme.DarkOnSurfaceVariant
import com.example.ui.theme.WeBrandGradient
import com.example.ui.theme.WeEmerald
import com.example.ui.theme.WePurple
import com.example.ui.theme.WePurpleLight
import com.example.ui.theme.WeRose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val OTP_LENGTH = 6
private const val EMPTY_BACKSPACE_SENTINEL = "\u200B"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmailVerificationCard(
    email: String,
    isVerified: Boolean,
    strings: AppStrings,
    currentLanguage: String = "en",
    darkSurface: Boolean = true,
    onVerified: (email: String, verificationProof: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val normalizedEmail = email.trim().lowercase()
    val validEmail = EmailVerificationService.isValidEmail(normalizedEmail)
    if (!validEmail && !isVerified) return

    val scope = rememberCoroutineScope()
    val isHausa = currentLanguage == "ha"

    var isSending by remember(normalizedEmail) { mutableStateOf(false) }
    var isChecking by remember(normalizedEmail) { mutableStateOf(false) }
    var codeRequested by remember(normalizedEmail) { mutableStateOf(false) }
    var showOtpSheet by remember(normalizedEmail) { mutableStateOf(false) }
    var codeExpiresAtMillis by remember(normalizedEmail) { mutableLongStateOf(0L) }
    var cooldownSeconds by remember(normalizedEmail) { mutableIntStateOf(0) }
    var statusMessage by remember(normalizedEmail) { mutableStateOf<String?>(null) }
    var statusIsError by remember(normalizedEmail) { mutableStateOf(false) }
    var modalError by remember(normalizedEmail) { mutableStateOf<String?>(null) }
    var shakeTrigger by remember(normalizedEmail) { mutableIntStateOf(0) }
    var resetFocusTrigger by remember(normalizedEmail) { mutableIntStateOf(0) }
    val digits = remember(normalizedEmail) { mutableStateListOf("", "", "", "", "", "") }

    val fullCode = digits.joinToString(separator = "")

    fun clearDigits() {
        for (i in 0 until OTP_LENGTH) {
            digits[i] = ""
        }
    }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1000)
            cooldownSeconds -= 1
        }
    }

    LaunchedEffect(isVerified) {
        if (isVerified) {
            showOtpSheet = false
            codeRequested = false
            modalError = null
            statusMessage = null
            statusIsError = false
            clearDigits()
        }
    }

    fun mapOtpErrorMessage(rawMessage: String): String {
        val lower = rawMessage.lowercase()
        return when {
            "expired" in lower -> if (isHausa) "Lamba ta ƙare, sake turawa" else "Code expired, resend"
            "incorrect" in lower || "wrong" in lower || "invalid" in lower ->
                if (isHausa) "Lambar ba daidai ba ce" else "Wrong code"
            else -> rawMessage
        }
    }

    fun triggerSendCode(fromSheet: Boolean = false) {
        if (isSending || cooldownSeconds > 0) return
        isSending = true
        statusMessage = null
        statusIsError = false
        if (fromSheet) {
            modalError = null
        }
        scope.launch {
            when (
                val res = EmailVerificationService.sendVerification(
                    email = normalizedEmail,
                    language = currentLanguage,
                    purpose = "verify_email"
                )
            ) {
                is EmailSendResult.OtpCodeSent -> {
                    codeRequested = true
                    cooldownSeconds = res.cooldownSeconds.coerceAtLeast(1)
                    codeExpiresAtMillis = System.currentTimeMillis() + (res.expiresMinutes * 60_000L)
                    clearDigits()
                    modalError = null
                    statusIsError = false
                    statusMessage = null
                    resetFocusTrigger += 1
                    showOtpSheet = true
                }
                is EmailSendResult.AlreadyVerified -> {
                    codeRequested = false
                    showOtpSheet = false
                    modalError = null
                    statusIsError = false
                    statusMessage = null
                    clearDigits()
                    onVerified(res.email, "")
                }
                is EmailSendResult.Error -> {
                    if (res.cooldownRemainingSeconds > 0) {
                        cooldownSeconds = res.cooldownRemainingSeconds
                    }
                    if (fromSheet) {
                        modalError = res.message
                    } else {
                        statusIsError = true
                        statusMessage = res.message
                    }
                }
            }
            isSending = false
        }
    }

    fun submitEmailOtp() {
        if (isChecking || fullCode.length != OTP_LENGTH) return
        if (codeExpiresAtMillis > 0L && System.currentTimeMillis() > codeExpiresAtMillis) {
            modalError = if (isHausa) "Lamba ta ƙare, sake turawa" else "Code expired, resend"
            shakeTrigger += 1
            return
        }
        isChecking = true
        modalError = null
        scope.launch {
            when (val check = EmailVerificationService.verifyOtpViaServer(normalizedEmail, fullCode)) {
                is EmailVerifyResult.Verified -> {
                    statusIsError = false
                    statusMessage = null
                    modalError = null
                    codeRequested = false
                    showOtpSheet = false
                    clearDigits()
                    onVerified(check.email, check.verificationProof)
                }
                is EmailVerifyResult.Invalid -> {
                    modalError = mapOtpErrorMessage(check.message)
                    shakeTrigger += 1
                }
            }
            isChecking = false
        }
    }

    val cardColor = when {
        isVerified -> WeEmerald.copy(alpha = if (darkSurface) 0.14f else 0.10f)
        darkSurface -> Color.White.copy(alpha = 0.06f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }
    val borderColor = when {
        isVerified -> WeEmerald.copy(alpha = 0.55f)
        darkSurface -> WePurpleLight.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outline
    }
    val primaryTextColor = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = if (darkSurface) DarkOnSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isVerified) Icons.Filled.CheckCircle else Icons.Filled.MarkEmailUnread,
                        contentDescription = if (isVerified) strings.emailVerifiedLabel else strings.emailPendingLabel,
                        tint = if (isVerified) WeEmerald else WePurpleLight,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = if (isVerified) strings.emailVerifiedLabel else strings.emailPendingLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isVerified) WeEmerald else primaryTextColor
                        )
                        Text(
                            text = normalizedEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryTextColor
                        )
                    }
                }

                if (!isVerified) {
                    WeAppOutlinedButton(
                        onClick = { triggerSendCode(fromSheet = false) },
                        enabled = !isSending && cooldownSeconds == 0,
                        isLoading = isSending,
                        autoTapLoading = false,
                        border = BorderStroke(1.dp, WePurpleLight.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = WePurple.copy(alpha = if (darkSurface) 0.24f else 0.12f),
                            contentColor = if (darkSurface) Color.White else WePurple
                        ),
                        spinnerColor = if (darkSurface) Color.White else WePurple,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("send_email_code_button")
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                cooldownSeconds > 0 -> "${strings.resendCodeBtn} (${cooldownSeconds}s)"
                                codeRequested -> strings.resendCodeBtn
                                else -> strings.sendCodeBtn
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (!isVerified && codeRequested && !showOtpSheet) {
                WeAppOutlinedButton(
                    onClick = {
                        modalError = null
                        showOtpSheet = true
                    },
                    enabled = !isSending,
                    autoTapLoading = false,
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (darkSurface) Color.White else WePurple
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reopen_email_otp_sheet_button")
                ) {
                    Icon(Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isHausa) "Shigar da Lambar Tabbatarwa" else "Enter Verification Code",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (statusMessage != null) {
                Text(
                    text = statusMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) WeRose else secondaryTextColor
                )
            }
        }
    }

    if (showOtpSheet && !isVerified) {
        EmailOtpVerificationSheet(
            email = normalizedEmail,
            digits = digits,
            isChecking = isChecking,
            isSending = isSending,
            cooldownSeconds = cooldownSeconds,
            errorMessage = modalError,
            shakeTrigger = shakeTrigger,
            resetFocusTrigger = resetFocusTrigger,
            isHausa = isHausa,
            onDigitsChanged = {
                if (modalError != null) {
                    modalError = null
                }
            },
            onVerifyClick = ::submitEmailOtp,
            onResendClick = { triggerSendCode(fromSheet = true) },
            onDismiss = {
                if (!isChecking) {
                    showOtpSheet = false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmailOtpVerificationSheet(
    email: String,
    digits: MutableList<String>,
    isChecking: Boolean,
    isSending: Boolean,
    cooldownSeconds: Int,
    errorMessage: String?,
    shakeTrigger: Int,
    resetFocusTrigger: Int,
    isHausa: Boolean,
    onDigitsChanged: () -> Unit,
    onVerifyClick: () -> Unit,
    onResendClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusRequesters = remember { List(OTP_LENGTH) { FocusRequester() } }
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val shakeOffset = remember { Animatable(0f) }
    val fullCode = digits.joinToString(separator = "")
    var focusedIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(resetFocusTrigger) {
        delay(180)
        runCatching { focusRequesters[0].requestFocus() }
    }

    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            val amplitude = with(density) { 12.dp.toPx() }
            val sequence = listOf(-1f, 1f, -0.75f, 0.75f, -0.45f, 0.45f, 0f)
            for (step in sequence) {
                shakeOffset.animateTo(
                    targetValue = amplitude * step,
                    animationSpec = tween(durationMillis = 48)
                )
            }
        }
    }

    fun applyPasteOrInput(index: Int, rawValue: String) {
        val cleaned = rawValue.replace(EMPTY_BACKSPACE_SENTINEL, "").filter { it.isDigit() }
        val currentDigit = digits[index]

        when {
            cleaned.isEmpty() -> {
                if (currentDigit.isNotEmpty()) {
                    digits[index] = ""
                    onDigitsChanged()
                } else if (index > 0) {
                    digits[index - 1] = ""
                    onDigitsChanged()
                    runCatching { focusRequesters[index - 1].requestFocus() }
                }
            }
            cleaned.length == 1 -> {
                digits[index] = cleaned
                onDigitsChanged()
                if (index < OTP_LENGTH - 1) {
                    runCatching { focusRequesters[index + 1].requestFocus() }
                } else {
                    focusManager.clearFocus()
                }
            }
            cleaned.length == 2 && currentDigit.isNotEmpty() -> {
                val nextDigit = if (cleaned.startsWith(currentDigit)) {
                    cleaned.last().toString()
                } else {
                    cleaned.first().toString()
                }
                digits[index] = nextDigit
                onDigitsChanged()
                if (index < OTP_LENGTH - 1) {
                    runCatching { focusRequesters[index + 1].requestFocus() }
                } else {
                    focusManager.clearFocus()
                }
            }
            else -> {
                val pasted = if (cleaned.length > OTP_LENGTH) cleaned.takeLast(OTP_LENGTH) else cleaned
                val startIndex = if (pasted.length == OTP_LENGTH) 0 else index
                for (offset in pasted.indices) {
                    val target = startIndex + offset
                    if (target < OTP_LENGTH) {
                        digits[target] = pasted[offset].toString()
                    }
                }
                onDigitsChanged()
                val nextFocus = startIndex + pasted.length
                if (nextFocus >= OTP_LENGTH) {
                    focusManager.clearFocus()
                } else {
                    runCatching { focusRequesters[nextFocus].requestFocus() }
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("email_otp_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(WeBrandGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MarkEmailRead,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = if (isHausa) "Shigar da Lambar Tabbatarwa" else "Enter Verification Code",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    enabled = !isChecking,
                    modifier = Modifier.testTag("close_email_otp_sheet_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = if (isHausa) "Rufe" else "Close"
                    )
                }
            }

            Text(
                text = if (isHausa) {
                    "Mun tura lamba zuwa $email"
                } else {
                    "We sent code to $email"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = shakeOffset.value },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 0 until OTP_LENGTH) {
                    val digit = digits[i]
                    val isFocused = focusedIndex == i
                    val hasError = errorMessage != null
                    val boxBorderColor = when {
                        hasError -> WeRose
                        isFocused -> WePurple
                        digit.isNotEmpty() -> WePurpleLight
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                    }
                    val boxBorderWidth = if (isFocused || hasError) 2.dp else 1.25.dp
                    val boxBackground = when {
                        hasError -> WeRose.copy(alpha = 0.06f)
                        isFocused -> WePurple.copy(alpha = 0.08f)
                        digit.isNotEmpty() -> WePurple.copy(alpha = 0.04f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    }
                    val backingText = if (digit.isEmpty() && i > 0) EMPTY_BACKSPACE_SENTINEL else digit
                    val fieldValue = TextFieldValue(
                        text = backingText,
                        selection = TextRange(backingText.length)
                    )

                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { updated ->
                            if (!isChecking) {
                                applyPasteOrInput(i, updated.text)
                            }
                        },
                        enabled = !isChecking,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = if (i == OTP_LENGTH - 1) ImeAction.Done else ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (fullCode.length == OTP_LENGTH) {
                                    onVerifyClick()
                                }
                            },
                            onNext = {
                                if (i < OTP_LENGTH - 1) {
                                    runCatching { focusRequesters[i + 1].requestFocus() }
                                }
                            }
                        ),
                        cursorBrush = SolidColor(WePurple),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .focusRequester(focusRequesters[i])
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    focusedIndex = i
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                if (
                                    event.type == KeyEventType.KeyDown &&
                                    event.key == Key.Backspace &&
                                    digits[i].isEmpty() &&
                                    i > 0
                                ) {
                                    digits[i - 1] = ""
                                    onDigitsChanged()
                                    runCatching { focusRequesters[i - 1].requestFocus() }
                                    true
                                } else {
                                    false
                                }
                            }
                            .semantics {
                                contentDescription = "Verification digit ${i + 1} of $OTP_LENGTH"
                            }
                            .testTag("otp_box_$i"),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(boxBackground)
                                    .border(boxBorderWidth, boxBorderColor, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                // Keep BasicTextField active for IME/paste while rendering clean centered digit text
                                Box(modifier = Modifier.graphicsLayer { alpha = 0f }) {
                                    innerTextField()
                                }
                                Text(
                                    text = digit,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 22.sp
                                    ),
                                    color = if (hasError) WeRose else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    )
                }
            }

            AnimatedVisibility(visible = errorMessage != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("email_otp_error_text")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = WeRose,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = WeRose,
                        textAlign = TextAlign.Center
                    )
                }
            }

            WeAppButton(
                onClick = onVerifyClick,
                enabled = fullCode.length == OTP_LENGTH && !isChecking,
                isLoading = isChecking,
                autoTapLoading = false,
                colors = ButtonDefaults.buttonColors(
                    containerColor = WePurple,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("verify_email_code_button")
            ) {
                Text(
                    text = if (isHausa) "Tabbatar" else "Verify",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeAppOutlinedButton(
                    onClick = onResendClick,
                    enabled = cooldownSeconds == 0 && !isSending && !isChecking,
                    isLoading = isSending,
                    autoTapLoading = false,
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = WePurple
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("resend_email_code_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            cooldownSeconds > 0 -> if (isHausa) "Sake Tura (${cooldownSeconds}s)" else "Resend Code (${cooldownSeconds}s)"
                            else -> if (isHausa) "Sake Tura Lamba" else "Resend Code"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    enabled = !isChecking,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_email_code_button")
                ) {
                    Text(
                        text = if (isHausa) "Soke" else "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
