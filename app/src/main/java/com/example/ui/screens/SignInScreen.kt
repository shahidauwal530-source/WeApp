package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.CountryInfo
import com.example.data.GlobalCountries
import com.example.data.GlobalLanguages
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.ForgotPasswordResetRequest
import com.example.data.remote.LoginRequest
import com.example.localization.AppStrings
import com.example.security.EmailSendResult
import com.example.security.EmailVerificationService
import com.example.security.PasswordSecurity
import com.example.security.PhoneVerificationService
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SignInScreen(
    strings: AppStrings,
    currentLanguage: String,
    serverUrl: String,
    initialRememberSession: Boolean = true,
    initialSignInHint: String = "",
    initialErrorMessage: String? = null,
    onConsumeInitialError: () -> Unit = {},
    onToggleLanguage: (String) -> Unit,
    onRememberSessionChanged: (Boolean, String) -> Unit = { _, _ -> },
    onOpenServerSettings: () -> Unit = {},
    onLoginSuccess: (token: String, user: PrivateUser, rememberSession: Boolean, signInHint: String) -> Unit,
    onNavigateToSignUp: (prefillEmailOrUser: String, prefillPhone: String, dialCountry: CountryInfo) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isSigningIn by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf(initialErrorMessage) }

    LaunchedEffect(initialErrorMessage) {
        if (!initialErrorMessage.isNullOrBlank()) {
            errorMessage = initialErrorMessage
            onConsumeInitialError()
        }
    }

    val detectedCountry = remember { GlobalCountries.detectDeviceCountry() }
    var signInIdentifier by remember(initialSignInHint) { mutableStateOf(initialSignInHint) }
    var signInDialCountry by remember { mutableStateOf(detectedCountry) }
    var signInPhoneDigits by remember { mutableStateOf("") }
    var signInPassword by remember { mutableStateOf("") }
    var signInPasswordVisible by remember { mutableStateOf(false) }
    var rememberSession by remember(initialRememberSession) { mutableStateOf(initialRememberSession) }
    var usePhoneSignIn by remember { mutableStateOf(false) }
    var showSignInDialPicker by remember { mutableStateOf(false) }
    var showForgotPasswordDialog by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    BackHandler(enabled = usePhoneSignIn) {
        usePhoneSignIn = false
        errorMessage = null
    }

    val darkFieldColors = weAppDarkAuthFieldColors()

    fun validateSignInInputs(): String? {
        if (!usePhoneSignIn) {
            val id = signInIdentifier.trim()
            if (id.isEmpty()) {
                return "Please enter your email address or @username."
            }
            val cleanUser = id.removePrefix("@")
            val validEmail = android.util.Patterns.EMAIL_ADDRESS.matcher(id).matches()
            val validUsername = cleanUser.length >= 3 && cleanUser.matches(Regex("^[a-zA-Z0-9_]+$"))
            if (!validEmail && !validUsername) {
                return "Enter a valid email address or @username (at least 3 characters)."
            }
        } else {
            val phone = signInPhoneDigits.filter { it.isDigit() }
            if (phone.isEmpty()) {
                return "Please enter your phone number."
            }
            if (phone.length < 7) {
                return "Enter a valid phone number (at least 7 digits)."
            }
        }
        if (signInPassword.isEmpty()) {
            return "Please enter your password."
        }
        if (signInPassword.length < 8) {
            return "Password must be at least 8 characters."
        }
        return null
    }

    fun signInWithServer() {
        if (isSigningIn) return
        val validation = validateSignInInputs()
        if (validation != null) {
            errorMessage = validation
            return
        }
        scope.launch {
            isSigningIn = true
            errorMessage = null
            try {
                val activeIdentifier = if (!usePhoneSignIn) signInIdentifier.trim() else ""
                val activePhone = if (usePhoneSignIn) {
                    PhoneVerificationService.formatE164Phone(signInDialCountry.dialCode, signInPhoneDigits)
                        .ifBlank { "${signInDialCountry.dialCode}${signInPhoneDigits.filter { it.isDigit() }}" }
                } else {
                    ""
                }
                val response = ApiClient.service().login(
                    LoginRequest(
                        identifier = activeIdentifier,
                        phone = activePhone,
                        password = signInPassword,
                        deviceName = ApiClient.currentDeviceName(),
                        deviceKey = ApiClient.currentDeviceKey()
                    )
                )
                val user = response.user
                if (response.token.isBlank() || user == null) {
                    errorMessage = "Server returned an invalid login session."
                } else {
                    val savedHint = activeIdentifier.ifBlank { user.email }
                    signInPassword = ""
                    onRememberSessionChanged(rememberSession, savedHint)
                    onLoginSuccess(response.token, user, rememberSession, savedHint)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = ApiClient.parseErrorMessage(e, "Failed to sign in to WeApp server.")
            } finally {
                isSigningIn = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF090814), Color(0xFF1D1042), Color(0xFF0D1B44))
                )
            )
            .statusBarsPadding()
            .imePadding()
            .testTag("sign_in_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(GlobalLanguages.supported) { (code, label) ->
                        FilterChip(
                            selected = currentLanguage == code,
                            onClick = { onToggleLanguage(code) },
                            label = { Text(label) }
                        )
                    }
                }

                // Server Endpoint Selector Chip
                Surface(
                    onClick = onOpenServerSettings,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, WeBlueLight.copy(alpha = 0.35f)),
                    modifier = Modifier.testTag("signin_server_url_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Dns,
                            contentDescription = "Server URL",
                            tint = WeBlueLight,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Server: ${serverUrl.removeSuffix("/")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = DarkOnSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // Brand Header
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(WeBrandGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(R.drawable.ic_weapp_foreground)
                                .crossfade(true)
                                .build(),
                            contentDescription = strings.appName,
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            contentScale = ContentScale.Fit
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.25f),
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = "W",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Text(
                        text = strings.signInTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "${strings.slogan} • ${strings.tagline}",
                        style = MaterialTheme.typography.labelLarge,
                        color = WePurpleLight,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.signInSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = DarkOnSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                // Sign In Details Form Card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xFF14122B).copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(18.dp)
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Account Credentials",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )

                        if (!usePhoneSignIn) {
                            OutlinedTextField(
                                value = signInIdentifier,
                                onValueChange = {
                                    signInIdentifier = it
                                    errorMessage = null
                                },
                                label = { Text(strings.emailOrUsernameLabel) },
                                placeholder = { Text("you@gmail.com or @username") },
                                leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Next
                                ),
                                singleLine = true,
                                colors = darkFieldColors,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("signin_identifier_input")
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedCard(
                                    onClick = { showSignInDialPicker = true },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.outlinedCardColors(
                                        containerColor = Color.White.copy(alpha = 0.05f),
                                        contentColor = Color.White
                                    ),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                    modifier = Modifier
                                        .height(56.dp)
                                        .testTag("signin_dial_code_picker")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            "${signInDialCountry.flag} ${signInDialCountry.dialCode}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                        Icon(
                                            Icons.Filled.ArrowDropDown,
                                            contentDescription = "Select dial code",
                                            tint = Color.White
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = signInPhoneDigits,
                                    onValueChange = {
                                        signInPhoneDigits = it
                                        errorMessage = null
                                    },
                                    label = { Text(strings.phoneLabel) },
                                    placeholder = { Text("801 234 5678") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Phone,
                                        imeAction = ImeAction.Next
                                    ),
                                    singleLine = true,
                                    colors = darkFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("signin_phone_input")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = signInPassword,
                            onValueChange = {
                                signInPassword = it.take(128)
                                errorMessage = null
                            },
                            label = { Text(strings.passwordLabel) },
                            placeholder = { Text("Enter your WeApp password") },
                            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                            trailingIcon = {
                                WeAppIconButton(
                                    onClick = { signInPasswordVisible = !signInPasswordVisible },
                                    modifier = Modifier.testTag("signin_password_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (signInPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (signInPasswordVisible) "Hide password" else "Show password",
                                        tint = DarkOnSurfaceVariant
                                    )
                                }
                            },
                            visualTransformation = if (signInPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            singleLine = true,
                            colors = darkFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signin_password_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!usePhoneSignIn) {
                                WeAppTextButton(
                                    onClick = {
                                        usePhoneSignIn = true
                                        errorMessage = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("other_ways_to_sign_in_button")
                                ) {
                                    Text(
                                        text = "Use Phone Number",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WeBlueLight,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                WeAppTextButton(
                                    onClick = {
                                        usePhoneSignIn = false
                                        errorMessage = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("use_email_instead_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = null,
                                        tint = WeBlueLight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Use Email",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WeBlueLight,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            WeAppTextButton(
                                onClick = { showForgotPasswordDialog = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("forgot_password_button")
                            ) {
                                Text(
                                    text = "Forgot Password?",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = WePurpleLight,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    rememberSession = !rememberSession
                                    onRememberSessionChanged(rememberSession, signInIdentifier)
                                }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = rememberSession,
                                onCheckedChange = { checked ->
                                    rememberSession = checked
                                    onRememberSessionChanged(checked, signInIdentifier)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = WePurple,
                                    uncheckedColor = DarkOnSurfaceVariant,
                                    checkmarkColor = Color.White
                                ),
                                modifier = Modifier.testTag("remember_me_checkbox")
                            )
                            Text(
                                text = strings.keepSignedInLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }

            // Pinned Bottom Sign In Action Bar + Link to Sign Up Screen
            Surface(
                color = Color(0xFF0E0C22).copy(alpha = 0.96f),
                tonalElevation = 8.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (errorMessage != null) {
                        Surface(
                            color = Color(0xFFDC2626).copy(alpha = 0.25f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, Color(0xFFEF4444)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_error_box")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ErrorOutline,
                                    contentDescription = "Sign-in error",
                                    tint = Color(0xFFFCA5A5)
                                )
                                Text(
                                    text = errorMessage ?: "",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppButton(
                            onClick = ::signInWithServer,
                            enabled = !isSigningIn,
                            isLoading = isSigningIn,
                            autoTapLoading = false,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WePurple,
                                contentColor = Color.White,
                                disabledContainerColor = WePurple.copy(alpha = 0.6f),
                                disabledContentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(50.dp)
                                .testTag("bottom_signin_button")
                        ) {
                            Icon(Icons.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign In", fontWeight = FontWeight.Bold)
                        }

                        WeAppOutlinedButton(
                            onClick = {
                                onNavigateToSignUp(
                                    if (!usePhoneSignIn) signInIdentifier.trim() else "",
                                    if (usePhoneSignIn) signInPhoneDigits.trim() else "",
                                    signInDialCountry
                                )
                            },
                            enabled = !isSigningIn,
                            border = BorderStroke(1.dp, WeBlueLight.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("go_to_signup_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Up", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Text(
                        text = if (currentLanguage == "ha") {
                            "Sabon shiga ne? Danna Sign Up don buɗe sabon asusun MongoDB Atlas."
                        } else {
                            "New to WeApp? Tap Sign Up to create your global account."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = DarkOnSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    if (showSignInDialPicker) {
        CountryPickerDialog(
            title = "Country Dial Code",
            selectedCode = signInDialCountry.code,
            onDismiss = { showSignInDialPicker = false },
            onSelect = { info ->
                signInDialCountry = info
                showSignInDialPicker = false
            }
        )
    }

    if (showForgotPasswordDialog) {
        ForgotPasswordResetDialog(
            initialEmail = signInIdentifier.trim().takeIf { it.contains("@") && !it.startsWith("@") } ?: "",
            currentLanguage = currentLanguage,
            onDismiss = { showForgotPasswordDialog = false },
            onResetComplete = { resetEmail ->
                showForgotPasswordDialog = false
                if (!usePhoneSignIn) {
                    signInIdentifier = resetEmail
                }
                errorMessage = null
            }
        )
    }
}

@Composable
internal fun ForgotPasswordResetDialog(
    initialEmail: String,
    currentLanguage: String,
    onDismiss: () -> Unit,
    onResetComplete: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var emailInput by remember { mutableStateOf(initialEmail) }
    var codeSent by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var isResetting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset Password via Email OTP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it; message = null },
                    label = { Text("Account Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                WeAppOutlinedButton(
                    onClick = {
                        if (isSending) return@WeAppOutlinedButton
                        scope.launch {
                            isSending = true
                            message = null
                            isError = false
                            when (
                                val res = EmailVerificationService.sendVerification(
                                    email = emailInput.trim(),
                                    language = currentLanguage,
                                    purpose = "reset_password"
                                )
                            ) {
                                is EmailSendResult.OtpCodeSent -> {
                                    codeSent = true
                                    isError = false
                                    message = "6-digit reset code sent to ${res.email}."
                                }
                                is EmailSendResult.AlreadyVerified -> {
                                    codeSent = true
                                }
                                is EmailSendResult.Error -> {
                                    isError = true
                                    message = res.message
                                }
                            }
                            isSending = false
                        }
                    },
                    enabled = !isSending,
                    isLoading = isSending,
                    autoTapLoading = false,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (codeSent) "Resend Reset Code" else "Send Reset Code")
                }

                if (codeSent) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.filter { ch -> ch.isDigit() }.take(6); message = null },
                        label = { Text("6-Digit Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it.take(128); message = null },
                        label = { Text("New Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it.take(128); message = null },
                        label = { Text("Confirm Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (message != null) {
                    Text(
                        text = message ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) WeRose else WeEmerald
                    )
                }
            }
        },
        confirmButton = {
            if (codeSent) {
                WeAppButton(
                    onClick = {
                        if (isResetting) return@WeAppButton
                        val pwdErr = PasswordSecurity.validateNewPassword(newPassword, confirmPassword)
                        if (pwdErr != null) {
                            isError = true
                            message = pwdErr
                            return@WeAppButton
                        }
                        if (codeInput.length != 6) {
                            isError = true
                            message = "Enter the 6-digit code sent to your email."
                            return@WeAppButton
                        }
                        scope.launch {
                            isResetting = true
                            try {
                                ApiClient.service().forgotPasswordReset(
                                    ForgotPasswordResetRequest(
                                        email = emailInput.trim().lowercase(),
                                        code = codeInput.trim(),
                                        newPassword = newPassword,
                                        confirmPassword = confirmPassword
                                    )
                                )
                                onResetComplete(emailInput.trim())
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                isError = true
                                message = ApiClient.parseErrorMessage(e, "Failed to reset password.")
                            } finally {
                                isResetting = false
                            }
                        }
                    },
                    enabled = !isResetting,
                    isLoading = isResetting,
                    autoTapLoading = false
                ) {
                    Text("Reset Password")
                }
            }
        },
        dismissButton = {
            WeAppTextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
