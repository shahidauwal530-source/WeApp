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
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.components.PlanBadge
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

private fun formatFriendsCountLabel(count: Int): String {
    return if (count >= 1000) {
        val k = count / 1000.0
        val txt = String.format(Locale.US, "%.1fK", k).replace(".0K", "K")
        "$txt Friends"
    } else {
        "$count ${if (count == 1) "Friend" else "Friends"}"
    }
}

@Composable
fun FriendProfileScreen(
    targetUserId: String,
    currentUserId: String,
    onBack: () -> Unit,
    onEditOwnProfile: () -> Unit,
    onMessageUser: (peerId: String, peerName: String) -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onLoadProfile: suspend (String) -> Result<FriendProfileData>,
    onLoadFriends: suspend (String) -> Result<List<PublicUser>>,
    onAddFriend: suspend (String) -> Result<String>,
    onUnfriend: suspend (String) -> Result<String>,
    isFollowing: Boolean = false,
    onToggleFollow: ((String, String) -> Unit)? = null,
    onCallUser: (peerId: String, peerName: String, peerPhotoUrl: String) -> Unit = { _, _, _ -> }
) {
    BackHandler { onBack() }

    val scope = rememberCoroutineScope()
    var profileData by remember(targetUserId) { mutableStateOf<FriendProfileData?>(null) }
    var friendsList by remember(targetUserId) { mutableStateOf<List<PublicUser>>(emptyList()) }
    var isLoading by remember(targetUserId) { mutableStateOf(true) }
    var errorText by remember(targetUserId) { mutableStateOf<String?>(null) }
    var isActionBusy by remember(targetUserId) { mutableStateOf(false) }
    var selectedTab by remember(targetUserId) { mutableIntStateOf(0) } // 0 = Posts, 1 = Photos, 2 = Friends

    LaunchedEffect(targetUserId) {
        isLoading = true
        errorText = null
        onLoadProfile(targetUserId).fold(
            onSuccess = { data ->
                profileData = data
                if (data.canSeeFriendsList || data.friendshipStatus == "self" || data.user.userId == currentUserId) {
                    onLoadFriends(targetUserId).onSuccess { list -> friendsList = list }
                } else {
                    friendsList = emptyList()
                }
            },
            onFailure = { err -> errorText = err.localizedMessage ?: "Unable to load profile" }
        )
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(
            title = profileData?.user?.displayName?.ifBlank { profileData?.user?.username } ?: "Profile",
            onBack = onBack
        )

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WePurple)
            }
            return
        }

        if (errorText != null || profileData == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                WeAppEmptyState(
                    icon = Icons.Outlined.PersonOff,
                    title = "Profile Unavailable",
                    subtitle = errorText ?: "Could not load user profile.",
                    actionLabel = "Go Back",
                    onAction = onBack
                )
            }
            return
        }

        val profile = profileData!!
        val user = profile.user
        val displayName = user.displayName.ifBlank { user.username.ifBlank { "WeApp User" } }
        val isSelf = profile.friendshipStatus == "self" || user.userId == currentUserId

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Cover + Overlapping Avatar
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(216.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp)
                            .background(WeBrandGradient)
                    ) {
                        if (user.coverPhotoUrl.isNotBlank()) {
                            val coverReq = rememberWeAppImageRequest(user.coverPhotoUrl)
                            AsyncImage(
                                model = coverReq,
                                contentDescription = "Cover photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 18.dp)
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(4.dp)
                    ) {
                        WeAppAvatar(
                            name = displayName,
                            size = 88.dp,
                            highlightBorder = true,
                            photoUrl = user.photoUrl
                        )
                    }
                }
            }

            // Name, Plan, Bio, "1.2K Friends" + 3 overlapping friend avatars
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        PlanBadge(user.plan)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "@${user.username}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(
                            color = WePurple.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = user.work.ifBlank { "Digital creator" },
                                style = MaterialTheme.typography.labelMedium,
                                color = WePurple,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (user.bio.isNotBlank()) {
                        Text(
                            text = user.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    val detailBits = listOfNotNull(
                        user.work.takeIf { it.isNotBlank() }?.let { "Works as $it" },
                        user.education.takeIf { it.isNotBlank() }?.let { "Studied at $it" },
                        "Lives in ${user.city.ifBlank { user.countryName }}, ${user.countryName}",
                        user.relationshipStatus.takeIf { it.isNotBlank() },
                        user.website.takeIf { it.isNotBlank() }
                    )
                    if (detailBits.isNotEmpty()) {
                        Text(
                            text = detailBits.joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Friends count + 3 preview friend photos (or private indicator)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { selectedTab = 2 }
                    ) {
                        if (profile.canSeeFriendsList || isSelf) {
                            if (profile.previewFriends.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                                    profile.previewFriends.take(3).forEach { pf ->
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                                        ) {
                                            UserAvatar(
                                                userId = pf.userId,
                                                name = pf.displayName.ifBlank { pf.username },
                                                size = 28.dp,
                                                photoUrl = pf.photoUrl,
                                                onOpenProfile = onOpenUserProfile
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = formatFriendsCountLabel(profile.friendsCount),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = WePurple
                            )
                        } else {
                            Icon(Icons.Filled.Lock, contentDescription = "Friends list is private", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Friends list is private",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Action Buttons Row
                    Spacer(Modifier.height(4.dp))
                    if (isSelf) {
                        WeAppButton(
                            onClick = onEditOwnProfile,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("friend_profile_edit_self_btn")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Edit Profile", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onToggleFollow != null) {
                                WeAppButton(
                                    onClick = { onToggleFollow(user.userId, displayName) },
                                    enabled = profile.canFollow || isFollowing,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isFollowing) WePurple.copy(alpha = 0.16f) else WePurple,
                                        contentColor = if (isFollowing) WePurple else Color.White,
                                        disabledContainerColor = WePurple.copy(alpha = 0.12f),
                                        disabledContentColor = WePurple.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("friend_profile_follow_btn")
                                ) {
                                    Icon(
                                        imageVector = if (isFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                        contentDescription = if (isFollowing) "Following" else "Follow",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isFollowing) "Following" else "Follow", maxLines = 1)
                                }
                            }

                            WeAppOutlinedButton(
                                onClick = { onMessageUser(user.userId, displayName) },
                                enabled = profile.canMessage,
                                border = BorderStroke(
                                    1.2.dp,
                                    if (profile.canMessage) WePurple else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("friend_profile_message_btn")
                            ) {
                                Icon(
                                    imageVector = if (profile.canMessage) Icons.Filled.ChatBubbleOutline else Icons.Filled.Lock,
                                    contentDescription = if (profile.canMessage) "Message" else "Messages restricted",
                                    tint = if (profile.canMessage) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (profile.canMessage) "Message" else "Private",
                                    color = if (profile.canMessage) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }

                            WeAppOutlinedButton(
                                onClick = { onCallUser(user.userId, displayName, user.photoUrl) },
                                enabled = profile.canMessage,
                                border = BorderStroke(
                                    1.2.dp,
                                    if (profile.canMessage) WePurple else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("friend_profile_call_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = "Call",
                                    tint = if (profile.canMessage) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Call",
                                    color = if (profile.canMessage) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        // Secondary friendship action (Add Friend / Requested / Confirm)
                        if (profile.friendshipStatus != "friends") {
                            val canSendRequest = profile.friendshipStatus == "pending_received" ||
                                (profile.friendshipStatus == "none" && profile.canFollow)
                            val primaryLabel = when {
                                profile.friendshipStatus == "pending_sent" -> "Friend Request Sent"
                                profile.friendshipStatus == "pending_received" -> "Confirm Friend Request"
                                !profile.canFollow -> "Friend Requests Restricted"
                                else -> "Add Friend"
                            }
                            WeAppOutlinedButton(
                                onClick = {
                                    if (canSendRequest) {
                                        isActionBusy = true
                                        scope.launch {
                                            onAddFriend(user.userId).onSuccess { nextStatus ->
                                                profileData = profile.copy(friendshipStatus = nextStatus)
                                                if (nextStatus == "friends") {
                                                    onLoadProfile(user.userId).onSuccess { refreshed ->
                                                        profileData = refreshed
                                                        if (refreshed.canSeeFriendsList || refreshed.friendshipStatus == "self") {
                                                            onLoadFriends(user.userId).onSuccess { friendsList = it }
                                                        }
                                                    }
                                                }
                                            }
                                            isActionBusy = false
                                        }
                                    }
                                },
                                isLoading = isActionBusy,
                                enabled = canSendRequest,
                                border = BorderStroke(1.dp, WePurple.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("friend_profile_add_btn")
                            ) {
                                Icon(
                                    imageVector = when {
                                        profile.friendshipStatus == "pending_sent" -> Icons.Filled.HourglassTop
                                        !profile.canFollow -> Icons.Filled.Lock
                                        else -> Icons.Filled.GroupAdd
                                    },
                                    contentDescription = primaryLabel,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(primaryLabel, maxLines = 1)
                            }
                        }

                        if (profile.friendshipStatus == "friends") {
                            WeAppOutlinedButton(
                                onClick = {
                                    isActionBusy = true
                                    scope.launch {
                                        onUnfriend(user.userId).onSuccess { nextStatus ->
                                            profileData = profile.copy(friendshipStatus = nextStatus)
                                            onLoadProfile(user.userId).onSuccess { profileData = it }
                                            onLoadFriends(user.userId).onSuccess { friendsList = it }
                                        }
                                        isActionBusy = false
                                    }
                                },
                                enabled = !isActionBusy,
                                border = BorderStroke(1.dp, WeRose.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("friend_profile_unfriend_btn")
                            ) {
                                Icon(Icons.Filled.PersonRemove, contentDescription = null, tint = WeRose, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unfriend", color = WeRose)
                            }
                        }
                    }
                }
            }

            // Tabs: [Posts] [Photos] [Friends]
            item {
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = WePurple
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Posts") },
                        modifier = Modifier.testTag("friend_tab_posts")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Photos") },
                        modifier = Modifier.testTag("friend_tab_photos")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Friends") },
                        modifier = Modifier.testTag("friend_tab_friends")
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            when (selectedTab) {
                0 -> {
                    if (!profile.canSeeFriendsOnlyPosts && !isSelf) {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = WePurple.copy(alpha = 0.08f)),
                                border = BorderStroke(1.dp, WePurple.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = WePurple)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Add Friend to see more",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = WePurple
                                        )
                                        Text(
                                            text = if (profile.hiddenFriendsOnlyCount > 0) {
                                                "${profile.hiddenFriendsOnlyCount} Friends Only post(s) hidden until you are friends."
                                            } else {
                                                "Only friends can view Friends Only updates from $displayName."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (profile.posts.isEmpty()) {
                        item {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.Article,
                                    title = "No visible posts yet",
                                    subtitle = if (!profile.canSeeFriendsOnlyPosts && !isSelf) {
                                        "Add Friend to see more posts from $displayName."
                                    } else {
                                        "$displayName has not shared any posts yet."
                                    }
                                )
                            }
                        }
                    } else {
                        items(profile.posts, key = { it.id }) { post ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            WeAppAvatar(name = displayName, size = 34.dp, photoUrl = user.photoUrl)
                                            Column {
                                                Text(displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    text = "${GlobalFormatters.formatRelativeTime(post.createdAt)} • ${post.postPrivacy}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    if (post.content.isNotBlank()) {
                                        Text(post.content, style = MaterialTheme.typography.bodyLarge)
                                    }
                                    if (post.mediaType == "image" && post.mediaUrl.isNotBlank()) {
                                        val imgReq = rememberWeAppImageRequest(post.mediaUrl)
                                        AsyncImage(
                                            model = imgReq,
                                            contentDescription = "Post photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(210.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        Text("${post.likesCount} Likes", style = MaterialTheme.typography.labelMedium, color = WePink)
                                        Text("${post.commentsCount} Comments", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (profile.photos.isEmpty()) {
                        item {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.PhotoLibrary,
                                    title = "No photos yet",
                                    subtitle = if (!profile.canSeeFriendsOnlyPosts && !isSelf) {
                                        "Add Friend to see more photos."
                                    } else {
                                        "Photos posted by $displayName will appear here in a 3x3 grid."
                                    }
                                )
                            }
                        }
                    } else {
                        val photoRows = profile.photos.chunked(3)
                        items(photoRows) { rowUrls ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowUrls.forEach { url ->
                                    val imgReq = rememberWeAppImageRequest(url)
                                    AsyncImage(
                                        model = imgReq,
                                        contentDescription = "Photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                }
                                repeat(3 - rowUrls.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                else -> {
                    if (!profile.canSeeFriendsList && !isSelf) {
                        item {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Filled.Lock,
                                    title = "Friends list is private",
                                    subtitle = "Only authorized viewers can see $displayName's friends."
                                )
                            }
                        }
                    } else if (friendsList.isEmpty()) {
                        item {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.PeopleOutline,
                                    title = "No friends listed yet",
                                    subtitle = "$displayName's friends will appear here."
                                )
                            }
                        }
                    } else {
                        items(friendsList, key = { it.userId }) { friend ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clickable { onOpenUserProfile(friend.userId) },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    UserAvatar(
                                        userId = friend.userId,
                                        name = friend.displayName.ifBlank { friend.username },
                                        size = 44.dp,
                                        photoUrl = friend.photoUrl,
                                        onOpenProfile = onOpenUserProfile
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        UserName(
                                            userId = friend.userId,
                                            name = friend.displayName.ifBlank { friend.username },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            onOpenProfile = onOpenUserProfile
                                        )
                                        Text(
                                            text = "@${friend.username} • ${friend.city}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.ChevronRight,
                                        contentDescription = "Open profile",
                                        tint = WePurple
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
