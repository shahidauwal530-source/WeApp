package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.normalizeApiBaseUrl
import com.example.data.remote.ApiClient
import com.example.localization.AppStrings
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class MainTab {
    HOME, VIDEO, GAME, CHAT, PROFILE
}

@Composable
internal fun rememberButtonTapLoader(
    isLoading: Boolean,
    autoTapLoading: Boolean,
    onClick: () -> Unit
): Pair<Boolean, () -> Unit> {
    val scope = rememberCoroutineScope()
    var tapLoading by remember { mutableStateOf(false) }
    val latestOnClick by rememberUpdatedState(onClick)
    val effectiveLoading = isLoading || tapLoading

    val trigger: () -> Unit = {
        if (!effectiveLoading) {
            if (autoTapLoading) {
                scope.launch {
                    tapLoading = true
                    try {
                        delay(150L)
                    } finally {
                        tapLoading = false
                    }
                    latestOnClick()
                }
            } else {
                latestOnClick()
            }
        }
    }
    return effectiveLoading to trigger
}

@Composable
fun WeAppGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    autoTapLoading: Boolean = true,
    icon: ImageVector? = null,
    testTag: String = ""
) {
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(
        isLoading = isLoading,
        autoTapLoading = autoTapLoading,
        onClick = onClick
    )
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !effectiveLoading) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "gradient_btn_scale"
    )
    val active = enabled && !effectiveLoading
    val brush = if (enabled) WeBrandGradient else Brush.linearGradient(
        listOf(Color.Gray.copy(alpha = 0.42f), Color.Gray.copy(alpha = 0.42f))
    )
    Box(
        modifier = modifier
            .scale(scale)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .heightIn(min = 48.dp)
            .shadow(if (enabled) 6.dp else 0.dp, RoundedCornerShape(16.dp), ambientColor = WePurple, spotColor = WeBlue)
            .clip(RoundedCornerShape(16.dp))
            .background(brush)
            .border(
                width = 1.dp,
                color = if (enabled) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(
                enabled = active,
                interactionSource = interactionSource,
                indication = LocalIndicationOrNull(),
                onClick = handleClick
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (effectiveLoading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.2.dp
                )
                if (text.isNotBlank() && text != "...") {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LocalIndicationOrNull() = ripple()

@Composable
fun WeAppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    autoTapLoading: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    colors: ButtonColors = ButtonDefaults.buttonColors(containerColor = WePurple, contentColor = Color.White),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    spinnerColor: Color = Color.White,
    content: @Composable RowScope.() -> Unit
) {
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(isLoading, autoTapLoading, onClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !effectiveLoading) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "button_scale"
    )
    Button(
        onClick = handleClick,
        enabled = enabled && !effectiveLoading,
        shape = shape,
        colors = colors,
        elevation = elevation,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        modifier = modifier
            .scale(scale)
            .heightIn(min = 48.dp)
    ) {
        if (effectiveLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = spinnerColor,
                strokeWidth = 2.2.dp
            )
        } else {
            content()
        }
    }
}

@Composable
fun WeAppOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    autoTapLoading: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    border: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    spinnerColor: Color = WePurpleLight,
    content: @Composable RowScope.() -> Unit
) {
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(isLoading, autoTapLoading, onClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !effectiveLoading) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "outlined_btn_scale"
    )
    OutlinedButton(
        onClick = handleClick,
        enabled = enabled && !effectiveLoading,
        shape = shape,
        border = border,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        modifier = modifier
            .scale(scale)
            .heightIn(min = 48.dp)
    ) {
        if (effectiveLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = spinnerColor,
                strokeWidth = 2.dp
            )
        } else {
            content()
        }
    }
}

@Composable
fun WeAppTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    autoTapLoading: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    spinnerColor: Color = WePurpleLight,
    content: @Composable RowScope.() -> Unit
) {
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(isLoading, autoTapLoading, onClick)
    TextButton(
        onClick = handleClick,
        enabled = enabled && !effectiveLoading,
        colors = colors,
        contentPadding = contentPadding,
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (effectiveLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = spinnerColor,
                strokeWidth = 2.dp
            )
        } else {
            content()
        }
    }
}

@Composable
fun WeAppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    autoTapLoading: Boolean = true,
    spinnerColor: Color = WePurpleLight,
    content: @Composable () -> Unit
) {
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(isLoading, autoTapLoading, onClick)
    IconButton(
        onClick = handleClick,
        enabled = enabled && !effectiveLoading,
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
    ) {
        if (effectiveLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = spinnerColor,
                strokeWidth = 2.dp
            )
        } else {
            content()
        }
    }
}

