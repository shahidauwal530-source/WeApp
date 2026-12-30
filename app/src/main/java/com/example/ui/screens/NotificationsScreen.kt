package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GlobalFormatters
import com.example.data.UserNotification
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.theme.*

@Composable
fun NotificationsScreen(
    notificationsState: UiState<List<UserNotification>>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onMarkAllRead: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(
            title = strings.notificationsTitle,
            onBack = onBack,
            actions = {
                WeAppTextButton(
                    onClick = onMarkAllRead,
                    isLoading = MainViewModel.ACTION_MARK_ALL_READ in loadingActions,
                    modifier = Modifier.testTag("notifications_mark_read_button")
                ) {
                    Text("Mark all read", color = WePurple)
                }
            }
        )

        when (notificationsState) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WePurple)
            }
            is UiState.Error -> Box(Modifier.fillMaxSize().padding(16.dp)) {
                WeAppEmptyState(Icons.Outlined.NotificationsNone, "Unavailable", notificationsState.message)
            }
            is UiState.Success -> {
                val items = notificationsState.data
                if (items.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
                        WeAppEmptyState(
                            icon = Icons.Outlined.NotificationsNone,
                            title = "No notifications yet",
                            subtitle = "Likes, follows, coin rewards, and security alerts appear here."
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(items, key = { it.id }) { item ->
                            val unread = !item.readFlag
                            val hasActor = item.actorId.isNotBlank()
                            val openActor: ((String) -> Unit)? = if (hasActor) onOpenUserProfile else null
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (hasActor) {
                                            Modifier
                                                .clickable { onOpenUserProfile(item.actorId) }
                                                .testTag("notification_card_${item.id}")
                                        } else {
                                            Modifier
                                        }
                                    ),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (unread) WePurple.copy(alpha = 0.12f)
                                    else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (unread) WePurple.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    UserAvatar(
                                        userId = item.actorId,
                                        name = item.actorName.ifBlank { "WeApp" },
                                        size = 42.dp,
                                        onOpenProfile = openActor
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        UserName(
                                            userId = item.actorId,
                                            name = item.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            onOpenProfile = openActor
                                        )
                                        Text(item.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            GlobalFormatters.formatRelativeTime(item.createdAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WePurple
                                        )
                                    }
                                    if (unread) {
                                        Icon(Icons.Filled.Circle, contentDescription = "Unread", tint = WePurple, modifier = Modifier.size(10.dp))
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
