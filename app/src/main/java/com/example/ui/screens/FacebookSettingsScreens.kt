package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.localization.AppStrings
import com.example.permissions.WeAppPermissions
import com.example.security.PasswordSecurity
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.EmailVerificationCard
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppFullScreenOverlay
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.theme.*

@Composable
fun SettingsHubScreen(
    currentUser: PrivateUser,
    localPrefs: LocalAppPrefs,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onOpenAccountSettings: () -> Unit,
    onOpenPrivacySettings: () -> Unit,
    onOpenBlockedUsers: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onOpenDataBatterySettings: () -> Unit,
    onUpdateAppearanceAndAds: (
        themeMode: String,
        fontSize: String,
        language: String,
        dataSaver: Boolean,
        batterySaver: Boolean,
        autoPlayVideos: Boolean,
        showFewerAds: Boolean
    ) -> Unit,
    onClearCache: () -> Unit,
    onOpenSubscription: () -> Unit,
    onLogout: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(strings.settingsTitle, onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Facebook-Style Navigation Sections (1 to 6)
            SettingsNavRow(
                icon = Icons.Filled.ManageAccounts,
                title = "1. Account Settings",
                subtitle = "Name, Username, Email, Phone, Photos, Country (${currentUser.countryFlag}), Work, Bio",
                tint = WePurple,
                testTag = "settings_account_nav",
                onClick = onOpenAccountSettings
            )
            SettingsNavRow(
                icon = Icons.Filled.Lock,
                title = "2. ${strings.privacyTitle}",
                subtitle = "Posts (${currentUser.privacyPosts}), Follow, Messages, Searchability",
                tint = WePurple,
                testTag = "settings_privacy_nav",
                onClick = onOpenPrivacySettings
            )
            SettingsNavRow(
                icon = Icons.Filled.Block,
                title = "3. ${strings.blockedUsersTitle}",
                subtitle = "Blocked Users, Muted Users, Restricted List",
                tint = WeRose,
                testTag = "settings_safety_nav",
                onClick = onOpenBlockedUsers
            )
            SettingsNavRow(
                icon = Icons.Filled.NotificationsActive,
                title = "4. Notification Settings",
                subtitle = "Likes, Comments, Follows, Messages, Push, Sound, Vibration, Email",
                tint = WeGold,
                testTag = "settings_notifications_nav",
                onClick = onOpenNotificationSettings
            )
            SettingsNavRow(
                icon = Icons.Filled.Security,
                title = "5. ${strings.securityTitle}",
                subtitle = "2FA, Login Alerts, Active Sessions, Download Data, Deactivate / Delete",
                tint = WeEmerald,
                testTag = "settings_security_nav",
                onClick = onOpenSecuritySettings
            )
            SettingsNavRow(
                icon = Icons.Filled.BatterySaver,
                title = "6. Data & Battery",
                subtitle = buildString {
                    append("Data Saver: ${if (localPrefs.dataSaver) "ON" else "OFF"}")
                    append(" • ")
                    append("Battery Saver: ${if (localPrefs.batterySaver) "ON" else "OFF"}")
                },
                tint = WePurple,
                testTag = "settings_data_battery_nav",
                onClick = onOpenDataBatterySettings
            )

            // 7. APPEARANCE & APP (Facebook style)
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("7. Appearance & App", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("dark" to "Dark (AMOLED)", "light" to "Light", "system" to "System").forEach { (mode, label) ->
                            FilterChip(
                                selected = localPrefs.themeMode == mode,
                                onClick = {
                                    onUpdateAppearanceAndAds(
                                        mode, localPrefs.fontSize, localPrefs.language,
                                        localPrefs.dataSaver, localPrefs.batterySaver,
                                        localPrefs.autoPlayVideos, localPrefs.showFewerAds
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("Font Size", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("small" to "Small", "medium" to "Medium", "large" to "Large").forEach { (sz, label) ->
                            FilterChip(
                                selected = localPrefs.fontSize == sz,
                                onClick = {
                                    onUpdateAppearanceAndAds(
                                        localPrefs.themeMode, sz, localPrefs.language,
                                        localPrefs.dataSaver, localPrefs.batterySaver,
                                        localPrefs.autoPlayVideos, localPrefs.showFewerAds
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("App Language", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(GlobalLanguages.supported) { (code, label) ->
                            FilterChip(
                                selected = localPrefs.language == code,
                                onClick = {
                                    onUpdateAppearanceAndAds(
                                        localPrefs.themeMode, localPrefs.fontSize, code,
                                        localPrefs.dataSaver, localPrefs.batterySaver,
                                        localPrefs.autoPlayVideos, localPrefs.showFewerAds
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    SettingsToggleRow(
                        title = "Auto-Play Videos (Wi-Fi Only)",
                        subtitle = "Auto-play Reels on Wi-Fi unless Data/Battery Saver is ON",
                        checked = localPrefs.autoPlayVideos,
                        onCheckedChange = {
                            onUpdateAppearanceAndAds(
                                localPrefs.themeMode, localPrefs.fontSize, localPrefs.language,
                                localPrefs.dataSaver, localPrefs.batterySaver, it, localPrefs.showFewerAds
                            )
                        }
                    )

                    WeAppOutlinedButton(
                        onClick = onClearCache,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.CleaningServices, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Clear Cache")
                    }
                }
            }

            // 8. ADS & MONETIZATION
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("8. Ads & Monetization", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsToggleRow(
                        title = "Show Fewer Ads",
                        subtitle = if (currentUser.plan == "FREE") "Minimize sponsored promotions in feed" else "Ads automatically hidden for ${currentUser.plan} plan",
                        checked = localPrefs.showFewerAds || currentUser.plan != "FREE",
                        onCheckedChange = {
                            onUpdateAppearanceAndAds(
                                localPrefs.themeMode, localPrefs.fontSize, localPrefs.language,
                                localPrefs.dataSaver, localPrefs.batterySaver,
                                localPrefs.autoPlayVideos, it
                            )
                        }
                    )
                    if (currentUser.plan == "FREE") {
                        WeAppOutlinedButton(onClick = onOpenSubscription, modifier = Modifier.fillMaxWidth()) {
                            Text("Upgrade to PRO / VIP to Hide Ads Automatically")
                        }
                    }
                }
            }

            // 8. APP PERMISSIONS
            val permContext = LocalContext.current
            var permTick by remember { mutableIntStateOf(0) }
            val permStatus = remember(permTick) { WeAppPermissions.checkStatuses(permContext) }
            val permLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                permTick++
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("9. App Permissions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    PermissionStatusRow("Camera (Video & Photo)", permStatus.cameraGranted)
                    PermissionStatusRow("Microphone (Voice & Calls)", permStatus.micGranted)
                    PermissionStatusRow("Notifications (Alerts)", permStatus.notificationsGranted)
                    val missing = WeAppPermissions.missingRuntimePermissions(permContext)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (missing.isNotEmpty()) {
                            WeAppOutlinedButton(
                                onClick = { runCatching { permLauncher.launch(missing.toTypedArray()) } },
                                modifier = Modifier.weight(1f).testTag("settings_request_permissions_btn")
                            ) {
                                Text("Grant Missing")
                            }
                        }
                        WeAppOutlinedButton(
                            onClick = { WeAppPermissions.openAppSettings(permContext) },
                            modifier = Modifier.weight(1f).testTag("settings_open_system_permissions_btn")
                        ) {
                            Text("System Settings")
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            WeAppButton(
                onClick = onLogout,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("settings_logout_button"),
                colors = ButtonDefaults.buttonColors(containerColor = WeRose),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.Logout, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(strings.logoutLabel, color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun PrivacySettingsScreen(
    currentUser: PrivateUser,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSavePrivacy: (
        privacyPosts: String,
        privacyFollow: String,
        privacyMessage: String,
        privacyFriends: String,
        privacyTag: String,
        privacyContact: String,
        privacyBirthday: String,
        searchableByEmail: Boolean,
        searchableByPhone: Boolean,
        searchableByUsername: Boolean,
        privacyReels: String,
        privacyStatus: String,
        privacyLastSeen: String,
        privacyLeaderboard: String,
        privacyProfileInfo: String
    ) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var pPosts by remember(currentUser.userId, currentUser.privacyPosts) { mutableStateOf(currentUser.privacyPosts) }
    var pReels by remember(currentUser.userId, currentUser.privacyReels) { mutableStateOf(currentUser.privacyReels) }
    var pStatus by remember(currentUser.userId, currentUser.privacyStatus) { mutableStateOf(currentUser.privacyStatus) }
    var pFollow by remember(currentUser.userId, currentUser.privacyFollow) { mutableStateOf(currentUser.privacyFollow) }
    var pMessage by remember(currentUser.userId, currentUser.privacyMessage) { mutableStateOf(currentUser.privacyMessage) }
    var pFriends by remember(currentUser.userId, currentUser.privacyFriends) { mutableStateOf(currentUser.privacyFriends) }
    var pLastSeen by remember(currentUser.userId, currentUser.privacyLastSeen) { mutableStateOf(currentUser.privacyLastSeen) }
    var pLeaderboard by remember(currentUser.userId, currentUser.privacyLeaderboard) { mutableStateOf(currentUser.privacyLeaderboard) }
    var pProfileInfo by remember(currentUser.userId, currentUser.privacyProfileInfo) { mutableStateOf(currentUser.privacyProfileInfo) }
    var pTag by remember(currentUser.userId, currentUser.privacyTag) { mutableStateOf(currentUser.privacyTag) }
    var pContact by remember(currentUser.userId, currentUser.privacyContact) { mutableStateOf(currentUser.privacyContact) }
    var pBirthday by remember(currentUser.userId, currentUser.privacyBirthday) { mutableStateOf(currentUser.privacyBirthday) }
    var sEmail by remember(currentUser.userId, currentUser.searchableByEmail) { mutableStateOf(currentUser.searchableByEmail) }
    var sPhone by remember(currentUser.userId, currentUser.searchableByPhone) { mutableStateOf(currentUser.searchableByPhone) }
    var sUsername by remember(currentUser.userId, currentUser.searchableByUsername) { mutableStateOf(currentUser.searchableByUsername) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(strings.privacyTitle, onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PrivacyChoiceCard("Who can see my posts?", listOf("Everyone", "Friends", "Friends of Friends", "Only Me"), pPosts) { pPosts = it }
            PrivacyChoiceCard("Who can see my reels?", listOf("Everyone", "Friends", "Friends of Friends", "Only Me"), pReels) { pReels = it }
            PrivacyChoiceCard("Who can see my status?", listOf("Everyone", "Friends", "Friends of Friends", "Only Me"), pStatus) { pStatus = it }
            PrivacyChoiceCard("Who can send friend request / follow me?", listOf("Everyone", "Friends of Friends"), pFollow) { pFollow = it }
            PrivacyChoiceCard("Who can message me?", listOf("Everyone", "Friends", "No One"), pMessage) { pMessage = it }
            PrivacyChoiceCard("Who can see my friends list?", listOf("Everyone", "Friends", "Only Me"), pFriends) { pFriends = it }
            PrivacyChoiceCard("Who can see last seen / online?", listOf("Everyone", "Friends", "Nobody"), pLastSeen) { pLastSeen = it }
            PrivacyChoiceCard("Who can see me on leaderboard / challenge me?", listOf("Everyone", "Friends", "Nobody"), pLeaderboard) { pLeaderboard = it }
            PrivacyChoiceCard("Who can see profile bio / city?", listOf("Everyone", "Friends"), pProfileInfo) { pProfileInfo = it }
            PrivacyChoiceCard("Who can tag me in posts?", listOf("Everyone", "Friends", "No One"), pTag) { pTag = it }
            PrivacyChoiceCard("Who can see my phone number / email?", listOf("Only Me", "Friends"), pContact) { pContact = it }
            PrivacyChoiceCard("Who can see my birthday?", listOf("Everyone", "Friends", "Only Me"), pBirthday) { pBirthday = it }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Profile Search", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsToggleRow("Allow people to find me by Email", "", sEmail) { sEmail = it }
                    SettingsToggleRow("Allow people to find me by Phone", "", sPhone) { sPhone = it }
                    SettingsToggleRow("Allow people to find me by Username", "", sUsername) { sUsername = it }
                }
            }

            val savingPrivacy = MainViewModel.ACTION_SAVE_PRIVACY in loadingActions
            WeAppGradientButton(
                text = strings.saveChanges,
                isLoading = savingPrivacy,
                autoTapLoading = false,
                modifier = Modifier.fillMaxWidth(),
                testTag = "save_privacy_button",
                onClick = {
                    onSavePrivacy(
                        pPosts, pFollow, pMessage, pFriends, pTag, pContact, pBirthday,
                        sEmail, sPhone, sUsername,
                        pReels, pStatus, pLastSeen, pLeaderboard, pProfileInfo
                    )
                }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun BlockedUsersScreen(
    currentUser: PrivateUser,
    safetyList: List<SafetyListEntry>,
    publicUsersState: UiState<List<PublicUser>>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSetSafety: (targetUserId: String, targetName: String, listType: String) -> Unit,
    onRemoveSafety: (targetUserId: String, targetName: String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var activeTab by remember { mutableStateOf("blocked") }
    var showAddDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(
            title = strings.blockedUsersTitle,
            onBack = onBack,
            actions = {
                WeAppTextButton(onClick = { showAddDialog = true }) {
                    Text("+ Add", color = MaterialTheme.colorScheme.primary)
                }
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("blocked" to "Blocked", "muted" to "Muted", "restricted" to "Restricted").forEach { (key, label) ->
                FilterChip(
                    selected = activeTab == key,
                    onClick = { activeTab = key },
                    label = { Text(label) }
                )
            }
        }

        val entries = safetyList.filter { it.listType == activeTab }
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                WeAppEmptyState(
                    icon = Icons.Outlined.Security,
                    title = "No $activeTab users",
                    subtitle = "Users you add to your $activeTab list appear here. You can remove them anytime.",
                    actionLabel = "Add User",
                    onAction = { showAddDialog = true }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(entries, key = { it.targetUserId }) { entry ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                WeAppAvatar(name = entry.targetName, size = 40.dp)
                                Column {
                                    Text(entry.targetName, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.listType.uppercase(), style = MaterialTheme.typography.labelSmall, color = WeRose)
                                }
                            }
                            WeAppOutlinedButton(
                                onClick = { onRemoveSafety(entry.targetUserId, entry.targetName) },
                                isLoading = "safety_${entry.targetUserId}" in loadingActions
                            ) {
                                Text(if (activeTab == "blocked") "Unblock" else if (activeTab == "muted") "Unmute" else "Unrestrict")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var query by remember { mutableStateOf("") }
        val users = remember(publicUsersState, currentUser.userId, query) {
            val q = query.trim().lowercase()
            ((publicUsersState as? UiState.Success)?.data ?: emptyList())
                .filter { it.userId != currentUser.userId }
                .filter {
                    q.isEmpty() ||
                        it.displayName.lowercase().contains(q) ||
                        it.username.lowercase().contains(q) ||
                        it.city.lowercase().contains(q)
                }
        }
        WeAppFullScreenOverlay(
            title = "Add to $activeTab list",
            subtitle = "Select a person on WeApp",
            onDismiss = { showAddDialog = false },
            backTestTag = "safety_add_back_button"
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search name or username...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
            if (users.isEmpty()) {
                WeAppEmptyState(
                    icon = Icons.Outlined.People,
                    title = "No users found",
                    subtitle = "No matching WeApp users available."
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(users, key = { it.userId }) { u ->
                        val label = u.displayName.ifBlank { u.username }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable {
                                    onSetSafety(u.userId, label, activeTab)
                                    showAddDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            WeAppAvatar(name = label, size = 44.dp, photoUrl = u.photoUrl)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "@${u.username} • ${u.countryFlag} ${u.city}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationSettingsScreen(
    currentUser: PrivateUser,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSaveNotificationSettings: (
        likes: Boolean, comments: Boolean, follows: Boolean, messages: Boolean,
        challenges: Boolean, live: Boolean, friendRequests: Boolean,
        push: Boolean, sound: Boolean, vibration: Boolean, email: Boolean,
        followingPosts: Boolean, groupMessages: Boolean
    ) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var systemNotifsEnabled by remember {
        mutableStateOf(
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                WeAppPermissions.checkStatuses(context).notificationsGranted
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        systemNotifsEnabled = granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    DisposableEffect(Unit) {
        systemNotifsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            WeAppPermissions.checkStatuses(context).notificationsGranted
        onDispose {}
    }

    var likes by remember(currentUser.userId) { mutableStateOf(currentUser.notifLikes) }
    var comments by remember(currentUser.userId) { mutableStateOf(currentUser.notifComments) }
    var follows by remember(currentUser.userId) { mutableStateOf(currentUser.notifFollows) }
    var messages by remember(currentUser.userId) { mutableStateOf(currentUser.notifMessages) }
    var groupMessages by remember(currentUser.userId) { mutableStateOf(currentUser.notifGroupMessages) }
    var challenges by remember(currentUser.userId) { mutableStateOf(currentUser.notifChallenges) }
    var live by remember(currentUser.userId) { mutableStateOf(currentUser.notifLive) }
    var friendRequests by remember(currentUser.userId) { mutableStateOf(currentUser.notifFriendRequests) }
    var followingPosts by remember(currentUser.userId) { mutableStateOf(currentUser.notifFollowingPosts) }
    var push by remember(currentUser.userId) { mutableStateOf(currentUser.notifPush) }
    var sound by remember(currentUser.userId) { mutableStateOf(currentUser.notifSound) }
    var vibration by remember(currentUser.userId) { mutableStateOf(currentUser.notifVibration) }
    var email by remember(currentUser.userId) { mutableStateOf(currentUser.notifEmail) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar("Notification Settings", onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!systemNotifsEnabled) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notifications_disabled_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsOff,
                            contentDescription = "Notifications disabled",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Notifications are turned off",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Enable push notifications to get messages, likes, and follows instantly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        WeAppTextButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !WeAppPermissions.checkStatuses(context).notificationsGranted
                                ) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    runCatching {
                                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("enable_notifications_banner_button")
                        ) {
                            Text("Enable", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Activity Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsToggleRow("Messages", "", messages) { messages = it }
                    SettingsToggleRow("Group Messages", "", groupMessages) { groupMessages = it }
                    SettingsToggleRow("Likes", "", likes) { likes = it }
                    SettingsToggleRow("Comments", "", comments) { comments = it }
                    SettingsToggleRow("Follows", "", follows) { follows = it }
                    SettingsToggleRow("New posts from people I follow", "", followingPosts) { followingPosts = it }
                    SettingsToggleRow("Game Challenges", "", challenges) { challenges = it }
                    SettingsToggleRow("Live Streams", "", live) { live = it }
                    SettingsToggleRow("Friend Requests", "", friendRequests) { friendRequests = it }
                }
            }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Delivery Channels", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsToggleRow("Push Notifications", "", push) { push = it }
                    SettingsToggleRow("Sound", "", sound) { sound = it }
                    SettingsToggleRow("Vibration", "", vibration) { vibration = it }
                    SettingsToggleRow("Email Notifications", "", email) { email = it }
                }
            }

            val savingNotifs = MainViewModel.ACTION_SAVE_NOTIFICATIONS in loadingActions
            WeAppGradientButton(
                text = strings.saveChanges,
                isLoading = savingNotifs,
                autoTapLoading = false,
                modifier = Modifier.fillMaxWidth(),
                testTag = "save_notif_settings_button",
                onClick = {
                    onSaveNotificationSettings(
                        likes, comments, follows, messages, challenges, live,
                        friendRequests, push, sound, vibration, email, followingPosts, groupMessages
                    )
                }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun SecuritySettingsScreen(
    currentUser: PrivateUser,
    sessionsState: UiState<List<LoginSession>>,
    strings: AppStrings,
    isSubmitting: Boolean = false,
    loadingActions: Set<String> = emptySet(),
    onSaveSecurity: (twoFactor: Boolean, loginAlerts: Boolean, passwordLock: Boolean) -> Unit,
    onUpdatePassword: (currentPassword: String, newPassword: String, confirmPassword: String, onDone: () -> Unit) -> Unit = { _, _, _, onDone -> onDone() },
    onEmailVerified: (email: String, verificationProof: String) -> Unit = { _, _ -> },
    onRevokeOtherSessions: () -> Unit,
    onDownloadData: (onReady: (String) -> Unit) -> Unit,
    onDeactivateAccount: () -> Unit,
    onDeleteAccount: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var twoFactor by remember(currentUser.userId) { mutableStateOf(currentUser.twoFactorEnabled) }
    var loginAlerts by remember(currentUser.userId) { mutableStateOf(currentUser.loginAlertsEnabled) }
    var passwordLock by remember(currentUser.userId) { mutableStateOf(currentUser.passwordLockEnabled) }
    val hasExistingPassword = currentUser.hasPassword ||
        (currentUser.passwordHash.isNotBlank() && currentUser.passwordSalt.isNotBlank())

    var currentPasswordInput by remember { mutableStateOf("") }
    var newPasswordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var showCurrentPwd by remember { mutableStateOf(false) }
    var showNewPwd by remember { mutableStateOf(false) }
    var showConfirmPwd by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    var showDeactivateDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(strings.securityTitle, onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (currentUser.email.isNotBlank()) {
                EmailVerificationCard(
                    email = currentUser.email,
                    isVerified = currentUser.emailVerified,
                    strings = strings,
                    currentLanguage = currentUser.language,
                    darkSurface = false,
                    onVerified = { verifiedEmail, proof -> onEmailVerified(verifiedEmail, proof) },
                    modifier = Modifier.testTag("security_email_verification_card")
                )
            }

            // Update / Set Password Card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.testTag("update_password_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            strings.updatePasswordTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = (if (hasExistingPassword) WeEmerald else WeGold).copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (hasExistingPassword) "Protected" else "Not Set",
                                color = if (hasExistingPassword) WeEmerald else WeGold,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        strings.updatePasswordSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (hasExistingPassword) {
                        OutlinedTextField(
                            value = currentPasswordInput,
                            onValueChange = { currentPasswordInput = it.take(128); passwordError = null },
                            label = { Text(strings.currentPasswordLabel) },
                            leadingIcon = { Icon(Icons.Filled.LockOpen, contentDescription = null) },
                            trailingIcon = {
                                WeAppIconButton(onClick = { showCurrentPwd = !showCurrentPwd }) {
                                    Icon(
                                        if (showCurrentPwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showCurrentPwd) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showCurrentPwd) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("current_password_input")
                        )
                    }

                    val newStrength = remember(newPasswordInput) { PasswordSecurity.evaluateStrength(newPasswordInput) }
                    OutlinedTextField(
                        value = newPasswordInput,
                        onValueChange = { newPasswordInput = it.take(128); passwordError = null },
                        label = { Text(strings.newPasswordLabel) },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        trailingIcon = {
                            WeAppIconButton(onClick = { showNewPwd = !showNewPwd }) {
                                Icon(
                                    if (showNewPwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showNewPwd) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (showNewPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Next
                        ),
                        supportingText = {
                            if (newPasswordInput.isNotEmpty()) {
                                val barColor = when (newStrength.score) {
                                    0, 1 -> WeRose
                                    2 -> WeGold
                                    3 -> WePurple
                                    else -> WeEmerald
                                }
                                Text("Strength: ${newStrength.label} • 8+ chars, 1 capital letter & 1 number", color = barColor)
                            } else {
                                Text("Minimum 8 characters, 1 capital letter & 1 number")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_password_input")
                    )

                    val updatingPassword = isSubmitting || (MainViewModel.ACTION_UPDATE_PASSWORD in loadingActions)
                    fun submitPasswordUpdate() {
                        if (updatingPassword) return
                        if (hasExistingPassword && currentPasswordInput.isEmpty()) {
                            passwordError = "Enter your current password first."
                            return
                        }
                        val err = PasswordSecurity.validateNewPassword(newPasswordInput, confirmPasswordInput)
                        if (err != null) {
                            passwordError = err
                            return
                        }
                        onUpdatePassword(
                            currentPasswordInput,
                            newPasswordInput,
                            confirmPasswordInput
                        ) {
                            currentPasswordInput = ""
                            newPasswordInput = ""
                            confirmPasswordInput = ""
                            passwordError = null
                        }
                    }

                    val confirmMatches = confirmPasswordInput.isNotEmpty() && newPasswordInput == confirmPasswordInput
                    val confirmMismatch = confirmPasswordInput.isNotEmpty() && newPasswordInput != confirmPasswordInput
                    OutlinedTextField(
                        value = confirmPasswordInput,
                        onValueChange = { confirmPasswordInput = it.take(128); passwordError = null },
                        label = { Text(strings.confirmPasswordLabel) },
                        leadingIcon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null) },
                        trailingIcon = {
                            WeAppIconButton(onClick = { showConfirmPwd = !showConfirmPwd }) {
                                Icon(
                                    if (showConfirmPwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showConfirmPwd) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (showConfirmPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onDone = { submitPasswordUpdate() }
                        ),
                        isError = confirmMismatch,
                        supportingText = {
                            when {
                                confirmMatches -> Text("✓ Passwords match", color = WeEmerald)
                                confirmMismatch -> Text("Passwords do not match", color = WeRose)
                                else -> Text("Re-enter new password")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_new_password_input")
                    )

                    if (passwordError != null) {
                        Text(
                            text = passwordError ?: "",
                            color = WeRose,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    WeAppGradientButton(
                        text = strings.updatePasswordBtn,
                        enabled = !updatingPassword,
                        isLoading = updatingPassword,
                        autoTapLoading = false,
                        testTag = "update_password_button",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = ::submitPasswordUpdate
                    )
                }
            }

            // Password & Account Protection Controls
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Account Authentication & Protection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Your WeApp account (${currentUser.email}) is protected with encrypted password & session security.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    SettingsToggleRow(
                        strings.requirePasswordLoginLabel,
                        "Ask for your WeApp password when unlocking your account on sign-in",
                        passwordLock
                    ) {
                        if (it && !hasExistingPassword) {
                            passwordError = "Set an account password above first before enabling Password Lock."
                            return@SettingsToggleRow
                        }
                        passwordLock = it
                        onSaveSecurity(twoFactor, loginAlerts, passwordLock)
                    }
                    SettingsToggleRow("Two-Factor Authentication (2FA)", "Require extra verification on unrecognized devices", twoFactor) {
                        twoFactor = it
                        onSaveSecurity(twoFactor, loginAlerts, passwordLock)
                    }
                    SettingsToggleRow("Login Alerts", "Notify me immediately when a new session signs in", loginAlerts) {
                        loginAlerts = it
                        onSaveSecurity(twoFactor, loginAlerts, passwordLock)
                    }
                }
            }

            // Active Sessions
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Active Sessions (Where You're Logged In)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val sessions = (sessionsState as? UiState.Success)?.data ?: emptyList()
                    if (sessions.isEmpty()) {
                        Text("This device (${currentUser.city}, ${currentUser.countryName})", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        sessions.forEach { session ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Filled.Smartphone, null, tint = WeEmerald)
                                    Column {
                                        Text(session.deviceName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${session.city}, ${session.countryName} • ${GlobalFormatters.formatRelativeTime(session.updatedAt)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text("Active", style = MaterialTheme.typography.labelSmall, color = WeEmerald, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    WeAppOutlinedButton(
                        onClick = onRevokeOtherSessions,
                        isLoading = MainViewModel.ACTION_REVOKE_SESSIONS in loadingActions,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Log Out Other Devices")
                    }
                }
            }

            // Download My Data
            WeAppOutlinedButton(
                onClick = {
                    onDownloadData { jsonPayload ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "WeApp_My_Data.json")
                            putExtra(Intent.EXTRA_TEXT, jsonPayload)
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, "Download My WeApp Data")) }
                    }
                },
                isLoading = MainViewModel.ACTION_EXPORT_DATA in loadingActions,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Download, null)
                Spacer(Modifier.width(8.dp))
                Text("Download My Data (JSON Export)")
            }

            // Deactivate / Delete Account
            WeAppOutlinedButton(
                onClick = { showDeactivateDialog = true },
                isLoading = MainViewModel.ACTION_DEACTIVATE_ACCOUNT in loadingActions,
                spinnerColor = WeGold,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, WeGold)
            ) {
                Text("Deactivate Account (Temporary)", color = WeGold)
            }

            WeAppButton(
                onClick = { showDeleteDialog = true },
                isLoading = MainViewModel.ACTION_DELETE_ACCOUNT in loadingActions,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WeRose),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Delete Account Permanently", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDeactivateDialog) {
        AlertDialog(
            onDismissRequest = { showDeactivateDialog = false },
            title = { Text("Deactivate Account?") },
            text = { Text("Your profile will be hidden temporarily until you sign back in and save account details.") },
            confirmButton = {
                WeAppButton(
                    onClick = {
                        showDeactivateDialog = false
                        onDeactivateAccount()
                    },
                    isLoading = MainViewModel.ACTION_DEACTIVATE_ACCOUNT in loadingActions,
                    spinnerColor = Color.Black,
                    colors = ButtonDefaults.buttonColors(containerColor = WeGold, contentColor = Color.Black)
                ) { Text("Deactivate") }
            },
            dismissButton = { WeAppTextButton(onClick = { showDeactivateDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteDialog) {
        var confirmText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Account Permanently?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Type DELETE below to permanently remove your WeApp account and sign out.")
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { confirmText = it },
                        placeholder = { Text("DELETE") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                WeAppButton(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteAccount()
                    },
                    enabled = confirmText.trim() == "DELETE",
                    isLoading = MainViewModel.ACTION_DELETE_ACCOUNT in loadingActions,
                    colors = ButtonDefaults.buttonColors(containerColor = WeRose)
                ) { Text("Delete Forever", color = Color.White) }
            },
            dismissButton = { WeAppTextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val (isLoading, handleClick) = rememberButtonTapLoader(
        isLoading = false,
        autoTapLoading = true,
        onClick = onClick
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(enabled = !isLoading, onClick = handleClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = tint,
                    strokeWidth = 2.4.dp
                )
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrivacyChoiceCard(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                options.forEach { opt ->
                    FilterChip(
                        selected = selected == opt,
                        onClick = { onSelect(opt) },
                        label = { Text(opt, maxLines = 1, softWrap = false) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Surface(
            color = (if (granted) WeEmerald else WeGold).copy(alpha = 0.16f),
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = if (granted) "Allowed" else "Not Granted",
                color = if (granted) WeEmerald else WeGold,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
