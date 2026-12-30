package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PrivateUser
import com.example.security.EmailSendResult
import com.example.security.FirebaseSmsSendResult
import com.example.security.FirebaseVerificationService
import com.example.security.FirebaseVerifyCodeResult
import com.example.security.PhoneVerificationService.findActivity
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VerifyContactMethod {
    EMAIL,
    PHONE
}

@Composable
fun VerifyAccountScreen(
    user: PrivateUser,
    currentLanguage: String,
    initialMethod: VerifyContactMethod = if (user.email.isNotBlank()) VerifyContactMethod.EMAIL else VerifyContactMethod.PHONE,
    isCancelingContact: Boolean = false,
    onVerifiedSuccess: (PrivateUser) -> Unit,
    onVerifyLater: () -> Unit = {},
    onChangeContact: () -> Unit
) {
    BackHandler(enabled = !isCancelingContact, onBack = onChangeContact)

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var selectedMethod by remember { mutableStateOf(initialMethod) }
    val digits = remember { mutableStateListOf("", "", "", "", "", "") }
    val focusRequesters = remember { List(6) { FocusRequester() } }
    var focusedIndex by remember { mutableIntStateOf(0) }

    var sendingMethod by remember { mutableStateOf<VerifyContactMethod?>(null) }
    val isSending = sendingMethod == selectedMethod
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    var countdownSeconds by remember { mutableIntStateOf(0) }
    var timerGeneration by remember { mutableIntStateOf(0) }

    var firebaseVerificationId by remember { mutableStateOf("") }
    var firebaseResendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var sentForEmail by remember { mutableStateOf(false) }
    var sentForPhone by remember { mutableStateOf(false) }

    val contactTarget = remember(selectedMethod, user.email, user.phone) {
        when (selectedMethod) {
            VerifyContactMethod.EMAIL -> user.email.ifBlank { user.phone }
            VerifyContactMethod.PHONE -> user.phone.ifBlank { user.email }
        }
    }

    val titleText = when (selectedMethod) {
        VerifyContactMethod.EMAIL -> "Check your Email"
        VerifyContactMethod.PHONE -> "Check your SMS"
    }

    val subtitleText = "We sent a 6-digit code to $contactTarget. Enter it below."

    val changeContactPrefix = when (selectedMethod) {
        VerifyContactMethod.EMAIL -> "Wrong email? "
        VerifyContactMethod.PHONE -> "Wrong phone? "
    }
    val changeContactAction = when (selectedMethod) {
        VerifyContactMethod.EMAIL -> "Change Email"
        VerifyContactMethod.PHONE -> "Change Phone"
    }

    suspend fun sendCodeForMethod(method: VerifyContactMethod, isResend: Boolean) {
        if (sendingMethod == method) return
        sendingMethod = method
        errorMessage = null
        infoMessage = null
        try {
            when (method) {
                VerifyContactMethod.EMAIL -> {
                    when (val res = FirebaseVerificationService.sendEmailVerificationCode(user.email, currentLanguage)) {
                        is EmailSendResult.OtpCodeSent -> {
                            sentForEmail = true
                            countdownSeconds = res.cooldownSeconds.coerceAtLeast(1)
                            timerGeneration++
                            if (isResend) {
                                infoMessage = "A new 6-digit code was sent to ${user.email}."
                            }
                        }
                        is EmailSendResult.AlreadyVerified -> {
                            onVerifiedSuccess(user.copy(emailVerified = true))
                        }
                        is EmailSendResult.Error -> {
                            countdownSeconds = res.cooldownRemainingSeconds.coerceAtLeast(0)
                            if (countdownSeconds > 0) {
                                timerGeneration++
                            }
                            if (selectedMethod == VerifyContactMethod.EMAIL) {
                                errorMessage = formatVerifyErrorMessage(res.message, VerifyContactMethod.EMAIL)
                            }
                        }
                    }
                }
                VerifyContactMethod.PHONE -> {
                    if (user.phone.isBlank()) {
                        countdownSeconds = 0
                        if (selectedMethod == VerifyContactMethod.PHONE) {
                            errorMessage = "No phone number found on this account."
                        }
                        return
                    }
                    val activity = context.findActivity()
                    if (activity == null) {
                        countdownSeconds = 0
                        if (selectedMethod == VerifyContactMethod.PHONE) {
                            errorMessage = "Unable to access SMS verification in this window."
                        }
                        return
                    }
                    when (
                        val res = FirebaseVerificationService.sendFirebaseSmsCode(
                            activity = activity,
                            phoneE164 = user.phone,
                            resendToken = if (isResend) firebaseResendToken else null,
                            currentUser = user
                        )
                    ) {
                        is FirebaseSmsSendResult.CodeSent -> {
                            sentForPhone = true
                            firebaseVerificationId = res.verificationId
                            firebaseResendToken = res.resendToken
                            countdownSeconds = 60
                            timerGeneration++
                            if (isResend && selectedMethod == VerifyContactMethod.PHONE) {
                                infoMessage = "A new 6-digit SMS code was sent to ${user.phone}."
                            }
                        }
                        is FirebaseSmsSendResult.AutoVerified -> {
                            onVerifiedSuccess(res.user)
                        }
                        is FirebaseSmsSendResult.Error -> {
                            countdownSeconds = 0
                            if (selectedMethod == VerifyContactMethod.PHONE) {
                                errorMessage = res.message
                            }
                        }
                    }
                }
            }
        } finally {
            if (sendingMethod == method) {
                sendingMethod = null
            }
        }
    }

    LaunchedEffect(timerGeneration) {
        while (countdownSeconds > 0) {
            delay(1000L)
            countdownSeconds = (countdownSeconds - 1).coerceAtLeast(0)
        }
    }

    LaunchedEffect(selectedMethod) {
        val alreadySent = when (selectedMethod) {
            VerifyContactMethod.EMAIL -> sentForEmail
            VerifyContactMethod.PHONE -> sentForPhone
        }
        if (!alreadySent) {
            sendCodeForMethod(selectedMethod, isResend = false)
        }
        delay(180L)
        runCatching { focusRequesters[0].requestFocus() }
    }

    fun clearDigits() {
        for (idx in 0..5) {
            digits[idx] = ""
        }
        runCatching { focusRequesters[0].requestFocus() }
    }

    fun submitVerification() {
        if (isVerifying) return
        val code = digits.joinToString("")
        if (code.length != 6 || !code.all { it.isDigit() }) {
            errorMessage = "Incorrect code, try again"
            return
        }
        focusManager.clearFocus()
        scope.launch {
            isVerifying = true
            errorMessage = null
            infoMessage = null
            try {
                val result = when (selectedMethod) {
                    VerifyContactMethod.EMAIL -> FirebaseVerificationService.verifyEmailVerificationCode(
                        email = user.email,
                        code = code,
                        currentUser = user
                    )
                    VerifyContactMethod.PHONE -> FirebaseVerificationService.verifyFirebaseSmsCode(
                        context = context,
                        verificationId = firebaseVerificationId,
                        code = code,
                        currentUser = user
                    )
                }
                when (result) {
                    is FirebaseVerifyCodeResult.Success -> {
                        onVerifiedSuccess(result.user)
                    }
                    is FirebaseVerifyCodeResult.InvalidCode -> {
                        errorMessage = "Incorrect code, try again"
                    }
                    is FirebaseVerifyCodeResult.Error -> {
                        errorMessage = result.message
                    }
                }
            } finally {
                isVerifying = false
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("verify_account_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeAppIconButton(
                    onClick = onChangeContact,
                    enabled = !isCancelingContact && !isVerifying,
                    isLoading = isCancelingContact,
                    autoTapLoading = false,
                    spinnerColor = WePurple,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("verify_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Create Account",
                        tint = colorScheme.onBackground
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Verify Your Account",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = colorScheme.onBackground
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(10.dp))

                // Gradient Badge Icon
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(WeBrandGradient),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (selectedMethod == VerifyContactMethod.EMAIL) {
                            Icons.Filled.MarkEmailRead
                        } else {
                            Icons.Filled.Sms
                        },
                        contentDescription = titleText,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))

                Text(
                    text = titleText,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("verify_account_title")
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .testTag("verify_account_subtitle")
                )

                // Email / SMS channel toggle when user has both email & phone
                if (user.email.isNotBlank() && user.phone.isNotBlank()) {
                    Spacer(Modifier.height(18.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VerifyMethodTab(
                                label = "Email",
                                icon = Icons.Filled.Email,
                                selected = selectedMethod == VerifyContactMethod.EMAIL,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("verify_method_email_tab"),
                                onClick = {
                                    if (selectedMethod != VerifyContactMethod.EMAIL) {
                                        errorMessage = null
                                        infoMessage = null
                                        clearDigits()
                                        selectedMethod = VerifyContactMethod.EMAIL
                                    }
                                }
                            )
                            VerifyMethodTab(
                                label = "SMS",
                                icon = Icons.Filled.Sms,
                                selected = selectedMethod == VerifyContactMethod.PHONE,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("verify_method_sms_tab"),
                                onClick = {
                                    if (selectedMethod != VerifyContactMethod.PHONE) {
                                        errorMessage = null
                                        infoMessage = null
                                        clearDigits()
                                        selectedMethod = VerifyContactMethod.PHONE
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(26.dp))

                // 6 Separate OTP Input Boxes (auto-advance + paste + backspace)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_otp_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (index in 0 until 6) {
                        val value = digits[index]
                        val isFocused = focusedIndex == index
                        val borderColor = when {
                            errorMessage != null -> WeRose
                            isFocused -> WePurple
                            value.isNotEmpty() -> WePurple
                            else -> colorScheme.outline
                        }
                        val boxBackground = when {
                            isFocused -> colorScheme.primaryContainer.copy(alpha = 0.25f)
                            else -> colorScheme.surface
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(boxBackground)
                                .border(
                                    width = if (isFocused || value.isNotEmpty()) 2.dp else 1.2.dp,
                                    color = borderColor,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    runCatching { focusRequesters[index].requestFocus() }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            BasicTextField(
                                value = value,
                                onValueChange = { incoming ->
                                    errorMessage = null
                                    val cleanDigits = incoming.filter { it.isDigit() }
                                    when {
                                        cleanDigits.isEmpty() -> {
                                            digits[index] = ""
                                        }
                                        cleanDigits.length >= 6 -> {
                                            val six = cleanDigits.take(6)
                                            for (i in 0 until 6) {
                                                digits[i] = six[i].toString()
                                            }
                                            runCatching { focusRequesters[5].requestFocus() }
                                        }
                                        cleanDigits.length > 2 || (cleanDigits.length == 2 && value.isEmpty()) -> {
                                            var cursor = index
                                            for (ch in cleanDigits) {
                                                if (cursor < 6) {
                                                    digits[cursor] = ch.toString()
                                                    cursor++
                                                }
                                            }
                                            val nextFocus = cursor.coerceAtMost(5)
                                            runCatching { focusRequesters[nextFocus].requestFocus() }
                                        }
                                        else -> {
                                            val enteredDigit = if (cleanDigits.length == 2 && value.length == 1) {
                                                cleanDigits.firstOrNull { it.toString() != value }
                                                    ?: cleanDigits.last()
                                            } else {
                                                cleanDigits.last()
                                            }
                                            digits[index] = enteredDigit.toString()
                                            if (index < 5) {
                                                runCatching { focusRequesters[index + 1].requestFocus() }
                                            }
                                        }
                                    }
                                },
                                singleLine = true,
                                cursorBrush = SolidColor(WePurple),
                                textStyle = MaterialTheme.typography.headlineMedium.copy(
                                    color = colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                ),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = if (index == 5) ImeAction.Done else ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = {
                                        if (index < 5) {
                                            runCatching { focusRequesters[index + 1].requestFocus() }
                                        }
                                    },
                                    onDone = {
                                        submitVerification()
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequesters[index])
                                    .onFocusChanged { state ->
                                        if (state.isFocused) {
                                            focusedIndex = index
                                        }
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown &&
                                            keyEvent.key == Key.Backspace &&
                                            digits[index].isEmpty() &&
                                            index > 0
                                        ) {
                                            digits[index - 1] = ""
                                            runCatching { focusRequesters[index - 1].requestFocus() }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    .semantics {
                                        contentDescription = "Verification code digit ${index + 1} of 6"
                                    }
                                    .testTag("verify_otp_box_$index")
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                AnimatedVisibility(visible = errorMessage != null) {
                    Surface(
                        color = WeRose.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WeRose.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = "Verification error",
                                    tint = WeRose,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WeRose,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("verify_error_text")
                                )
                            }
                            if (selectedMethod == VerifyContactMethod.EMAIL && user.phone.isNotBlank()) {
                                WeAppTextButton(
                                    onClick = {
                                        errorMessage = null
                                        infoMessage = null
                                        clearDigits()
                                        selectedMethod = VerifyContactMethod.PHONE
                                    },
                                    enabled = !isVerifying,
                                    autoTapLoading = false,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("verify_fallback_sms_button")
                                ) {
                                    Text(
                                        text = "Verify via SMS instead (${user.phone})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = WePurple
                                    )
                                }
                            }
                            WeAppTextButton(
                                onClick = onVerifyLater,
                                enabled = !isVerifying && !isCancelingContact,
                                autoTapLoading = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("verify_error_continue_button")
                            ) {
                                Text(
                                    text = "Continue to App (Verify Later)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = WePurple
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = infoMessage != null && errorMessage == null) {
                    Surface(
                        color = WeEmerald.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WeEmerald.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = infoMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = WeEmerald,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                WeAppGradientButton(
                    text = if (isVerifying) "Verifying..." else "Verify",
                    isLoading = isVerifying,
                    enabled = !isVerifying,
                    autoTapLoading = false,
                    testTag = "verify_account_submit_button",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { submitVerification() }
                )

                Spacer(Modifier.height(18.dp))

                // Resend Code with 60 seconds timer
                val canResend = countdownSeconds == 0 && !isSending && !isVerifying
                WeAppTextButton(
                    onClick = {
                        if (canResend) {
                            scope.launch {
                                clearDigits()
                                sendCodeForMethod(selectedMethod, isResend = true)
                            }
                        }
                    },
                    enabled = canResend,
                    isLoading = isSending,
                    autoTapLoading = false,
                    spinnerColor = WePurple,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_resend_code_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Didn't receive code? ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (countdownSeconds > 0) {
                                "Resend Code (${countdownSeconds}s)"
                            } else {
                                "Resend Code"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (canResend) WePurple else colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Wrong email? Change Email / Wrong phone? Change Phone
                WeAppTextButton(
                    onClick = onChangeContact,
                    enabled = !isVerifying && !isCancelingContact,
                    isLoading = isCancelingContact,
                    autoTapLoading = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_change_contact_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = changeContactPrefix,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = changeContactAction,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = WePurple
                        )
                    }
                }

                WeAppTextButton(
                    onClick = onVerifyLater,
                    enabled = !isVerifying && !isCancelingContact,
                    autoTapLoading = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_later_button")
                ) {
                    Text(
                        text = "Verify Later (Continue to App)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = WePurple
                    )
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun VerifyMethodTab(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (selected) Modifier.background(WeBrandGradient)
                else Modifier.background(Color.Transparent)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) Color.White else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatVerifyErrorMessage(raw: String, method: VerifyContactMethod): String {
    if (method != VerifyContactMethod.EMAIL) return raw
    val lower = raw.lowercase()
    return if (
        lower.contains("resend") ||
        lower.contains("brevo") ||
        lower.contains("sendgrid") ||
        lower.contains("smtp") ||
        lower.contains("not configured on the server") ||
        lower.contains("temporarily unavailable")
    ) {
        "Email verification is temporarily unavailable. You can verify via SMS or continue to the app and verify later."
    } else {
        raw
    }
}
