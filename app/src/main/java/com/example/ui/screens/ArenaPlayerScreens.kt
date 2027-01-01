package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.ui.UiState
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.theme.*

private val ArenaTabGames = listOf("Free Fire", "PUBG", "EAFC")

private fun normalizeToArenaTab(gameName: String): String {
    return when {
        gameName.equals("PUBG", ignoreCase = true) -> "PUBG"
        gameName.equals("EA FC", ignoreCase = true) || gameName.equals("EAFC", ignoreCase = true) -> "EAFC"
        else -> "Free Fire"
    }
}

private fun arenaTabToBackendGame(tab: String): String =
    if (tab == "EAFC") "EA FC" else tab

@Composable
fun FindTeamFullScreen(
    currentUserId: String,
    initialGame: String,
    publicUsersState: UiState<List<PublicUser>>,
    invitedKeys: Set<String>,
    loadingActions: Set<String>,
    onBack: () -> Unit,
    onInvitePlayer: (userId: String, gameName: String) -> Unit,
    onOpenProfile: (userId: String) -> Unit
) {
    BackHandler { onBack() }

    var selectedTab by remember(initialGame) { mutableStateOf(normalizeToArenaTab(initialGame)) }
    var searchQuery by remember { mutableStateOf("") }

    val players = remember(publicUsersState, currentUserId, searchQuery) {
        val raw = (publicUsersState as? UiState.Success)?.data ?: emptyList()
        val q = searchQuery.trim().lowercase()
        raw
            .filter { it.userId.isNotBlank() && it.userId != currentUserId }
            .filter {
                q.isEmpty() ||
                    it.displayName.lowercase().contains(q) ||
                    it.username.lowercase().contains(q) ||
                    it.city.lowercase().contains(q)
            }
            .sortedWith(
                compareByDescending<PublicUser> { it.isOnline }
                    .thenByDescending { it.rankPoints }
            )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppIconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("find_team_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                text = "Find Team",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Find teammates",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Tabs: Free Fire | PUBG | EAFC
                    val tabIndex = ArenaTabGames.indexOf(selectedTab).coerceAtLeast(0)
                    TabRow(
                        selectedTabIndex = tabIndex,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = WePurple,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[tabIndex]),
                                color = WePurple,
                                height = 3.dp
                            )
                        }
                    ) {
                        ArenaTabGames.forEach { tab ->
                            Tab(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                text = {
                                    Text(
                                        text = tab,
                                        fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selectedTab == tab) WePurple else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                modifier = Modifier.testTag("find_team_tab_${tab.replace(" ", "_")}")
                            )
                        }
                    }
                }
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search player or username...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        WeAppIconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = WePurple),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("find_team_search_input")
            )

            Text(
                text = "PLAYERS LOOKING FOR A TEAM",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = WePurple,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (publicUsersState) {
                    is UiState.Loading -> {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = WePurple)
                            }
                        }
                    }
                    is UiState.Error -> {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Outlined.Groups,
                                title = "Unable to load players",
                                subtitle = publicUsersState.message
                            )
                        }
                    }
                    is UiState.Success -> {
                        if (players.isEmpty()) {
                            item {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.Groups,
                                    title = "No one is looking for a team right now",
                                    subtitle = if (searchQuery.isNotBlank()) {
                                        "Try searching a different name or username."
                                    } else {
                                        "Check back soon for $selectedTab teammates."
                                    }
                                )
                            }
                        } else {
                            items(players, key = { it.userId }) { player ->
                                val backendGame = arenaTabToBackendGame(selectedTab)
                                val inviteKey = "${player.userId}_$backendGame"
                                val isSent = inviteKey in invitedKeys
                                val isSending = "invite_team_${player.userId}_$backendGame" in loadingActions
                                val displayName = player.displayName.ifBlank { player.username }

                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clickable { onOpenProfile(player.userId) }
                                        ) {
                                            WeAppAvatar(name = displayName, size = 48.dp, photoUrl = player.photoUrl)
                                            if (player.isOnline) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(13.dp)
                                                        .align(Alignment.BottomEnd)
                                                        .clip(CircleShape)
                                                        .background(WeEmerald)
                                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onOpenProfile(player.userId) }
                                        ) {
                                            Text(
                                                text = displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val cityText = player.city.ifBlank { player.countryName.ifBlank { "Global" } }
                                            Text(
                                                text = "@${player.username} • $cityText",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${player.rankPoints} Rank Points",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = WePurple
                                            )
                                        }
                                        WeAppButton(
                                            onClick = { onInvitePlayer(player.userId, backendGame) },
                                            enabled = !isSent && !isSending,
                                            isLoading = isSending,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = WePurple,
                                                disabledContainerColor = WePurple.copy(alpha = 0.2f),
                                                disabledContentColor = WePurple
                                            ),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("find_team_invite_${player.userId}")
                                        ) {
                                            Text(
                                                text = if (isSent) "Sent" else "Invite",
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChallengePlayerFullScreen(
    currentUser: PrivateUser,
    initialGame: String,
    publicUsersState: UiState<List<PublicUser>>,
    isSendingChallenge: Boolean,
    onBack: () -> Unit,
    onSendChallenge: (opponent: PublicUser, gameName: String) -> Unit
) {
    var selectedTab by remember(initialGame) { mutableStateOf(normalizeToArenaTab(initialGame)) }
    var searchQuery by remember { mutableStateOf("") }
    var pendingOpponent by remember { mutableStateOf<PublicUser?>(null) }

    pendingOpponent?.let { opponent ->
        ChallengeVsConfirmationScreen(
            currentUser = currentUser,
            opponent = opponent,
            gameDisplayName = selectedTab,
            isSending = isSendingChallenge,
            onCancel = { pendingOpponent = null },
            onConfirm = {
                val backendGame = arenaTabToBackendGame(selectedTab)
                onSendChallenge(opponent, backendGame)
            }
        )
        return
    }

    BackHandler { onBack() }

    val players = remember(publicUsersState, currentUser.userId, searchQuery) {
        val raw = (publicUsersState as? UiState.Success)?.data ?: emptyList()
        val q = searchQuery.trim().lowercase()
        raw
            .filter { it.userId.isNotBlank() && it.userId != currentUser.userId }
            .filter {
                q.isEmpty() ||
                    it.displayName.lowercase().contains(q) ||
                    it.username.lowercase().contains(q) ||
                    it.city.lowercase().contains(q)
            }
            .sortedWith(
                compareByDescending<PublicUser> { it.isOnline }
                    .thenByDescending { it.rankPoints }
            )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppIconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("challenge_screen_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                text = "Challenge",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Challenge a player",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val tabIndex = ArenaTabGames.indexOf(selectedTab).coerceAtLeast(0)
                    TabRow(
                        selectedTabIndex = tabIndex,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = WePurple,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[tabIndex]),
                                color = WePurple,
                                height = 3.dp
                            )
                        }
                    ) {
                        ArenaTabGames.forEach { tab ->
                            Tab(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                text = {
                                    Text(
                                        text = tab,
                                        fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selectedTab == tab) WePurple else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                modifier = Modifier.testTag("challenge_tab_${tab.replace(" ", "_")}")
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search player or username...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        WeAppIconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = WePurple),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("challenge_search_input")
            )

            Text(
                text = "CHOOSE YOUR OPPONENT",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = WePurple,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (publicUsersState) {
                    is UiState.Loading -> {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = WePurple)
                            }
                        }
                    }
                    is UiState.Error -> {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Outlined.SportsEsports,
                                title = "Unable to load players",
                                subtitle = publicUsersState.message
                            )
                        }
                    }
                    is UiState.Success -> {
                        if (players.isEmpty()) {
                            item {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.SportsEsports,
                                    title = "No players found",
                                    subtitle = if (searchQuery.isNotBlank()) {
                                        "Try searching a different name or username."
                                    } else {
                                        "No opponents available yet."
                                    }
                                )
                            }
                        } else {
                            items(players, key = { it.userId }) { player ->
                                val displayName = player.displayName.ifBlank { player.username }
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(modifier = Modifier.size(48.dp)) {
                                            WeAppAvatar(name = displayName, size = 48.dp, photoUrl = player.photoUrl)
                                            if (player.isOnline) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(13.dp)
                                                        .align(Alignment.BottomEnd)
                                                        .clip(CircleShape)
                                                        .background(WeEmerald)
                                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val cityText = player.city.ifBlank { player.countryName.ifBlank { "Global" } }
                                            Text(
                                                text = "@${player.username} • $cityText",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${player.rankPoints} Rank Points",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = WePurple
                                            )
                                        }
                                        WeAppGradientButton(
                                            text = "Challenge",
                                            onClick = { pendingOpponent = player },
                                            testTag = "challenge_player_${player.userId}",
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChallengeVsConfirmationScreen(
    currentUser: PrivateUser,
    opponent: PublicUser,
    gameDisplayName: String,
    isSending: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    BackHandler { onCancel() }

    val myName = currentUser.displayName.ifBlank { currentUser.username }
    val oppName = opponent.displayName.ifBlank { opponent.username }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WeAppIconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("vs_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "Confirm Challenge",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.5.dp, WePurple.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = WePurple.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, WePurple.copy(alpha = 0.30f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = WePurple, modifier = Modifier.size(18.dp))
                                Text(gameDisplayName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = WePurple)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                WeAppAvatar(name = myName, size = 76.dp, photoUrl = currentUser.photoUrl)
                                Text(
                                    text = myName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(WePurple, WePurple))),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "VS",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                WeAppAvatar(name = oppName, size = 76.dp, photoUrl = opponent.photoUrl)
                                Text(
                                    text = oppName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = WePurple.copy(alpha = 0.1f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = WeGold)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "+15 Rank Points to Win",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = WePurple
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            WeAppOutlinedButton(
                                onClick = onCancel,
                                enabled = !isSending,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .testTag("vs_cancel_button")
                            ) {
                                Text("Cancel", fontWeight = FontWeight.Bold)
                            }
                            WeAppGradientButton(
                                text = "Send Challenge",
                                isLoading = isSending,
                                testTag = "vs_send_challenge_button",
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp),
                                onClick = onConfirm
                            )
                        }
                    }
                }
            }
        }
    }
}
