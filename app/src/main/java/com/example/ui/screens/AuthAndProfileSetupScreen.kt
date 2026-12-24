package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.CountryInfo
import com.example.data.GlobalCountries
import com.example.data.PrivateUser
import com.example.localization.AppStrings
import com.example.security.PhoneSendEvent
import com.example.security.PhoneVerificationService
import com.example.security.PhoneVerifyOutcome
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppFullScreenOverlay
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
internal fun weAppLightAuthFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color(0xFF0F172A),
    unfocusedTextColor = Color(0xFF0F172A),
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White,
    focusedBorderColor = WePurple,
    unfocusedBorderColor = Color(0xFFCBD5E1),
    focusedLabelColor = WePurple,
    unfocusedLabelColor = Color(0xFF475569),
    focusedLeadingIconColor = WePurple,
    unfocusedLeadingIconColor = Color(0xFF64748B),
    focusedPlaceholderColor = Color(0xFF94A3B8),
    unfocusedPlaceholderColor = Color(0xFF94A3B8),
    cursorColor = WePurple
)

@Composable
internal fun weAppDarkAuthFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = WePurpleLight,
    unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
    focusedLabelColor = WePurpleLight,
    unfocusedLabelColor = DarkOnSurfaceVariant,
    focusedLeadingIconColor = WePurpleLight,
    unfocusedLeadingIconColor = DarkOnSurfaceVariant,
    focusedPlaceholderColor = DarkOnSurfaceVariant.copy(alpha = 0.7f),
    unfocusedPlaceholderColor = DarkOnSurfaceVariant.copy(alpha = 0.7f),
    cursorColor = WePurpleLight
)

internal fun formatDobInput(raw: String): String {
    val digits = raw.filter { it.isDigit() }.take(8)
    return buildString {
        digits.forEachIndexed { index, ch ->
            if (index == 4 || index == 6) append('-')
            append(ch)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DobDatePickerDialog(
    initialDob: String,
    onDismiss: () -> Unit,
    onDateSelected: (String) -> Unit
) {
    val utc = remember { TimeZone.getTimeZone("UTC") }
    val initialMillis = remember(initialDob) {
        runCatching {
            if (initialDob.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }.parse(initialDob)?.time
            } else {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }.parse("2000-01-01")?.time
            }
        }.getOrNull()
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            WeAppTextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val formatted = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                            .apply { timeZone = utc }
                            .format(Date(millis))
                        onDateSelected(formatted)
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("Select")
            }
        },
        dismissButton = {
            WeAppTextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@Composable
fun CountryPickerDialog(
    title: String,
    selectedCode: String,
    onDismiss: () -> Unit,
    onSelect: (CountryInfo) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredCountries = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) GlobalCountries.all
        else GlobalCountries.all.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.dialCode.contains(q, ignoreCase = true) ||
                it.defaultCity.contains(q, ignoreCase = true)
        }
    }
    WeAppFullScreenOverlay(
        title = title,
        onDismiss = onDismiss,
        containerColor = Color.White,
        topBarColor = Color.White,
        titleColor = Color(0xFF0F172A),
        backIconTint = Color(0xFF0F172A),
        backTestTag = "country_picker_back_button"
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search country or code...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color(0xFF0F172A),
                unfocusedTextColor = Color(0xFF0F172A),
                focusedBorderColor = WePurple,
                unfocusedBorderColor = Color(0xFFCBD5E1)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(filteredCountries, key = { it.code }) { c ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(c) }
                        .background(
                            if (c.code == selectedCode) WePurple.copy(alpha = 0.12f)
                            else Color.Transparent
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(c.flag, style = MaterialTheme.typography.titleLarge)
                        Column {
                            Text(c.name, style = MaterialTheme.typography.titleMedium, color = Color(0xFF0F172A))
                            Text(
                                "${c.dialCode} • ${c.defaultCity} • ${c.currencyCode} (${c.currencySymbol})",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF475569)
                            )
                        }
                    }
                    if (c.code == selectedCode) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = WePurple)
                    }
                }
            }
        }
    }
}

