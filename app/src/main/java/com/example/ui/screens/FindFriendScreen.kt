package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FindFriendRepository
import com.example.data.FriendRequestItem
import com.example.data.FriendSuggestionItem
import com.example.security.GoogleAuthService
import com.example.ui.FindFriendTab
import com.example.ui.FindFriendViewModel
import com.example.ui.UiState
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppIconButton
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun FindFriendScreen(
    viewModel: FindFriendViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val showAllRequests by viewModel.showAllRequests.collectAsStateWithLifecycle()
    val showAllSuggestions by viewModel.showAllSuggestions.collectAsStateWithLifecycle()
    val busyIds by viewModel.busyIds.collectAsStateWithLifecycle()

    var isLinkingGoogle by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.toastMessage.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    val titleFriends = stringResource(R.string.friends_title)
    val searchHint = stringResource(R.string.search_friends_hint)
    val suggestionsLabel = stringResource(R.string.tab_suggestions)
    val requestsSectionTitle = stringResource(R.string.friend_requests_section)
    val peopleYouMayKnowTitle = stringResource(R.string.people_you_may_know_section)
    val seeAllLabel = stringResource(R.string.see_all)
    val confirmLabel = stringResource(R.string.confirm_friend)
    val deleteLabel = stringResource(R.string.delete_friend_request)
    val addFriendLabel = stringResource(R.string.add_friend)
    val cancelRequestLabel = stringResource(R.string.cancel_friend_request)
    val removeLabel = stringResource(R.string.remove_suggestion)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .navigationBarsPadding(),
        color = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
        ) {
            // Top Header with Back Button and Title
            Surface(
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeAppIconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("find_friend_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = WeFacebookTextPrimary
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = titleFriends,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = WeFacebookTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Search Bar ("Search friends...")
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.updateSearchQuery(it) },
                        placeholder = {
                            Text(
                                text = searchHint,
                                color = WeFacebookTextSecondary,
                                fontSize = 15.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = searchHint,
                                tint = WeFacebookTextSecondary
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { viewModel.updateSearchQuery("") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search",
                                        tint = WeFacebookTextSecondary
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WeFacebookSubtleBg,
                            unfocusedContainerColor = WeFacebookSubtleBg,
                            focusedBorderColor = WeFacebookBlue,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = WeFacebookTextPrimary,
                            unfocusedTextColor = WeFacebookTextPrimary,
                            cursorColor = WeFacebookBlue
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("find_friend_search_input")
                    )

                    // 2 Tabs: [Suggestions] [Friend Requests (N)]
                    val pendingCount = (uiState as? UiState.Success)?.data?.totalPendingRequestsCount ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FacebookTabPill(
                            text = suggestionsLabel,
                            selected = selectedTab == FindFriendTab.SUGGESTIONS,
                            testTag = "tab_suggestions_pill",
                            onClick = { viewModel.selectTab(FindFriendTab.SUGGESTIONS) }
                        )
                        FacebookTabPill(
                            text = stringResource(R.string.tab_friend_requests, pendingCount),
                            selected = selectedTab == FindFriendTab.REQUESTS,
                            testTag = "tab_requests_pill",
                            onClick = { viewModel.selectTab(FindFriendTab.REQUESTS) }
                        )
                    }
                    HorizontalDivider(color = WeFacebookGreyButton, thickness = 1.dp)
                }
            }

            when (val state = uiState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = WeFacebookBlue)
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
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PeopleOutline,
                                contentDescription = null,
                                tint = WeFacebookBlue,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = state.message,
                                color = WeFacebookTextPrimary,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    val data = state.data
                    val showRequestsSection = selectedTab != FindFriendTab.SUGGESTIONS
                    val showSuggestionsSection = selectedTab != FindFriendTab.REQUESTS

                    val displayedRequests = if (showAllRequests || selectedTab == FindFriendTab.REQUESTS || searchQuery.isNotBlank()) {
                        data.requests
                    } else {
                        data.requests.take(5)
                    }
                    val displayedSuggestions = if (showAllSuggestions || selectedTab == FindFriendTab.SUGGESTIONS || searchQuery.isNotBlank()) {
                        data.suggestions
                    } else {
                        data.suggestions.take(15)
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        if (!data.isFirebaseSignedIn) {
                            item(key = "firebase_sync_banner") {
                                Surface(
                                    color = WeFacebookBlue.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, WeFacebookBlue.copy(alpha = 0.25f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Sync Live Friend Requests",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = WeFacebookTextPrimary
                                            )
                                            Text(
                                                text = "Link Google once to sync Firestore friends & requests across devices.",
                                                fontSize = 12.sp,
                                                color = WeFacebookTextSecondary
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Button(
                                            onClick = {
                                                if (!isLinkingGoogle) {
                                                    isLinkingGoogle = true
                                                    scope.launch {
                                                        val res = GoogleAuthService.linkFirebaseWithGoogle(context)
                                                        isLinkingGoogle = false
                                                        if (res.isSuccess) {
                                                            viewModel.onGoogleLinkedRefresh()
                                                            Toast.makeText(
                                                                context,
                                                                "Synced with Firebase Friends",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        } else {
                                                            Toast.makeText(
                                                                context,
                                                                res.exceptionOrNull()?.localizedMessage ?: "Google sync cancelled",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !isLinkingGoogle,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = WeFacebookBlue,
                                                contentColor = Color.White
                                            ),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .heightIn(min = 40.dp)
                                                .testTag("sync_firebase_friends_button")
                                        ) {
                                            if (isLinkingGoogle) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    color = Color.White,
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Text("Sync", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. FRIEND REQUESTS SECTION
                        if (showRequestsSection) {
                            item(key = "requests_header") {
                                SectionHeaderRow(
                                    title = requestsSectionTitle,
                                    countBadge = if (data.requests.isNotEmpty()) data.requests.size else null,
                                    seeAllText = seeAllLabel,
                                    seeAllTag = "friend_requests_see_all",
                                    onSeeAll = { viewModel.seeAllRequests() }
                                )
                            }

                            if (displayedRequests.isEmpty()) {
                                item(key = "requests_empty") {
                                    EmptySectionMessage(
                                        icon = Icons.Outlined.Group,
                                        title = if (searchQuery.isBlank()) "No friend requests" else "No matching friend requests",
                                        subtitle = if (searchQuery.isBlank()) {
                                            "When people send you friend requests, they will appear here."
                                        } else {
                                            "Try searching for another name."
                                        }
                                    )
                                }
                            } else {
                                items(
                                    items = displayedRequests,
                                    key = { "req_${it.requestId}" }
                                ) { req ->
                                    FriendRequestCard(
                                        request = req,
                                        isBusy = req.requestId in busyIds,
                                        confirmLabel = confirmLabel,
                                        deleteLabel = deleteLabel,
                                        onConfirm = { viewModel.confirmRequest(req) },
                                        onDelete = { viewModel.deleteRequest(req) }
                                    )
                                }
                            }

                            if (showSuggestionsSection) {
                                item(key = "section_divider") {
                                    HorizontalDivider(
                                        color = WeFacebookSubtleBg,
                                        thickness = 6.dp,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        // 3. PEOPLE YOU MAY KNOW SECTION
                        if (showSuggestionsSection) {
                            item(key = "suggestions_header") {
                                SectionHeaderRow(
                                    title = peopleYouMayKnowTitle,
                                    countBadge = null,
                                    seeAllText = seeAllLabel,
                                    seeAllTag = "suggestions_see_all",
                                    onSeeAll = { viewModel.seeAllSuggestions() }
                                )
                            }

                            if (displayedSuggestions.isEmpty()) {
                                item(key = "suggestions_empty") {
                                    EmptySectionMessage(
                                        icon = Icons.Filled.PersonAdd,
                                        title = if (searchQuery.isBlank()) "No suggestions right now" else "No matching people found",
                                        subtitle = if (searchQuery.isBlank()) {
                                            "Check back soon as more people join ConnectWorld."
                                        } else {
                                            "Try another name in Search friends."
                                        }
                                    )
                                }
                            } else {
                                items(
                                    items = displayedSuggestions,
                                    key = { "sug_${it.userId}" }
                                ) { suggestion ->
                                    SuggestionCard(
                                        suggestion = suggestion,
                                        isBusy = suggestion.userId in busyIds,
                                        addFriendLabel = addFriendLabel,
                                        cancelRequestLabel = cancelRequestLabel,
                                        removeLabel = removeLabel,
                                        onAddOrCancel = { viewModel.toggleAddFriend(suggestion) },
                                        onRemove = { viewModel.removeSuggestion(suggestion.userId) }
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

@Composable
private fun FacebookTabPill(
    text: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) WeFacebookBlue.copy(alpha = 0.14f) else WeFacebookGreyButton,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .testTag(testTag)
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) WeFacebookBlue else WeFacebookTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    countBadge: Int?,
    seeAllText: String,
    seeAllTag: String,
    onSeeAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = WeFacebookTextPrimary
            )
            AnimatedVisibility(visible = countBadge != null && countBadge > 0) {
                Text(
                    text = (countBadge ?: 0).toString(),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFE41E3F)
                )
            }
        }
        TextButton(
            onClick = onSeeAll,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(seeAllTag)
        ) {
            Text(
                text = seeAllText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = WeFacebookBlue
            )
        }
    }
}

@Composable
private fun FriendRequestCard(
    request: FriendRequestItem,
    isBusy: Boolean,
    confirmLabel: String,
    deleteLabel: String,
    onConfirm: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("friend_request_card_${request.senderId}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WeAppAvatar(
            name = request.senderName,
            size = 60.dp,
            photoUrl = request.senderPhotoUrl
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = request.senderName,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = WeFacebookTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = FindFriendRepository.formatMutualFriends(request.mutualFriendsCount),
                fontSize = 13.sp,
                color = WeFacebookTextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WeFacebookBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .testTag("confirm_friend_request_${request.senderId}")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = confirmLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Button(
                    onClick = onDelete,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WeFacebookGreyButton,
                        contentColor = WeFacebookTextPrimary
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .testTag("delete_friend_request_${request.senderId}")
                ) {
                    Text(
                        text = deleteLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: FriendSuggestionItem,
    isBusy: Boolean,
    addFriendLabel: String,
    cancelRequestLabel: String,
    removeLabel: String,
    onAddOrCancel: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("suggestion_card_${suggestion.userId}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WeAppAvatar(
            name = suggestion.displayName,
            size = 60.dp,
            photoUrl = suggestion.photoUrl
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = suggestion.displayName,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = WeFacebookTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val subtitle = buildString {
                append(FindFriendRepository.formatMutualFriends(suggestion.mutualFriendsCount))
                if (suggestion.city.isNotBlank() || suggestion.countryFlag.isNotBlank()) {
                    append(" • ")
                    if (suggestion.countryFlag.isNotBlank()) {
                        append(suggestion.countryFlag)
                        append(" ")
                    }
                    append(suggestion.city)
                }
            }
            Text(
                text = subtitle.trim(),
                fontSize = 13.sp,
                color = WeFacebookTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddOrCancel,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (suggestion.isRequestSent) WeFacebookGreyButton else WeFacebookBlue,
                        contentColor = if (suggestion.isRequestSent) WeFacebookTextPrimary else Color.White
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .testTag(
                            if (suggestion.isRequestSent) "cancel_request_${suggestion.userId}"
                            else "add_friend_${suggestion.userId}"
                        )
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = if (suggestion.isRequestSent) WeFacebookBlue else Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = if (suggestion.isRequestSent) cancelRequestLabel else addFriendLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Button(
                    onClick = onRemove,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WeFacebookGreyButton,
                        contentColor = WeFacebookTextPrimary
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .testTag("remove_suggestion_${suggestion.userId}")
                ) {
                    Text(
                        text = removeLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptySectionMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(WeFacebookSubtleBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = WeFacebookBlue,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = WeFacebookTextPrimary
        )
        Text(
            text = subtitle,
            fontSize = 13.sp,
            color = WeFacebookTextSecondary
        )
    }
}
