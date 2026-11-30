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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.localization.AppStrings
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(GlobalCountries.all, key = { it.code }) { c ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(c) }
                            .background(
                                if (c.code == selectedCode) WePurple.copy(alpha = 0.16f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(c.flag, style = MaterialTheme.typography.titleLarge)
                            Column {
                                Text(c.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${c.dialCode} • ${c.defaultCity} • ${c.currencyCode} (${c.currencySymbol})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (c.code == selectedCode) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = WePurpleLight)
                        }
                    }
                }
            }
        },
        confirmButton = {
            WeAppTextButton(onClick = onDismiss) { Text("Close") }
        }
    )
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("${country.flag} $title (${country.name})")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search state in ${country.name}...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("state_search_input")
                )

                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filteredStates, key = { it }) { stateName ->
                        val isSelected = stateName.equals(selectedState, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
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
                                Icon(Icons.Filled.Check, contentDescription = null, tint = WePurpleLight)
                            }
                        }
                    }

                    val trimmed = searchQuery.trim()
                    if (trimmed.isNotEmpty() && filteredStates.none { it.equals(trimmed, ignoreCase = true) }) {
                        item(key = "custom_state_option") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelect(trimmed) }
                                    .background(WeBlue.copy(alpha = 0.14f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Use \"$trimmed\"",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WeBlueLight
                                )
                                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, tint = WeBlueLight)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            WeAppTextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun PasswordUnlockGate(
    displayName: String,
    email: String,
    strings: AppStrings,
    currentLanguage: String = "en",
    onVerifyPassword: suspend (String) -> Result<Unit>,
    onUnlocked: () -> Unit,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showForgotDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF090814), Color(0xFF1D1042), Color(0xFF0D1B44))
                )
            )
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF14122B).copy(alpha = 0.94f),
            border = BorderStroke(1.dp, WePurple.copy(alpha = 0.45f)),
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
                    color = WePurple.copy(alpha = 0.18f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = WePurpleLight,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Text(
                    text = strings.unlockAccountTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${strings.unlockAccountSubtitle}\n${displayName.ifBlank { email }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DarkOnSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                val fieldColors = weAppDarkAuthFieldColors()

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
                                tint = DarkOnSurfaceVariant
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
                        Text("Forgot Password? Reset via Email OTP", color = WePurpleLight)
                    }
                }

                WeAppTextButton(onClick = onSignOut) {
                    Text(strings.logoutLabel, color = WeRose)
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
                onUnlocked()
            }
        )
    }
}
