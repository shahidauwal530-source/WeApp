package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class FindFriendTab {
    ALL,
    SUGGESTIONS,
    REQUESTS
}

data class FindFriendUiData(
    val requests: List<FriendRequestItem>,
    val suggestions: List<FriendSuggestionItem>,
    val totalPendingRequestsCount: Int,
    val confirmedFriendsCount: Int,
    val isFirebaseSignedIn: Boolean
)

@OptIn(ExperimentalCoroutinesApi::class)
class FindFriendViewModel(
    private val repository: FindFriendRepository,
    private val currentUserProfile: PrivateUser,
    private val backendPublicUsersFlow: StateFlow<UiState<List<PublicUser>>>,
    private val followingIdsFlow: StateFlow<Set<String>>,
    private val blockedIdsFlow: StateFlow<Set<String>>,
    private val onSyncFollowWithBackend: (targetUserId: String, targetName: String) -> Unit
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTab = MutableStateFlow(FindFriendTab.ALL)
    val selectedTab: StateFlow<FindFriendTab> = _selectedTab.asStateFlow()

    private val _showAllRequests = MutableStateFlow(false)
    val showAllRequests: StateFlow<Boolean> = _showAllRequests.asStateFlow()

    private val _showAllSuggestions = MutableStateFlow(false)
    val showAllSuggestions: StateFlow<Boolean> = _showAllSuggestions.asStateFlow()

    private val _dismissedSuggestionIds = MutableStateFlow<Set<String>>(emptySet())
    private val _localSentRequestIds = MutableStateFlow<Set<String>>(emptySet())
    private val _handledRequestIds = MutableStateFlow<Set<String>>(emptySet())

    private val _busyIds = MutableStateFlow<Set<String>>(emptySet())
    val busyIds: StateFlow<Set<String>> = _busyIds.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val firebaseUidFlow: StateFlow<String?> = repository.observeFirebaseUid()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), repository.currentFirebaseUid())

    init {
        viewModelScope.launch {
            firebaseUidFlow.collectLatest { uid ->
                if (!uid.isNullOrBlank()) {
                    repository.syncCurrentUserDirectoryProfile(uid, currentUserProfile)
                }
            }
        }
    }

    private data class FirestoreBundle(
        val uid: String?,
        val users: List<FirestoreUserProfile>,
        val incomingRequests: List<FirestoreFriendRequest>,
        val outgoingRequests: List<FirestoreFriendRequest>,
        val friendships: List<FirestoreFriendship>
    )

    private val firestoreBundleFlow: Flow<FirestoreBundle> = firebaseUidFlow.flatMapLatest { uid ->
        if (uid.isNullOrBlank()) {
            flowOf(FirestoreBundle(null, emptyList(), emptyList(), emptyList(), emptyList()))
        } else {
            combine(
                repository.observeUsersDirectory(uid)
                    .catch { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Users directory listener error", err)
                        emit(emptyList())
                    },
                repository.observeIncomingRequests(uid)
                    .catch { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Incoming requests listener error", err)
                        emit(emptyList())
                    },
                repository.observeOutgoingPendingRequests(uid)
                    .catch { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Outgoing requests listener error", err)
                        emit(emptyList())
                    },
                repository.observeFriends(uid)
                    .catch { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Friends listener error", err)
                        emit(emptyList())
                    }
            ) { users, incoming, outgoing, friends ->
                FirestoreBundle(uid, users, incoming, outgoing, friends)
            }
        }
    }

    private val localControlFlow = combine(
        _searchQuery,
        _dismissedSuggestionIds,
        _localSentRequestIds,
        _handledRequestIds
    ) { query, dismissed, localSent, handled ->
        LocalFilters(query, dismissed, localSent, handled)
    }

    private data class LocalFilters(
        val query: String,
        val dismissedIds: Set<String>,
        val localSentIds: Set<String>,
        val handledRequestIds: Set<String>
    )

    val uiState: StateFlow<UiState<FindFriendUiData>> = combine(
        firestoreBundleFlow,
        backendPublicUsersFlow,
        followingIdsFlow,
        blockedIdsFlow,
        localControlFlow
    ) { bundle, backendUsersState, followingIds, blockedIds, local ->
        val firestoreUserMap = bundle.users.associateBy { it.uid }
        val backendUsers = (backendUsersState as? UiState.Success)?.data ?: emptyList()
        val backendUserMap = backendUsers.associateBy { it.userId }

        val confirmedFriendIds = bundle.friendships
            .flatMap { it.userIds }
            .filter { it != bundle.uid }
            .toSet()

        val myNetworkIds = confirmedFriendIds + followingIds
        val outgoingReceiverIds = bundle.outgoingRequests.map { it.receiverId }.toSet() + local.localSentIds

        val allRequests = bundle.incomingRequests
            .filter { req ->
                req.id !in local.handledRequestIds &&
                    req.senderId !in blockedIds &&
                    req.senderId !in confirmedFriendIds
            }
            .map { req ->
                val senderDoc = firestoreUserMap[req.senderId]
                val backendDoc = backendUserMap[req.senderId]
                val resolvedName = req.senderName
                    .ifBlank { senderDoc?.displayName.orEmpty() }
                    .ifBlank { backendDoc?.displayName.orEmpty() }
                    .ifBlank { senderDoc?.username.orEmpty() }
                    .ifBlank { "WeApp User" }
                val resolvedPhoto = req.senderPhotoUrl
                    .ifBlank { senderDoc?.photoUrl.orEmpty() }
                    .ifBlank { backendDoc?.photoUrl.orEmpty() }
                val mutualCount = computeMutualCount(myNetworkIds, senderDoc?.friendIds ?: emptyList())
                FriendRequestItem(
                    requestId = req.id,
                    senderId = req.senderId,
                    senderName = resolvedName,
                    senderPhotoUrl = resolvedPhoto,
                    mutualFriendsCount = mutualCount,
                    timestampMillis = req.timestamp?.toDate()?.time ?: 0L
                )
            }

        val incomingSenderIds = allRequests.map { it.senderId }.toSet()

        // Build People You May Know from Firestore users first, then supplement with backend directory users
        val seenUsernames = mutableSetOf<String>()
        val seenIds = mutableSetOf<String>()
        val allSuggestions = mutableListOf<FriendSuggestionItem>()

        bundle.users.forEach { u ->
            if (u.uid != bundle.uid &&
                u.uid != currentUserProfile.userId &&
                u.uid !in confirmedFriendIds &&
                u.uid !in incomingSenderIds &&
                u.uid !in blockedIds &&
                u.uid !in local.dismissedIds
            ) {
                seenIds += u.uid
                if (u.username.isNotBlank()) seenUsernames += u.username.lowercase()
                allSuggestions += FriendSuggestionItem(
                    userId = u.uid,
                    displayName = u.displayName.ifBlank { u.username }.ifBlank { "WeApp User" },
                    username = u.username,
                    photoUrl = u.photoUrl,
                    city = u.city,
                    countryFlag = u.countryFlag,
                    mutualFriendsCount = computeMutualCount(myNetworkIds, u.friendIds),
                    isRequestSent = u.uid in outgoingReceiverIds,
                    pendingRequestsCount = u.pendingRequestsCount,
                    isFirestoreBacked = true
                )
            }
        }

        backendUsers.forEach { u ->
            val usernameKey = u.username.trim().lowercase()
            val alreadyIncluded = u.userId in seenIds ||
                (usernameKey.isNotBlank() && usernameKey in seenUsernames) ||
                (usernameKey.isNotBlank() && usernameKey == currentUserProfile.username.trim().lowercase())
            if (!alreadyIncluded &&
                u.userId != currentUserProfile.userId &&
                u.userId != bundle.uid &&
                u.userId !in confirmedFriendIds &&
                u.userId !in incomingSenderIds &&
                u.userId !in blockedIds &&
                u.userId !in local.dismissedIds &&
                u.accountStatus != "deactivated"
            ) {
                seenIds += u.userId
                allSuggestions += FriendSuggestionItem(
                    userId = u.userId,
                    displayName = u.displayName.ifBlank { u.username }.ifBlank { "WeApp User" },
                    username = u.username,
                    photoUrl = u.photoUrl,
                    city = u.city,
                    countryFlag = u.countryFlag,
                    mutualFriendsCount = if (u.userId in followingIds) 1 else 0,
                    isRequestSent = u.userId in outgoingReceiverIds,
                    pendingRequestsCount = 0L,
                    isFirestoreBacked = false
                )
            }
        }

        val queryTrimmed = local.query.trim()
        val filteredRequests = if (queryTrimmed.isBlank()) {
            allRequests
        } else {
            allRequests.filter { it.senderName.contains(queryTrimmed, ignoreCase = true) }
        }
        val filteredSuggestions = if (queryTrimmed.isBlank()) {
            allSuggestions
        } else {
            allSuggestions.filter {
                it.displayName.contains(queryTrimmed, ignoreCase = true) ||
                    it.username.contains(queryTrimmed, ignoreCase = true)
            }
        }

        UiState.Success(
            FindFriendUiData(
                requests = filteredRequests,
                suggestions = filteredSuggestions,
                totalPendingRequestsCount = allRequests.size,
                confirmedFriendsCount = confirmedFriendIds.size,
                isFirebaseSignedIn = !bundle.uid.isNullOrBlank()
            )
        ) as UiState<FindFriendUiData>
    }
        .catch { err ->
            if (err is CancellationException) throw err
            Log.w(TAG, "FindFriend uiState error", err)
            emit(UiState.Error(err.localizedMessage ?: "Unable to load friends"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading
        )

    private fun computeMutualCount(myIds: Set<String>, theirFriendIds: List<String>): Int {
        if (myIds.isEmpty() || theirFriendIds.isEmpty()) return 0
        return theirFriendIds.count { it in myIds }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query.take(60)
    }

    fun selectTab(tab: FindFriendTab) {
        _selectedTab.value = if (_selectedTab.value == tab) FindFriendTab.ALL else tab
    }

    fun setTabExplicit(tab: FindFriendTab) {
        _selectedTab.value = tab
    }

    fun seeAllRequests() {
        _showAllRequests.value = true
        _selectedTab.value = FindFriendTab.REQUESTS
    }

    fun seeAllSuggestions() {
        _showAllSuggestions.value = true
        _selectedTab.value = FindFriendTab.SUGGESTIONS
    }

    fun confirmRequest(request: FriendRequestItem) {
        val uid = firebaseUidFlow.value
        if (uid.isNullOrBlank()) {
            _toastMessage.tryEmit("Please link Google Sign-In to confirm friend requests")
            return
        }
        viewModelScope.launch {
            _busyIds.update { it + request.requestId }
            val result = repository.confirmFriendRequest(uid, request)
            _busyIds.update { it - request.requestId }
            if (result.isSuccess) {
                _handledRequestIds.update { it + request.requestId }
                if (request.senderId !in followingIdsFlow.value) {
                    onSyncFollowWithBackend(request.senderId, request.senderName)
                }
                _toastMessage.tryEmit("You are now friends")
            } else {
                _toastMessage.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Could not confirm friend request"
                )
            }
        }
    }

    fun deleteRequest(request: FriendRequestItem) {
        val uid = firebaseUidFlow.value
        if (uid.isNullOrBlank()) {
            _handledRequestIds.update { it + request.requestId }
            return
        }
        viewModelScope.launch {
            _busyIds.update { it + request.requestId }
            val result = repository.deleteFriendRequest(uid, request)
            _busyIds.update { it - request.requestId }
            if (result.isSuccess) {
                _handledRequestIds.update { it + request.requestId }
            } else {
                _toastMessage.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Could not delete friend request"
                )
            }
        }
    }

    fun toggleAddFriend(suggestion: FriendSuggestionItem) {
        val uid = firebaseUidFlow.value
        if (uid.isNullOrBlank()) {
            // Backend-only session fallback: toggle local pending request + follow in WeApp backend
            val wasSent = suggestion.userId in _localSentRequestIds.value
            _localSentRequestIds.update { current ->
                if (wasSent) current - suggestion.userId else current + suggestion.userId
            }
            onSyncFollowWithBackend(suggestion.userId, suggestion.displayName)
            _toastMessage.tryEmit(
                if (wasSent) "Friend request cancelled" else "Friend request sent"
            )
            return
        }

        viewModelScope.launch {
            _busyIds.update { it + suggestion.userId }
            if (suggestion.isRequestSent) {
                val res = repository.cancelFriendRequest(uid, suggestion)
                _busyIds.update { it - suggestion.userId }
                if (res.isSuccess) {
                    _localSentRequestIds.update { it - suggestion.userId }
                    _toastMessage.tryEmit("Friend request cancelled")
                } else {
                    _toastMessage.tryEmit(
                        res.exceptionOrNull()?.localizedMessage ?: "Could not cancel request"
                    )
                }
            } else {
                val res = repository.sendFriendRequest(uid, currentUserProfile, suggestion)
                _busyIds.update { it - suggestion.userId }
                if (res.isSuccess) {
                    _localSentRequestIds.update { it + suggestion.userId }
                    _toastMessage.tryEmit("Friend request sent")
                } else {
                    _toastMessage.tryEmit(
                        res.exceptionOrNull()?.localizedMessage ?: "Could not send friend request"
                    )
                }
            }
        }
    }

    fun removeSuggestion(userId: String) {
        _dismissedSuggestionIds.update { it + userId }
    }

    fun onGoogleLinkedRefresh() {
        val uid = repository.currentFirebaseUid() ?: return
        viewModelScope.launch {
            repository.syncCurrentUserDirectoryProfile(uid, currentUserProfile)
        }
    }

    companion object {
        private const val TAG = "FindFriendViewModel"
    }
}
