package com.example

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.Coil
import com.example.data.*
import com.example.data.local.LocalCacheStore
import com.example.data.local.OutboxSyncWorker
import com.example.data.remote.ApiClient
import com.example.data.remote.LogoutRequest
import com.example.data.remote.WeAppSocketManager
import com.example.localization.stringsFor
import android.Manifest
import android.os.Build
import com.example.calls.CallPhase
import com.example.calls.WeAppCallManager
import com.example.notifications.CallNotificationActionReceiver
import com.example.notifications.FcmTokenRegistrar
import com.example.notifications.InAppNotificationBus
import com.example.notifications.InAppPushBanner
import com.example.notifications.PushDeepLink
import com.example.notifications.WeAppFirebaseMessagingService
import com.example.permissions.WeAppPermissions
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.security.FirebaseAuthSyncService
import com.example.security.GoogleAuthService
import com.example.ui.FindFriendViewModel
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.InAppPushBannerOverlay
import com.example.ui.components.MainTab
import com.example.ui.components.WeAppBottomBar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.screens.*
import com.example.ui.theme.WeAppTheme
import com.example.ui.theme.WePurple
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException

private enum class AuthRoute {
    SIGN_IN,
    SIGN_UP,
    VERIFY_ACCOUNT
}

private enum class SecondaryRoute {
    NONE,
    WALLET,
    SETTINGS,
    MARKETPLACE,
    LIVE,
    SUBSCRIPTION,
    SEARCH,
    NOTIFICATIONS,
    EDIT_PROFILE,
    SAVED_POSTS,
    PRIVACY_SETTINGS,
    BLOCKED_USERS,
    NOTIFICATION_SETTINGS,
    SECURITY_SETTINGS,
    DATA_AND_BATTERY,
    FIND_FRIENDS,
    FRIEND_PROFILE
}

private data class ActiveSession(
    val userId: String,
    val initialUser: PrivateUser?
)

private data class PendingVerifySession(
    val token: String,
    val user: PrivateUser
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Coil.setImageLoader(WeAppImageLoader.get(applicationContext)) }
        runCatching { enableEdgeToEdge() }
        FcmTokenRegistrar.ensureChannels(applicationContext)
        InAppNotificationBus.emitDeepLink(WeAppFirebaseMessagingService.parseDeepLink(intent))
        handleIncomingCallIntent(intent)
        setContent {
            WeAppRoot()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        InAppNotificationBus.emitDeepLink(WeAppFirebaseMessagingService.parseDeepLink(intent))
        handleIncomingCallIntent(intent)
    }

    private fun handleIncomingCallIntent(intent: Intent?) {
        val callId = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALL_ID)?.trim().orEmpty()
        if (callId.isBlank()) return
        val chatId = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALL_CHAT_ID)?.trim().orEmpty()
        val callerId = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALLER_ID)?.trim().orEmpty()
        val callerName = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALLER_NAME).orEmpty().ifBlank { "WeApp User" }
        val callerPhoto = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALLER_PHOTO).orEmpty()
        val callType = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALL_TYPE).orEmpty().ifBlank { "voice" }
        val action = intent?.getStringExtra(CallNotificationActionReceiver.EXTRA_CALL_ACTION).orEmpty()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        WeAppFirebaseMessagingService.cancelCallNotification(applicationContext, callId)
        WeAppCallManager.onIncomingCallFromPush(
            context = applicationContext,
            callId = callId,
            chatId = chatId,
            callerId = callerId,
            callerName = callerName,
            callerPhotoUrl = callerPhoto,
            callType = callType,
            autoAccept = action.equals("accept", ignoreCase = true)
        )
        intent?.removeExtra(CallNotificationActionReceiver.EXTRA_CALL_ID)
    }
}

