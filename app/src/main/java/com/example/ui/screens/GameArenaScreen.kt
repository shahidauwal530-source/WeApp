package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.SportsEsports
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.*
import com.example.data.remote.ApiClient
import com.example.data.remote.LeaderboardResponse
import com.example.data.remote.MatchmakingOpponentDto
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.theme.*

@Composable
fun GameArenaScreen(
    currentUser: PrivateUser,
    selectedGame: String,
    publicUsersState: UiState<List<PublicUser>>,
    challengesState: UiState<List<GameChallenge>>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSelectGame: (String) -> Unit,
    onCreateChallenge: (gameName: String, mode: String, note: String, stakeCoins: Long, opponentId: String?) -> Unit,
    onAcceptChallenge: (String) -> Unit,
    onCompleteChallenge: (String) -> Unit,
    onSendTeamInvite: (targetUserId: String, gameName: String, onResult: (Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onOpenUserProfile: (String) -> Unit = {}
) {
    var dialogMode by remember { mutableStateOf<String?>(null) }
    var invitedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var leaderboardScope by remember { mutableStateOf("friends") }
    var leaderboardPeriod by remember { mutableStateOf("week") }
    var leaderboardData by remember { mutableStateOf<LeaderboardResponse?>(null) }
    var leaderboardLoading by remember { mutableStateOf(false) }
    var leaderboardError by remember { mutableStateOf<String?>(null) }
    var leaderboardRetryTick by remember { mutableIntStateOf(0) }
    var liveMatches by remember { mutableStateOf<List<GameChallenge>>(emptyList()) }
    var liveMatchesError by remember { mutableStateOf<String?>(null) }
    var liveMatchesRetryTick by remember { mutableIntStateOf(0) }
    var showMatchmakingDialog by remember { mutableStateOf(false) }
    var matchmakingWaitSec by remember { mutableIntStateOf(0) }
    var matchmakingOpponents by remember { mutableStateOf<List<MatchmakingOpponentDto>>(emptyList()) }
    var matchmakingRange by remember { mutableIntStateOf(100) }
    var matchmakingLoading by remember { mutableStateOf(false) }
    var matchmakingError by remember { mutableStateOf<String?>(null) }
    var matchmakingRetryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(leaderboardScope, leaderboardPeriod, selectedGame, leaderboardRetryTick) {
        leaderboardLoading = true
        leaderboardError = null
        runCatching {
            ApiClient.service().getLeaderboard(
                scope = leaderboardScope,
                period = leaderboardPeriod,
                game = selectedGame
            )
        }.onSuccess {
            leaderboardData = it
            leaderboardError = null
        }.onFailure { err ->
            leaderboardError = ApiClient.parseErrorMessage(err, "Unable to load leaderboard right now.")
        }
        leaderboardLoading = false
    }

    LaunchedEffect(selectedGame, liveMatchesRetryTick) {
        liveMatchesError = null
        runCatching { ApiClient.service().getLiveMatches().matches }
            .onSuccess {
                liveMatches = it
                liveMatchesError = null
            }
            .onFailure { err ->
                liveMatchesError = ApiClient.parseErrorMessage(err, "Unable to load live matches right now.")
            }
    }

    LaunchedEffect(showMatchmakingDialog, matchmakingWaitSec, selectedGame, matchmakingRetryTick) {
        if (!showMatchmakingDialog) return@LaunchedEffect
        matchmakingLoading = true
        matchmakingError = null
        runCatching {
            ApiClient.service().findMatchmakingOpponents(
                gameName = selectedGame,
                waitSeconds = matchmakingWaitSec
            )
        }.onSuccess {
            matchmakingOpponents = it.opponents
            matchmakingRange = it.ratingRange
            matchmakingError = null
        }.onFailure { err ->
            matchmakingOpponents = emptyList()
            matchmakingError = ApiClient.parseErrorMessage(err, "Unable to search opponents right now.")
        }
        matchmakingLoading = false
    }

    if (showMatchmakingDialog) {
        AlertDialog(
            onDismissRequest = { showMatchmakingDialog = false },
            title = { Text("Elo Matchmaking • ±$matchmakingRange") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Searching real players near your rating in $selectedGame.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "±100", 12 to "±250", 25 to "±500").forEach { (wait, label) ->
                            FilterChip(
                                selected = matchmakingWaitSec == wait,
                                onClick = { matchmakingWaitSec = wait },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    when {
                        matchmakingLoading -> Box(
                            Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator(color = WePurple) }
                        matchmakingError != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = matchmakingError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(
                                onClick = { matchmakingRetryTick++ },
                                modifier = Modifier.testTag("matchmaking_retry_button")
                            ) {
                                Text("Retry", color = WePurple, fontWeight = FontWeight.Bold)
                            }
                        }
                        matchmakingOpponents.isEmpty() -> Text(
                            text = "No matching players online right now. Try expanding the rating range.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> matchmakingOpponents.take(6).forEach { opp ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .clickable {
                                        showMatchmakingDialog = false
                                        onCreateChallenge(selectedGame, "1v1", "Elo match", 0L, opp.userId)
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    WeAppAvatar(name = opp.displayName.ifBlank { opp.username }, size = 32.dp)
                                    Column {
                                        Text(
                                            text = opp.displayName.ifBlank { opp.username },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${opp.rating} Elo${if (opp.sameCity && opp.city.isNotBlank()) " • ${opp.city}" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text("Challenge", color = WePurple, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMatchmakingDialog = false }) { Text("Close") }
            }
        )
    }

    if (dialogMode == "Find Team") {
        FindTeamFullScreen(
            currentUserId = currentUser.userId,
            initialGame = selectedGame,
            publicUsersState = publicUsersState,
            invitedKeys = invitedKeys,
            loadingActions = loadingActions,
            onBack = { dialogMode = null },
            onInvitePlayer = { userId, gameName ->
                onSendTeamInvite(userId, gameName) { ok ->
                    if (ok) {
                        invitedKeys = invitedKeys + "${userId}_$gameName"
                    }
                }
            },
            onOpenProfile = { uid -> onOpenUserProfile(uid) }
        )
        return
    }

    if (dialogMode == "Challenge") {
        ChallengePlayerFullScreen(
            currentUser = currentUser,
            initialGame = selectedGame,
            publicUsersState = publicUsersState,
            isSendingChallenge = MainViewModel.ACTION_CREATE_CHALLENGE in loadingActions,
            onBack = { dialogMode = null },
            onSendChallenge = { opponent, gameName ->
                val oppName = opponent.displayName.ifBlank { opponent.username }
                onCreateChallenge(gameName, "Challenge", "1v1 Challenge vs $oppName", 50L, opponent.userId)
                dialogMode = null
            }
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Arena Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                val arenaContext = LocalContext.current
                AsyncImage(
                    model = remember(arenaContext) {
                        ImageRequest.Builder(arenaContext)
                            .data(R.drawable.img_arena_banner)
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = strings.gameArenaTitle,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(0.25f), Color.Black.copy(0.82f))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.BottomStart),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.gameArenaTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Rank Points: ${currentUser.rankPoints} • WeCoins: ${currentUser.coins}",
                            style = MaterialTheme.typography.labelLarge,
                            color = WeGold
                        )
                    }
                }
            }
        }

        // Game Chips: Free Fire, PUBG, EA FC, COD, eFootball
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(SupportedGames.all) { game ->
                    val selected = selectedGame == game
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectGame(game) },
                        label = { Text(game, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.SportsEsports,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("game_chip_${game.replace(" ", "_")}")
                    )
                }
            }
        }

        // Find Team & Challenge Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WeAppOutlinedButton(
                    onClick = { dialogMode = "Find Team" },
                    spinnerColor = WePurple,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("find_team_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, WePurple)
                ) {
                    Icon(Icons.Filled.Groups, contentDescription = null, tint = WePurple)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.findTeam, color = WePurple, fontWeight = FontWeight.Bold)
                }

                WeAppGradientButton(
                    text = strings.challengeBtn,
                    icon = Icons.Filled.Bolt,
                    isLoading = MainViewModel.ACTION_CREATE_CHALLENGE in loadingActions,
                    modifier = Modifier.weight(1f),
                    testTag = "challenge_button",
                    onClick = { dialogMode = "Challenge" }
                )
            }
        }

        // Leaderboard: Friends | City | Global × Week | Month | All Time
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = WeGold)
                            Text(
                                text = strings.leaderboardTitle,
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        TextButton(onClick = { showMatchmakingDialog = true }) {
                            Text("Matchmake", color = WePurple, maxLines = 1, softWrap = false)
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("friends" to "Friends", "city" to "City", "global" to "Global")) { (key, label) ->
                            FilterChip(
                                selected = leaderboardScope == key,
                                onClick = { leaderboardScope = key },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("week" to "Week", "month" to "Month", "all" to "All Time")) { (key, label) ->
                            FilterChip(
                                selected = leaderboardPeriod == key,
                                onClick = { leaderboardPeriod = key },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }

                    val lb = leaderboardData
                    if (lb != null && lb.notRanked) {
                        Surface(
                            color = WePurple.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Not ranked yet. Play a real match to earn points.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { showMatchmakingDialog = true }) {
                                    Text("Play", fontWeight = FontWeight.Bold, color = WePurple)
                                }
                            }
                        }
                    }

                    when {
                        leaderboardLoading && lb == null -> Box(
                            Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = WePurple, modifier = Modifier.size(28.dp))
                        }
                        leaderboardError != null && lb == null -> Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = leaderboardError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(
                                onClick = { leaderboardRetryTick++ },
                                modifier = Modifier.testTag("leaderboard_retry_button")
                            ) {
                                Text("Retry", color = WePurple, fontWeight = FontWeight.Bold)
                            }
                        }
                        lb != null && lb.entries.isNotEmpty() -> {
                            lb.entries.take(10).forEach { entry ->
                                val rankColor = when (entry.rank) {
                                    1 -> WeGold
                                    2 -> Color(0xFFC0C0C0)
                                    3 -> Color(0xFFCD7F32)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                        .clickable { onOpenUserProfile(entry.userId) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(rankColor.copy(alpha = 0.22f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "#${entry.rank}",
                                                color = rankColor,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                        UserAvatar(
                                            userId = entry.userId,
                                            name = entry.displayName.ifBlank { entry.username },
                                            size = 36.dp,
                                            photoUrl = entry.photoUrl,
                                            onOpenProfile = onOpenUserProfile
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            UserName(
                                                userId = entry.userId,
                                                name = entry.displayName.ifBlank { entry.username },
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                onOpenProfile = onOpenUserProfile
                                            )
                                            if (entry.city.isNotBlank()) {
                                                Text(
                                                    text = entry.city,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "${entry.points} pts",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WePurple,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = "No ranked players in this view yet. Complete a match to appear here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Live Matches (real accepted matches only, honest empty state)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Live Matches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (liveMatchesError != null && liveMatches.isEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = liveMatchesError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(
                                onClick = { liveMatchesRetryTick++ },
                                modifier = Modifier.testTag("live_matches_retry_button")
                            ) {
                                Text("Retry", color = WePurple, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else if (liveMatches.isEmpty()) {
                        Text(
                            text = "No live matches happening right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        liveMatches.take(5).forEach { m ->
                            Text(
                                text = "${m.gameName}: ${m.creatorName} vs ${m.opponentName ?: "TBD"}",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Open Challenges & Team Requests for Selected Game
        item {
            Text(
                text = "${strings.openChallenges} • $selectedGame",
                style = MaterialTheme.typography.titleLarge
            )
        }

        when (challengesState) {
            is UiState.Loading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = WePurple)
                    }
                }
            }
            is UiState.Error -> {
                item {
                    WeAppEmptyState(
                        icon = Icons.Outlined.SportsEsports,
                        title = "Arena Unavailable",
                        subtitle = challengesState.message
                    )
                }
            }
            is UiState.Success -> {
                val filtered = challengesState.data.filter { it.gameName == selectedGame }
                if (filtered.isEmpty()) {
                    item {
                        WeAppEmptyState(
                            icon = Icons.Outlined.SportsEsports,
                            title = strings.noChallengesYet,
                            subtitle = "$selectedGame • ${strings.findTeam} / ${strings.challengeBtn}"
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { ch ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Text(
                                                text = ch.mode,
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = WeGold.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, WeGold.copy(alpha = 0.35f))
                                        ) {
                                            Text(
                                                text = "${ch.stakeCoins} Coins",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = WeGold,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = ch.status.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (ch.status) {
                                            "completed" -> WeEmerald
                                            "accepted" -> WeGold
                                            else -> WePurpleLight
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${ch.creatorName} (${ch.city})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (ch.note.isNotBlank()) {
                                    Text(
                                        text = ch.note,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (ch.opponentName != null) {
                                    Text(
                                        text = "vs ${ch.opponentName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WePurple
                                    )
                                }
                                if (ch.status == "open" && ch.creatorId != currentUser.userId) {
                                    WeAppGradientButton(
                                        text = strings.acceptChallenge,
                                        isLoading = "accept_challenge_${ch.id}" in loadingActions,
                                        onClick = { onAcceptChallenge(ch.id) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (ch.status == "accepted" &&
                                    (ch.creatorId == currentUser.userId || ch.opponentId == currentUser.userId)
                                ) {
                                    WeAppButton(
                                        onClick = { onCompleteChallenge(ch.id) },
                                        isLoading = "complete_challenge_${ch.id}" in loadingActions,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = WeEmerald)
                                    ) {
                                        Text(strings.claimWin, color = Color.White)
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
