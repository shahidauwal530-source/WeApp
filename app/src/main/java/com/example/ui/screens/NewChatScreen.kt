package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PublicUser
import com.example.ui.UiState
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.theme.WeEmerald
import com.example.ui.theme.WePink
import com.example.ui.theme.WePurple
import com.example.ui.theme.WePurpleLight

@Composable
fun NewChatFullScreen(
    currentUserId: String,
    publicUsersState: UiState<List<PublicUser>>,
    blockedIds: Set<String>,
    loadingActions: Set<String>,
    onBack: () -> Unit,
    onOpenNewGroup: () -> Unit,
    onSelectUser: (userId: String, displayName: String) -> Unit
) {
    BackHandler { onBack() }

    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val allPeople = remember(publicUsersState, currentUserId, blockedIds) {
        val raw = (publicUsersState as? UiState.Success)?.data ?: emptyList()
        raw
            .filter { it.userId.isNotBlank() && it.userId != currentUserId && it.userId !in blockedIds }
            .sortedWith(
                compareByDescending<PublicUser> { it.isOnline }
                    .thenBy { it.displayName.ifBlank { it.username }.lowercase() }
            )
    }

    val filteredPeople = remember(allPeople, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allPeople
        else allPeople.filter {
            it.displayName.lowercase().contains(q) ||
                it.username.lowercase().contains(q) ||
                it.city.lowercase().contains(q)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar: Back arrow, "New Chat" + count, Search icon (or live search field)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                shadowElevation = 2.dp
            ) {
                if (searchExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppIconButton(
                            onClick = {
                                searchQuery = ""
                                searchExpanded = false
                            },
                            modifier = Modifier.testTag("new_chat_search_back")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close search",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search name or username...") },
                            singleLine = true,
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    WeAppIconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = WePurple,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                                .focusRequester(searchFocusRequester)
                                .testTag("new_chat_search_input")
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppIconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("new_chat_back_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp)
                        ) {
                            Text(
                                text = "New Chat",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when (publicUsersState) {
                                    is UiState.Loading -> "Loading people..."
                                    is UiState.Error -> "Could not load people"
                                    is UiState.Success -> "${allPeople.size} people on WeApp"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        WeAppIconButton(
                            onClick = { searchExpanded = true },
                            modifier = Modifier.testTag("new_chat_search_icon")
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = "Search people",
                                tint = WePurple
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (!searchExpanded || searchQuery.isBlank()) {
                    item(key = "new_group_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .clickable { onOpenNewGroup() }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("new_chat_new_group_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(WePurple.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Groups,
                                    contentDescription = "New Group",
                                    tint = WePurple,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Text(
                                text = "New Group",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                item(key = "people_heading") {
                    Text(
                        text = "PEOPLE ON WeApp",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = WePink,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }

                when (publicUsersState) {
                    is UiState.Loading -> {
                        item(key = "loading_state") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(color = WePurple)
                                    Text(
                                        text = "Loading people on WeApp...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    is UiState.Error -> {
                        item(key = "error_state") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.PersonSearch,
                                    title = "Unable to load people",
                                    subtitle = publicUsersState.message
                                )
                            }
                        }
                    }
                    is UiState.Success -> {
                        if (filteredPeople.isEmpty()) {
                            item(key = "empty_state") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                                    WeAppEmptyState(
                                        icon = Icons.Outlined.PersonSearch,
                                        title = "No one found",
                                        subtitle = if (searchQuery.isNotBlank()) {
                                            "No match for \"$searchQuery\"."
                                        } else {
                                            "No other people on WeApp yet."
                                        }
                                    )
                                }
                            }
                        } else {
                            items(filteredPeople, key = { it.userId }) { user ->
                                val displayName = user.displayName.ifBlank { user.username }
                                val isStarting = "start_chat_${user.userId}" in loadingActions
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 66.dp)
                                        .clickable(enabled = !isStarting) {
                                            onSelectUser(user.userId, displayName)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("new_chat_user_${user.userId}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(modifier = Modifier.size(48.dp)) {
                                        WeAppAvatar(
                                            name = displayName,
                                            size = 48.dp,
                                            photoUrl = user.photoUrl
                                        )
                                        if (user.isOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .size(13.dp)
                                                    .align(Alignment.BottomEnd)
                                                    .clip(CircleShape)
                                                    .background(WeEmerald)
                                                    .border(
                                                        2.dp,
                                                        MaterialTheme.colorScheme.background,
                                                        CircleShape
                                                    )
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
                                        val cityText = user.city.ifBlank { user.countryName.ifBlank { "Global" } }
                                        Text(
                                            text = "@${user.username} • $cityText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (user.isOnline) WeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isStarting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = WePurple,
                                            strokeWidth = 2.dp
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
fun CreateGroupFullScreen(
    currentUserId: String,
    publicUsersState: UiState<List<PublicUser>>,
    blockedIds: Set<String>,
    isCreating: Boolean,
    onBack: () -> Unit,
    onCreateGroup: (groupName: String, memberIds: List<String>) -> Unit
) {
    BackHandler { onBack() }

    var groupName by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    val allPeople = remember(publicUsersState, currentUserId, blockedIds) {
        val raw = (publicUsersState as? UiState.Success)?.data ?: emptyList()
        raw
            .filter { it.userId.isNotBlank() && it.userId != currentUserId && it.userId !in blockedIds }
            .sortedWith(
                compareByDescending<PublicUser> { it.isOnline }
                    .thenBy { it.displayName.ifBlank { it.username }.lowercase() }
            )
    }

    val filteredPeople = remember(allPeople, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allPeople
        else allPeople.filter {
            it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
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
                tonalElevation = 1.dp,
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
                        onClick = onBack,
                        modifier = Modifier.testTag("create_group_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(
                            text = "New Group",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${selectedIds.size} selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it.take(60) },
                    label = { Text("Group Name") },
                    placeholder = { Text("e.g., Lagos Creators") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = WePurple),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_name_input")
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search name or username...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = WePurple),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_group_search_input")
                )
                Text(
                    text = "SELECT MEMBERS (${selectedIds.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = WePink
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                when (publicUsersState) {
                    is UiState.Loading -> {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = WePurple)
                            }
                        }
                    }
                    is UiState.Error -> {
                        item {
                            Box(Modifier.padding(16.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.PersonSearch,
                                    title = "Unable to load people",
                                    subtitle = publicUsersState.message
                                )
                            }
                        }
                    }
                    is UiState.Success -> {
                        if (filteredPeople.isEmpty()) {
                            item {
                                Box(Modifier.padding(16.dp)) {
                                    WeAppEmptyState(
                                        icon = Icons.Outlined.PersonSearch,
                                        title = "No one found",
                                        subtitle = "Try a different name or username."
                                    )
                                }
                            }
                        } else {
                            items(filteredPeople, key = { it.userId }) { user ->
                                val displayName = user.displayName.ifBlank { user.username }
                                val isSelected = user.userId in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 64.dp)
                                        .clickable {
                                            selectedIds = if (isSelected) selectedIds - user.userId
                                            else selectedIds + user.userId
                                        }
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                        .testTag("create_group_member_${user.userId}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.size(44.dp)) {
                                        WeAppAvatar(name = displayName, size = 44.dp, photoUrl = user.photoUrl)
                                        if (user.isOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .align(Alignment.BottomEnd)
                                                    .clip(CircleShape)
                                                    .background(WeEmerald)
                                                    .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "@${user.username} • ${user.city.ifBlank { "Global" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = WePurple,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .border(1.5.dp, WePurpleLight, CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    WeAppGradientButton(
                        text = "Create Group",
                        enabled = groupName.trim().isNotEmpty() && selectedIds.isNotEmpty(),
                        isLoading = isCreating,
                        testTag = "create_group_confirm_button",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onCreateGroup(groupName.trim(), selectedIds.toList()) }
                    )
                }
            }
        }
    }
}
