package com.example.data

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.example.data.remote.ApiClient
import com.example.data.remote.BackendFriendRequestDto
import com.example.data.remote.FriendRequestActionResponse
import com.example.data.remote.SendFriendRequestBody
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

@Keep
@IgnoreExtraProperties
data class FirestoreUserProfile(
    val uid: String = "",
    val displayName: String = "",
    val username: String = "",
    val photoUrl: String = "",
    val city: String = "",
    val countryName: String = "",
    val countryFlag: String = "",
    val friendIds: List<String> = emptyList(),
    val pendingRequestsCount: Long = 0L,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreFriendRequest(
    val id: String = "",
    val senderId: String = "",
    val receiverId: String = "",
    val status: String = "pending",
    val senderName: String = "",
    val senderPhotoUrl: String = "",
    val receiverName: String = "",
    val receiverPhotoUrl: String = "",
    val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreFriendship(
    val id: String = "",
    val userIds: List<String> = emptyList(),
    val user1Id: String = "",
    val user2Id: String = "",
    val createdAt: Timestamp? = null
)

data class BackendFriendStateSnapshot(
    val confirmedFriendIds: Set<String> = emptySet(),
    val incomingRequests: List<BackendFriendRequestDto> = emptyList(),
    val outgoingRequestUserIds: Set<String> = emptySet(),
    val mutualCountsByUser: Map<String, Int> = emptyMap(),
    val isLoaded: Boolean = false
)

data class FriendRequestItem(
    val requestId: String,
    val senderId: String,
    val senderName: String,
    val senderPhotoUrl: String,
    val mutualFriendsCount: Int,
    val timestampMillis: Long,
    val backendRequestId: String? = null,
    val firestoreRequestId: String? = null
)

data class FriendSuggestionItem(
    val userId: String,
    val displayName: String,
    val username: String,
    val photoUrl: String,
    val city: String,
    val countryFlag: String,
    val mutualFriendsCount: Int,
    val isRequestSent: Boolean,
    val pendingRequestsCount: Long,
    val isFirestoreBacked: Boolean,
    val isBackendBacked: Boolean = false
)

class FindFriendRepository(context: Context) {
    private val appContext = context.applicationContext

    private val isFirebaseReady: Boolean
        get() = runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)

    private val db: FirebaseFirestore? by lazy {
        if (!isFirebaseReady) {
            null
        } else {
            runCatching {
                val dbId = appContext.getString(R.string.firestore_database_id)
                FirebaseFirestore.getInstance(dbId)
            }.getOrNull()
        }
    }

    fun currentFirebaseUid(): String? {
        if (!isFirebaseReady) return null
        return runCatching { Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() } }.getOrNull()
    }

    suspend fun fetchBackendFriendState(): Result<BackendFriendStateSnapshot> {
        return try {
            val res = ApiClient.service().getFriendsState()
            Result.success(
                BackendFriendStateSnapshot(
                    confirmedFriendIds = res.confirmedFriendIds.filter { it.isNotBlank() }.toSet(),
                    incomingRequests = res.incomingRequests,
                    outgoingRequestUserIds = res.outgoingRequestUserIds.filter { it.isNotBlank() }.toSet(),
                    mutualCountsByUser = res.mutualCountsByUser,
                    isLoaded = true
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun sendBackendFriendRequest(targetUserId: String): Result<FriendRequestActionResponse> {
        return try {
            val res = ApiClient.service().sendFriendRequest(SendFriendRequestBody(targetUserId))
            Result.success(res)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun cancelBackendFriendRequest(targetUserId: String): Result<Unit> {
        return try {
            ApiClient.service().cancelFriendRequest(targetUserId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun confirmBackendFriendRequest(requestId: String): Result<Unit> {
        return try {
            ApiClient.service().confirmFriendRequest(requestId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun rejectBackendFriendRequest(requestId: String): Result<Unit> {
        return try {
            ApiClient.service().rejectFriendRequest(requestId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    fun observeFirebaseUid(): Flow<String?> {
        if (!isFirebaseReady) return flowOf(null)
        return callbackFlow {
            val auth = runCatching { Firebase.auth }.getOrNull()
            if (auth == null) {
                trySend(null)
                close()
                return@callbackFlow
            }
            val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                trySend(firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() })
            }
            auth.addAuthStateListener(listener)
            trySend(auth.currentUser?.uid?.takeIf { it.isNotBlank() })
            awaitClose { auth.removeAuthStateListener(listener) }
        }
    }

    suspend fun syncCurrentUserDirectoryProfile(
        uid: String,
        profile: PrivateUser
    ): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        if (uid.isBlank()) return Result.success(Unit)
        val path = "$COLLECTION_USERS/$uid"
        return try {
            val payload = mapOf(
                "uid" to uid,
                "displayName" to profile.displayName.ifBlank { profile.username }.ifBlank { "WeApp User" },
                "username" to profile.username.ifBlank { uid.take(12) },
                "photoUrl" to profile.photoUrl,
                "city" to profile.city,
                "countryName" to profile.countryName,
                "countryFlag" to profile.countryFlag,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitTask(firestore.collection(COLLECTION_USERS).document(uid).set(payload, SetOptions.merge()))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUsersDirectory(currentUid: String): Flow<List<FirestoreUserProfile>> {
        val firestore = db ?: return flowOf(emptyList())
        if (currentUid.isBlank()) return flowOf(emptyList())
        return callbackFlow {
            val reg = firestore.collection(COLLECTION_USERS)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, COLLECTION_USERS)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.mapNotNull { parseUserProfile(it) }
                        ?.filter { it.uid.isNotBlank() && it.uid != currentUid }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { reg.remove() }
        }
    }

    fun observeIncomingRequests(currentUid: String): Flow<List<FirestoreFriendRequest>> {
        val firestore = db ?: return flowOf(emptyList())
        if (currentUid.isBlank()) return flowOf(emptyList())
        return callbackFlow {
            val reg = firestore.collection(COLLECTION_FRIEND_REQUESTS)
                .whereEqualTo("receiverId", currentUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, COLLECTION_FRIEND_REQUESTS)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.mapNotNull { parseFriendRequest(it) }
                        ?.filter { it.status == "pending" && it.senderId.isNotBlank() }
                        ?.sortedByDescending { it.timestamp?.toDate()?.time ?: 0L }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { reg.remove() }
        }
    }

    fun observeOutgoingPendingRequests(currentUid: String): Flow<List<FirestoreFriendRequest>> {
        val firestore = db ?: return flowOf(emptyList())
        if (currentUid.isBlank()) return flowOf(emptyList())
        return callbackFlow {
            val reg = firestore.collection(COLLECTION_FRIEND_REQUESTS)
                .whereEqualTo("senderId", currentUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, COLLECTION_FRIEND_REQUESTS)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.mapNotNull { parseFriendRequest(it) }
                        ?.filter { it.status == "pending" && it.receiverId.isNotBlank() }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { reg.remove() }
        }
    }

    fun observeFriends(currentUid: String): Flow<List<FirestoreFriendship>> {
        val firestore = db ?: return flowOf(emptyList())
        if (currentUid.isBlank()) return flowOf(emptyList())
        return callbackFlow {
            val reg = firestore.collection(COLLECTION_FRIENDS)
                .whereArrayContains("userIds", currentUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, COLLECTION_FRIENDS)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.mapNotNull { parseFriendship(it) }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { reg.remove() }
        }
    }

    suspend fun sendFriendRequest(
        senderUid: String,
        senderProfile: PrivateUser,
        target: FriendSuggestionItem
    ): Result<Unit> {
        val firestore = db ?: return Result.failure(IllegalStateException("Firebase is not configured"))
        if (senderUid.isBlank()) return Result.failure(IllegalStateException("Sign in with Google to sync friend requests"))
        if (target.userId.isBlank() || target.userId == senderUid) {
            return Result.failure(IllegalArgumentException("Invalid target user"))
        }

        val requestDocId = "${senderUid}_${target.userId}"
        val path = "$COLLECTION_FRIEND_REQUESTS/$requestDocId"
        return try {
            val payload = mapOf(
                "senderId" to senderUid,
                "receiverId" to target.userId,
                "status" to "pending",
                "senderName" to senderProfile.displayName.ifBlank { senderProfile.username }.ifBlank { "WeApp User" },
                "senderPhotoUrl" to senderProfile.photoUrl,
                "receiverName" to target.displayName,
                "receiverPhotoUrl" to target.photoUrl,
                "timestamp" to FieldValue.serverTimestamp()
            )
            awaitTask(firestore.collection(COLLECTION_FRIEND_REQUESTS).document(requestDocId).set(payload))

            if (target.isFirestoreBacked) {
                runCatching {
                    awaitTask(
                        firestore.collection(COLLECTION_USERS)
                            .document(target.userId)
                            .update("pendingRequestsCount", FieldValue.increment(1L))
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun cancelFriendRequest(
        senderUid: String,
        target: FriendSuggestionItem
    ): Result<Unit> {
        val firestore = db ?: return Result.failure(IllegalStateException("Firebase is not configured"))
        if (senderUid.isBlank()) return Result.failure(IllegalStateException("Sign in with Google to cancel request"))

        val requestDocId = "${senderUid}_${target.userId}"
        val path = "$COLLECTION_FRIEND_REQUESTS/$requestDocId"
        return try {
            awaitTask(firestore.collection(COLLECTION_FRIEND_REQUESTS).document(requestDocId).delete())
            if (target.isFirestoreBacked && target.pendingRequestsCount > 0L) {
                runCatching {
                    awaitTask(
                        firestore.collection(COLLECTION_USERS)
                            .document(target.userId)
                            .update("pendingRequestsCount", FieldValue.increment(-1L))
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun confirmFriendRequest(
        currentUid: String,
        request: FriendRequestItem
    ): Result<Unit> {
        val firestore = db ?: return Result.failure(IllegalStateException("Firebase is not configured"))
        if (currentUid.isBlank()) return Result.failure(IllegalStateException("Sign in with Google to confirm friends"))

        val reqPath = "$COLLECTION_FRIEND_REQUESTS/${request.requestId}"
        val sortedPair = listOf(request.senderId, currentUid).sorted()
        val friendshipDocId = "${sortedPair[0]}_${sortedPair[1]}"
        return try {
            awaitTask(
                firestore.collection(COLLECTION_FRIEND_REQUESTS)
                    .document(request.requestId)
                    .update(
                        mapOf(
                            "status" to "accepted",
                            "timestamp" to FieldValue.serverTimestamp()
                        )
                    )
            )
            awaitTask(
                firestore.collection(COLLECTION_FRIENDS)
                    .document(friendshipDocId)
                    .set(
                        mapOf(
                            "userIds" to sortedPair,
                            "user1Id" to sortedPair[0],
                            "user2Id" to sortedPair[1],
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
            )
            runCatching {
                awaitTask(
                    firestore.collection(COLLECTION_USERS)
                        .document(currentUid)
                        .update(
                            mapOf(
                                "friendIds" to FieldValue.arrayUnion(request.senderId),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqPath)
            Result.failure(e)
        }
    }

    suspend fun deleteFriendRequest(
        currentUid: String,
        request: FriendRequestItem
    ): Result<Unit> {
        val firestore = db ?: return Result.failure(IllegalStateException("Firebase is not configured"))
        if (currentUid.isBlank()) return Result.failure(IllegalStateException("Sign in with Google to manage requests"))

        val reqPath = "$COLLECTION_FRIEND_REQUESTS/${request.requestId}"
        return try {
            awaitTask(
                firestore.collection(COLLECTION_FRIEND_REQUESTS)
                    .document(request.requestId)
                    .update(
                        mapOf(
                            "status" to "rejected",
                            "timestamp" to FieldValue.serverTimestamp()
                        )
                    )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqPath)
            Result.failure(e)
        }
    }

    private fun parseUserProfile(doc: DocumentSnapshot): FirestoreUserProfile? {
        val data = doc.data ?: return null
        val uid = (data["uid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val rawFriends = (data["friendIds"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        return FirestoreUserProfile(
            uid = uid,
            displayName = (data["displayName"] as? String).orEmpty(),
            username = (data["username"] as? String).orEmpty(),
            photoUrl = (data["photoUrl"] as? String).orEmpty(),
            city = (data["city"] as? String).orEmpty(),
            countryName = (data["countryName"] as? String).orEmpty(),
            countryFlag = (data["countryFlag"] as? String).orEmpty(),
            friendIds = rawFriends,
            pendingRequestsCount = (data["pendingRequestsCount"] as? Number)?.toLong() ?: 0L,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private fun parseFriendRequest(doc: DocumentSnapshot): FirestoreFriendRequest? {
        val data = doc.data ?: return null
        return FirestoreFriendRequest(
            id = doc.id,
            senderId = (data["senderId"] as? String).orEmpty(),
            receiverId = (data["receiverId"] as? String).orEmpty(),
            status = (data["status"] as? String).orEmpty(),
            senderName = (data["senderName"] as? String).orEmpty(),
            senderPhotoUrl = (data["senderPhotoUrl"] as? String).orEmpty(),
            receiverName = (data["receiverName"] as? String).orEmpty(),
            receiverPhotoUrl = (data["receiverPhotoUrl"] as? String).orEmpty(),
            timestamp = doc.getTimestamp("timestamp", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private fun parseFriendship(doc: DocumentSnapshot): FirestoreFriendship? {
        val data = doc.data ?: return null
        val userIds = (data["userIds"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        return FirestoreFriendship(
            id = doc.id,
            userIds = userIds,
            user1Id = (data["user1Id"] as? String).orEmpty(),
            user2Id = (data["user2Id"] as? String).orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private suspend fun <T> awaitTask(task: com.google.android.gms.tasks.Task<T>): T =
        suspendCancellableCoroutine { cont ->
            task.addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }.addOnFailureListener { exc ->
                if (cont.isActive) cont.resumeWithException(exc)
            }
        }

    companion object {
        const val COLLECTION_USERS = "users"
        const val COLLECTION_FRIEND_REQUESTS = "friend_requests"
        const val COLLECTION_FRIENDS = "friends"

        fun formatMutualFriends(count: Int): String {
            return when {
                count <= 0 -> "0 mutual friends"
                count == 1 -> "1 mutual friend"
                else -> "$count mutual friends"
            }
        }
    }
}
