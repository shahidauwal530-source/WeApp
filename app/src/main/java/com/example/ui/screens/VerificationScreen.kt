package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GlobalCountries
import com.example.localization.AppStrings
import com.example.security.EmailSendResult
import com.example.security.EmailVerificationService
import com.example.security.EmailVerifyResult
import com.example.security.PhoneSendEvent
import com.example.security.PhoneVerificationService
import com.example.security.PhoneVerifyOutcome
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VerificationMethod {
    EMAIL,
    PHONE
}

@Composable
fun VerificationScreen(
    email: String,
    dialCode: String,
    phoneDigits: String,
    strings: AppStrings,
    currentLanguage: String,
    onVerified: (method: VerificationMethod) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val normalizedEmail = remember(email) { email.trim().lowercase() }
    val e164Phone = remember(dialCode, phoneDigits) {
        PhoneVerificationService.formatE164Phone(dialCode, phoneDigits)
    }

    var selectedTab by remember { mutableStateOf(VerificationMethod.EMAIL) }
    var codeInput by remember(selectedTab) { mutableStateOf("") }
    var sendingMethod by remember { mutableStateOf<VerificationMethod?>(null) }
    val isSending = sendingMethod == selectedTab
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    var emailCooldown by remember { mutableIntStateOf(0) }
    var emailAutoSent by remember { mutableStateOf(false) }
    var phoneCooldown by remember { mutableIntStateOf(0) }
    var phoneAutoSent by remember { mutableStateOf(false) }

    LaunchedEffect(emailCooldown) {
        if (emailCooldown > 0) {
            delay(1000)
            emailCooldown -= 1
        }
    }

    LaunchedEffect(phoneCooldown) {
        if (phoneCooldown > 0) {
            delay(1000)
            phoneCooldown -= 1
        }
    }

    fun sendEmailCode() {
        if (sendingMethod == VerificationMethod.EMAIL || emailCooldown > 0) return
        scope.launch {
            sendingMethod = VerificationMethod.EMAIL
            errorMessage = null
            infoMessage = null
            try {
                when (
                    val res = EmailVerificationService.sendVerification(
                        email = normalizedEmail,
                        language = currentLanguage,
                        purpose = "verify_email"
                    )
                ) {
                    is EmailSendResult.OtpCodeSent -> {
                        emailCooldown = res.cooldownSeconds
                        if (selectedTab == VerificationMethod.EMAIL) {
                            infoMessage = if (currentLanguage == "ha") {
                                "An tura lambar tabbatarwa ta lambobi 6 zuwa $normalizedEmail."
                            } else {
                                "A 6-digit verification code was sent to $normalizedEmail."
                            }
                        }
                    }
                    is EmailSendResult.AlreadyVerified -> {
                        infoMessage = "Your email $normalizedEmail is verified!"
                        onVerified(VerificationMethod.EMAIL)
                    }
                    is EmailSendResult.Error -> {
                        if (res.cooldownRemainingSeconds > 0) {
                            emailCooldown = res.cooldownRemainingSeconds
                        }
                        if (selectedTab == VerificationMethod.EMAIL) {
                            errorMessage = res.message
                        }
                    }
                }
            } finally {
                if (sendingMethod == VerificationMethod.EMAIL) {
                    sendingMethod = null
                }
            }
        }
    }

    fun sendPhoneSmsCode(isResend: Boolean = false) {
        if (sendingMethod == VerificationMethod.PHONE || (isResend && phoneCooldown > 0)) return
        if (e164Phone.isBlank()) {
            errorMessage = "Invalid phone number."
            return
        }
        scope.launch {
            sendingMethod = VerificationMethod.PHONE
            errorMessage = null
            infoMessage = null
            try {
                when (val event = PhoneVerificationService.sendPhoneOtp(context, e164Phone)) {
                    is PhoneSendEvent.CodeSent -> {
                        phoneCooldown = event.cooldownSeconds
                        if (selectedTab == VerificationMethod.PHONE) {
                            infoMessage = "A 6-digit SMS code was sent to ${event.e164Phone}."
                        }
                    }
                    is PhoneSendEvent.AutoVerified -> {
                        onVerified(VerificationMethod.PHONE)
                    }
                    is PhoneSendEvent.Failed -> {
                        if (event.cooldownSeconds != null && event.cooldownSeconds > 0) {
                            phoneCooldown = event.cooldownSeconds
                        }
                        if (selectedTab == VerificationMethod.PHONE) {
                            errorMessage = event.message
                        }
                    }
                }
            } finally {
                if (sendingMethod == VerificationMethod.PHONE) {
                    sendingMethod = null
                }
            }
        }
    }

    LaunchedEffect(selectedTab) {
        errorMessage = null
        infoMessage = null
        if (selectedTab == VerificationMethod.EMAIL && !emailAutoSent) {
            emailAutoSent = true
            sendEmailCode()
        } else if (selectedTab == VerificationMethod.PHONE && !phoneAutoSent) {
            phoneAutoSent = true
            sendPhoneSmsCode(isResend = false)
        }
    }

    fun submitCodeVerification() {
        if (isVerifying) return
        if (codeInput.length != 6) {
            errorMessage = "Please enter the full 6-digit verification code."
            return
        }
        scope.launch {
            isVerifying = true
            errorMessage = null
            if (selectedTab == VerificationMethod.EMAIL) {
                when (val res = EmailVerificationService.verifyOtpViaServer(normalizedEmail, codeInput)) {
                    is EmailVerifyResult.Verified -> onVerified(VerificationMethod.EMAIL)
                    is EmailVerifyResult.Invalid -> errorMessage = res.message
                }
            } else {
                when (
                    val res = PhoneVerificationService.verifyPhoneOtp(
                        context = context,
                        e164Phone = e164Phone,
                        code = codeInput,
                        country = GlobalCountries.detectDeviceCountry(),
                        language = currentLanguage
                    )
                ) {
                    is PhoneVerifyOutcome.Verified -> onVerified(VerificationMethod.PHONE)
                    is PhoneVerifyOutcome.Failed -> errorMessage = res.message
                }
            }
            isVerifying = false
        }
    }

    val activeCooldown = if (selectedTab == VerificationMethod.EMAIL) emailCooldown else phoneCooldown
    val formattedCountdown = "00:${activeCooldown.coerceAtLeast(0).toString().padStart(2, '0')}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A0D1E), Color(0xFF1A1040), Color(0xFF0B1739))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("verification_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = Color(0xFF0D1128).copy(alpha = 0.92f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WeAppIconButton(
                        onClick = onBack,
                        spinnerColor = Color.White,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("verification_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = if (currentLanguage == "ha") "Tabbatar da Asusu" else "Verification",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    WeAppTextButton(
                        onClick = onBack,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("verification_back_text_button")
                    ) {
                        Text(
                            text = "Back",
                            color = WePurpleLight,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VerificationMethodTab(
                            label = "Email",
                            icon = Icons.Filled.Email,
                            selected = selectedTab == VerificationMethod.EMAIL,
                            onClick = { selectedTab = VerificationMethod.EMAIL },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tab_verify_email")
                        )
                        VerificationMethodTab(
                            label = "Phone Number",
                            icon = Icons.Filled.Sms,
                            selected = selectedTab == VerificationMethod.PHONE,
                            onClick = { selectedTab = VerificationMethod.PHONE },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tab_verify_phone")
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = WePurple.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, WePurpleLight.copy(alpha = 0.45f)),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (selectedTab == VerificationMethod.EMAIL) {
                                    Icons.Filled.MarkEmailRead
                                } else {
                                    Icons.Filled.PhonelinkLock
                                },
                                contentDescription = null,
                                tint = WePurpleLight,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Text(
                        text = if (selectedTab == VerificationMethod.EMAIL) "Check your Email" else "Check your SMS",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("verification_heading")
                    )

                    Text(
                        text = if (selectedTab == VerificationMethod.EMAIL) {
                            "We sent a 6-digit verification code to\n$normalizedEmail"
                        } else {
                            val displayPhone = e164Phone.ifBlank { "$dialCode$phoneDigits" }
                            "Verification SMS for $displayPhone"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = DarkOnSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xFF14122B).copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Enter 6-Digit Code",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )

                        SixDigitOtpBoxes(
                            code = codeInput,
                            onCodeChange = { next ->
                                codeInput = next
                                errorMessage = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (infoMessage != null) {
                            Surface(
                                color = WeBlue.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, WeBlueLight.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Info,
                                        contentDescription = null,
                                        tint = WeBlueLight,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = infoMessage ?: "",
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        if (errorMessage != null) {
                            Surface(
                                color = Color(0xFFDC2626).copy(alpha = 0.25f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.5.dp, Color(0xFFEF4444)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("verification_error_box")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = "Verification error",
                                        tint = Color(0xFFFCA5A5),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = errorMessage ?: "",
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.testTag("verification_countdown_timer")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = "Countdown timer",
                                    tint = if (activeCooldown > 0) WePurpleLight else WeEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (activeCooldown > 0) "Resend in $formattedCountdown" else "00:00 • Ready",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (activeCooldown > 0) Color.White else WeEmerald,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            WeAppTextButton(
                                onClick = {
                                    if (selectedTab == VerificationMethod.EMAIL) {
                                        sendEmailCode()
                                    } else {
                                        sendPhoneSmsCode(isResend = true)
                                    }
                                },
                                enabled = !isSending && activeCooldown == 0,
                                isLoading = isSending,
                                spinnerColor = WeBlueLight,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("verification_resend_button")
                            ) {
                                Text(
                                    text = strings.resendCodeBtn,
                                    color = if (!isSending && activeCooldown == 0) WeBlueLight else DarkOnSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                WeAppButton(
                    onClick = ::submitCodeVerification,
                    enabled = !isVerifying,
                    isLoading = isVerifying,
                    autoTapLoading = false,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WePurple,
                        contentColor = Color.White,
                        disabledContainerColor = WePurple.copy(alpha = 0.55f),
                        disabledContentColor = Color.White.copy(alpha = 0.8f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("verify_and_continue_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.verifyCodeBtn,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun VerificationMethodTab(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (isLoading, handleClick) = rememberButtonTapLoader(
        isLoading = false,
        autoTapLoading = true,
        onClick = onClick
    )
    Surface(
        onClick = handleClick,
        enabled = !isLoading,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) WePurple else Color.Transparent,
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = if (selected) Color.White else WePurpleLight,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) Color.White else DarkOnSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Color.White else DarkOnSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun SixDigitOtpBoxes(
    code: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = code,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() }.take(6)
            onCodeChange(filtered)
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Done
        ),
        singleLine = true,
        cursorBrush = SolidColor(Color.Transparent),
        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
        modifier = modifier
            .semantics { contentDescription = "6-digit verification code input" }
            .testTag("otp_code_input"),
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (index in 0 until 6) {
                    val digit = code.getOrNull(index)?.toString() ?: ""
                    val isCurrent = index == code.length.coerceAtMost(5)
                    val isFilled = digit.isNotEmpty()
                    val borderColor = when {
                        isCurrent -> WePurpleLight
                        isFilled -> WeBlueLight.copy(alpha = 0.75f)
                        else -> Color.White.copy(alpha = 0.24f)
                    }
                    val boxBg = if (isFilled) {
                        WePurple.copy(alpha = 0.18f)
                    } else {
                        Color.White.copy(alpha = 0.05f)
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(boxBg)
                            .border(
                                width = if (isCurrent) 2.dp else 1.2.dp,
                                color = borderColor,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("otp_box_$index")
                    ) {
                        Text(
                            text = digit,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    )
}