@Composable
fun StatePickerDialog(
    title: String,
    country: CountryInfo,
    selectedState: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var searchQuery by remember(country.code) { mutableStateOf("") }
    val filteredStates = remember(country.code, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) country.states
        else country.states.filter { it.contains(q, ignoreCase = true) }
    }

    WeAppFullScreenOverlay(
        title = "${country.flag} $title",
        subtitle = country.name,
        onDismiss = onDismiss,
        backTestTag = "state_picker_back_button"
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search state in ${country.name}...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("state_search_input")
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(filteredStates, key = { it }) { stateName ->
                val isSelected = stateName.equals(selectedState, ignoreCase = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(stateName) }
                        .background(
                            if (isSelected) WePurple.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stateName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (isSelected) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = WePurple)
                    }
                }
            }

            val trimmed = searchQuery.trim()
            if (trimmed.isNotEmpty() && filteredStates.none { it.equals(trimmed, ignoreCase = true) }) {
                item(key = "custom_state_option") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(trimmed) }
                            .background(WePurple.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Use \"$trimmed\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = WePurple
                        )
                        Icon(Icons.Filled.AddCircleOutline, contentDescription = null, tint = WePurple)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhoneOtpAuthDialog(
    initialDialCountry: CountryInfo,
    initialPhoneDigits: String = "",
    currentLanguage: String,
    onDismiss: () -> Unit,
    onAuthSuccess: (token: String, user: PrivateUser) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialCountry by remember { mutableStateOf(initialDialCountry) }
    var showDialPicker by remember { mutableStateOf(false) }
    var phoneDigits by remember { mutableStateOf(initialPhoneDigits) }
    var fullNameInput by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var sentE164 by remember { mutableStateOf("") }
    var cooldownSeconds by remember { mutableIntStateOf(0) }
    var expirySeconds by remember { mutableIntStateOf(0) }
    var isSending by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val lightFieldColors = weAppLightAuthFieldColors()

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1000L)
            cooldownSeconds -= 1
        }
    }

    LaunchedEffect(expirySeconds) {
        if (expirySeconds > 0) {
            delay(1000L)
            expirySeconds -= 1
        }
    }

    fun requestOtp() {
        if (isSending || cooldownSeconds > 0) return
        val formatted = PhoneVerificationService.formatE164Phone(dialCountry.dialCode, phoneDigits)
        if (formatted.isBlank()) {
            isError = true
            statusMessage = "Enter a valid phone number."
            return
        }
        scope.launch {
            isSending = true
            isError = false
            statusMessage = null
            when (val ev = PhoneVerificationService.sendPhoneOtp(context, formatted)) {
                is PhoneSendEvent.CodeSent -> {
                    codeSent = true
                    sentE164 = ev.e164Phone
                    cooldownSeconds = ev.cooldownSeconds
                    expirySeconds = ev.expiresMinutes * 60
                    isError = false
                    statusMessage = "6-digit SMS code sent to ${PhoneVerificationService.maskPhoneNumber(ev.e164Phone)}"
                }
                is PhoneSendEvent.AutoVerified -> {
                    when (
                        val outcome = PhoneVerificationService.completePhoneAuthWithFirebaseToken(
                            e164Phone = ev.e164Phone,
                            firebaseIdToken = ev.firebaseIdToken,
                            displayName = fullNameInput,
                            country = dialCountry,
                            language = currentLanguage,
                            context = context
                        )
                    ) {
                        is PhoneVerifyOutcome.Verified -> onAuthSuccess(outcome.token, outcome.user)
                        is PhoneVerifyOutcome.Failed -> {
                            isError = true
                            statusMessage = outcome.message
                        }
                    }
                }
                is PhoneSendEvent.Failed -> {
                    isError = true
                    statusMessage = ev.message
                    if (ev.cooldownSeconds != null && ev.cooldownSeconds > 0) {
                        cooldownSeconds = ev.cooldownSeconds
                    }
                }
            }
            isSending = false
        }
    }

    WeAppFullScreenOverlay(
        title = "Continue with Phone",
        subtitle = "6-digit SMS verification",
        onDismiss = onDismiss,
        containerColor = Color.White,
        topBarColor = Color.White,
        titleColor = Color(0xFF0F172A),
        subtitleColor = Color(0xFF475569),
        backIconTint = Color(0xFF0F172A),
        backTestTag = "phone_otp_back_button",
        bottomBar = {
            if (codeSent) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    WeAppGradientButton(
                        text = "Verify & Continue",
                        isLoading = isVerifying,
                        enabled = !isVerifying && otpCode.length == 6,
                        autoTapLoading = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        testTag = "phone_otp_verify_button",
                        onClick = {
                            if (isVerifying) return@WeAppGradientButton
                            scope.launch {
                                isVerifying = true
                                isError = false
                                val targetPhone = sentE164.ifBlank {
                                    PhoneVerificationService.formatE164Phone(dialCountry.dialCode, phoneDigits)
                                }
                                when (
                                    val outcome = PhoneVerificationService.verifyPhoneOtp(
                                        context = context,
                                        e164Phone = targetPhone,
                                        code = otpCode,
                                        displayName = fullNameInput,
                                        country = dialCountry,
                                        language = currentLanguage
                                    )
                                ) {
                                    is PhoneVerifyOutcome.Verified -> {
                                        onAuthSuccess(outcome.token, outcome.user)
                                    }
                                    is PhoneVerifyOutcome.Failed -> {
                                        isError = true
                                        statusMessage = outcome.message
                                    }
                                }
                                isVerifying = false
                            }
                        }
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Enter your mobile number from any country to receive a 6-digit SMS code.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF475569)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedCard(
                    onClick = { if (!isSending && !isVerifying) showDialPicker = true },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = Color(0xFFF8FAFC),
                        contentColor = Color(0xFF0F172A)
                    ),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("phone_otp_dial_picker")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "${dialCountry.flag} ${dialCountry.dialCode}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Select country code", tint = Color(0xFF475569))
                    }
                }

                OutlinedTextField(
                    value = phoneDigits,
                    onValueChange = {
                        phoneDigits = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '+' }.take(18)
                        statusMessage = null
                    },
                    label = { Text("Phone Number") },
                    placeholder = { Text("801 234 5678") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phone_otp_number_input")
                )
            }

            if (!codeSent) {
                OutlinedTextField(
                    value = fullNameInput,
                    onValueChange = { fullNameInput = it.take(50) },
                    label = { Text("Full Name (for new users)") },
                    placeholder = { Text("Optional if you already have an account") },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phone_otp_name_input")
                )
            }

            WeAppOutlinedButton(
                onClick = ::requestOtp,
                enabled = !isSending && cooldownSeconds == 0,
                isLoading = isSending,
                autoTapLoading = false,
                border = BorderStroke(1.2.dp, WePurple),
                spinnerColor = WePurple,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("phone_otp_send_button")
            ) {
                Text(
                    text = when {
                        cooldownSeconds > 0 -> "Resend OTP in ${cooldownSeconds}s"
                        codeSent -> "Resend SMS Code"
                        else -> "Send 6-Digit SMS Code"
                    },
                    color = if (cooldownSeconds > 0) Color(0xFF64748B) else WePurple,
                    fontWeight = FontWeight.Bold
                )
            }

            if (codeSent) {
                OutlinedTextField(
                    value = otpCode,
                    onValueChange = {
                        otpCode = it.filter { ch -> ch.isDigit() }.take(6)
                        statusMessage = null
                    },
                    label = { Text("6-Digit OTP Code") },
                    placeholder = { Text("123456") },
                    leadingIcon = { Icon(Icons.Filled.Pin, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phone_otp_code_input")
                )
                if (expirySeconds > 0) {
                    val mins = expirySeconds / 60
                    val secs = expirySeconds % 60
                    Text(
                        text = "Code expires in %d:%02d".format(mins, secs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF475569)
                    )
                }
            }

            if (statusMessage != null) {
                Text(
                    text = statusMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) WeRose else WeEmerald,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    if (showDialPicker) {
        CountryPickerDialog(
            title = "Country Code",
            selectedCode = dialCountry.code,
            onDismiss = { showDialPicker = false },
            onSelect = { selected ->
                dialCountry = selected
                showDialPicker = false
            }
        )
    }
}

@Composable
fun PasswordUnlockGate(
    displayName: String,
    email: String,
    strings: AppStrings,
    currentLanguage: String = "en",
    onVerifyPassword: suspend (String) -> Result<Unit>,
    onUnlocked: () -> Unit,
    onSignOut: () -> Unit,
    onPasswordResetSignOut: () -> Unit = onSignOut
) {
    val scope = rememberCoroutineScope()

    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showForgotDialog by remember { mutableStateOf(false) }

    val fieldColors = weAppLightAuthFieldColors()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            shadowElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = WePurple.copy(alpha = 0.12f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = WePurple,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Text(
                    text = strings.unlockAccountTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color(0xFF0F172A),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${strings.unlockAccountSubtitle}\n${displayName.ifBlank { email }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF475569),
                    textAlign = TextAlign.Center
                )

                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it.take(128); errorMsg = null },
                    label = { Text(strings.passwordLabel) },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    trailingIcon = {
                        WeAppIconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlock_password_input")
                )

                if (errorMsg != null) {
                    Text(errorMsg ?: "", color = WeRose, style = MaterialTheme.typography.bodySmall)
                }

                WeAppGradientButton(
                    text = "Unlock Account",
                    enabled = !isVerifying,
                    isLoading = isVerifying,
                    autoTapLoading = false,
                    testTag = "unlock_account_button",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (passwordInput.isEmpty()) {
                            errorMsg = "Enter your WeApp password."
                            return@WeAppGradientButton
                        }
                        scope.launch {
                            isVerifying = true
                            errorMsg = null
                            try {
                                val res = onVerifyPassword(passwordInput)
                                res.fold(
                                    onSuccess = {
                                        passwordInput = ""
                                        onUnlocked()
                                    },
                                    onFailure = { e ->
                                        errorMsg = e.localizedMessage ?: "Incorrect WeApp password."
                                    }
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } finally {
                                isVerifying = false
                            }
                        }
                    }
                )

                if (email.isNotBlank()) {
                    WeAppTextButton(onClick = { showForgotDialog = true }) {
                        Text("Forgot Password?", color = WePurple, fontWeight = FontWeight.SemiBold)
                    }
                }

                WeAppTextButton(onClick = onSignOut) {
                    Text(strings.logoutLabel, color = WeRose, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showForgotDialog) {
        ForgotPasswordResetDialog(
            initialEmail = email,
            currentLanguage = currentLanguage,
            onDismiss = { showForgotDialog = false },
            onResetComplete = {
                showForgotDialog = false
                passwordInput = ""
                onPasswordResetSignOut()
            }
        )
    }
}
