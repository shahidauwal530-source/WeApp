package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.GlobalCountries
import com.example.data.LocalAppPrefs
import com.example.data.PrivateUser
import com.example.data.UserPreferencesDataStore
import com.example.data.WeAppRepository
import com.example.data.remote.ApiClient
import com.example.localization.stringsFor
import com.example.permissions.WeAppPermissions
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.MainTab
import com.example.ui.components.WeAppBottomBar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.screens.*
import com.example.ui.theme.WeAppTheme
import com.example.ui.theme.WePurple
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    PRIVACY_SETTINGS,
    BLOCKED_USERS,
    NOTIFICATION_SETTINGS,
    SECURITY_SETTINGS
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
        runCatching { enableEdgeToEdge() }
        setContent {
            WeAppRoot()
        }
    }
}

@Composable
fun WeAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsStore = remember(context) { UserPreferencesDataStore(context) }
    val loadedPrefs by prefsStore.prefsFlow.collectAsStateWithLifecycle(initialValue = null)
    val localPrefs = loadedPrefs ?: LocalAppPrefs()
    val strings = remember(localPrefs.language) { stringsFor(localPrefs.language) }

    LaunchedEffect(localPrefs.authToken) {
        ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, localPrefs.authToken)
    }

    var showSplash by remember { mutableStateOf(true) }
    var activeSession by remember { mutableStateOf<ActiveSession?>(null) }
    var sessionUnlocked by remember { mutableStateOf(true) }
    var signInErrorMessage by remember { mutableStateOf<String?>(null) }
    var authRoute by remember { mutableStateOf(AuthRoute.SIGN_IN) }
    var pendingVerifySession by remember { mutableStateOf<PendingVerifySession?>(null) }
    var signUpPrefillEmailOrUser by remember { mutableStateOf("") }
    var signUpPrefillDisplayName by remember { mutableStateOf("") }
    var signUpPrefillPhone by remember { mutableStateOf("") }
    var signUpPrefillDialCountry by remember { mutableStateOf(GlobalCountries.detectDeviceCountry()) }
    var autoSignInChecked by remember { mutableStateOf(false) }

    LaunchedEffect(loadedPrefs, showSplash) {
        val prefs = loadedPrefs ?: return@LaunchedEffect
        ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, prefs.authToken)
        if (showSplash || !prefs.onboardingCompleted || activeSession != null || autoSignInChecked) {
            return@LaunchedEffect
        }
        autoSignInChecked = true
        if (!prefs.rememberSession || prefs.authToken.isBlank()) {
            return@LaunchedEffect
        }
        try {
            val user = ApiClient.service().getMe().user
            if (user != null) {
                prefsStore.saveAccountSnapshot(user)
                sessionUnlocked = !user.passwordLockEnabled
                activeSession = ActiveSession(userId = user.userId, initialUser = user)
            } else {
                prefsStore.clearAuthSession()
                ApiClient.setAuthToken(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 403 || e.code() == 404) {
                prefsStore.clearAuthSession()
                ApiClient.setAuthToken(null)
            } else if (prefs.authUserId.isNotBlank()) {
                sessionUnlocked = true
                activeSession = ActiveSession(userId = prefs.authUserId, initialUser = null)
            }
        } catch (_: Exception) {
            if (prefs.authUserId.isNotBlank()) {
                sessionUnlocked = true
                activeSession = ActiveSession(userId = prefs.authUserId, initialUser = null)
            }
        }
    }

    fun handleSignOut(errorMessage: String? = null) {
        activeSession = null
        sessionUnlocked = true
        signInErrorMessage = errorMessage
        authRoute = AuthRoute.SIGN_IN
        pendingVerifySession = null
        signUpPrefillEmailOrUser = ""
        signUpPrefillDisplayName = ""
        signUpPrefillPhone = ""
        ApiClient.setAuthToken(null)
        scope.launch {
            prefsStore.clearAuthSession()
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

    WeAppTheme(
        themeMode = localPrefs.themeMode,
        fontSize = localPrefs.fontSize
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
                        label = "auth_screen_route"
                    ) { route ->
                        when (route) {
                            AuthRoute.SIGN_IN -> SignInScreen(
                                strings = strings,
                                currentLanguage = localPrefs.language,
                                initialRememberSession = localPrefs.rememberSession,
                                initialSignInHint = localPrefs.lastSignedInHint,
                                initialErrorMessage = signInErrorMessage,
                                onConsumeInitialError = { signInErrorMessage = null },
                                onToggleLanguage = { lang -> scope.launch { prefsStore.setLanguage(lang) } },
                                onRememberSessionChanged = { rememberMe, hint ->
                                    scope.launch { prefsStore.setRememberSession(rememberMe, hint) }
                                },
                                onLoginSuccess = { token, user, rememberMe, hint ->
                                    ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, token)
                                    scope.launch {
                                        prefsStore.setRememberSession(rememberMe, hint)
                                        prefsStore.saveAuthSession(token, user.userId)
                                        prefsStore.saveAccountSnapshot(user)
                                    }
                                    signInErrorMessage = null
                                    sessionUnlocked = true
                                    activeSession = ActiveSession(userId = user.userId, initialUser = user)
                                },
                                onNavigateToSignUp = { prefillId, prefillPhone, dialCountry ->
                                    signInErrorMessage = null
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
                                        scope.launch {
                                            prefsStore.setRememberSession(true, user.email)
                                            prefsStore.saveAuthSession(token, user.userId)
                                            prefsStore.saveAccountSnapshot(user)
                                        }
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
                                        onVerifiedSuccess = { verifiedUser ->
                                            ApiClient.configure(BuildConfig.WEAPP_API_BASE_URL, pending.token)
                                            scope.launch {
                                                prefsStore.setRememberSession(true, verifiedUser.email)
                                                prefsStore.saveAuthSession(pending.token, verifiedUser.userId)
                                                prefsStore.saveAccountSnapshot(verifiedUser)
                                            }
                                            pendingVerifySession = null
                                            signInErrorMessage = null
                                            sessionUnlocked = true
                                            activeSession = ActiveSession(
                                                userId = verifiedUser.userId,
                                                initialUser = verifiedUser
                                            )
                                        },
                                        onChangeContact = {
                                            val matchedCountry = GlobalCountries.byCode(pending.user.countryCode)
                                            val dial = matchedCountry.dialCode
                                            val strippedPhone = if (pending.user.phone.startsWith(dial)) {
                                                pending.user.phone.removePrefix(dial)
                                            } else {
                                                pending.user.phone
                                            }
                                            signUpPrefillEmailOrUser = pending.user.email
                                            signUpPrefillDisplayName = pending.user.displayName
                                            signUpPrefillPhone = strippedPhone
                                            signUpPrefillDialCountry = matchedCountry
                                            pendingVerifySession = null
                                            authRoute = AuthRoute.SIGN_UP
                                            scope.launch {
                                                runCatching { ApiClient.service().deleteAccount() }
                                                if (activeSession == null && pendingVerifySession == null) {
                                                    ApiClient.setAuthToken(null)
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
                            onUnlockSession = { sessionUnlocked = true },
                            localPrefs = localPrefs,
                            prefsStore = prefsStore,
                            onSignOut = { handleSignOut() }
                        )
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
    onUnlockSession: () -> Unit,
    localPrefs: LocalAppPrefs,
    prefsStore: UserPreferencesDataStore,
    onSignOut: () -> Unit
) {
    val viewModel: MainViewModel = viewModel(
        key = userId,
        factory = viewModelFactory {
            initializer {
                MainViewModel(WeAppRepository(userId, initialUser), userId)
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

                if (!sessionUnlocked) {
                    PasswordUnlockGate(
                        displayName = profile.displayName,
                        email = profile.email,
                        strings = strings,
                        currentLanguage = localPrefs.language,
                        onVerifyPassword = { pwd -> viewModel.verifyPassword(pwd) },
                        onUnlocked = onUnlockSession,
                        onSignOut = onSignOut
                    )
                } else {
                    LaunchedEffect(profile.userId) {
                        viewModel.registerSession(profile.city, profile.countryName)
                    }
                    MainWeAppScaffold(
                        profile = profile,
                        viewModel = viewModel,
                        localPrefs = localPrefs,
                        prefsStore = prefsStore,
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
            val missingPermissions = WeAppPermissions.missingRuntimePermissions(context)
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
    val storiesState by viewModel.storiesState.collectAsStateWithLifecycle()
    val postsState by viewModel.postsState.collectAsStateWithLifecycle()
    val feedFilter by viewModel.feedFilter.collectAsStateWithLifecycle()
    val likedPostIds by viewModel.likedPostIds.collectAsStateWithLifecycle()
    val hiddenPostIds by viewModel.hiddenPostIds.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val safetyList by viewModel.safetyListState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val activeCommentPostId by viewModel.activeCommentPostId.collectAsStateWithLifecycle()
    val postComments by viewModel.postComments.collectAsStateWithLifecycle()
    val videosState by viewModel.videosState.collectAsStateWithLifecycle()
    val likedVideoIds by viewModel.likedVideoIds.collectAsStateWithLifecycle()
    val activeCommentVideoId by viewModel.activeCommentVideoId.collectAsStateWithLifecycle()
    val videoComments by viewModel.videoComments.collectAsStateWithLifecycle()
    val selectedGame by viewModel.selectedGame.collectAsStateWithLifecycle()
    val challengesState by viewModel.challengesState.collectAsStateWithLifecycle()
    val chatsState by viewModel.chatsState.collectAsStateWithLifecycle()
    val activeChatId by viewModel.activeChatId.collectAsStateWithLifecycle()
    val activeChatMessages by viewModel.activeChatMessages.collectAsStateWithLifecycle()
    val marketplaceState by viewModel.marketplaceState.collectAsStateWithLifecycle()
    val liveRoomsState by viewModel.liveRoomsState.collectAsStateWithLifecycle()
    val activeLiveRoomId by viewModel.activeLiveRoomId.collectAsStateWithLifecycle()
    val activeLiveMessages by viewModel.activeLiveMessages.collectAsStateWithLifecycle()
    val walletTransactionsState by viewModel.walletTransactionsState.collectAsStateWithLifecycle()

    val unreadNotificationsCount = remember(notificationsState) {
        ((notificationsState as? UiState.Success)?.data ?: emptyList()).count { !it.readFlag }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (secondaryRoute == SecondaryRoute.NONE) {
                WeAppBottomBar(
                    currentTab = currentTab,
                    strings = strings,
                    onSelectTab = { currentTab = it }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (secondaryRoute) {
                SecondaryRoute.WALLET -> WalletScreen(
                    currentUser = profile,
                    transactionsState = walletTransactionsState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onClaimDaily = { viewModel.claimDailyBonus() },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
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
                            secondaryRoute = SecondaryRoute.NONE
                            currentTab = MainTab.CHAT
                        }
                    },
                    onSetSafety = { targetId, targetName, type ->
                        viewModel.setSafetyEntry(targetId, targetName, type)
                    },
                    onReportUser = { targetId, reason, details ->
                        viewModel.submitReport("user", targetId, reason, details)
                    },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.NOTIFICATIONS -> NotificationsScreen(
                    notificationsState = notificationsState,
                    strings = strings,
                    loadingActions = loadingActions,
                    onMarkAllRead = { viewModel.markAllNotificationsRead() },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.EDIT_PROFILE -> EditProfileScreen(
                    currentUser = profile,
                    cloudinaryCloudName = localPrefs.cloudinaryCloudName,
                    cloudinaryUploadPreset = localPrefs.cloudinaryUploadPreset,
                    isSubmitting = isSubmitting,
                    loadingActions = loadingActions,
                    strings = strings,
                    onSaveCloudinaryConfig = { cloud, preset ->
                        scope.launch { prefsStore.setCloudinaryConfig(cloud, preset) }
                    },
                    onSaveAccount = { displayName, username, email, phone, dob, gender, country, state, city, bio, website, work, education, relationshipStatus, photoUrl, coverPhotoUrl, emailVerified ->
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
                            emailVerified = emailVerified,
                            onDone = { secondaryRoute = SecondaryRoute.NONE }
                        )
                    },
                    onShowMessage = { viewModel.showMessage(it) },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.PRIVACY_SETTINGS -> PrivacySettingsScreen(
                    currentUser = profile,
                    strings = strings,
                    loadingActions = loadingActions,
                    onSavePrivacy = { pPosts, pFollow, pMessage, pFriends, pTag, pContact, pBirthday, sEmail, sPhone, sUsername ->
                        viewModel.updatePrivacySettings(
                            pPosts, pFollow, pMessage, pFriends, pTag, pContact, pBirthday,
                            sEmail, sPhone, sUsername,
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
                    onSaveNotificationSettings = { likes, comments, follows, messages, challenges, live, friendRequests, push, sound, vibration, email ->
                        viewModel.updateNotificationSettings(
                            likes, comments, follows, messages, challenges, live,
                            friendRequests, push, sound, vibration, email,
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
                    onEmailVerified = { verifiedEmail ->
                        viewModel.markEmailVerified(verifiedEmail)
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
                    onUpdateAppearanceAndAds = { themeMode, fontSize, lang, dataSaver, autoPlay, fewerAds ->
                        scope.launch {
                            prefsStore.setThemeMode(themeMode)
                            prefsStore.setFontSize(fontSize)
                            prefsStore.setLanguage(lang)
                            prefsStore.setDataSaver(dataSaver)
                            prefsStore.setAutoPlayVideos(autoPlay)
                            prefsStore.setShowFewerAds(fewerAds)
                        }
                        viewModel.syncAppearanceAndAds(themeMode, fontSize, lang, dataSaver, autoPlay, fewerAds)
                    },
                    onClearCache = {
                        runCatching { context.cacheDir.deleteRecursively() }
                        viewModel.showMessage("App cache cleared")
                    },
                    onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                    onLogout = onSignOut,
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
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
                    onSelectPlan = { viewModel.upgradePlan(it) },
                    onBack = { secondaryRoute = SecondaryRoute.NONE }
                )
                SecondaryRoute.NONE -> {
                    when (currentTab) {
                        MainTab.HOME -> HomeFeedScreen(
                            currentUser = profile,
                            storiesState = storiesState,
                            postsState = postsState,
                            feedFilter = feedFilter,
                            likedPostIds = likedPostIds,
                            hiddenPostIds = hiddenPostIds,
                            followingIds = followingIds,
                            safetyList = safetyList,
                            unreadNotificationsCount = unreadNotificationsCount,
                            showFewerAds = localPrefs.showFewerAds,
                            activeCommentPostId = activeCommentPostId,
                            postComments = postComments,
                            strings = strings,
                            loadingActions = loadingActions,
                            onSelectFeedFilter = { viewModel.selectFeedFilter(it) },
                            onCreateStory = { caption, style -> viewModel.createStory(caption, style) },
                            onCreatePost = { content, category, mediaUrl, mediaType ->
                                viewModel.createPost(content, category, mediaUrl, mediaType)
                            },
                            onToggleLike = { viewModel.toggleLikePost(it) },
                            onOpenComments = { viewModel.openPostComments(it) },
                            onAddComment = { postId, text ->
                                viewModel.addPostComment(postId, text)
                            },
                            onSharePost = { viewModel.sharePost(it) },
                            onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) },
                            onHidePost = { viewModel.hidePost(it) },
                            onMuteUser = { id, name -> viewModel.setSafetyEntry(id, name, "muted") },
                            onBlockUser = { id, name -> viewModel.setSafetyEntry(id, name, "blocked") },
                            onReportPost = { postId, reason, details ->
                                viewModel.submitReport("post", postId, reason, details)
                            },
                            onOpenSearch = { secondaryRoute = SecondaryRoute.SEARCH },
                            onOpenNotifications = { secondaryRoute = SecondaryRoute.NOTIFICATIONS },
                            onOpenLive = { secondaryRoute = SecondaryRoute.LIVE },
                            onOpenMarketplace = { secondaryRoute = SecondaryRoute.MARKETPLACE },
                            onOpenWallet = { secondaryRoute = SecondaryRoute.WALLET },
                            onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                            onOpenSettings = { secondaryRoute = SecondaryRoute.SETTINGS }
                        )
                        MainTab.VIDEO -> VideoFeedScreen(
                            currentUser = profile,
                            videosState = videosState,
                            likedVideoIds = likedVideoIds,
                            followingIds = followingIds,
                            safetyList = safetyList,
                            autoPlayVideos = localPrefs.autoPlayVideos,
                            activeCommentVideoId = activeCommentVideoId,
                            videoComments = videoComments,
                            strings = strings,
                            loadingActions = loadingActions,
                            cloudinaryCloudName = localPrefs.cloudinaryCloudName,
                            cloudinaryUploadPreset = localPrefs.cloudinaryUploadPreset,
                            onSaveCloudinaryConfig = { cloud, preset ->
                                scope.launch { prefsStore.setCloudinaryConfig(cloud, preset) }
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
                            onOpenComments = { viewModel.openVideoComments(it) },
                            onAddComment = { videoId, text ->
                                viewModel.addVideoComment(videoId, text)
                            },
                            onShareVideo = { viewModel.shareVideo(it) },
                            onToggleFollow = { targetId, targetName -> viewModel.toggleFollow(targetId, targetName) }
                        )
                        MainTab.GAME -> GameArenaScreen(
                            currentUser = profile,
                            selectedGame = selectedGame,
                            publicUsersState = publicUsersState,
                            challengesState = challengesState,
                            strings = strings,
                            loadingActions = loadingActions,
                            onSelectGame = { viewModel.selectGame(it) },
                            onCreateChallenge = { game, mode, note, stake ->
                                viewModel.createGameChallenge(game, mode, note, stake)
                            },
                            onAcceptChallenge = { chId ->
                                viewModel.acceptChallenge(chId)
                            },
                            onCompleteChallenge = { viewModel.completeChallenge(it) }
                        )
                        MainTab.CHAT -> ChatScreen(
                            currentUser = profile,
                            chatsState = chatsState,
                            publicUsersState = publicUsersState,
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
                            onSendMessage = { chatId, _, text ->
                                viewModel.sendChatMessage(
                                    chatId = chatId,
                                    text = text
                                )
                            },
                            onSetTyping = { chatId, typing -> viewModel.setTyping(chatId, typing) }
                        )
                        MainTab.PROFILE -> ProfileScreen(
                            currentUser = profile,
                            postsState = postsState,
                            strings = strings,
                            onOpenEditProfile = { secondaryRoute = SecondaryRoute.EDIT_PROFILE },
                            onOpenWallet = { secondaryRoute = SecondaryRoute.WALLET },
                            onOpenMarketplace = { secondaryRoute = SecondaryRoute.MARKETPLACE },
                            onOpenLive = { secondaryRoute = SecondaryRoute.LIVE },
                            onOpenSubscription = { secondaryRoute = SecondaryRoute.SUBSCRIPTION },
                            onOpenSettings = { secondaryRoute = SecondaryRoute.SETTINGS }
                        )
                    }
                }
            }
        }
    }
}
