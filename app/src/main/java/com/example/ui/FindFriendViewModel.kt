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
    private val _optimisticSentIds = MutableStateFlow<Set<String>>(emptySet())
    private val _optimisticCancelledIds = MutableStateFlow<Set<String>>(emptySet())
    private val _handledRequestIds = MutableStateFlow<Set<String>>(emptySet())
    private val _backendFriendState = MutableStateFlow(BackendFriendStateSnapshot())

    private val _busyIds = MutableStateFlow<Set<String>>(emptySet())
    val busyIds: StateFlow<Set<String>> = _busyIds.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val firebaseUidFlow: StateFlow<String?> = repository.observeFirebaseUid()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), repository.currentFirebaseUid())

    init {
        refreshBackendFriendState()
        viewModelScope.launch {
            firebaseUidFlow.collectLatest { uid ->
                if (!uid.isNullOrBlank()) {
                    repository.syncCurrentUserDirectoryProfile(uid, currentUserProfile)
                }
            }
        }
    }

    fun refreshBackendFriendState() {
        viewModelScope.launch {
            repository.fetchBackendFriendState().onSuccess { snapshot ->
                _backendFriendState.value = snapshot
                _optimisticSentIds.update { it - snapshot.outgoingRequestUserIds }
                _optimisticCancelledIds.update { it intersect snapshot.outgoingRequestUserIds }
            }.onFailure { err ->
                Log.w(TAG, "Backend friend state fetch failed", err)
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
        _optimisticSentIds,
        _optimisticCancelledIds,
        _handledRequestIds
    ) { query, dismissed, sent, cancelled, handled ->
        LocalFilters(query, dismissed, sent, cancelled, handled)
    }

    private data class LocalFilters(
        val query: String,
        val dismissedIds: Set<String>,
        val optimisticSentIds: Set<String>,
        val optimisticCancelledIds: Set<String>,
        val handledRequestIds: Set<String>
    )

    private data class NetworkInputs(
        val bundle: FirestoreBundle,
        val backendFriends: BackendFriendStateSnapshot,
        val backendUsersState: UiState<List<PublicUser>>,
        val followingIds: Set<String>,
        val blockedIds: Set<String>
    )

    val uiState: StateFlow<UiState<FindFriendUiData>> = combine(
        combine(
            firestoreBundleFlow,
            _backendFriendState,
            backendPublicUsersFlow,
            followingIdsFlow,
            blockedIdsFlow
        ) { bundle, backendFriends, backendUsersState, followingIds, blockedIds ->
            NetworkInputs(bundle, backendFriends, backendUsersState, followingIds, blockedIds)
        },
        localControlFlow
    ) { net, local ->
        val bundle = net.bundle
        val backendFriends = net.backendFriends
        val backendUsers = (net.backendUsersState as? UiState.Success)?.data ?: emptyList()
        val backendUserMap = backendUsers.associateBy { it.userId }
        val firestoreUserMap = bundle.users.associateBy { it.uid }

        val firestoreConfirmedFriendIds = bundle.friendships
            .flatMap { it.userIds }
            .filter { it != bundle.uid }
            .toSet()

        val confirmedFriendIds = backendFriends.confirmedFriendIds + firestoreConfirmedFriendIds
        val myNetworkIds = confirmedFriendIds + net.followingIds
        val firestoreOutgoingIds = bundle.outgoingRequests.map { it.receiverId }.toSet()
        val outgoingReceiverIds = ((backendFriends.outgoingRequestUserIds + firestoreOutgoingIds + local.optimisticSentIds) - local.optimisticCancelledIds)

        // Merge incoming requests from Express/MongoDB backend + Firestore (deduped by senderId)
        val mergedRequestsBySender = linkedMapOf<String, FriendRequestItem>()

        backendFriends.incomingRequests.forEach { req ->
            val senderId = req.senderId
            if (senderId.isNotBlank() &&
                req.id !in local.handledRequestIds &&
                senderId !in local.handledRequestIds &&
                senderId !in net.blockedIds &&
                senderId !in confirmedFriendIds
            ) {
                val backendDoc = backendUserMap[senderId]
                val senderDoc = firestoreUserMap[senderId]
                val resolvedName = req.senderName
                    .ifBlank { backendDoc?.displayName.orEmpty() }
                    .ifBlank { senderDoc?.displayName.orEmpty() }
                    .ifBlank { backendDoc?.username.orEmpty() }
                    .ifBlank { "WeApp User" }
                val resolvedPhoto = req.senderPhotoUrl
                    .ifBlank { backendDoc?.photoUrl.orEmpty() }
                    .ifBlank { senderDoc?.photoUrl.orEmpty() }
                val firestoreMutual = computeMutualCount(myNetworkIds, senderDoc?.friendIds ?: emptyList())
                val mutualCount = maxOf(req.mutualFriendsCount, firestoreMutual, backendFriends.mutualCountsByUser[senderId] ?: 0)
                mergedRequestsBySender[senderId] = FriendRequestItem(
                    requestId = req.id,
                    senderId = senderId,
                    senderName = resolvedName,
                    senderPhotoUrl = resolvedPhoto,
                    mutualFriendsCount = mutualCount,
                    timestampMillis = req.updatedAt ?: req.createdAt ?: 0L,
                    backendRequestId = req.id,
                    firestoreRequestId = null
                )
            }
        }

        bundle.incomingRequests.forEach { req ->
            val senderId = req.senderId
            if (senderId.isNotBlank() &&
                req.id !in local.handledRequestIds &&
                senderId !in local.handledRequestIds &&
                senderId !in net.blockedIds &&
                senderId !in confirmedFriendIds
            ) {
                val existing = mergedRequestsBySender[senderId]
                val senderDoc = firestoreUserMap[senderId]
                val backendDoc = backendUserMap[senderId]
                val resolvedName = existing?.senderName
                    ?: req.senderName
                        .ifBlank { senderDoc?.displayName.orEmpty() }
                        .ifBlank { backendDoc?.displayName.orEmpty() }
                        .ifBlank { senderDoc?.username.orEmpty() }
                        .ifBlank { "WeApp User" }
                val resolvedPhoto = existing?.senderPhotoUrl
                    ?: req.senderPhotoUrl
                        .ifBlank { senderDoc?.photoUrl.orEmpty() }
                        .ifBlank { backendDoc?.photoUrl.orEmpty() }
                val firestoreMutual = computeMutualCount(myNetworkIds, senderDoc?.friendIds ?: emptyList())
                val mutualCount = maxOf(
                    existing?.mutualFriendsCount ?: 0,
                    firestoreMutual,
                    backendFriends.mutualCountsByUser[senderId] ?: 0
                )
                mergedRequestsBySender[senderId] = FriendRequestItem(
                    requestId = existing?.requestId ?: req.id,
                    senderId = senderId,
                    senderName = resolvedName,
                    senderPhotoUrl = resolvedPhoto,
                    mutualFriendsCount = mutualCount,
                    timestampMillis = maxOf(existing?.timestampMillis ?: 0L, req.timestamp?.toDate()?.time ?: 0L),
                    backendRequestId = existing?.backendRequestId,
                    firestoreRequestId = req.id
                )
            }
        }

        val allRequests = mergedRequestsBySender.values
            .sortedByDescending { it.timestampMillis }
        val incomingSenderIds = allRequests.map { it.senderId }.toSet()

        // Build People You May Know from backend directory + Firestore users
        val seenUsernames = mutableSetOf<String>()
        val seenIds = mutableSetOf<String>()
        val allSuggestions = mutableListOf<FriendSuggestionItem>()

        backendUsers.forEach { u ->
            val usernameKey = u.username.trim().lowercase()
            val firestoreMatch = firestoreUserMap[u.userId]
            val selfUsername = currentUserProfile.username.trim().lowercase()
            if (u.userId.isNotBlank() &&
                u.userId != currentUserProfile.userId &&
                u.userId != bundle.uid &&
                (usernameKey.isBlank() || usernameKey != selfUsername) &&
                u.userId !in confirmedFriendIds &&
                u.userId !in incomingSenderIds &&
                u.userId !in net.blockedIds &&
                u.userId !in local.dismissedIds &&
                u.accountStatus != "deactivated"
            ) {
                seenIds += u.userId
                if (usernameKey.isNotBlank()) seenUsernames += usernameKey
                val mutualCount = maxOf(
                    backendFriends.mutualCountsByUser[u.userId] ?: 0,
                    computeMutualCount(myNetworkIds, firestoreMatch?.friendIds ?: emptyList())
                )
                allSuggestions += FriendSuggestionItem(
                    userId = u.userId,
                    displayName = u.displayName.ifBlank { u.username }.ifBlank { "WeApp User" },
                    username = u.username,
                    photoUrl = u.photoUrl,
                    city = u.city,
                    countryFlag = u.countryFlag,
                    mutualFriendsCount = mutualCount,
                    isRequestSent = u.userId in outgoingReceiverIds,
                    pendingRequestsCount = firestoreMatch?.pendingRequestsCount ?: 0L,
                    isFirestoreBacked = firestoreMatch != null,
                    isBackendBacked = true
                )
            }
        }

        bundle.users.forEach { u ->
            val usernameKey = u.username.trim().lowercase()
            val alreadyIncluded = u.uid in seenIds ||
                (usernameKey.isNotBlank() && usernameKey in seenUsernames) ||
                (usernameKey.isNotBlank() && usernameKey == currentUserProfile.username.trim().lowercase())
            if (!alreadyIncluded &&
                u.uid != bundle.uid &&
                u.uid != currentUserProfile.userId &&
                u.uid !in confirmedFriendIds &&
                u.uid !in incomingSenderIds &&
                u.uid !in net.blockedIds &&
                u.uid !in local.dismissedIds
            ) {
                seenIds += u.uid
                if (usernameKey.isNotBlank()) seenUsernames += usernameKey
                val mutualCount = maxOf(
                    computeMutualCount(myNetworkIds, u.friendIds),
                    backendFriends.mutualCountsByUser[u.uid] ?: 0
                )
                allSuggestions += FriendSuggestionItem(
                    userId = u.uid,
                    displayName = u.displayName.ifBlank { u.username }.ifBlank { "WeApp User" },
                    username = u.username,
                    photoUrl = u.photoUrl,
                    city = u.city,
                    countryFlag = u.countryFlag,
                    mutualFriendsCount = mutualCount,
                    isRequestSent = u.uid in outgoingReceiverIds,
                    pendingRequestsCount = u.pendingRequestsCount,
                    isFirestoreBacked = true,
                    isBackendBacked = u.uid in backendUserMap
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
        viewModelScope.launch {
            _busyIds.update { it + request.requestId }
            try {
                var backendSuccess = false
                var backendFailure: Throwable? = null
                if (!request.backendRequestId.isNullOrBlank()) {
                    val res = repository.confirmBackendFriendRequest(request.backendRequestId)
                    backendSuccess = res.isSuccess
                    backendFailure = res.exceptionOrNull()
                }

                var firestoreSuccess = false
                var firestoreFailure: Throwable? = null
                if (!uid.isNullOrBlank() && !request.firestoreRequestId.isNullOrBlank()) {
                    val res = repository.confirmFriendRequest(
                        uid,
                        request.copy(requestId = request.firestoreRequestId)
                    )
                    firestoreSuccess = res.isSuccess
                    firestoreFailure = res.exceptionOrNull()
                }

                if (backendSuccess || firestoreSuccess) {
                    _handledRequestIds.update { it + request.requestId + request.senderId }
                    if (request.senderId !in followingIdsFlow.value) {
                        onSyncFollowWithBackend(request.senderId, request.senderName)
                    }
                    refreshBackendFriendState()
                    _toastMessage.tryEmit("You are now friends")
                } else {
                    val err = backendFailure ?: firestoreFailure
                    _toastMessage.tryEmit(
                        err?.localizedMessage ?: "Could not confirm friend request"
                    )
                }
            } finally {
                _busyIds.update { it - request.requestId }
            }
        }
    }

    fun deleteRequest(request: FriendRequestItem) {
        val uid = firebaseUidFlow.value
        viewModelScope.launch {
            _busyIds.update { it + request.requestId }
            try {
                var backendSuccess = false
                var backendFailure: Throwable? = null
                if (!request.backendRequestId.isNullOrBlank()) {
                    val res = repository.rejectBackendFriendRequest(request.backendRequestId)
                    backendSuccess = res.isSuccess
                    backendFailure = res.exceptionOrNull()
                }

                var firestoreSuccess = false
                var firestoreFailure: Throwable? = null
                if (!uid.isNullOrBlank() && !request.firestoreRequestId.isNullOrBlank()) {
                    val res = repository.deleteFriendRequest(
                        uid,
                        request.copy(requestId = request.firestoreRequestId)
                    )
                    firestoreSuccess = res.isSuccess
                    firestoreFailure = res.exceptionOrNull()
                }

                if (backendSuccess || firestoreSuccess) {
                    _handledRequestIds.update { it + request.requestId + request.senderId }
                    refreshBackendFriendState()
                } else {
                    val err = backendFailure ?: firestoreFailure
                    _toastMessage.tryEmit(
                        err?.localizedMessage ?: "Could not delete friend request"
                    )
                }
            } finally {
                _busyIds.update { it - request.requestId }
            }
        }
    }

    fun toggleAddFriend(suggestion: FriendSuggestionItem) {
        val uid = firebaseUidFlow.value
        val cancelling = suggestion.isRequestSent
        viewModelScope.launch {
            _busyIds.update { it + suggestion.userId }
            try {
                var backendSuccess = false
                var backendFailure: Throwable? = null
                if (suggestion.isBackendBacked || uid.isNullOrBlank()) {
                    val res = if (cancelling) {
                        repository.cancelBackendFriendRequest(suggestion.userId)
                    } else {
                        repository.sendBackendFriendRequest(suggestion.userId).map { }
                    }
                    backendSuccess = res.isSuccess
                    backendFailure = res.exceptionOrNull()
                }

                var firestoreSuccess = false
                var firestoreFailure: Throwable? = null
                if (!uid.isNullOrBlank() && suggestion.isFirestoreBacked) {
                    val res = if (cancelling) {
                        repository.cancelFriendRequest(uid, suggestion)
                    } else {
                        repository.sendFriendRequest(uid, currentUserProfile, suggestion)
                    }
                    firestoreSuccess = res.isSuccess
                    firestoreFailure = res.exceptionOrNull()
                }

                if (backendSuccess || firestoreSuccess) {
                    if (cancelling) {
                        _optimisticSentIds.update { it - suggestion.userId }
                        _optimisticCancelledIds.update { it + suggestion.userId }
                        _toastMessage.tryEmit("Friend request cancelled")
                    } else {
                        _optimisticCancelledIds.update { it - suggestion.userId }
                        _optimisticSentIds.update { it + suggestion.userId }
                        _toastMessage.tryEmit("Friend request sent")
                    }
                    refreshBackendFriendState()
                } else {
                    val err = backendFailure ?: firestoreFailure
                    _toastMessage.tryEmit(
                        err?.localizedMessage ?: if (cancelling) "Could not cancel request" else "Could not send friend request"
                    )
                }
            } finally {
                _busyIds.update { it - suggestion.userId }
            }
        }
    }

    fun removeSuggestion(userId: String) {
        _dismissedSuggestionIds.update { it + userId }
    }

    fun onGoogleLinkedRefresh() {
        refreshBackendFriendState()
        val uid = repository.currentFirebaseUid() ?: return
        viewModelScope.launch {
            repository.syncCurrentUserDirectoryProfile(uid, currentUserProfile)
        }
    }

    companion object {
        private const val TAG = "FindFriendViewModel"
    }
}