@Composable
fun CloudServerStatusCard(
    isServerReachable: Boolean,
    serverUrl: String,
    onConfigureServerClick: () -> Unit,
    modifier: Modifier = Modifier,
    compactWhenConnected: Boolean = true
) {
    val cleanUrl = serverUrl.removeSuffix("/")
    if (isServerReachable) {
        if (compactWhenConnected) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = WeEmerald.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, WeEmerald.copy(alpha = 0.4f)),
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onConfigureServerClick)
                    .testTag("cloud_server_synced_badge")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = "MongoDB Atlas server live",
                            tint = WeEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Node.js + MongoDB Atlas Live",
                                style = MaterialTheme.typography.labelLarge,
                                color = WeEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            if (cleanUrl.isNotBlank()) {
                                Text(
                                    text = cleanUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Surface(
                        color = WeEmerald.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "SYNCED",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = WeEmerald,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    } else {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = WeBlue.copy(alpha = 0.14f)),
            border = BorderStroke(1.dp, WeBlueLight.copy(alpha = 0.45f)),
            modifier = modifier
                .fillMaxWidth()
                .testTag("cloud_server_connect_card")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(WeBrandGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Dns,
                            contentDescription = "Server connection",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Connect to Node.js + MongoDB Atlas",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (cleanUrl.isNotBlank()) {
                                "Server unreachable at $cleanUrl. Tap below to change Server URL."
                            } else {
                                "Set your Node.js backend URL to sync your profile, posts, chats, wallet & leaderboard."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                WeAppGradientButton(
                    text = "Configure Server URL",
                    icon = Icons.Filled.SettingsEthernet,
                    onClick = onConfigureServerClick,
                    testTag = "configure_server_url_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun ServerUrlDialog(
    currentUrl: String,
    onDismiss: () -> Unit,
    onSaveUrl: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var urlInput by remember(currentUrl) { mutableStateOf(currentUrl.removeSuffix("/")) }
    var isTesting by remember { mutableStateOf(false) }
    var testResultMessage by remember { mutableStateOf<String?>(null) }
    var testIsError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Dns, contentDescription = null, tint = WePurpleLight)
                Text("Node.js + MongoDB Server")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter your WeApp Node.js API URL (use http://10.0.2.2:5000 for Android emulator localhost, or your HTTPS deployment URL for real phones).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        testResultMessage = null
                    },
                    label = { Text("Server Base URL") },
                    placeholder = { Text(BuildConfig.WEAPP_API_BASE_URL.removeSuffix("/")) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_url_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WeAppOutlinedButton(
                        onClick = {
                            if (isTesting) return@WeAppOutlinedButton
                            scope.launch {
                                isTesting = true
                                testResultMessage = null
                                val normalized = normalizeApiBaseUrl(urlInput)
                                try {
                                    val health = ApiClient.buildService(normalized).getHealth()
                                    val dbConnected = health.database.equals("connected", ignoreCase = true)
                                    testIsError = !dbConnected
                                    testResultMessage = if (dbConnected) {
                                        "✓ Connected! Server online & MongoDB Atlas connected."
                                    } else {
                                        "Server reached, but MongoDB Atlas is '${health.database}'. Check MONGODB_URI in server/.env."
                                    }
                                } catch (e: Exception) {
                                    testIsError = true
                                    testResultMessage = ApiClient.parseErrorMessage(e)
                                }
                                isTesting = false
                            }
                        },
                        enabled = !isTesting,
                        isLoading = isTesting,
                        autoTapLoading = false,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_server_connection_button")
                    ) {
                        Text("Test Health")
                    }
                    WeAppTextButton(
                        onClick = {
                            urlInput = BuildConfig.WEAPP_API_BASE_URL.removeSuffix("/")
                            testResultMessage = null
                        },
                        modifier = Modifier.testTag("reset_server_url_button")
                    ) {
                        Text("Default")
                    }
                }
                if (testResultMessage != null) {
                    Text(
                        text = testResultMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testIsError) WeRose else WeEmerald
                    )
                }
            }
        },
        confirmButton = {
            WeAppButton(
                onClick = {
                    val normalized = normalizeApiBaseUrl(urlInput)
                    onSaveUrl(normalized)
                },
                modifier = Modifier.testTag("save_server_url_button")
            ) {
                Text("Save URL")
            }
        },
        dismissButton = {
            WeAppTextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun WeAppAvatar(
    name: String,
    size: Dp = 44.dp,
    highlightBorder: Boolean = false,
    photoUrl: String = ""
) {
    val initials = name.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "W" }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(WeBrandGradient)
            .then(
                if (highlightBorder) Modifier.border(2.dp, WeCyan, CircleShape)
                else Modifier.border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.36f).sp
        )
        if (photoUrl.isNotBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = name,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
fun PlanBadge(plan: String) {
    val (bg, label) = when (plan.uppercase()) {
        "VIP" -> WeGold to "VIP"
        "PRO" -> WeBlue to "PRO"
        else -> MaterialTheme.colorScheme.surfaceVariant to "FREE"
    }
    Surface(
        color = bg.copy(alpha = 0.22f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, bg.copy(alpha = 0.6f))
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (plan == "FREE") MaterialTheme.colorScheme.onSurfaceVariant else bg,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun WeAppEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    isLoading: Boolean = false,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(WePurple.copy(0.2f), WeBlue.copy(0.2f)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = WePurpleLight,
                    modifier = Modifier.size(32.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                WeAppGradientButton(text = actionLabel, isLoading = isLoading, onClick = onAction)
            }
        }
    }
}

@Composable
fun WeAppBottomBar(
    currentTab: MainTab,
    strings: AppStrings,
    onSelectTab: (MainTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 10.dp,
        shadowElevation = 16.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomNavItem(
                    label = strings.tabHome,
                    selected = currentTab == MainTab.HOME,
                    selectedIcon = Icons.Filled.Home,
                    unselectedIcon = Icons.Outlined.Home,
                    testTag = "nav_home",
                    onClick = { onSelectTab(MainTab.HOME) }
                )
                BottomNavItem(
                    label = strings.tabVideo,
                    selected = currentTab == MainTab.VIDEO,
                    selectedIcon = Icons.Filled.PlayCircle,
                    unselectedIcon = Icons.Outlined.PlayCircle,
                    testTag = "nav_video",
                    onClick = { onSelectTab(MainTab.VIDEO) }
                )

                // Big Center + Game Button
                val (centerLoading, handleCenterClick) = rememberButtonTapLoader(
                    isLoading = false,
                    autoTapLoading = true,
                    onClick = { onSelectTab(MainTab.GAME) }
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .testTag("nav_game_center")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !centerLoading, onClick = handleCenterClick)
                        .padding(horizontal = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .shadow(10.dp, CircleShape, ambientColor = WePurple, spotColor = WeBlue)
                            .clip(CircleShape)
                            .background(WeBrandGradient)
                            .border(
                                width = if (currentTab == MainTab.GAME) 2.5.dp else 1.dp,
                                color = if (currentTab == MainTab.GAME) WeCyan else Color.White.copy(alpha = 0.35f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (centerLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Color.White,
                                strokeWidth = 2.2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.SportsEsports,
                                contentDescription = strings.tabGame,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.tabGame,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (currentTab == MainTab.GAME) WePurpleLight else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (currentTab == MainTab.GAME) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }

                BottomNavItem(
                    label = strings.tabChat,
                    selected = currentTab == MainTab.CHAT,
                    selectedIcon = Icons.Filled.ChatBubble,
                    unselectedIcon = Icons.Outlined.ChatBubbleOutline,
                    testTag = "nav_chat",
                    onClick = { onSelectTab(MainTab.CHAT) }
                )
                BottomNavItem(
                    label = strings.tabProfile,
                    selected = currentTab == MainTab.PROFILE,
                    selectedIcon = Icons.Filled.Person,
                    unselectedIcon = Icons.Outlined.Person,
                    testTag = "nav_profile",
                    onClick = { onSelectTab(MainTab.PROFILE) }
                )
            }
        }
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    selected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    val (isLoading, handleClick) = rememberButtonTapLoader(
        isLoading = false,
        autoTapLoading = true,
        onClick = onClick
    )
    val pillColor by animateColorAsState(
        targetValue = if (selected) WePurple.copy(alpha = 0.18f) else Color.Transparent,
        label = "nav_pill_color"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !isLoading, onClick = handleClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(pillColor)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = WePurpleLight,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = if (selected) selectedIcon else unselectedIcon,
                    contentDescription = label,
                    tint = if (selected) WePurpleLight else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) WePurpleLight else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun WeSecondaryTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 4.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    WeAppIconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("secondary_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        }
    }
}
