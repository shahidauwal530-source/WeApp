package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.example.ui.components.WeAppFullScreenOverlay
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.ForgotPasswordResetRequest
import com.example.data.remote.LoginRequest
import com.example.data.remote.VerifyTwoFactorRequest
import com.example.localization.AppStrings
import com.example.security.DirectFirebaseAuthOutcome
import com.example.security.EmailSendResult
import com.example.security.EmailVerificationService
import com.example.security.FirebaseAuthSyncService
import com.example.security.GoogleAuthOutcome
import com.example.security.GoogleAuthService
import com.example.security.PasswordSecurity
import com.example.security.PhoneVerificationService
import com.example.ui.components.GoogleAuthButton
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppGradientButton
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
    initialRememberSession: Boolean = true,
    initialSignInHint: String = "",
    initialErrorMessage: String? = null,
    initialInfoMessage: String? = null,
    onConsumeInitialError: () -> Unit = {},
    onConsumeInitialInfo: () -> Unit = {},
    onToggleLanguage: (String) -> Unit,
    onRememberSessionChanged: (Boolean, String?) -> Unit = { _, _ -> },
    onLoginSuccess: (token: String, user: PrivateUser, rememberSession: Boolean, signInHint: String) -> Unit,
    onNavigateToSignUp: (prefillEmailOrUser: String, prefillPhone: String, dialCountry: CountryInfo) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isSigningIn by remember { mutableStateOf(false) }
    var isGoogleSigningIn by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf(initialErrorMessage) }
    var infoMessage by remember { mutableStateOf(initialInfoMessage) }

    LaunchedEffect(initialErrorMessage) {
        if (!initialErrorMessage.isNullOrBlank()) {
            errorMessage = initialErrorMessage
            onConsumeInitialError()
        }
    }

    LaunchedEffect(initialInfoMessage) {
        if (!initialInfoMessage.isNullOrBlank()) {
            infoMessage = initialInfoMessage
            onConsumeInitialInfo()
        }
    }

    val detectedCountry = remember { GlobalCountries.detectDeviceCountry() }
    var identifierEdited by remember { mutableStateOf(false) }
    var signInIdentifier by remember { mutableStateOf(initialSignInHint) }
    LaunchedEffect(initialSignInHint) {
        if (!identifierEdited && signInIdentifier.isBlank() && initialSignInHint.isNotBlank()) {
            signInIdentifier = initialSignInHint
        }
    }

    var signInDialCountry by remember { mutableStateOf(detectedCountry) }
    var signInPhoneDigits by remember { mutableStateOf("") }
    var signInPassword by remember { mutableStateOf("") }
    var signInPasswordVisible by remember { mutableStateOf(false) }
    var rememberEdited by remember { mutableStateOf(false) }
    var rememberSession by remember { mutableStateOf(initialRememberSession) }
    LaunchedEffect(initialRememberSession) {
        if (!rememberEdited) {
            rememberSession = initialRememberSession
        }
    }

    var usePhoneSignIn by remember { mutableStateOf(false) }
    var showSignInDialPicker by remember { mutableStateOf(false) }
    var showForgotPasswordDialog by remember { mutableStateOf(false) }
    var showPhoneOtpDialog by remember { mutableStateOf(false) }
    var twoFactorChallengeToken by remember { mutableStateOf<String?>(null) }
    var twoFactorMaskedEmail by remember { mutableStateOf("") }
    var twoFactorPasswordSnapshot by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        runCatching { ApiClient.service().getHealth() }
    }

    BackHandler(enabled = usePhoneSignIn) {
        usePhoneSignIn = false
        errorMessage = null
    }

    val lightFieldColors = weAppLightAuthFieldColors()

    fun validateSignInInputs(): String? {
        if (!usePhoneSignIn) {
            val id = signInIdentifier.trim()
            if (id.isEmpty()) {
                return "Please enter your email, username, or phone number."
            }
            val cleanUser = id.removePrefix("@")
            val validEmail = android.util.Patterns.EMAIL_ADDRESS.matcher(id).matches()
            val validUsername = cleanUser.length in 3..30 && cleanUser.matches(Regex("^[a-zA-Z0-9_]+$"))
            val digitCount = id.count { it.isDigit() }
            val looksLikePhone = !id.contains("@") && !id.any { it.isLetter() } && digitCount in 7..15
            val validPhone = looksLikePhone && (
                !id.startsWith("+") || PhoneVerificationService.formatE164Phone("", id).isNotBlank()
                )
            if (!validEmail && !validUsername && !validPhone) {
                return "Enter a valid email, @username, or phone number."
            }
        } else {
            val formattedPhone = PhoneVerificationService.formatE164Phone(
                signInDialCountry.dialCode,
                signInPhoneDigits
            )
            if (signInPhoneDigits.filter { it.isDigit() }.isEmpty()) {
                return "Please enter your phone number."
            }
            if (formattedPhone.isBlank()) {
                return "Enter a valid phone number (7-15 digits)."
            }
        }
        if (signInPassword.isEmpty()) {
            return "Please enter your password."
        }
        return null
    }

    fun signInWithServer() {
        if (isSigningIn || isGoogleSigningIn) return
        val validation = validateSignInInputs()
        if (validation != null) {
            errorMessage = validation
            return
        }
        scope.launch {
            isSigningIn = true
            errorMessage = null
            infoMessage = null
            try {
                val rawIdentifier = signInIdentifier.trim()
                val activeIdentifier = when {
                    usePhoneSignIn -> ""
                    rawIdentifier.startsWith("+") -> PhoneVerificationService.formatE164Phone(
                        "",
                        rawIdentifier
                    ).ifBlank { rawIdentifier }
                    else -> rawIdentifier
                }
                val activePhone = if (usePhoneSignIn) {
                    PhoneVerificationService.formatE164Phone(signInDialCountry.dialCode, signInPhoneDigits)
                } else {
                    ""
                }
                val response = ApiClient.withColdStartRetry {
                    ApiClient.service().login(
                        LoginRequest(
                            identifier = activeIdentifier,
                            phone = activePhone,
                            password = signInPassword,
                            deviceName = ApiClient.currentDeviceName(),
                            deviceKey = ApiClient.currentDeviceKey()
                        )
                    )
                }
                val user = response.user
                val rawPassword = signInPassword
                when {
                    response.requiresTwoFactor && response.challengeToken.isNotBlank() -> {
                        twoFactorChallengeToken = response.challengeToken
                        twoFactorMaskedEmail = response.twoFactorEmailMasked.ifBlank { activeIdentifier }
                        twoFactorPasswordSnapshot = rawPassword
                        errorMessage = null
                    }
                    response.token.isBlank() || user == null -> {
                        errorMessage = "Unable to start login session. Please try again."
                    }
                    else -> {
                        ApiClient.setAuthToken(response.token)
                        FirebaseAuthSyncService.syncSignInWithFirebase(
                            context = context,
                            backendToken = response.token,
                            password = rawPassword,
                            user = user,
                            customToken = response.firebaseCustomToken
                        )
                        val savedHint = activeIdentifier.ifBlank { user.email.ifBlank { user.phone } }
                        signInPassword = ""
                        onRememberSessionChanged(rememberSession, savedHint)
                        onLoginSuccess(response.token, user, rememberSession, savedHint)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val trimmedEmail = signInIdentifier.trim()
                val canTryFirebaseFallback = e is retrofit2.HttpException &&
                    e.code() == 401 &&
                    !usePhoneSignIn &&
                    android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()
                if (canTryFirebaseFallback) {
                    when (
                        val fbOutcome = FirebaseAuthSyncService.tryDirectFirebaseEmailSignInAndSync(
                            context = context,
                            email = trimmedEmail,
                            password = signInPassword,
                            country = signInDialCountry,
                            language = currentLanguage
                        )
                    ) {
                        is DirectFirebaseAuthOutcome.Success -> {
                            val savedHint = fbOutcome.user.email.ifBlank { trimmedEmail }
                            signInPassword = ""
                            onRememberSessionChanged(rememberSession, savedHint)
                            onLoginSuccess(fbOutcome.token, fbOutcome.user, rememberSession, savedHint)
                            return@launch
                        }
                        is DirectFirebaseAuthOutcome.Failure -> {
                            errorMessage = fbOutcome.message
                            return@launch
                        }
                        DirectFirebaseAuthOutcome.NotApplicable -> Unit
                    }
                }
                errorMessage = ApiClient.parseErrorMessage(e, "Failed to sign in. Please try again.")
            } finally {
                isSigningIn = false
            }
        }
    }

    fun handleGoogleSignIn() {
        if (isSigningIn || isGoogleSigningIn) return
        scope.launch {
            isGoogleSigningIn = true
            errorMessage = null
            try {
                when (
                    val outcome = GoogleAuthService.signInWithGoogle(
                        context = context,
                        country = signInDialCountry,
                        language = currentLanguage
                    )
                ) {
                    is GoogleAuthOutcome.Success -> {
                        val hint = outcome.user.email.ifBlank { outcome.user.username }
                        onRememberSessionChanged(rememberSession, hint)
                        onLoginSuccess(outcome.token, outcome.user, rememberSession, hint)
                    }
                    GoogleAuthOutcome.Cancelled -> Unit
                    is GoogleAuthOutcome.Failure -> {
                        errorMessage = outcome.message
                    }
                }
            } finally {
                isGoogleSigningIn = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("sign_in_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(4.dp))

            // Brand Icon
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
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    contentScale = ContentScale.Fit
                )
            }

            // Title, 2-line Subtitle, and Description
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Welcome Back to WeApp",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                    color = Color(0xFF0F172A),
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "We Are All In One Place\nPost, Watch, Play, Earn.",
                    style = MaterialTheme.typography.titleSmall,
                    color = WePurple,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
                Text(
                    text = "Sign in with your email, username, or phone number to sync your profile, chats, games & WeCoins.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF334155),
                    textAlign = TextAlign.Center
                )
            }

            // Credentials Section
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!usePhoneSignIn) {
                    OutlinedTextField(
                        value = signInIdentifier,
                        onValueChange = {
                            identifierEdited = true
                            signInIdentifier = it.take(120)
                            errorMessage = null
                            infoMessage = null
                        },
                        label = { Text("Email / Username / Phone") },
                        placeholder = { Text("you@example.com, @username, or +234...") },
                        leadingIcon = { Icon(Icons.Filled.PersonOutline, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        singleLine = true,
                        colors = lightFieldColors,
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
                                containerColor = Color.White,
                                contentColor = Color(0xFF0F172A)
                            ),
                            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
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
                                    color = Color(0xFF0F172A)
                                )
                                Icon(
                                    Icons.Filled.ArrowDropDown,
                                    contentDescription = "Select dial code",
                                    tint = Color(0xFF475569)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = signInPhoneDigits,
                            onValueChange = {
                                signInPhoneDigits = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '-' || ch == '+' }.take(20)
                                errorMessage = null
                                infoMessage = null
                            },
                            label = { Text("Phone Number") },
                            placeholder = { Text("801 234 5678") },
                            leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Next
                            ),
                            singleLine = true,
                            colors = lightFieldColors,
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
                    label = { Text("Password") },
                    placeholder = { Text("Enter your password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    trailingIcon = {
                        WeAppIconButton(
                            onClick = { signInPasswordVisible = !signInPasswordVisible },
                            spinnerColor = WePurple,
                            modifier = Modifier.testTag("signin_password_visibility")
                        ) {
                            Icon(
                                imageVector = if (signInPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (signInPasswordVisible) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (signInPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = { signInWithServer() }
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signin_password_input")
                )

                // "Use Phone Number" and "Forgot Password?" on same line with zero overlap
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
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            spinnerColor = WePurple,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("other_ways_to_sign_in_button")
                        ) {
                            Text(
                                text = "Use Phone Number",
                                style = MaterialTheme.typography.labelLarge,
                                color = WePurple,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        WeAppTextButton(
                            onClick = {
                                usePhoneSignIn = false
                                errorMessage = null
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            spinnerColor = WePurple,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("use_email_instead_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = WePurple,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Use Email / Username",
                                style = MaterialTheme.typography.labelLarge,
                                color = WePurple,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    WeAppTextButton(
                        onClick = { showForgotPasswordDialog = true },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        spinnerColor = WePink,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("forgot_password_button")
                    ) {
                        Text(
                            text = "Forgot Password?",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePink,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Properly aligned Keep me signed in checkbox
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            val next = !rememberSession
                            rememberEdited = true
                            rememberSession = next
                            onRememberSessionChanged(next, null)
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = rememberSession,
                        onCheckedChange = { checked ->
                            rememberEdited = true
                            rememberSession = checked
                            onRememberSessionChanged(checked, null)
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = WePurple,
                            uncheckedColor = Color(0xFF64748B),
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.testTag("remember_me_checkbox")
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Keep me signed in on this device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF1E293B),
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (infoMessage != null && errorMessage == null) {
                Surface(
                    color = WeEmerald.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, WeEmerald.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auth_info_box")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircleOutline,
                            contentDescription = "Sign-in status",
                            tint = WeEmerald
                        )
                        Text(
                            text = infoMessage ?: "",
                            color = Color(0xFF065F46),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (errorMessage != null) {
                Surface(
                    color = Color(0xFFFEF2F2),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auth_error_box")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = "Sign-in error",
                            tint = Color(0xFFDC2626)
                        )
                        Text(
                            text = errorMessage ?: "",
                            color = Color(0xFF991B1B),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Full-width Purple Gradient Sign In Button
            WeAppGradientButton(
                text = "Sign In",
                onClick = ::signInWithServer,
                enabled = !isSigningIn && !isGoogleSigningIn,
                isLoading = isSigningIn,
                autoTapLoading = false,
                testTag = "bottom_signin_button",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )

            // OR Divider
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFFE2E8F0))
                Text(
                    text = "OR",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF64748B),
                    fontWeight = FontWeight.Bold
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFFE2E8F0))
            }

            // Google Sign-In Button
            GoogleAuthButton(
                text = "Continue with Google",
                isLoading = isGoogleSigningIn,
                enabled = !isSigningIn && !isGoogleSigningIn,
                testTag = "google_signin_button",
                onClick = ::handleGoogleSignIn
            )

            // Phone OTP Sign-In Button
            WeAppOutlinedButton(
                onClick = {
                    errorMessage = null
                    showPhoneOtpDialog = true
                },
                enabled = !isSigningIn && !isGoogleSigningIn,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.2.dp, Color(0xFFCBD5E1)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF0F172A)
                ),
                spinnerColor = WePurple,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("continue_with_phone_otp_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Sms,
                    contentDescription = null,
                    tint = WePurple,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Continue with Phone",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0F172A)
                )
            }

            // Bottom Sign Up Prompt
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Don't have an account?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF475569)
                )
                WeAppTextButton(
                    onClick = {
                        onNavigateToSignUp(
                            if (!usePhoneSignIn) signInIdentifier.trim() else "",
                            if (usePhoneSignIn) signInPhoneDigits.trim() else "",
                            signInDialCountry
                        )
                    },
                    enabled = !isSigningIn && !isGoogleSigningIn,
                    spinnerColor = WePurple,
                    modifier = Modifier.testTag("go_to_signup_button")
                ) {
                    Text(
                        text = "Sign Up",
                        color = WePurple,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.bodyMedium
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

    if (showPhoneOtpDialog) {
        PhoneOtpAuthDialog(
            initialDialCountry = signInDialCountry,
            initialPhoneDigits = signInPhoneDigits,
            currentLanguage = currentLanguage,
            onDismiss = { showPhoneOtpDialog = false },
            onAuthSuccess = { token, user ->
                showPhoneOtpDialog = false
                val hint = user.phone.ifBlank { user.email }
                onRememberSessionChanged(rememberSession, hint)
                onLoginSuccess(token, user, rememberSession, hint)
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
                usePhoneSignIn = false
                identifierEdited = true
                signInIdentifier = resetEmail
                signInPassword = ""
                errorMessage = null
                infoMessage = "Password reset successful. Sign in with your new password."
            }
        )
    }

    val activeTwoFactorToken = twoFactorChallengeToken
    if (!activeTwoFactorToken.isNullOrBlank()) {
        TwoFactorLoginDialog(
            challengeToken = activeTwoFactorToken,
            maskedEmail = twoFactorMaskedEmail,
            passwordForFirebaseSync = twoFactorPasswordSnapshot,
            currentLanguage = currentLanguage,
            onDismiss = {
                twoFactorChallengeToken = null
                twoFactorMaskedEmail = ""
                twoFactorPasswordSnapshot = ""
            },
            onVerified = { token, user ->
                twoFactorChallengeToken = null
                twoFactorMaskedEmail = ""
                twoFactorPasswordSnapshot = ""
                signInPassword = ""
                val savedHint = signInIdentifier.trim().ifBlank { user.email.ifBlank { user.phone } }
                onRememberSessionChanged(rememberSession, savedHint)
                onLoginSuccess(token, user, rememberSession, savedHint)
            }
        )
    }
}

@Composable
private fun TwoFactorLoginDialog(
    challengeToken: String,
    maskedEmail: String,
    passwordForFirebaseSync: String,
    currentLanguage: String,
    onDismiss: () -> Unit,
    onVerified: (token: String, user: PrivateUser) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var codeInput by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var isResending by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val lightFieldColors = weAppLightAuthFieldColors()

    fun submitTwoFactorCode() {
        if (isVerifying) return
        if (codeInput.length != 6) {
            isError = true
            statusMessage = "Enter the 6-digit code sent to your email."
            return
        }
        scope.launch {
            isVerifying = true
            statusMessage = null
            isError = false
            try {
                val res = ApiClient.withColdStartRetry {
                    ApiClient.service().verifyTwoFactor(
                        VerifyTwoFactorRequest(
                            challengeToken = challengeToken,
                            code = codeInput,
                            deviceName = ApiClient.currentDeviceName(),
                            deviceKey = ApiClient.currentDeviceKey()
                        )
                    )
                }
                val user = res.user
                if (res.token.isBlank() || user == null) {
                    isError = true
                    statusMessage = "Could not complete 2FA verification."
                } else {
                    ApiClient.setAuthToken(res.token)
                    FirebaseAuthSyncService.syncSignInWithFirebase(
                        context = context,
                        backendToken = res.token,
                        password = passwordForFirebaseSync,
                        user = user,
                        customToken = res.firebaseCustomToken
                    )
                    onVerified(res.token, user)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isError = true
                statusMessage = ApiClient.parseErrorMessage(e, "Invalid or expired 2FA code.")
            } finally {
                isVerifying = false
            }
        }
    }

    WeAppFullScreenOverlay(
        title = "Two-Factor Verification",
        subtitle = "Security check",
        onDismiss = onDismiss,
        containerColor = Color.White,
        topBarColor = Color.White,
        titleColor = Color(0xFF0F172A),
        subtitleColor = Color(0xFF475569),
        backIconTint = Color(0xFF0F172A),
        backTestTag = "two_factor_back_button",
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                WeAppButton(
                    onClick = ::submitTwoFactorCode,
                    enabled = codeInput.length == 6 && !isVerifying,
                    isLoading = isVerifying,
                    autoTapLoading = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("two_factor_verify_button")
                ) {
                    Text("Verify & Sign In")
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
                "Enter the 6-digit login verification code sent to ${maskedEmail.ifBlank { "your email" }}.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF334155)
            )
            OutlinedTextField(
                value = codeInput,
                onValueChange = { raw ->
                    codeInput = raw.filter { it.isDigit() }.take(6)
                    statusMessage = null
                    isError = false
                },
                label = { Text("6-Digit 2FA Code") },
                placeholder = { Text("123456") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onDone = { submitTwoFactorCode() }
                ),
                colors = lightFieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("two_factor_code_input")
            )
            WeAppOutlinedButton(
                onClick = {
                    if (isResending || isVerifying) return@WeAppOutlinedButton
                    scope.launch {
                        isResending = true
                        statusMessage = null
                        isError = false
                        when (
                            val res = EmailVerificationService.sendVerification(
                                email = "",
                                language = currentLanguage,
                                purpose = "2fa_login",
                                challengeToken = challengeToken
                            )
                        ) {
                            is EmailSendResult.OtpCodeSent -> {
                                isError = false
                                statusMessage = "New 6-digit 2FA code sent. Expires in ${res.expiresMinutes} min."
                            }
                            is EmailSendResult.AlreadyVerified -> Unit
                            is EmailSendResult.Error -> {
                                isError = true
                                statusMessage = res.message
                            }
                        }
                        isResending = false
                    }
                },
                enabled = !isResending && !isVerifying,
                isLoading = isResending,
                autoTapLoading = false,
                border = BorderStroke(1.2.dp, WePurple),
                spinnerColor = WePurple,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("two_factor_resend_button")
            ) {
                Text("Resend 2FA Code", color = WePurple, fontWeight = FontWeight.Bold)
            }
            if (statusMessage != null) {
                Text(
                    text = statusMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) WeRose else WeEmerald
                )
            }
        }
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
    var showNewPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var isResetting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val lightFieldColors = weAppLightAuthFieldColors()

    fun submitReset() {
        if (isResetting || !codeSent) return
        val pwdErr = PasswordSecurity.validateNewPassword(newPassword, confirmPassword)
        if (pwdErr != null) {
            isError = true
            message = pwdErr
            return
        }
        if (codeInput.length != 6) {
            isError = true
            message = "Enter the 6-digit code sent to your email."
            return
        }
        scope.launch {
            isResetting = true
            try {
                ApiClient.withColdStartRetry {
                    ApiClient.service().forgotPasswordReset(
                        ForgotPasswordResetRequest(
                            email = emailInput.trim().lowercase(),
                            code = codeInput.trim(),
                            newPassword = newPassword,
                            confirmPassword = confirmPassword
                        )
                    )
                }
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
    }

    WeAppFullScreenOverlay(
        title = "Reset Password",
        subtitle = "Verify your email to reset",
        onDismiss = onDismiss,
        containerColor = Color.White,
        topBarColor = Color.White,
        titleColor = Color(0xFF0F172A),
        subtitleColor = Color(0xFF475569),
        backIconTint = Color(0xFF0F172A),
        backTestTag = "reset_password_back_button",
        bottomBar = {
            if (codeSent) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    WeAppButton(
                        onClick = ::submitReset,
                        enabled = !isResetting,
                        isLoading = isResetting,
                        autoTapLoading = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                    ) {
                        Text("Reset Password")
                    }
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
            OutlinedTextField(
                value = emailInput,
                onValueChange = {
                    val trimmedNext = it.take(120)
                    if (codeSent && trimmedNext.trim() != emailInput.trim()) {
                        codeSent = false
                        codeInput = ""
                    }
                    emailInput = trimmedNext
                    message = null
                },
                label = { Text("Account Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                colors = lightFieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            WeAppOutlinedButton(
                onClick = {
                    if (isSending) return@WeAppOutlinedButton
                    val cleanEmail = emailInput.trim()
                    if (!EmailVerificationService.isValidEmail(cleanEmail)) {
                        isError = true
                        message = "Please enter a valid email address."
                        return@WeAppOutlinedButton
                    }
                    scope.launch {
                        isSending = true
                        message = null
                        isError = false
                        when (
                            val res = EmailVerificationService.sendVerification(
                                email = cleanEmail,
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
                border = BorderStroke(1.2.dp, WePurple),
                spinnerColor = WePurple,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(
                    if (codeSent) "Resend Reset Code" else "Send Reset Code",
                    color = WePurple,
                    fontWeight = FontWeight.Bold
                )
            }

            if (codeSent) {
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it.filter { ch -> ch.isDigit() }.take(6); message = null },
                    label = { Text("6-Digit Code") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it.take(128); message = null },
                    label = { Text("New Password") },
                    trailingIcon = {
                        WeAppIconButton(onClick = { showNewPassword = !showNewPassword }) {
                            Icon(
                                imageVector = if (showNewPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showNewPassword) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it.take(128); message = null },
                    label = { Text("Confirm Password") },
                    trailingIcon = {
                        WeAppIconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                            Icon(
                                imageVector = if (showConfirmPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showConfirmPassword) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = { submitReset() }
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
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
    }
}
