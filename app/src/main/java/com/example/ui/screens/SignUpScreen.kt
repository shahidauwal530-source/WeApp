package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CountryInfo
import com.example.data.GlobalCountries
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.RegisterRequest
import com.example.localization.AppStrings
import com.example.security.FirebaseAuthSyncService
import com.example.security.GoogleAuthOutcome
import com.example.security.GoogleAuthService
import com.example.security.PasswordSecurity
import com.example.security.PhoneVerificationService
import com.example.ui.components.GoogleAuthButton
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SignUpScreen(
    strings: AppStrings,
    currentLanguage: String,
    initialEmailOrUsername: String = "",
    initialDisplayName: String = "",
    initialPhoneDigits: String = "",
    initialDialCountry: CountryInfo = GlobalCountries.detectDeviceCountry(),
    onToggleLanguage: (String) -> Unit,
    onRegisterSuccess: (token: String, user: PrivateUser) -> Unit,
    onNavigateToSignIn: () -> Unit
) {
    BackHandler(onBack = onNavigateToSignIn)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isFormSubmitting by remember { mutableStateOf(false) }
    var isGoogleSigningUp by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching { ApiClient.service().getHealth() }
    }

    val prefillEmail = remember(initialEmailOrUsername) {
        val id = initialEmailOrUsername.trim()
        if (id.contains("@") && !id.startsWith("@")) id else ""
    }
    val prefillUser = remember(initialEmailOrUsername) {
        val id = initialEmailOrUsername.trim()
        if (id.isNotEmpty() && (!id.contains("@") || id.startsWith("@"))) id.removePrefix("@") else ""
    }

    var signUpDisplayName by remember(initialDisplayName) { mutableStateOf(initialDisplayName) }
    var signUpUsername by remember(prefillUser) { mutableStateOf(prefillUser) }
    var signUpEmail by remember(prefillEmail) { mutableStateOf(prefillEmail) }
    var signUpDialCountry by remember(initialDialCountry) { mutableStateOf(initialDialCountry) }
    var signUpPhoneDigits by remember(initialPhoneDigits) { mutableStateOf(initialPhoneDigits) }
    var signUpPassword by remember { mutableStateOf("") }
    var signUpConfirmPassword by remember { mutableStateOf("") }
    var signUpPasswordVisible by remember { mutableStateOf(false) }
    var signUpConfirmPasswordVisible by remember { mutableStateOf(false) }
    var signUpAcceptedTerms by remember { mutableStateOf(false) }
    var showSignUpDialPicker by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    val lightFieldColors = weAppLightAuthFieldColors()

    fun validateSignUp(): String? {
        val n = signUpDisplayName.trim()
        val u = signUpUsername.trim().lowercase().removePrefix("@")
        val e = signUpEmail.trim()
        val formattedPhone = PhoneVerificationService.formatE164Phone(
            signUpDialCountry.dialCode,
            signUpPhoneDigits
        )
        val passwordErr = PasswordSecurity.validateNewPassword(signUpPassword, signUpConfirmPassword)
        return when {
            n.isEmpty() -> "Full name is required."
            u.length !in 3..30 || !u.matches(Regex("^[a-z0-9_]+$")) ->
                "Username must be 3-30 characters (letters, numbers, underscores)."
            !android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches() ->
                "Please enter a valid email address."
            formattedPhone.isBlank() ->
                "Please enter a valid phone number (7-15 digits)."
            passwordErr != null -> passwordErr
            !signUpAcceptedTerms ->
                "Please agree to Terms & Privacy Policy to continue."
            else -> null
        }
    }

    fun submitSignUpToServer() {
        if (isFormSubmitting || isGoogleSigningUp) return
        val validation = validateSignUp()
        if (validation != null) {
            errorMessage = validation
            return
        }
        scope.launch {
            isFormSubmitting = true
            errorMessage = null
            try {
                val cleanUser = signUpUsername.trim().lowercase().removePrefix("@")
                val e164Phone = PhoneVerificationService.formatE164Phone(
                    signUpDialCountry.dialCode,
                    signUpPhoneDigits
                )
                val response = ApiClient.withColdStartRetry {
                    ApiClient.service().register(
                        RegisterRequest(
                            username = cleanUser,
                            displayName = signUpDisplayName.trim(),
                            email = signUpEmail.trim().lowercase(),
                            phone = e164Phone,
                            password = signUpPassword,
                            countryCode = signUpDialCountry.code,
                            countryName = signUpDialCountry.name,
                            countryFlag = signUpDialCountry.flag,
                            state = signUpDialCountry.defaultState,
                            city = signUpDialCountry.defaultCity,
                            currencyCode = signUpDialCountry.currencyCode,
                            bio = "",
                            dateOfBirth = "",
                            gender = "Prefer not to say",
                            photoUrl = "",
                            themeMode = "light",
                            language = currentLanguage,
                            passwordLockEnabled = false,
                            deviceName = ApiClient.currentDeviceName(),
                            deviceKey = ApiClient.currentDeviceKey()
                        )
                    )
                }
                val user = response.user
                if (response.token.isBlank() || user == null) {
                    errorMessage = "Unable to complete registration. Please try again."
                } else {
                    val cleanEmail = signUpEmail.trim().lowercase()
                    val rawPassword = signUpPassword
                    ApiClient.setAuthToken(response.token)
                    FirebaseAuthSyncService.syncSignUpWithFirebase(
                        context = context,
                        backendToken = response.token,
                        email = cleanEmail,
                        password = rawPassword,
                        user = user,
                        customToken = response.firebaseCustomToken
                    )
                    signUpPassword = ""
                    signUpConfirmPassword = ""
                    onRegisterSuccess(response.token, user)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = ApiClient.parseErrorMessage(e, "Failed to create account. Please try again.")
            } finally {
                isFormSubmitting = false
            }
        }
    }

    fun handleGoogleSignUp() {
        if (isFormSubmitting || isGoogleSigningUp) return
        scope.launch {
            isGoogleSigningUp = true
            errorMessage = null
            try {
                when (
                    val outcome = GoogleAuthService.signInWithGoogle(
                        context = context,
                        country = signUpDialCountry,
                        language = currentLanguage
                    )
                ) {
                    is GoogleAuthOutcome.Success -> {
                        onRegisterSuccess(outcome.token, outcome.user)
                    }
                    GoogleAuthOutcome.Cancelled -> Unit
                    is GoogleAuthOutcome.Failure -> {
                        errorMessage = outcome.message
                    }
                }
            } finally {
                isGoogleSigningUp = false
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
            .testTag("sign_up_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
        ) {
            // Clean Header (No server URL banner, no pencil icon, no debug info)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeAppIconButton(
                    onClick = onNavigateToSignIn,
                    spinnerColor = WePurple,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("signup_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Sign In",
                        tint = Color(0xFF0F172A)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Create Account",
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    Text(
                        text = "Join WeApp today",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF475569)
                    )
                }
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OutlinedTextField(
                    value = signUpDisplayName,
                    onValueChange = { signUpDisplayName = it.take(50); errorMessage = null },
                    label = { Text("Full Name") },
                    placeholder = { Text("e.g. Amina Bello") },
                    leadingIcon = { Icon(Icons.Filled.PersonOutline, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_fullname_input")
                )

                val cleanUser = signUpUsername.trim().lowercase().removePrefix("@")
                val validUserFormat = cleanUser.length in 3..30 && cleanUser.matches(Regex("^[a-z0-9_]+$"))
                OutlinedTextField(
                    value = signUpUsername,
                    onValueChange = { signUpUsername = it.take(31); errorMessage = null },
                    label = { Text("Username") },
                    placeholder = { Text("amina_bello") },
                    leadingIcon = { Icon(Icons.Filled.AlternateEmail, contentDescription = null) },
                    supportingText = if (signUpUsername.isNotBlank()) {
                        {
                            Text(
                                text = if (!validUserFormat) {
                                    "Use 3-30 letters, numbers, or underscores only"
                                } else {
                                    "@$cleanUser valid username"
                                },
                                color = if (!validUserFormat) WeRose else WeEmerald
                            )
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_username_input")
                )

                OutlinedTextField(
                    value = signUpEmail,
                    onValueChange = { signUpEmail = it.take(120); errorMessage = null },
                    label = { Text("Email") },
                    placeholder = { Text("you@example.com") },
                    leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_email_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedCard(
                        onClick = { showSignUpDialPicker = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF0F172A)
                        ),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier
                            .height(56.dp)
                            .testTag("signup_dial_code_picker")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "${signUpDialCountry.flag} ${signUpDialCountry.dialCode}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF0F172A)
                            )
                            Icon(
                                Icons.Filled.ArrowDropDown,
                                contentDescription = "Country dial code",
                                tint = Color(0xFF475569)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = signUpPhoneDigits,
                        onValueChange = {
                            signUpPhoneDigits = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '-' || ch == '+' }.take(20)
                            errorMessage = null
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
                            .testTag("signup_phone_input")
                    )
                }

                // Password with Strength Indicator
                val signUpStrength = remember(signUpPassword) { PasswordSecurity.evaluateStrength(signUpPassword) }
                val strengthColor = when (signUpStrength.score) {
                    0, 1 -> WeRose
                    2 -> WeGold
                    3 -> WeBlue
                    else -> WeEmerald
                }
                OutlinedTextField(
                    value = signUpPassword,
                    onValueChange = { signUpPassword = it.take(128); errorMessage = null },
                    label = { Text("Password") },
                    placeholder = { Text("8+ chars, 1 capital letter & 1 number") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    trailingIcon = {
                        WeAppIconButton(
                            onClick = { signUpPasswordVisible = !signUpPasswordVisible },
                            spinnerColor = WePurple,
                            modifier = Modifier.testTag("signup_password_visibility")
                        ) {
                            Icon(
                                imageVector = if (signUpPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (signUpPasswordVisible) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (signUpPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_password_input")
                )

                if (signUpPassword.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            repeat(4) { step ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (signUpStrength.score > step) strengthColor
                                            else Color(0xFFE2E8F0)
                                        )
                                )
                            }
                        }
                        Text(
                            text = "Password strength: ${signUpStrength.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = strengthColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                val passwordsMatch = signUpConfirmPassword.isNotEmpty() && signUpPassword == signUpConfirmPassword
                val showMismatch = signUpConfirmPassword.isNotEmpty() && signUpPassword != signUpConfirmPassword
                OutlinedTextField(
                    value = signUpConfirmPassword,
                    onValueChange = { signUpConfirmPassword = it.take(128); errorMessage = null },
                    label = { Text("Confirm Password") },
                    placeholder = { Text("Re-enter your password") },
                    leadingIcon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null) },
                    trailingIcon = {
                        WeAppIconButton(
                            onClick = { signUpConfirmPasswordVisible = !signUpConfirmPasswordVisible },
                            spinnerColor = WePurple,
                            modifier = Modifier.testTag("signup_confirm_password_visibility")
                        ) {
                            Icon(
                                imageVector = if (signUpConfirmPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (signUpConfirmPasswordVisible) "Hide password" else "Show password",
                                tint = Color(0xFF64748B)
                            )
                        }
                    },
                    visualTransformation = if (signUpConfirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = { submitSignUpToServer() }
                    ),
                    isError = showMismatch,
                    supportingText = if (signUpConfirmPassword.isNotEmpty()) {
                        {
                            Text(
                                text = if (passwordsMatch) "Passwords match" else "Passwords do not match",
                                color = if (passwordsMatch) WeEmerald else WeRose
                            )
                        }
                    } else null,
                    singleLine = true,
                    colors = lightFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_confirm_password_input")
                )

                // Terms & Privacy Policy Checkbox
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            signUpAcceptedTerms = !signUpAcceptedTerms
                            errorMessage = null
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = signUpAcceptedTerms,
                        onCheckedChange = {
                            signUpAcceptedTerms = it
                            errorMessage = null
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = WePurple,
                            uncheckedColor = Color(0xFF64748B),
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.testTag("signup_terms_checkbox")
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "I agree to Terms & Privacy Policy",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF1E293B),
                        fontWeight = FontWeight.Medium
                    )
                }

                if (errorMessage != null) {
                    val activeErr = errorMessage.orEmpty()
                    val showSignInHint = activeErr.contains("already exists", ignoreCase = true) ||
                        activeErr.contains("Sign In", ignoreCase = true)
                    Surface(
                        color = Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_error_box")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ErrorOutline,
                                    contentDescription = "Sign-up error",
                                    tint = Color(0xFFDC2626)
                                )
                                Text(
                                    text = activeErr,
                                    color = Color(0xFF991B1B),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (showSignInHint) {
                                WeAppTextButton(
                                    onClick = onNavigateToSignIn,
                                    autoTapLoading = false,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Sign In to Existing Account",
                                        color = WePurple,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Full-width Purple Gradient Create Account Button
                WeAppGradientButton(
                    text = "Create Account",
                    onClick = ::submitSignUpToServer,
                    enabled = !isFormSubmitting && !isGoogleSigningUp,
                    isLoading = isFormSubmitting,
                    autoTapLoading = false,
                    testTag = "bottom_signup_button",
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

                // Sign Up with Google Button
                GoogleAuthButton(
                    text = "Sign Up with Google",
                    isLoading = isGoogleSigningUp,
                    enabled = !isFormSubmitting && !isGoogleSigningUp,
                    testTag = "google_signup_button",
                    onClick = ::handleGoogleSignUp
                )

                // Bottom Sign In Link
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Already have an account?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF475569)
                    )
                    WeAppTextButton(
                        onClick = onNavigateToSignIn,
                        enabled = !isFormSubmitting && !isGoogleSigningUp,
                        spinnerColor = WePurple,
                        modifier = Modifier.testTag("go_to_signin_button")
                    ) {
                        Text(
                            text = "Sign In",
                            color = WePurple,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    if (showSignUpDialPicker) {
        CountryPickerDialog(
            title = "Country Dial Code",
            selectedCode = signUpDialCountry.code,
            onDismiss = { showSignUpDialPicker = false },
            onSelect = { info ->
                signUpDialCountry = info
                showSignUpDialPicker = false
            }
        )
    }
}