@Composable
fun WeAppRoot() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefsStore = remember(context) { UserPreferencesDataStore(context) }
    val loadedPrefs by prefsStore.prefsFlow.collectAsStateWithLifecycle(initialValue = null)
    val localPrefs = loadedPrefs ?: LocalAppPrefs()
    val strings = remember(localPrefs.language) { stringsFor(localPrefs.language) }
    val isOnWifi = rememberIsOnWifi()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> AppEfficiencyState.setForeground(true)
                Lifecycle.Event.ON_STOP -> AppEfficiencyState.setForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(localPrefs.dataSaver, localPrefs.batterySaver) {
        AppEfficiencyState.updateSaverFlags(localPrefs.dataSaver, localPrefs.batterySaver)
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { ApiClient.service().getHealth() }
        }
    }

    LaunchedEffect(localPrefs.authToken, localPrefs.refreshToken) {
        if (localPrefs.authToken.isNotBlank() || localPrefs.refreshToken.isNotBlank()) {
            ApiClient.configure(
                BuildConfig.WEAPP_API_BASE_URL,
                localPrefs.authToken,
                localPrefs.refreshToken
            )
        }
        if (localPrefs.authToken.isNotBlank()) {
            FcmTokenRegistrar.registerIfFirebaseAvailable(context, prefsStore, scope)
        }
    }

    var showSplash by remember { mutableStateOf(true) }
    var activeSession by remember { mutableStateOf<ActiveSession?>(null) }

    LaunchedEffect(localPrefs.authToken, activeSession?.userId) {
        val token = localPrefs.authToken.trim()
        val uid = activeSession?.userId.orEmpty()
        if (token.isNotBlank() && uid.isNotBlank()) {
            WeAppSocketManager.connect(
                context = context,
                baseUrl = BuildConfig.WEAPP_API_BASE_URL,
                authToken = token,
                userId = uid
            )
            WeAppCallManager.startListening(context)
        } else if (token.isBlank() || uid.isBlank()) {
            WeAppCallManager.stopListening()
            WeAppSocketManager.disconnect()
        }
    }
    var sessionUnlocked by remember { mutableStateOf(true) }
    var requireLockCheckOnLoad by remember { mutableStateOf(false) }
    var signInErrorMessage by remember { mutableStateOf<String?>(null) }
    var signInInfoMessage by remember { mutableStateOf<String?>(null) }
    var authRoute by remember { mutableStateOf(AuthRoute.SIGN_IN) }
    var pendingVerifySession by remember { mutableStateOf<PendingVerifySession?>(null) }
    var isCancelingPendingVerify by remember { mutableStateOf(false) }
    var signUpPrefillEmailOrUser by remember { mutableStateOf("") }
    var signUpPrefillDisplayName by remember { mutableStateOf("") }
    var signUpPrefillPhone by remember { mutableStateOf("") }
    var signUpPrefillDialCountry by remember { mutableStateOf(GlobalCountries.detectDeviceCountry()) }
    var autoSignInChecked by remember { mutableStateOf(false) }

    var isLoggingOut by remember { mutableStateOf(false) }

    fun handleSignOut(errorMessage: String? = null, infoMessage: String? = null) {
        if (isLoggingOut) return
        isLoggingOut = true
        val hadSession = activeSession != null ||
            !ApiClient.getAuthToken().isNullOrBlank() ||
            !ApiClient.getRefreshToken().isNullOrBlank() ||
            localPrefs.authToken.isNotBlank() ||
            localPrefs.refreshToken.isNotBlank()
        val knownRefreshToken = ApiClient.getRefreshToken()?.takeIf { it.isNotBlank() }
            ?: localPrefs.refreshToken.trim()
        val knownFcmToken = localPrefs.fcmToken.trim()
        InAppNotificationBus.activeChatId = null
        WeAppCallManager.stopListening()
        WeAppSocketManager.disconnect()
        OutboxSyncWorker.cancelAll(context)
        runCatching { NotificationManagerCompat.from(context).cancelAll() }
        // Clear in-memory route/session immediately so Back button cannot return to Home
        activeSession = null
        requireLockCheckOnLoad = false
        sessionUnlocked = true
        signInErrorMessage = errorMessage
        signInInfoMessage = infoMessage
        authRoute = AuthRoute.SIGN_IN
        pendingVerifySession = null
        isCancelingPendingVerify = false
        signUpPrefillEmailOrUser = ""
        signUpPrefillDisplayName = ""
        signUpPrefillPhone = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (hadSession) {
                        runCatching {
                            ApiClient.service().logout(
                                LogoutRequest(
                                    deviceKey = ApiClient.currentDeviceKey(),
                                    allDevices = false,
                                    fcmToken = knownFcmToken,
                                    refreshToken = knownRefreshToken
                                )
                            )
                        }
                        FcmTokenRegistrar.unregisterCurrentToken(context, prefsStore, knownFcmToken)
                    }
                    runCatching { LocalCacheStore(context).clearAllOnSignOut() }
                }
                ApiClient.clearTokens()
                prefsStore.clearAuthSession()
                GoogleAuthService.clearGoogleCredentialState(context)
            } finally {
                isLoggingOut = false
            }
        }
    }

    val latestActiveSession by rememberUpdatedState(activeSession)
    DisposableEffect(prefsStore, context) {
        ApiClient.onTokensRotated = { newAccess, newRefresh ->
            scope.launch(Dispatchers.IO) {
                runCatching { prefsStore.updateTokens(newAccess, newRefresh) }
            }
        }
        ApiClient.onSessionExpired = {
            scope.launch(Dispatchers.Main.immediate) {
                if (latestActiveSession != null && !isLoggingOut) {
                    handleSignOut(errorMessage = "Session expired. Please sign in again.")
                }
            }
        }
        onDispose {
            ApiClient.onTokensRotated = null
            ApiClient.onSessionExpired = null
        }
    }

    // Check saved session immediately as soon as DataStore loads (while Splash is visible)
    // so authenticated users jump straight to Home with zero Sign In flash.
    LaunchedEffect(loadedPrefs) {
        val prefs = loadedPrefs ?: return@LaunchedEffect
        if (autoSignInChecked || activeSession != null) {
            return@LaunchedEffect
        }
        ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, prefs.authToken, prefs.refreshToken)
        if (!prefs.onboardingCompleted) {
            return@LaunchedEffect
        }

        val hasStoredTokens = prefs.authToken.isNotBlank() || prefs.refreshToken.isNotBlank()
        val resolvedUserId = prefs.authUserId.ifBlank {
            prefs.savedAccounts.firstOrNull()?.userId.orEmpty()
        }
        val fbSignedIn = runCatching {
            if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
                FirebaseAuth.getInstance().currentUser != null
            } else {
                false
            }
        }.getOrDefault(false)

        autoSignInChecked = true
        if (!hasStoredTokens || resolvedUserId.isBlank()) {
            // Only keep Sign In when there is no saved session
            return@LaunchedEffect
        }

        // Restore cached profile immediately during Splash so Home opens directly without Sign In flash
        val cachedSnapshot = prefs.savedAccounts.firstOrNull { it.userId == resolvedUserId }?.toPrivateUser()
        requireLockCheckOnLoad = cachedSnapshot == null
        sessionUnlocked = !(cachedSnapshot?.passwordLockEnabled ?: false)
        activeSession = ActiveSession(userId = resolvedUserId, initialUser = cachedSnapshot)

        // Validate / silently refresh tokens in background (never kick out on offline / 5xx)
        scope.launch {
            if (prefs.authToken.isBlank() && prefs.refreshToken.isNotBlank()) {
                when (val refreshRes = ApiClient.refreshSessionNow(prefs.refreshToken)) {
                    is ApiClient.RefreshResult.Unauthorized -> {
                        if (!isLoggingOut) {
                            handleSignOut(errorMessage = "Session expired. Please sign in again.")
                        }
                        return@launch
                    }
                    is ApiClient.RefreshResult.Success -> {
                        refreshRes.user?.let { freshUser ->
                            prefsStore.saveAccountSnapshot(freshUser)
                            requireLockCheckOnLoad = false
                            sessionUnlocked = !freshUser.passwordLockEnabled
                            activeSession = ActiveSession(userId = freshUser.userId, initialUser = freshUser)
                        }
                    }
                    ApiClient.RefreshResult.TransientError -> {
                        // Offline or server waking up — stay on Home with cached session
                        return@launch
                    }
                }
            }

            try {
                val user = withContext(Dispatchers.IO) {
                    ApiClient.service().getMe().user
                }
                if (user != null) {
                    prefsStore.saveAccountSnapshot(user)
                    requireLockCheckOnLoad = false
                    sessionUnlocked = !user.passwordLockEnabled
                    activeSession = ActiveSession(userId = user.userId, initialUser = user)
                } else if (!fbSignedIn) {
                    handleSignOut()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                // Note: ApiClient's OkHttp Authenticator already tried refreshing on 401 before throwing.
                if (e.code() == 401 || e.code() == 403 || e.code() == 404) {
                    if (!isLoggingOut) {
                        handleSignOut(errorMessage = "Session expired. Please sign in again.")
                    }
                }
                // Any 5xx error leaves the user signed in on Home
            } catch (_: Exception) {
                // Offline / timeout / cold start — keep user signed in on Home
            }
        }
    }

    val isDarkTheme = when (localPrefs.themeMode) {
        "dark" -> true
        "system" -> isSystemInDarkTheme()
        else -> false
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            runCatching {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDarkTheme && !showSplash
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }

    val reduceAnimations = EfficiencyPolicy.shouldReduceAnimations(localPrefs.dataSaver, localPrefs.batterySaver)
    val imageQualityMode = EfficiencyPolicy.imageQuality(localPrefs.dataSaver, localPrefs.batterySaver)
    val autoDownloadEnabled = EfficiencyPolicy.canAutoDownload(localPrefs.dataSaver, localPrefs.batterySaver)

    CompositionLocalProvider(
        LocalImageQualityMode provides imageQualityMode,
        LocalAutoDownloadEnabled provides autoDownloadEnabled
    ) {
        WeAppTheme(
            themeMode = localPrefs.themeMode,
            fontSize = localPrefs.fontSize,
            reduceAnimations = reduceAnimations
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    showSplash || loadedPrefs == null -> {
                        SplashScreen(
                            strings = strings,
                            onSplashFinished = { showSplash = false }
                        )
                    }
                    !localPrefs.onboardingCompleted -> {
                        OnboardingScreen(
                            strings = strings,
                            currentLanguage = localPrefs.language,
                            onToggleLanguage = { lang -> scope.launch { prefsStore.setLanguage(lang) } },
                            onFinishOnboarding = { scope.launch { prefsStore.setOnboardingCompleted(true) } }
                        )
                    }
                    activeSession == null -> {
                        AnimatedContent(
                            targetState = authRoute,
                            transitionSpec = {
                                if (reduceAnimations) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    fadeIn() togetherWith fadeOut()
                                }
                            },
                            label = "auth_screen_route"
                        ) { route ->
                        when (route) {
                            AuthRoute.SIGN_IN -> SignInScreen(
                                strings = strings,
                                currentLanguage = localPrefs.language,
                                initialRememberSession = localPrefs.rememberSession,
                                initialSignInHint = localPrefs.lastSignedInHint,
                                initialErrorMessage = signInErrorMessage,
                                initialInfoMessage = signInInfoMessage,
                                onConsumeInitialError = { signInErrorMessage = null },
                                onConsumeInitialInfo = { signInInfoMessage = null },
                                onToggleLanguage = { lang -> scope.launch { prefsStore.setLanguage(lang) } },
                                onRememberSessionChanged = { rememberMe, hint ->
                                    scope.launch { prefsStore.setRememberSession(rememberMe, hint) }
                                },
                                onLoginSuccess = { token, user, rememberMe, hint ->
                                    val activeRefresh = ApiClient.getRefreshToken()
                                    ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, token, activeRefresh)
                                    scope.launch {
                                        prefsStore.setRememberSession(rememberMe, hint)
                                        prefsStore.saveAuthSession(token, user.userId, activeRefresh)
                                        prefsStore.saveAccountSnapshot(user)
                                    }
                                    signInErrorMessage = null
                                    signInInfoMessage = null
                                    requireLockCheckOnLoad = false
                                    sessionUnlocked = true
                                    activeSession = ActiveSession(userId = user.userId, initialUser = user)
                                },
                                onNavigateToSignUp = { prefillId, prefillPhone, dialCountry ->
                                    signInErrorMessage = null
                                    signInInfoMessage = null
                                    signUpPrefillEmailOrUser = prefillId
                                    signUpPrefillDisplayName = ""
                                    signUpPrefillPhone = prefillPhone
                                    signUpPrefillDialCountry = dialCountry
                                    authRoute = AuthRoute.SIGN_UP
                                }
                            )
                            AuthRoute.SIGN_UP -> SignUpScreen(
                                strings = strings,
                                currentLanguage = localPrefs.language,
                                initialEmailOrUsername = signUpPrefillEmailOrUser,
                                initialDisplayName = signUpPrefillDisplayName,
                                initialPhoneDigits = signUpPrefillPhone,
                                initialDialCountry = signUpPrefillDialCountry,
                                onToggleLanguage = { lang -> scope.launch { prefsStore.setLanguage(lang) } },
                                onRegisterSuccess = { token, user ->
                                    ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, token)
                                    signInErrorMessage = null
                                    if (!user.emailVerified) {
                                        pendingVerifySession = PendingVerifySession(
                                            token = token,
                                            user = user
                                        )
                                        authRoute = AuthRoute.VERIFY_ACCOUNT
                                    } else {
                                        val activeRefresh = ApiClient.getRefreshToken()
                                        scope.launch {
                                            prefsStore.setRememberSession(
                                                true,
                                                user.email.ifBlank { user.phone.ifBlank { user.username } }
                                            )
                                            prefsStore.saveAuthSession(token, user.userId, activeRefresh)
                                            prefsStore.saveAccountSnapshot(user)
                                        }
                                        requireLockCheckOnLoad = false
                                        sessionUnlocked = true
                                        activeSession = ActiveSession(userId = user.userId, initialUser = user)
                                    }
                                },
                                onNavigateToSignIn = {
                                    authRoute = AuthRoute.SIGN_IN
                                }
                            )
                            AuthRoute.VERIFY_ACCOUNT -> {
                                val pending = pendingVerifySession
                                if (pending == null) {
                                    LaunchedEffect(Unit) {
                                        authRoute = AuthRoute.SIGN_UP
                                    }
                                } else {
                                    VerifyAccountScreen(
                                        user = pending.user,
                                        currentLanguage = localPrefs.language,
                                        isCancelingContact = isCancelingPendingVerify,
                                        onVerifiedSuccess = { verifiedUser ->
                                            val activeToken = ApiClient.getAuthToken()
                                                ?.takeIf { it.isNotBlank() }
                                                ?: pending.token
                                            val activeRefresh = ApiClient.getRefreshToken()
                                            ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, activeToken, activeRefresh)
                                            scope.launch {
                                                prefsStore.setRememberSession(
                                                    true,
                                                    verifiedUser.email.ifBlank { verifiedUser.phone }
                                                )
                                                prefsStore.saveAuthSession(activeToken, verifiedUser.userId, activeRefresh)
                                                prefsStore.saveAccountSnapshot(verifiedUser)
                                            }
                                            pendingVerifySession = null
                                            signInErrorMessage = null
                                            signInInfoMessage = null
                                            requireLockCheckOnLoad = false
                                            sessionUnlocked = true
                                            activeSession = ActiveSession(
                                                userId = verifiedUser.userId,
                                                initialUser = verifiedUser
                                            )
                                        },
                                        onVerifyLater = {
                                            val activeToken = ApiClient.getAuthToken()
                                                ?.takeIf { it.isNotBlank() }
                                                ?: pending.token
                                            val currentUser = pending.user
                                            val activeRefresh = ApiClient.getRefreshToken()
                                            ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, activeToken, activeRefresh)
                                            scope.launch {
                                                prefsStore.setRememberSession(
                                                    true,
                                                    currentUser.email.ifBlank { currentUser.phone.ifBlank { currentUser.username } }
                                                )
                                                prefsStore.saveAuthSession(activeToken, currentUser.userId, activeRefresh)
                                                prefsStore.saveAccountSnapshot(currentUser)
                                            }
                                            pendingVerifySession = null
                                            signInErrorMessage = null
                                            signInInfoMessage = null
                                            requireLockCheckOnLoad = false
                                            sessionUnlocked = true
                                            activeSession = ActiveSession(
                                                userId = currentUser.userId,
                                                initialUser = currentUser
                                            )
                                        },
                                        onChangeContact = {
                                            if (isCancelingPendingVerify) return@VerifyAccountScreen
                                            val matchedCountry = GlobalCountries.byCode(pending.user.countryCode)
                                            val dial = matchedCountry.dialCode
                                            val strippedPhone = if (pending.user.phone.startsWith(dial)) {
                                                pending.user.phone.removePrefix(dial)
                                            } else {
                                                pending.user.phone
                                            }
                                            val tokenToDelete = ApiClient.getAuthToken()
                                                ?.takeIf { it.isNotBlank() }
                                                ?: pending.token
                                            scope.launch {
                                                isCancelingPendingVerify = true
                                                try {
                                                    withTimeoutOrNull(6_000L) {
                                                        withContext(Dispatchers.IO) {
                                                            ApiClient.setAuthToken(tokenToDelete)
                                                            runCatching { ApiClient.service().deleteAccount() }
                                                        }
                                                        FirebaseAuthSyncService.deleteCurrentFirebaseUserIfMatching(
                                                            context = context,
                                                            email = pending.user.email
                                                        )
                                                    }
                                                } finally {
                                                    if (ApiClient.getAuthToken() == tokenToDelete) {
                                                        ApiClient.clearTokens()
                                                    }
                                                    signUpPrefillEmailOrUser = pending.user.email
                                                    signUpPrefillDisplayName = pending.user.displayName
                                                    signUpPrefillPhone = strippedPhone
                                                    signUpPrefillDialCountry = matchedCountry
                                                    pendingVerifySession = null
                                                    isCancelingPendingVerify = false
                                                    authRoute = AuthRoute.SIGN_UP
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                    else -> {
                        val session = activeSession!!
                        key(session.userId) {
                            AuthenticatedWeApp(
                                userId = session.userId,
                                initialUser = session.initialUser,
                                sessionUnlocked = sessionUnlocked,
                                requireLockCheckOnLoad = requireLockCheckOnLoad,
                                onRequireLock = { sessionUnlocked = false },
                                onUnlockSession = {
                                    requireLockCheckOnLoad = false
                                    sessionUnlocked = true
                                },
                                localPrefs = localPrefs,
                                prefsStore = prefsStore,
                                isOnWifi = isOnWifi,
                                onSignOut = { handleSignOut() },
                                onPasswordResetSignOut = {
                                    handleSignOut(
                                        infoMessage = "Password reset successful. Sign in with your new password."
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedWeApp(
    userId: String,
    initialUser: PrivateUser?,
    sessionUnlocked: Boolean,
    requireLockCheckOnLoad: Boolean,
    onRequireLock: () -> Unit,
    onUnlockSession: () -> Unit,
    localPrefs: LocalAppPrefs,
    prefsStore: UserPreferencesDataStore,
    isOnWifi: Boolean,
    onSignOut: () -> Unit,
    onPasswordResetSignOut: () -> Unit = onSignOut
) {
    val context = LocalContext.current
    val repositoryScope = rememberCoroutineScope()
    val viewModel: MainViewModel = viewModel(
        key = userId,
        factory = viewModelFactory {
            initializer {
                MainViewModel(
                    WeAppRepository(
                        userId = userId,
                        initialUser = initialUser,
                        onAuthTokenRotated = { newToken ->
                            val activeRefresh = ApiClient.getRefreshToken()
                            repositoryScope.launch {
                                prefsStore.saveAuthSession(newToken, userId, activeRefresh)
                            }
                        },
                        appContext = context.applicationContext
                    ),
                    userId
                )
            }
        }
    )

    val privateUserState by viewModel.privateUserState.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()
    val loadingActions by viewModel.loadingActions.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val strings = remember(localPrefs.language) { stringsFor(localPrefs.language) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    when (val userState = privateUserState) {
        is UiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WePurple)
            }
        }
        is UiState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = userState.message,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    WeAppButton(
                        onClick = { viewModel.refreshAll() },
                        modifier = Modifier.testTag("retry_server_connect_button")
                    ) {
                        Text("Retry Connection")
                    }
                    WeAppOutlinedButton(onClick = onSignOut) {
                        Text(strings.logoutLabel)
                    }
                }
            }
        }
        is UiState.Success -> {
            val profile = userState.data
            if (profile == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Unable to load your profile. Please Sign In again.")
                        WeAppButton(onClick = onSignOut) { Text(strings.logoutLabel) }
                    }
                }
            } else {
                LaunchedEffect(profile) {
                    prefsStore.saveAccountSnapshot(profile)
                }

                var enforcedLockForSession by remember(profile.userId) { mutableStateOf(false) }
                LaunchedEffect(profile.userId, profile.passwordLockEnabled, requireLockCheckOnLoad) {
                    if (requireLockCheckOnLoad && !enforcedLockForSession && profile.passwordLockEnabled) {
                        enforcedLockForSession = true
                        onRequireLock()
                    }
                }

                if (!sessionUnlocked) {
                    PasswordUnlockGate(
                        displayName = profile.displayName,
                        email = profile.email,
                        strings = strings,
                        currentLanguage = localPrefs.language,
                        onVerifyPassword = { pwd -> viewModel.verifyPassword(pwd) },
                        onUnlocked = onUnlockSession,
                        onSignOut = onSignOut,
                        onPasswordResetSignOut = onPasswordResetSignOut
                    )
                } else {
                    LaunchedEffect(profile.userId) {
                        prefsStore.syncAccountAppearancePrefs(profile)
                        viewModel.registerSession(profile.city, profile.countryName)
                        FirebaseAuthSyncService.syncDirectoryProfileIfSignedIn(context, profile)
                    }
                    MainWeAppScaffold(
                        profile = profile,
                        viewModel = viewModel,
                        localPrefs = localPrefs,
                        prefsStore = prefsStore,
                        isOnWifi = isOnWifi,
                        isSubmitting = isSubmitting,
                        loadingActions = loadingActions,
                        snackbarHostState = snackbarHostState,
                        onSignOut = onSignOut
                    )
                }
            }
        }
    }
}

@Composable
private fun MainWeAppScaffold(
    profile: PrivateUser,
    viewModel: MainViewModel,
    localPrefs: LocalAppPrefs,
    prefsStore: UserPreferencesDataStore,
    isOnWifi: Boolean,
    isSubmitting: Boolean,
    loadingActions: Set<String>,
    snackbarHostState: SnackbarHostState,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = remember(localPrefs.language) { stringsFor(localPrefs.language) }
    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var secondaryRoute by remember { mutableStateOf(SecondaryRoute.NONE) }
    var inspectedProfileUserId by remember { mutableStateOf("") }
    var secondaryBackStack by remember { mutableStateOf<List<Pair<SecondaryRoute, String>>>(emptyList()) }
    val tabStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    fun openUserProfile(targetUid: String) {
        val clean = targetUid.trim()
        if (clean.isEmpty()) return
        if (secondaryRoute == SecondaryRoute.FRIEND_PROFILE && inspectedProfileUserId == clean) return
        if (secondaryRoute != SecondaryRoute.NONE) {
            secondaryBackStack = secondaryBackStack + (secondaryRoute to inspectedProfileUserId)
        }
        inspectedProfileUserId = clean
        secondaryRoute = SecondaryRoute.FRIEND_PROFILE
    }

    fun popSecondaryRoute() {
        val prev = secondaryBackStack.lastOrNull()
        if (prev != null) {
            secondaryBackStack = secondaryBackStack.dropLast(1)
            secondaryRoute = prev.first
            inspectedProfileUserId = prev.second
        } else {
            secondaryRoute = SecondaryRoute.NONE
        }
    }

    val appLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(appLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkPendingPaystackPayment()
                viewModel.refreshProfileSilently()
                viewModel.checkNewFeedCounts()
            }
        }
        appLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { appLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(profile.userId) {
        viewModel.checkNewFeedCounts()
    }

    LaunchedEffect(currentTab) {
        val tabKey = when (currentTab) {
            MainTab.HOME -> "home"
            MainTab.VIDEO -> "video"
            else -> "other"
        }
        viewModel.onMainTabSelected(tabKey)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        scope.launch {
            prefsStore.setPermissionsPrompted(true)
            if (results.values.any { granted -> !granted }) {
                snackbarHostState.showSnackbar(
                    "Some permissions were denied. You can enable them later in Settings."
                )
            }
        }
    }

    LaunchedEffect(localPrefs.permissionsPrompted) {
        if (!localPrefs.permissionsPrompted) {
            delay(800)
            val missingPermissions = WeAppPermissions.missingStartupPermissions(context)
            if (missingPermissions.isEmpty()) {
                prefsStore.setPermissionsPrompted(true)
            } else {
                runCatching {
                    permissionLauncher.launch(missingPermissions.toTypedArray())
                }.onFailure {
                    prefsStore.setPermissionsPrompted(true)
                }
            }
        }
    }

    val publicUsersState by viewModel.publicUsersState.collectAsStateWithLifecycle()
    val statusesState by viewModel.statusesState.collectAsStateWithLifecycle()
    val postsState by viewModel.postsState.collectAsStateWithLifecycle()
    val hasMorePosts by viewModel.hasMorePosts.collectAsStateWithLifecycle()
    val isLoadingMorePosts by viewModel.isLoadingMorePosts.collectAsStateWithLifecycle()
    val isRefreshingHome by viewModel.isRefreshingHome.collectAsStateWithLifecycle()
    val newPostsCount by viewModel.newPostsCount.collectAsStateWithLifecycle()
    val pendingNewPostsPillCount by viewModel.pendingNewPostsPillCount.collectAsStateWithLifecycle()
    val savedPostsState by viewModel.savedPostsState.collectAsStateWithLifecycle()
    val feedFilter by viewModel.feedFilter.collectAsStateWithLifecycle()
    val likedPostIds by viewModel.likedPostIds.collectAsStateWithLifecycle()
    val savedPostIds by viewModel.savedPostIds.collectAsStateWithLifecycle()
    val likedCommentIds by viewModel.likedCommentIds.collectAsStateWithLifecycle()
    val hiddenPostIds by viewModel.hiddenPostIds.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val safetyList by viewModel.safetyListState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val activeCommentPostId by viewModel.activeCommentPostId.collectAsStateWithLifecycle()
    val postComments by viewModel.postComments.collectAsStateWithLifecycle()
    val videosState by viewModel.videosState.collectAsStateWithLifecycle()
    val hasMoreVideos by viewModel.hasMoreVideos.collectAsStateWithLifecycle()
    val isLoadingMoreVideos by viewModel.isLoadingMoreVideos.collectAsStateWithLifecycle()
    val isRefreshingVideos by viewModel.isRefreshingVideos.collectAsStateWithLifecycle()
    val newReelsCount by viewModel.newReelsCount.collectAsStateWithLifecycle()
    val pendingNewReelsPillCount by viewModel.pendingNewReelsPillCount.collectAsStateWithLifecycle()
    val savedReelsState by viewModel.savedReelsState.collectAsStateWithLifecycle()
    val likedVideoIds by viewModel.likedVideoIds.collectAsStateWithLifecycle()
    val savedReelIds by viewModel.savedReelIds.collectAsStateWithLifecycle()
    val activeCommentVideoId by viewModel.activeCommentVideoId.collectAsStateWithLifecycle()
    val videoComments by viewModel.videoComments.collectAsStateWithLifecycle()
    val selectedGame by viewModel.selectedGame.collectAsStateWithLifecycle()
    val challengesState by viewModel.challengesState.collectAsStateWithLifecycle()
    val chatsState by viewModel.chatsState.collectAsStateWithLifecycle()
    val totalUnreadChatCount by viewModel.totalUnreadChatCount.collectAsStateWithLifecycle()
    val activeChatId by viewModel.activeChatId.collectAsStateWithLifecycle()
    val activeChatMessages by viewModel.activeChatMessages.collectAsStateWithLifecycle()
    val marketplaceState by viewModel.marketplaceState.collectAsStateWithLifecycle()
    val liveRoomsState by viewModel.liveRoomsState.collectAsStateWithLifecycle()
    val activeLiveRoomId by viewModel.activeLiveRoomId.collectAsStateWithLifecycle()
    val activeLiveMessages by viewModel.activeLiveMessages.collectAsStateWithLifecycle()
    val walletTransactionsState by viewModel.walletTransactionsState.collectAsStateWithLifecycle()
    val withdrawalsState by viewModel.withdrawalsState.collectAsStateWithLifecycle()

    val unreadNotificationsCount = remember(notificationsState) {
        ((notificationsState as? UiState.Success)?.data ?: emptyList()).count { !it.readFlag }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val isImeVisible = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density) > 0

    // Keep activeChatId synced and clear any saved tray notifications for the open chat
    DisposableEffect(activeChatId, currentTab, secondaryRoute) {
        val visibleChatId =
            if (secondaryRoute == SecondaryRoute.NONE && currentTab == MainTab.CHAT) activeChatId else null
        InAppNotificationBus.activeChatId = visibleChatId
        if (!visibleChatId.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                WeAppFirebaseMessagingService.clearChatNotifications(context, visibleChatId)
            }
        }
        onDispose {
            InAppNotificationBus.activeChatId = null
        }
    }

    // Ask notification permission gracefully on sign-in (Android 13+)
    val pushPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        FcmTokenRegistrar.registerIfFirebaseAvailable(context, prefsStore, scope)
    }

    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val action = pendingCallAction
        pendingCallAction = null
        val micGranted = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        val camDenied = grants[Manifest.permission.CAMERA] == false
        if (!micGranted) {
            viewModel.showMessage("Microphone permission is required to make calls")
        } else if (camDenied) {
            viewModel.showMessage("Camera permission denied — continuing without video")
            action?.invoke()
        } else {
            action?.invoke()
        }
    }

    fun launchCallWithPermissions(
        targetUserId: String,
        chatId: String,
        peerName: String,
        peerPhotoUrl: String,
        callType: String
    ) {
        val needed = if (callType.equals("video", ignoreCase = true)) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            WeAppCallManager.startOutgoingCall(
                context = context,
                chatId = chatId,
                peerUserId = targetUserId,
                peerName = peerName,
                peerPhotoUrl = peerPhotoUrl,
                callType = callType
            )
        } else {
            pendingCallAction = {
                WeAppCallManager.startOutgoingCall(
                    context = context,
                    chatId = chatId,
                    peerUserId = targetUserId,
                    peerName = peerName,
                    peerPhotoUrl = peerPhotoUrl,
                    callType = callType
                )
            }
            callPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(profile.userId) {
        if (profile.userId.isNotBlank()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !WeAppPermissions.checkStatuses(context).notificationsGranted
            ) {
                runCatching { pushPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            FcmTokenRegistrar.registerIfFirebaseAvailable(context, prefsStore, scope)
        }
    }

    // Deep-link router for notification taps (works from closed, background, and in-app banner)
    fun navigateToDeepLink(link: PushDeepLink) {
        if (!link.isValid) return
        when (link.type) {
            "chat", "message" -> {
                secondaryRoute = SecondaryRoute.NONE
                currentTab = MainTab.CHAT
                viewModel.openChat(link.resolvedId)
                scope.launch(Dispatchers.IO) {
                    WeAppFirebaseMessagingService.clearChatNotifications(context, link.resolvedId)
                }
            }
            "post", "like_post", "comment_post", "following_post" -> {
                secondaryRoute = SecondaryRoute.NONE
                currentTab = MainTab.HOME
                viewModel.openPostComments(link.resolvedId)
            }
            "reel", "video", "like_reel", "comment_reel", "following_reel" -> {
                secondaryRoute = SecondaryRoute.NONE
                currentTab = MainTab.VIDEO
                viewModel.openVideoComments(link.resolvedId)
            }
            "profile", "follow" -> {
                openUserProfile(link.resolvedId)
            }
        }
    }

    val pendingDeepLink by InAppNotificationBus.pendingDeepLink.collectAsStateWithLifecycle()
    LaunchedEffect(pendingDeepLink, profile.userId) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        if (profile.userId.isBlank()) return@LaunchedEffect
        InAppNotificationBus.consumeDeepLink()
        navigateToDeepLink(link)
    }

    var activeInAppBanner by remember { mutableStateOf<InAppPushBanner?>(null) }
    LaunchedEffect(Unit) {
        InAppNotificationBus.banners.collect { banner ->
            val viewingSameChat = (banner.deepLink.type == "chat" || banner.deepLink.type == "message") &&
                banner.deepLink.resolvedId == InAppNotificationBus.activeChatId
            if (!viewingSameChat) {
                activeInAppBanner = banner
            }
        }
    }
    LaunchedEffect(activeInAppBanner?.id) {
        if (activeInAppBanner != null) {
            delay(4_200L)
            activeInAppBanner = null
        }
    }

    val showBottomBar = secondaryRoute == SecondaryRoute.NONE &&
        currentTab in setOf(
            MainTab.HOME,
            MainTab.VIDEO,
            MainTab.GAME,
            MainTab.CHAT,
            MainTab.PROFILE
        ) &&
        !(currentTab == MainTab.CHAT && activeChatId != null) &&
        !isImeVisible

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = tween(durationMillis = 220)
                ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = tween(durationMillis = 180)
                ) + fadeOut(animationSpec = tween(durationMillis = 140))
            ) {
                WeAppBottomBar(
                    currentTab = currentTab,
                    strings = strings,
                    totalUnreadChatCount = totalUnreadChatCount,
                    newHomePostsCount = newPostsCount,
                    newVideoReelsCount = newReelsCount,
                    onSelectTab = { currentTab = it }
                )
            }
        }
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .consumeWindowInsets(PaddingValues(bottom = bottomInset))
        ) {
            when (secondaryRoute) {
                SecondaryRoute.WALLET -> WalletScreen(
                    currentUser = profile,
                    transactionsState = walletTransactionsState,
                    withdrawalsState = withdrawalsState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onClaimDaily = { viewModel.claimDailyBonus() },
                    onWithdrawCoins = { amountCoins, payoutMethod, destination, idempotencyKey, onDone ->
                        viewModel.withdrawCoins(amountCoins, payoutMethod, destination, idempotencyKey, onDone)
                    },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.FIND_FRIENDS -> {
                    val blockedIds = remember(safetyList) {
                        safetyList.filter { it.listType == "blocked" }
                            .map { it.targetUserId }
                            .toSet()
                    }
                    val blockedIdsState = remember { kotlinx.coroutines.flow.MutableStateFlow(blockedIds) }
                    LaunchedEffect(blockedIds) {
                        blockedIdsState.value = blockedIds
                    }
                    val findFriendViewModel: FindFriendViewModel = viewModel(
                        key = "find_friends_${profile.userId}",
                        factory = viewModelFactory {
                            initializer {
                                FindFriendViewModel(
                                    repository = FindFriendRepository(context),
                                    currentUserProfile = profile,
                                    backendPublicUsersFlow = viewModel.publicUsersState,
                                    followingIdsFlow = viewModel.followingIds,
                                    blockedIdsFlow = blockedIdsState,
                                    onSyncFollowWithBackend = { targetId, targetName ->
                                        viewModel.toggleFollow(targetId, targetName)
                                    }
                                )
                            }
                        }
                    )
                    FindFriendScreen(
                        viewModel = findFriendViewModel,
                        onOpenUserProfile = { uid -> openUserProfile(uid) },
                        onBack = { popSecondaryRoute() }
                    )
                }
                SecondaryRoute.SEARCH -> SearchScreen(
                    currentUser = profile,
                    publicUsersState = publicUsersState,
                    followingIds = followingIds,
                    safetyList = safetyList,
                    strings = strings,
                    loadingActions = loadingActions,
                    onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) },
                    onStartChat = { peerId, peerName ->
                        viewModel.startChatWith(
                            peerId = peerId,
                            peerName = peerName
                        ) {
                            secondaryBackStack = emptyList()
                            secondaryRoute = SecondaryRoute.NONE
                            currentTab = MainTab.CHAT
                        }
                    },
                    onSetSafety = { targetId, targetName, type ->
                        viewModel.setSafetyEntry(targetId, targetName, type)
                    },
                    onRemoveSafety = { targetId, targetName ->
                        viewModel.removeSafetyEntry(targetId, targetName)
                    },
                    onReportUser = { targetId, reason, details ->
                        viewModel.submitReport("user", targetId, reason, details)
                    },
                    onOpenUserProfile = { uid -> openUserProfile(uid) },
                    onBack = { popSecondaryRoute() }
                )
                SecondaryRoute.FRIEND_PROFILE -> FriendProfileScreen(
                    targetUserId = inspectedProfileUserId,
                    currentUserId = profile.userId,
                    onBack = { popSecondaryRoute() },
                    onEditOwnProfile = {
                        secondaryBackStack = secondaryBackStack + (secondaryRoute to inspectedProfileUserId)
                        secondaryRoute = SecondaryRoute.EDIT_PROFILE
                    },
                    onMessageUser = { peerId, peerName ->
                        viewModel.startChatWith(
                            peerId = peerId,
                            peerName = peerName
                        ) {
                            secondaryBackStack = emptyList()
                            secondaryRoute = SecondaryRoute.NONE
                            currentTab = MainTab.CHAT
                        }
                    },
                    onOpenUserProfile = { uid -> openUserProfile(uid) },
                    onLoadProfile = { uid -> viewModel.getFriendProfile(uid) },
                    onLoadFriends = { uid -> viewModel.getUserFriends(uid) },
                    onAddFriend = { uid -> viewModel.addFriendQuick(uid) },
                    onUnfriend = { uid -> viewModel.unfriendQuick(uid) },
                    isFollowing = inspectedProfileUserId in followingIds,
                    onToggleFollow = { uid, name -> viewModel.toggleFollow(uid, name) },
                    onCallUser = { peerId, peerName, peerPhotoUrl ->
                        val existingChatId = (chatsState as? UiState.Success)?.data
                            ?.firstOrNull { t -> !t.isGroup && (t.peerId == peerId || t.creatorId == peerId || peerId in t.participantIds) }
                            ?.id.orEmpty()
                        launchCallWithPermissions(
                            targetUserId = peerId,
                            chatId = existingChatId,
                            peerName = peerName,
                            peerPhotoUrl = peerPhotoUrl,
                            callType = "voice"
                        )
                    }
                )
                SecondaryRoute.NOTIFICATIONS -> NotificationsScreen(
                    notificationsState = notificationsState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onMarkAllRead = { viewModel.markAllNotificationsRead() },
                    onOpenUserProfile = { uid -> openUserProfile(uid) },
                    onBack = { popSecondaryRoute() }
                )
                SecondaryRoute.EDIT_PROFILE -> EditProfileScreen(
                    currentUser = profile,
                    isSubmitting = isSubmitting,
                    loadingActions = loadingActions,
                    strings = strings,
                    onSaveAccount = { displayName, username, email, phone, dob, gender, country, state, city, bio, website, work, education, relationshipStatus, photoUrl, coverPhotoUrl ->
                        viewModel.updateAccountDetails(
                            displayName = displayName,
                            username = username,
                            email = email,
                            phone = phone,
                            dateOfBirth = dob,
                            gender = gender,
                            country = country,
                            state = state,
                            city = city,
                            bio = bio,
                            website = website,
                            work = work,
                            education = education,
                            relationshipStatus = relationshipStatus,
                            photoUrl = photoUrl,
                            coverPhotoUrl = coverPhotoUrl,
                            onDone = { popSecondaryRoute() }
                        )
                    },
                    onEmailVerified = { verifiedEmail, verificationProof ->
                        viewModel.markEmailVerified(verifiedEmail, verificationProof)
                    },
                    onInstantPhotoSelected = { uri, isCover ->
                        viewModel.updateProfileOrCoverPhotoInstant(uri, isCover)
                    },
                    onShowMessage = { viewModel.showMessage(it) },
                    onBack = { popSecondaryRoute() }
                )
                SecondaryRoute.SAVED_POSTS -> SavedPostsScreen(
                    currentUser = profile,
                    savedPostsState = savedPostsState,
                    savedReelsState = savedReelsState,
                    likedPostIds = likedPostIds,
                    savedPostIds = savedPostIds,
                    likedVideoIds = likedVideoIds,
                    savedReelIds = savedReelIds,
                    followingIds = followingIds,
                    safetyList = safetyList,
                    chatsState = chatsState,
                    publicUsersState = publicUsersState,
                    activeCommentPostId = activeCommentPostId,
                    postComments = postComments,
                    likedCommentIds = likedCommentIds,
                    strings = strings,
                    loadingActions = loadingActions,
                    onRefresh = { viewModel.refreshSavedPosts() },
                    onToggleLike = { viewModel.toggleLikePost(it) },
                    onToggleSave = { viewModel.toggleSavePost(it) },
                    onEditPostCaption = { postId, caption, onDone ->
                        viewModel.editPostCaption(postId, caption, onDone)
                    },
                    onDeletePost = { viewModel.deletePost(it) },
                    onOpenComments = { viewModel.openPostComments(it) },
                    onAddComment = { postId, text, replyToId, replyToAuthor ->
                        viewModel.addPostComment(postId, text, replyToId, replyToAuthor)
                    },
                    onToggleLikeComment = { viewModel.toggleLikeComment(it) },
                    onEditComment = { commentId, newText, onDone ->
                        viewModel.editComment(commentId, newText, onDone)
                    },
                    onReactComment = { commentId, emoji ->
                        viewModel.reactToComment(commentId, emoji)
                    },
                    onDeleteComment = { viewModel.deleteComment(it) },
                    onReportComment = { commentId, reason, details ->
                        viewModel.submitReport("comment", commentId, reason, details)
                    },
                    onSharePost = { viewModel.sharePost(it) },
                    onSharePostToChat = { chatId, peerId, peerName, post, onDone ->
                        viewModel.sharePostToChat(chatId, peerId, peerName, post, onDone)
                    },
                    onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) },
                    onHidePost = { viewModel.hidePost(it) },
                    onReportPost = { postId, reason, details ->
                        viewModel.submitReport("post", postId, reason, details)
                    },
                    onBlockUser = { id, name -> viewModel.blockUser(id, name) },
                    onToggleLikeVideo = { viewModel.toggleLikeVideo(it) },
                    onToggleSaveReel = { viewModel.toggleSaveReel(it) },
                    onEditReelCaption = { reelId, caption, onDone ->
                        viewModel.editReelCaption(reelId, caption, onDone)
                    },
                    onDeleteReel = { viewModel.deleteReel(it) },
                    onHideReel = { viewModel.hideReel(it) },
                    onShareVideo = { viewModel.shareVideo(it) },
                    onShareReelToChat = { chatId, peerId, peerName, reel, onDone ->
                        viewModel.shareReelToChat(chatId, peerId, peerName, reel, onDone)
                    },
                    onReportReel = { reelId, reason, details ->
                        viewModel.submitReport("reel", reelId, reason, details)
                    },
                    onShowMessage = { viewModel.showMessage(it) },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.PRIVACY_SETTINGS -> PrivacySettingsScreen(
                    currentUser = profile,
                    strings = strings,
                    loadingActions = loadingActions,
                    onSavePrivacy = { pPosts, pFollow, pMessage, pFriends, pTag, pContact, pBirthday, sEmail, sPhone, sUsername, pReels, pStatus, pLastSeen, pLeaderboard, pProfileInfo ->
                        viewModel.updatePrivacySettings(
                            pPosts, pFollow, pMessage, pFriends, pTag, pContact, pBirthday,
                            sEmail, sPhone, sUsername,
                            pReels, pStatus, pLastSeen, pLeaderboard, pProfileInfo,
                            onDone = { secondaryRoute = SecondaryRoute.SETTINGS }
                        )
                    },
                    onBack = { secondaryRoute = SecondaryRoute.SETTINGS }
                )
                SecondaryRoute.BLOCKED_USERS -> BlockedUsersScreen(
                    currentUser = profile,
                    safetyList = safetyList,
                    publicUsersState = publicUsersState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onSetSafety = { id, name, type -> viewModel.setSafetyEntry(id, name, type) },
                    onRemoveSafety = { id, name -> viewModel.removeSafetyEntry(id, name) },
                    onBack = { secondaryRoute = SecondaryRoute.SETTINGS }
                )
                SecondaryRoute.NOTIFICATION_SETTINGS -> NotificationSettingsScreen(
                    currentUser = profile,
                    strings = strings,
                    loadingActions = loadingActions,
                    onSaveNotificationSettings = { likes, comments, follows, messages, challenges, live, friendRequests, push, sound, vibration, email, followingPosts, groupMessages ->
                        viewModel.updateNotificationSettings(
                            likes, comments, follows, messages, challenges, live,
                            friendRequests, push, sound, vibration, email, followingPosts, groupMessages,
                            onDone = { secondaryRoute = SecondaryRoute.SETTINGS }
                        )
                    },
                    onBack = { secondaryRoute = SecondaryRoute.SETTINGS }
                )
                SecondaryRoute.SECURITY_SETTINGS -> SecuritySettingsScreen(
                    currentUser = profile,
                    sessionsState = sessionsState,
                    strings = strings,
                    isSubmitting = isSubmitting,
                    loadingActions = loadingActions,
                    onSaveSecurity = { twoFactor, loginAlerts, passwordLock ->
                        viewModel.updateSecuritySettings(twoFactor, loginAlerts, passwordLock)
                    },
                    onUpdatePassword = { currentPwd, newPwd, confirmPwd, onDone ->
                        viewModel.updateAccountPassword(
                            currentPassword = currentPwd,
                            newPassword = newPwd,
                            confirmPassword = confirmPwd,
                            onDone = onDone
                        )
                    },
                    onEmailVerified = { verifiedEmail, verificationProof ->
                        viewModel.markEmailVerified(verifiedEmail, verificationProof)
                    },
                    onRevokeOtherSessions = { viewModel.revokeOtherSessions() },
                    onDownloadData = { onReady -> viewModel.exportUserData(onReady) },
                    onDeactivateAccount = {
                        viewModel.deactivateAccount { onSignOut() }
                    },
                    onDeleteAccount = {
                        viewModel.deleteAccountData { onSignOut() }
                    },
                    onBack = { secondaryRoute = SecondaryRoute.SETTINGS }
                )
                SecondaryRoute.SETTINGS -> SettingsHubScreen(
                    currentUser = profile,
                    localPrefs = localPrefs,
                    strings = strings,
                    loadingActions = loadingActions,
                    onOpenAccountSettings = { secondaryRoute = SecondaryRoute.EDIT_PROFILE },
                    onOpenPrivacySettings = { secondaryRoute = SecondaryRoute.PRIVACY_SETTINGS },
                    onOpenBlockedUsers = { secondaryRoute = SecondaryRoute.BLOCKED_USERS },
                    onOpenNotificationSettings = { secondaryRoute = SecondaryRoute.NOTIFICATION_SETTINGS },
                    onOpenSecuritySettings = { secondaryRoute = SecondaryRoute.SECURITY_SETTINGS },
                    onOpenDataBatterySettings = { secondaryRoute = SecondaryRoute.DATA_AND_BATTERY },
                    onUpdateAppearanceAndAds = { themeMode, fontSize, lang, dataSaver, batterySaver, autoPlay, fewerAds ->
                        scope.launch {
                            prefsStore.setThemeMode(themeMode)
                            prefsStore.setFontSize(fontSize)
                            prefsStore.setLanguage(lang)
                            prefsStore.setDataSaver(dataSaver)
                            prefsStore.setBatterySaver(batterySaver)
                            prefsStore.setAutoPlayVideos(autoPlay)
                            prefsStore.setShowFewerAds(fewerAds)
                        }
                        viewModel.syncAppearanceAndAds(
                            themeMode = themeMode,
                            fontSize = fontSize,
                            language = lang,
                            dataSaver = dataSaver,
                            batterySaver = batterySaver,
                            autoPlayVideos = autoPlay,
                            showFewerAds = fewerAds
                        )
                    },
                    onClearCache = {
                        runCatching {
                            WeAppImageLoader.clearCache(context)
                            context.cacheDir.deleteRecursively()
                        }
                        viewModel.showMessage("App cache cleared")
                    },
                    onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                    onLogout = onSignOut,
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.DATA_AND_BATTERY -> DataAndBatterySettingsScreen(
                    localPrefs = localPrefs,
                    isOnWifi = isOnWifi,
                    onToggleDataSaver = { enabled ->
                        val nextAutoPlay = if (enabled) false else localPrefs.autoPlayVideos
                        scope.launch {
                            prefsStore.setDataSaver(enabled)
                        }
                        viewModel.syncAppearanceAndAds(
                            themeMode = localPrefs.themeMode,
                            fontSize = localPrefs.fontSize,
                            language = localPrefs.language,
                            dataSaver = enabled,
                            batterySaver = localPrefs.batterySaver,
                            autoPlayVideos = nextAutoPlay,
                            showFewerAds = localPrefs.showFewerAds
                        )
                    },
                    onToggleBatterySaver = { enabled ->
                        val nextAutoPlay = if (enabled) false else localPrefs.autoPlayVideos
                        scope.launch {
                            prefsStore.setBatterySaver(enabled)
                        }
                        viewModel.syncAppearanceAndAds(
                            themeMode = localPrefs.themeMode,
                            fontSize = localPrefs.fontSize,
                            language = localPrefs.language,
                            dataSaver = localPrefs.dataSaver,
                            batterySaver = enabled,
                            autoPlayVideos = nextAutoPlay,
                            showFewerAds = localPrefs.showFewerAds
                        )
                    },
                    onSwitchToAmoledDark = {
                        scope.launch { prefsStore.setThemeMode("dark") }
                        viewModel.syncAppearanceAndAds(
                            themeMode = "dark",
                            fontSize = localPrefs.fontSize,
                            language = localPrefs.language,
                            dataSaver = localPrefs.dataSaver,
                            batterySaver = localPrefs.batterySaver,
                            autoPlayVideos = localPrefs.autoPlayVideos,
                            showFewerAds = localPrefs.showFewerAds
                        )
                        viewModel.showMessage("AMOLED True Black Dark Mode enabled")
                    },
                    onBack = { secondaryRoute = SecondaryRoute.SETTINGS }
                )
                SecondaryRoute.MARKETPLACE -> MarketplaceScreen(
                    currentUser = profile,
                    listingsState = marketplaceState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onCreateListing = { title, desc, cat, price ->
                        viewModel.createListing(title, desc, cat, price)
                    },
                    onMarkSold = { viewModel.markListingSold(it) },
                    onMessageSeller = { sellerId, sellerName ->
                        viewModel.startChatWith(
                            peerId = sellerId,
                            peerName = sellerName
                        ) {
                            secondaryRoute = SecondaryRoute.NONE
                            currentTab = MainTab.CHAT
                        }
                    },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.LIVE -> LiveScreen(
                    currentUser = profile,
                    roomsState = liveRoomsState,
                    activeRoomId = activeLiveRoomId,
                    liveMessages = activeLiveMessages,
                    strings = strings,
                    loadingActions = loadingActions,
                    onCreateAndJoinRoom = { title, topic ->
                        viewModel.createAndJoinLiveRoom(title, topic)
                    },
                    onJoinRoom = { viewModel.openLiveRoom(it) },
                    onSendLiveMessage = { roomId, text ->
                        viewModel.sendLiveMessage(roomId, text)
                    },
                    onEndRoom = { viewModel.endLiveRoom(it) },
                    onBack = {
                        viewModel.openLiveRoom(null)
                        secondaryRoute = SecondaryRoute.NONE
                    }
                )
                SecondaryRoute.SUBSCRIPTION -> SubscriptionScreen(
                    currentPlanCode = profile.plan,
                    countryCode = profile.countryCode,
                    strings = strings,
                    loadingActions = loadingActions,
                    onSelectFreePlan = { viewModel.upgradePlan(SubscriptionPlan.FREE, "") },
                    onStartPaystackCheckout = { plan ->
                        viewModel.initializePaystackCheckout(plan) { checkoutUrl ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(checkoutUrl)))
                            }.onFailure {
                                viewModel.showMessage("Unable to open Paystack checkout in browser.")
                            }
                        }
                    },
                    onCheckPendingPayment = {
                        viewModel.checkPendingPaystackPayment()
                        viewModel.refreshProfileSilently()
                    },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.NONE -> {
                    BackHandler(
                        enabled = currentTab != MainTab.HOME && activeChatId == null
                    ) {
                        currentTab = MainTab.HOME
                    }
                    tabStateHolder.SaveableStateProvider(currentTab.name) {
                    when (currentTab) {
                        MainTab.HOME -> HomeFeedScreen(
                            currentUser = profile,
                            statusesState = statusesState,
                            postsState = postsState,
                            videosState = videosState,
                            feedFilter = feedFilter,
                            likedPostIds = likedPostIds,
                            savedPostIds = savedPostIds,
                            likedCommentIds = likedCommentIds,
                            hiddenPostIds = hiddenPostIds,
                            followingIds = followingIds,
                            safetyList = safetyList,
                            publicUsersState = publicUsersState,
                            chatsState = chatsState,
                            unreadNotificationsCount = unreadNotificationsCount,
                            showFewerAds = localPrefs.showFewerAds,
                            activeCommentPostId = activeCommentPostId,
                            postComments = postComments,
                            strings = strings,
                            loadingActions = loadingActions,
                            hasMorePosts = hasMorePosts,
                            isLoadingMorePosts = isLoadingMorePosts,
                            isRefreshingHome = isRefreshingHome,
                            pendingNewPostsCount = pendingNewPostsPillCount,
                            onRefreshHome = { viewModel.refreshHome() },
                            onLoadMorePosts = { viewModel.loadMorePosts() },
                            onSelectFeedFilter = { viewModel.selectFeedFilter(it) },
                            onCreateStatus = { mediaType, mediaUrl, text, bgColor, onDone ->
                                viewModel.createStatus(mediaType, mediaUrl, text, bgColor, onDone)
                            },
                            onMarkStatusViewed = { statusId -> viewModel.markStatusViewed(statusId) },
                            onDeleteStatus = { statusId -> viewModel.deleteStatus(statusId) },
                            onReplyToStatus = { authorId, authorName, replyText ->
                                viewModel.replyToStatusAuthor(authorId, authorName, replyText)
                            },
                            onCreatePost = { content, category, mediaUrl, mediaType, privacy ->
                                viewModel.createPost(content, category, mediaUrl, mediaType, privacy)
                            },
                            onRetryOutboxItem = { clientId -> viewModel.retryOutboxItem(clientId) },
                            onDeleteOutboxItem = { clientId -> viewModel.deleteOutboxItem(clientId) },
                            onToggleLike = { viewModel.toggleLikePost(it) },
                            onToggleSavePost = { viewModel.toggleSavePost(it) },
                            onEditPostCaption = { postId, caption, onDone ->
                                viewModel.editPostCaption(postId, caption, onDone)
                            },
                            onDeletePost = { viewModel.deletePost(it) },
                            onOpenComments = { viewModel.openPostComments(it) },
                            onAddComment = { postId, text, replyToId, replyToAuthor ->
                                viewModel.addPostComment(postId, text, replyToId, replyToAuthor)
                            },
                            onToggleLikeComment = { viewModel.toggleLikeComment(it) },
                            onEditComment = { commentId, newText, onDone ->
                                viewModel.editComment(commentId, newText, onDone)
                            },
                            onReactComment = { commentId, emoji ->
                                viewModel.reactToComment(commentId, emoji)
                            },
                            onDeleteComment = { viewModel.deleteComment(it) },
                            onReportComment = { commentId, reason, details ->
                                viewModel.submitReport("comment", commentId, reason, details)
                            },
                            onSharePost = { viewModel.sharePost(it) },
                            onSharePostToChat = { chatId, peerId, peerName, post, onDone ->
                                viewModel.sharePostToChat(chatId, peerId, peerName, post, onDone)
                            },
                            onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) },
                            onStartChatWith = { peerId, peerName ->
                                viewModel.startChatWith(peerId, peerName) {
                                    currentTab = MainTab.CHAT
                                }
                            },
                            onOpenUserProfile = { uid -> openUserProfile(uid) },
                            onHidePost = { viewModel.hidePost(it) },
                            onMuteUser = { id, name -> viewModel.setSafetyEntry(id, name, "muted") },
                            onUnmuteUser = { id, name -> viewModel.removeSafetyEntry(id, name) },
                            onBlockUser = { id, name -> viewModel.blockUser(id, name) },
                            onUnblockUser = { id, name -> viewModel.removeSafetyEntry(id, name) },
                            onReportUser = { targetId, reason, details ->
                                viewModel.submitReport("user", targetId, reason, details)
                            },
                            onReportPost = { postId, reason, details ->
                                viewModel.submitReport("post", postId, reason, details)
                            },
                            onShowMessage = { viewModel.showMessage(it) },
                            onOpenFriends = { secondaryRoute = SecondaryRoute.FIND_FRIENDS },
                            onOpenSearch = { secondaryRoute = SecondaryRoute.SEARCH },
                            onOpenNotifications = { secondaryRoute = SecondaryRoute.NOTIFICATIONS },
                            onOpenLive = { secondaryRoute = SecondaryRoute.LIVE },
                            onOpenMarketplace = { secondaryRoute = SecondaryRoute.MARKETPLACE },
                            onOpenWallet = { secondaryRoute = SecondaryRoute.WALLET },
                            onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                            onOpenSettings = { secondaryRoute = SecondaryRoute.SETTINGS },
                            onOpenReels = { currentTab = MainTab.VIDEO }
                        )
                        MainTab.VIDEO -> VideoFeedScreen(
                            currentUser = profile,
                            videosState = videosState,
                            likedVideoIds = likedVideoIds,
                            savedReelIds = savedReelIds,
                            followingIds = followingIds,
                            safetyList = safetyList,
                            chatsState = chatsState,
                            publicUsersState = publicUsersState,
                            autoPlayVideos = localPrefs.autoPlayVideos,
                            dataSaver = localPrefs.dataSaver,
                            batterySaver = localPrefs.batterySaver,
                            isOnWifi = isOnWifi,
                            isTabVisible = currentTab == MainTab.VIDEO && secondaryRoute == SecondaryRoute.NONE,
                            hasMoreVideos = hasMoreVideos,
                            isLoadingMoreVideos = isLoadingMoreVideos,
                            isRefreshingVideos = isRefreshingVideos,
                            pendingNewReelsCount = pendingNewReelsPillCount,
                            onRefreshVideos = { viewModel.refreshVideos() },
                            onLoadMoreVideos = { viewModel.loadMoreVideos() },
                            activeCommentVideoId = activeCommentVideoId,
                            videoComments = videoComments,
                            likedCommentIds = likedCommentIds,
                            strings = strings,
                            loadingActions = loadingActions,
                            onOpenUserProfile = { uid -> openUserProfile(uid) },
                            onFetchTrendingSounds = { viewModel.getTrendingSounds() },
                            onSearchSounds = { q -> viewModel.searchSounds(q) },
                            onFetchForYouSounds = { viewModel.getForYouSounds() },
                            onFetchSavedSounds = { viewModel.getSavedSounds() },
                            onUseSound = { sound -> viewModel.useSound(sound) },
                            onToggleSaveSound = { sound -> viewModel.toggleSaveSound(sound) },
                            onUploadCustomSound = { title, artist, genre, streamUrl ->
                                viewModel.uploadCustomSound(title, artist, genre, streamUrl)
                            },
                            onCreateVideo = { title, caption, cat, dur, theme, videoUrl, musicId, musicName, filterType, reelMode, srcId, srcUrl, srcAuthor, onDone ->
                                viewModel.createVideoReel(
                                    title = title,
                                    caption = caption,
                                    category = cat,
                                    durationLabel = dur,
                                    accentTheme = theme,
                                    videoUrl = videoUrl,
                                    musicId = musicId,
                                    musicName = musicName,
                                    filterType = filterType,
                                    reelMode = reelMode,
                                    sourceVideoId = srcId,
                                    sourceVideoUrl = srcUrl,
                                    sourceAuthorName = srcAuthor,
                                    onDone = onDone
                                )
                            },
                            onToggleLikeVideo = { viewModel.toggleLikeVideo(it) },
                            onToggleSaveReel = { viewModel.toggleSaveReel(it) },
                            onEditReelCaption = { reelId, caption, onDone ->
                                viewModel.editReelCaption(reelId, caption, onDone)
                            },
                            onDeleteReel = { viewModel.deleteReel(it) },
                            onHideReel = { viewModel.hideReel(it) },
                            onOpenComments = { viewModel.openVideoComments(it) },
                            onAddComment = { videoId, text, replyToId, replyToAuthor ->
                                viewModel.addVideoComment(videoId, text, replyToId, replyToAuthor)
                            },
                            onToggleLikeComment = { viewModel.toggleLikeComment(it) },
                            onEditComment = { commentId, newText, onDone ->
                                viewModel.editComment(commentId, newText, onDone)
                            },
                            onReactComment = { commentId, emoji ->
                                viewModel.reactToComment(commentId, emoji)
                            },
                            onDeleteComment = { viewModel.deleteComment(it) },
                            onReportComment = { commentId, reason, details ->
                                viewModel.submitReport("comment", commentId, reason, details)
                            },
                            onShareVideo = { viewModel.shareVideo(it) },
                            onShareReelToChat = { chatId, peerId, peerName, reel, onDone ->
                                viewModel.shareReelToChat(chatId, peerId, peerName, reel, onDone)
                            },
                            onReportReel = { reelId, reason, details ->
                                viewModel.submitReport("reel", reelId, reason, details)
                            },
                            onBlockUser = { id, name -> viewModel.blockUser(id, name) },
                            onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) },
                            onWatchVideoReward = { videoId, watchSeconds ->
                                viewModel.claimWatchVideoReward(videoId, watchSeconds)
                            },
                            onRecordReelInteraction = { reelId, action, watchSeconds, finished, rewatch, notInterested ->
                                viewModel.recordReelInteraction(reelId, action, watchSeconds, finished, rewatch, notInterested)
                            },
                            onShowMessage = { viewModel.showMessage(it) }
                        )
                        MainTab.GAME -> GameArenaScreen(
                            currentUser = profile,
                            selectedGame = selectedGame,
                            publicUsersState = publicUsersState,
                            challengesState = challengesState,
                            strings = strings,
                            loadingActions = loadingActions,
                            onSelectGame = { viewModel.selectGame(it) },
                            onCreateChallenge = { game, mode, note, stake, opponentId ->
                                viewModel.createGameChallenge(game, mode, note, stake, opponentId)
                            },
                            onAcceptChallenge = { chId ->
                                viewModel.acceptChallenge(chId)
                            },
                            onCompleteChallenge = { viewModel.completeChallenge(it) },
                            onSendTeamInvite = { targetUserId, gameName, onResult ->
                                viewModel.sendTeamInvite(targetUserId, gameName, onResult)
                            },
                            onOpenUserProfile = { uid -> openUserProfile(uid) }
                        )
                        MainTab.CHAT -> ChatScreen(
                            currentUser = profile,
                            chatsState = chatsState,
                            publicUsersState = publicUsersState,
                            safetyList = safetyList,
                            activeChatId = activeChatId,
                            activeMessages = activeChatMessages,
                            strings = strings,
                            loadingActions = loadingActions,
                            onOpenChat = { viewModel.openChat(it) },
                            onStartChatWith = { peerId, peerName ->
                                viewModel.startChatWith(
                                    peerId = peerId,
                                    peerName = peerName
                                ) {}
                            },
                            onCreateGroupChat = { groupName, participantIds ->
                                viewModel.createGroupChat(groupName, participantIds) {}
                            },
                            onSendMessage = { chatId, _, text, messageType, mediaUrl, fileName, mimeType, audioDurationSec, waveform, replyId, replySender, replyText ->
                                viewModel.sendChatMessage(
                                    chatId = chatId,
                                    text = text,
                                    messageType = messageType,
                                    mediaUrl = mediaUrl,
                                    fileName = fileName,
                                    mimeType = mimeType,
                                    audioDurationSec = audioDurationSec,
                                    waveform = waveform,
                                    replyToMessageId = replyId,
                                    replyToSenderName = replySender,
                                    replyToText = replyText
                                )
                            },
                            onEditMessage = { chatId, msgId, newText, onDone ->
                                viewModel.editChatMessage(chatId, msgId, newText, onDone)
                            },
                            onReactMessage = { msgId, emoji ->
                                viewModel.reactToChatMessage(msgId, emoji)
                            },
                            onPinMessage = { chatId, msgId, pinned ->
                                viewModel.pinChatMessage(chatId, msgId, pinned)
                            },
                            onToggleStarMessage = { chatId, msgId, starred ->
                                viewModel.toggleStarChatMessage(chatId, msgId, starred)
                            },
                            onDeleteMessage = { chatId, msgId, everyone ->
                                viewModel.deleteChatMessage(chatId, msgId, everyone)
                            },
                            onRetryMessage = { clientId -> viewModel.retryOutboxItem(clientId) },
                            onDeleteFailedMessage = { clientId -> viewModel.deleteOutboxItem(clientId) },
                            onForwardMessageMulti = { msgId, targetChatIds, targetUserIds, onDone ->
                                viewModel.forwardMessageMulti(msgId, targetChatIds, targetUserIds, onDone)
                            },
                            onReportMessage = { msgId, reason, details ->
                                viewModel.reportChatMessage(msgId, reason, details)
                            },
                            onSetSafety = { id, name, type ->
                                if (type == "blocked") viewModel.blockUser(id, name)
                                else viewModel.setSafetyEntry(id, name, type)
                            },
                            onRemoveSafety = { id, name -> viewModel.removeSafetyEntry(id, name) },
                            onReportUser = { id, reason, details ->
                                viewModel.submitReport("user", id, reason, details)
                            },
                            onOpenUserProfile = { uid -> openUserProfile(uid) },
                            onSendCallSignal = { targetUserId, chatId, callType, action ->
                                WeAppSocketManager.sendCallSignal(targetUserId, chatId, callType, action)
                            },
                            onStartCall = { targetUserId, chatId, peerName, peerPhotoUrl, callType ->
                                launchCallWithPermissions(
                                    targetUserId = targetUserId,
                                    chatId = chatId,
                                    peerName = peerName,
                                    peerPhotoUrl = peerPhotoUrl,
                                    callType = callType
                                )
                            },
                            onToggleMuteChat = { chatId, muted -> viewModel.toggleMuteChat(chatId, muted) },
                            onToggleArchiveChat = { chatId, archived -> viewModel.toggleArchiveChat(chatId, archived) },
                            onClearChatHistory = { chatId -> viewModel.clearChatHistory(chatId) },
                            onMarkChatRead = { chatId -> viewModel.openChat(chatId) },
                            onShowMessage = { viewModel.showMessage(it) },
                            onSetTyping = { chatId, typing -> viewModel.setTyping(chatId, typing) }
                        )
                        MainTab.PROFILE -> ProfileScreen(
                            currentUser = profile,
                            postsState = postsState,
                            savedPostIds = savedPostIds,
                            savedReelIds = savedReelIds,
                            likedPostIds = likedPostIds,
                            likedCommentIds = likedCommentIds,
                            activeCommentPostId = activeCommentPostId,
                            postComments = postComments,
                            safetyList = safetyList,
                            chatsState = chatsState,
                            publicUsersState = publicUsersState,
                            loadingActions = loadingActions,
                            strings = strings,
                            onOpenEditProfile = { secondaryRoute = SecondaryRoute.EDIT_PROFILE },
                            onOpenSavedPosts = {
                                viewModel.refreshSavedPosts()
                                secondaryRoute = SecondaryRoute.SAVED_POSTS
                            },
                            onOpenWallet = { secondaryRoute = SecondaryRoute.WALLET },
                            onOpenMarketplace = { secondaryRoute = SecondaryRoute.MARKETPLACE },
                            onOpenLive = { secondaryRoute = SecondaryRoute.LIVE },
                            onOpenFriends = { secondaryRoute = SecondaryRoute.FIND_FRIENDS },
                            onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                            onOpenSettings = { secondaryRoute = SecondaryRoute.SETTINGS },
                            onToggleLikePost = { viewModel.toggleLikePost(it) },
                            onOpenComments = { viewModel.openPostComments(it) },
                            onAddComment = { postId, text, replyToId, replyToAuthor ->
                                viewModel.addPostComment(postId, text, replyToId, replyToAuthor)
                            },
                            onToggleLikeComment = { viewModel.toggleLikeComment(it) },
                            onEditComment = { commentId, newText, onDone ->
                                viewModel.editComment(commentId, newText, onDone)
                            },
                            onReactComment = { commentId, emoji ->
                                viewModel.reactToComment(commentId, emoji)
                            },
                            onDeleteComment = { viewModel.deleteComment(it) },
                            onReportComment = { commentId, reason, details ->
                                viewModel.submitReport("comment", commentId, reason, details)
                            },
                            onToggleSavePost = { viewModel.toggleSavePost(it) },
                            onEditPostCaption = { postId, caption, onDone ->
                                viewModel.editPostCaption(postId, caption, onDone)
                            },
                            onDeletePost = { viewModel.deletePost(it) },
                            onSharePost = { viewModel.sharePost(it) },
                            onSharePostToChat = { chatId, peerId, peerName, post, onDone ->
                                viewModel.sharePostToChat(chatId, peerId, peerName, post, onDone)
                            },
                            onHidePost = { viewModel.hidePost(it) },
                            onOpenUserProfile = { uid -> openUserProfile(uid) },
                            onShowMessage = { viewModel.showMessage(it) }
                        )
                    }
                    }
                }
            }

            InAppPushBannerOverlay(
                banner = activeInAppBanner,
                onClick = { banner ->
                    activeInAppBanner = null
                    navigateToDeepLink(banner.deepLink)
                },
                onDismiss = { activeInAppBanner = null },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            val callState by WeAppCallManager.state.collectAsStateWithLifecycle()
            val localVideoTrack by WeAppCallManager.localVideoTrack.collectAsStateWithLifecycle()
            val remoteVideoTrack by WeAppCallManager.remoteVideoTrack.collectAsStateWithLifecycle()
            if (callState.phase != CallPhase.IDLE) {
                WeAppCallScreen(
                    state = callState,
                    localVideoTrack = localVideoTrack,
                    remoteVideoTrack = remoteVideoTrack,
                    eglBaseContext = WeAppCallManager.eglBaseContext,
                    onAccept = {
                        val needed = if (callState.isVideoCall) {
                            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                        } else {
                            arrayOf(Manifest.permission.RECORD_AUDIO)
                        }
                        val missing = needed.filter {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (missing.isEmpty()) {
                            WeAppCallManager.acceptIncomingCall(context)
                        } else {
                            pendingCallAction = { WeAppCallManager.acceptIncomingCall(context) }
                            callPermissionLauncher.launch(missing.toTypedArray())
                        }
                    },
                    onReject = { WeAppCallManager.rejectIncomingCall() },
                    onEnd = { WeAppCallManager.endCall() },
                    onToggleMute = { WeAppCallManager.toggleMute() },
                    onToggleSpeaker = { WeAppCallManager.toggleSpeaker() },
                    onToggleCamera = {
                        if (callState.cameraOff &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingCallAction = { WeAppCallManager.toggleCamera() }
                            callPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                        } else {
                            WeAppCallManager.toggleCamera()
                        }
                    },
                    onSwitchCamera = { WeAppCallManager.switchCamera() }
                )
            }
        }
    }
}
