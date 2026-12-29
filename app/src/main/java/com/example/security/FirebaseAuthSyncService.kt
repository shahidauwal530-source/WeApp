package com.example.security

import android.content.Context
import com.example.data.CountryInfo
import com.example.data.FindFriendRepository
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.SyncUserRequest
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class DirectFirebaseAuthOutcome {
    data class Success(val token: String, val user: PrivateUser) : DirectFirebaseAuthOutcome()
    data object NotApplicable : DirectFirebaseAuthOutcome()
    data class Failure(val message: String) : DirectFirebaseAuthOutcome()
}

object FirebaseAuthSyncService {

    private fun ensureFirebaseInitialized(context: Context): Boolean {
        val appContext = context.applicationContext
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }
        return FirebaseApp.getApps(appContext).isNotEmpty()
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    suspend fun currentFirebaseIdToken(context: Context, forceRefresh: Boolean = false): String {
        if (!ensureFirebaseInitialized(context)) return ""
        val fbUser = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return ""
        return withTimeoutOrNull(4_000L) {
            runCatching { fbUser.getIdToken(forceRefresh).awaitResult().token.orEmpty() }.getOrDefault("")
        }.orEmpty()
    }

    private suspend fun updateFirebaseDisplayName(fbUser: FirebaseUser, displayName: String) {
        val cleanName = displayName.trim()
        if (cleanName.isBlank() || fbUser.displayName == cleanName) return
        runCatching {
            val request = UserProfileChangeRequest.Builder()
                .setDisplayName(cleanName)
                .build()
            fbUser.updateProfile(request).awaitResult()
        }
    }

    private suspend fun syncFirebaseUserWithBackend(
        fbUser: FirebaseUser,
        user: PrivateUser,
        country: CountryInfo? = null,
        language: String? = null
    ): Pair<String, PrivateUser?> {
        val idToken = withTimeoutOrNull(4_000L) {
            runCatching { fbUser.getIdToken(false).awaitResult().token.orEmpty() }.getOrDefault("")
        }.orEmpty()
        if (idToken.isBlank()) return "" to null

        val syncedResponse = withTimeoutOrNull(6_000L) {
            runCatching {
                ApiClient.service().syncFirebaseUser(
                    bearerFirebaseToken = "Bearer $idToken",
                    body = SyncUserRequest(
                        name = user.displayName,
                        displayName = user.displayName,
                        username = user.username,
                        photoUrl = user.photoUrl,
                        country = user.countryName.ifBlank { country?.name ?: "United States" },
                        countryName = user.countryName.ifBlank { country?.name ?: "United States" },
                        countryCode = user.countryCode.ifBlank { country?.code ?: "US" },
                        countryFlag = user.countryFlag.ifBlank { country?.flag ?: "🇺🇸" },
                        city = user.city.ifBlank { country?.defaultCity ?: "New York" },
                        language = user.language.ifBlank { language ?: "en" },
                        currency = user.currencyCode.ifBlank { country?.currencyCode ?: "USD" },
                        currencyCode = user.currencyCode.ifBlank { country?.currencyCode ?: "USD" }
                    )
                )
            }.getOrNull()
        }
        return idToken to syncedResponse?.user
    }

    suspend fun syncSignUpWithFirebase(
        context: Context,
        backendToken: String,
        email: String,
        password: String,
        user: PrivateUser,
        customToken: String = ""
    ) {
        if (!ensureFirebaseInitialized(context)) return
        val cleanEmail = email.trim().lowercase()
        val auth = runCatching { Firebase.auth }.getOrNull() ?: return

        withTimeoutOrNull(8_000L) {
            try {
                var fbUser: FirebaseUser? = null
                if (cleanEmail.isNotBlank() && password.isNotBlank()) {
                    try {
                        fbUser = auth.createUserWithEmailAndPassword(cleanEmail, password).awaitResult().user
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: FirebaseAuthUserCollisionException) {
                        fbUser = runCatching {
                            auth.signInWithEmailAndPassword(cleanEmail, password).awaitResult().user
                        }.getOrNull()
                    } catch (_: FirebaseAuthException) {
                        // Fall through to customToken if Email/Password provider or collision occurred
                    }
                }
                if (fbUser == null && customToken.isNotBlank()) {
                    fbUser = runCatching {
                        auth.signInWithCustomToken(customToken).awaitResult().user
                    }.getOrNull()
                    if (fbUser != null && password.isNotBlank()) {
                        runCatching { fbUser.updatePassword(password).awaitResult() }
                    }
                }
                fbUser = fbUser ?: auth.currentUser
                if (fbUser != null) {
                    updateFirebaseDisplayName(fbUser, user.displayName)
                    if (cleanEmail.isNotBlank()) {
                        syncFirebaseUserWithBackend(fbUser, user)
                    }
                    FindFriendRepository(context.applicationContext)
                        .syncCurrentUserDirectoryProfile(fbUser.uid, user)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                // Keep registration flow resilient even if Firebase secondary sync fails offline
            } finally {
                if (backendToken.isNotBlank()) {
                    ApiClient.setAuthToken(backendToken)
                }
            }
        }
    }

    suspend fun syncSignInWithFirebase(
        context: Context,
        backendToken: String,
        password: String,
        user: PrivateUser,
        customToken: String = ""
    ) {
        if (!ensureFirebaseInitialized(context)) return
        val cleanEmail = user.email.trim().lowercase()
        val auth = runCatching { Firebase.auth }.getOrNull() ?: return

        withTimeoutOrNull(8_000L) {
            try {
                var fbUser: FirebaseUser? = null
                if (cleanEmail.isNotBlank() && password.isNotBlank()) {
                    try {
                        fbUser = auth.signInWithEmailAndPassword(cleanEmail, password).awaitResult().user
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: FirebaseAuthInvalidUserException) {
                        // Legacy MongoDB account without Firebase Auth user yet -> auto-provision in Firebase Auth
                        fbUser = runCatching {
                            auth.createUserWithEmailAndPassword(cleanEmail, password).awaitResult().user
                        }.getOrNull()
                    } catch (_: FirebaseAuthInvalidCredentialsException) {
                        if (customToken.isNotBlank()) {
                            fbUser = runCatching {
                                auth.signInWithCustomToken(customToken).awaitResult().user
                            }.getOrNull()
                            if (fbUser != null) {
                                runCatching { fbUser.updatePassword(password).awaitResult() }
                            }
                        }
                    } catch (_: FirebaseAuthException) {
                        // Custom token fallback below
                    }
                }

                if (fbUser == null && customToken.isNotBlank()) {
                    fbUser = runCatching {
                        auth.signInWithCustomToken(customToken).awaitResult().user
                    }.getOrNull()
                }

                val existingFbUser = fbUser ?: auth.currentUser?.takeIf { current ->
                    val currentEmail = current.email?.trim()?.lowercase().orEmpty()
                    val matchesEmail = cleanEmail.isNotBlank() && currentEmail == cleanEmail
                    val matchesUid = user.firebaseUid.isNotBlank() && current.uid == user.firebaseUid
                    matchesEmail || matchesUid
                }

                if (existingFbUser != null) {
                    updateFirebaseDisplayName(existingFbUser, user.displayName)
                    if (cleanEmail.isNotBlank()) {
                        syncFirebaseUserWithBackend(existingFbUser, user)
                    }
                    FindFriendRepository(context.applicationContext)
                        .syncCurrentUserDirectoryProfile(existingFbUser.uid, user)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                // Keep Sign In resilient
            } finally {
                if (backendToken.isNotBlank()) {
                    ApiClient.setAuthToken(backendToken)
                }
            }
        }
    }

    suspend fun tryDirectFirebaseEmailSignInAndSync(
        context: Context,
        email: String,
        password: String,
        country: CountryInfo,
        language: String
    ): DirectFirebaseAuthOutcome {
        val cleanEmail = email.trim().lowercase()
        if (!cleanEmail.contains("@") || password.isBlank()) {
            return DirectFirebaseAuthOutcome.NotApplicable
        }
        if (!ensureFirebaseInitialized(context)) {
            return DirectFirebaseAuthOutcome.NotApplicable
        }
        val auth = runCatching { Firebase.auth }.getOrNull() ?: return DirectFirebaseAuthOutcome.NotApplicable

        return try {
            val authResult = auth.signInWithEmailAndPassword(cleanEmail, password).awaitResult()
            val fbUser = authResult.user ?: auth.currentUser
                ?: return DirectFirebaseAuthOutcome.NotApplicable
            val idToken = fbUser.getIdToken(false).awaitResult().token.orEmpty()
            if (idToken.isBlank()) {
                return DirectFirebaseAuthOutcome.Failure("Unable to retrieve Firebase session token.")
            }

            val syncResponse = ApiClient.withColdStartRetry {
                ApiClient.service().syncFirebaseUser(
                    bearerFirebaseToken = "Bearer $idToken",
                    body = SyncUserRequest(
                        name = fbUser.displayName.orEmpty(),
                        displayName = fbUser.displayName.orEmpty(),
                        username = cleanEmail.substringBefore("@"),
                        photoUrl = fbUser.photoUrl?.toString().orEmpty(),
                        country = country.name,
                        countryName = country.name,
                        countryCode = country.code,
                        countryFlag = country.flag,
                        city = country.defaultCity,
                        language = language,
                        currency = country.currencyCode,
                        currencyCode = country.currencyCode
                    )
                )
            }
            val syncedUser = syncResponse.user
                ?: return DirectFirebaseAuthOutcome.Failure("Could not sync your Firebase account with WeApp server.")
            val sessionToken = syncResponse.resolvedAccessToken().ifBlank { idToken }
            ApiClient.setTokens(sessionToken, syncResponse.refreshToken)
            FindFriendRepository(context.applicationContext)
                .syncCurrentUserDirectoryProfile(fbUser.uid, syncedUser)

            DirectFirebaseAuthOutcome.Success(token = sessionToken, user = syncedUser)
        } catch (c: CancellationException) {
            throw c
        } catch (_: FirebaseAuthInvalidUserException) {
            DirectFirebaseAuthOutcome.NotApplicable
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            DirectFirebaseAuthOutcome.NotApplicable
        } catch (e: Exception) {
            DirectFirebaseAuthOutcome.Failure(
                ApiClient.parseErrorMessage(e, "Failed to sync Firebase account with WeApp server.")
            )
        }
    }

    suspend fun ensureFirebaseUserLinkedWithBackend(
        context: Context,
        backendToken: String,
        user: PrivateUser,
        firebaseIdToken: String
    ) {
        if (firebaseIdToken.isBlank() || backendToken.isBlank()) return
        val currentFbUid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull().orEmpty()
        if (currentFbUid.isNotBlank() && user.firebaseUid == currentFbUid) return
        withTimeoutOrNull(5_000L) {
            runCatching {
                ApiClient.service().syncFirebaseUser(
                    bearerFirebaseToken = "Bearer $firebaseIdToken",
                    body = SyncUserRequest(
                        name = user.displayName,
                        displayName = user.displayName,
                        username = user.username,
                        photoUrl = user.photoUrl,
                        country = user.countryName.ifBlank { "United States" },
                        countryName = user.countryName.ifBlank { "United States" },
                        countryCode = user.countryCode.ifBlank { "US" },
                        countryFlag = user.countryFlag.ifBlank { "🇺🇸" },
                        city = user.city.ifBlank { "New York" },
                        language = user.language.ifBlank { "en" },
                        currency = user.currencyCode.ifBlank { "USD" },
                        currencyCode = user.currencyCode.ifBlank { "USD" }
                    )
                )
            }
            ApiClient.setAuthToken(backendToken)
        }
    }

    suspend fun syncDirectoryProfileIfSignedIn(context: Context, user: PrivateUser) {
        if (!ensureFirebaseInitialized(context)) return
        val fbUser = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return
        val emailMatches = user.email.isBlank() ||
            fbUser.email.isNullOrBlank() ||
            fbUser.email.equals(user.email, ignoreCase = true)
        val phoneMatches = user.phone.isBlank() ||
            fbUser.phoneNumber.isNullOrBlank() ||
            fbUser.phoneNumber == user.phone
        val uidMatches = user.firebaseUid.isBlank() || fbUser.uid == user.firebaseUid
        if (!uidMatches && !emailMatches && !phoneMatches) return

        withTimeoutOrNull(5_000L) {
            runCatching {
                FindFriendRepository(context.applicationContext)
                    .syncCurrentUserDirectoryProfile(fbUser.uid, user)
            }
        }
    }

    suspend fun updateCurrentFirebasePassword(context: Context, newPassword: String) {
        if (newPassword.isBlank() || !ensureFirebaseInitialized(context)) return
        val fbUser = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return
        withTimeoutOrNull(5_000L) {
            runCatching { fbUser.updatePassword(newPassword).awaitResult() }
        }
    }

    suspend fun updateCurrentFirebasePasswordIfInitialized(newPassword: String) {
        if (newPassword.isBlank()) return
        val fbUser = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return
        withTimeoutOrNull(5_000L) {
            runCatching { fbUser.updatePassword(newPassword).awaitResult() }
        }
    }

    suspend fun deleteCurrentFirebaseUserIfMatching(context: Context, email: String = "") {
        if (!ensureFirebaseInitialized(context)) return
        val auth = runCatching { Firebase.auth }.getOrNull() ?: return
        val fbUser = auth.currentUser ?: return
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isNotBlank() && !fbUser.email.equals(cleanEmail, ignoreCase = true)) {
            return
        }
        withTimeoutOrNull(5_000L) {
            runCatching { fbUser.delete().awaitResult() }
            runCatching { auth.signOut() }
        }
    }

    suspend fun deleteCurrentFirebaseUserIfInitialized() {
        val auth = runCatching { Firebase.auth }.getOrNull() ?: return
        val fbUser = auth.currentUser ?: return
        withTimeoutOrNull(5_000L) {
            runCatching { fbUser.delete().awaitResult() }
            runCatching { auth.signOut() }
        }
    }
}
