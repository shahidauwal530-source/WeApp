package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.data.CountryInfo
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.GoogleAuthRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed class GoogleAuthOutcome {
    data class Success(
        val token: String,
        val user: PrivateUser,
        val isNewUser: Boolean
    ) : GoogleAuthOutcome()

    data object Cancelled : GoogleAuthOutcome()
    data class Failure(val message: String) : GoogleAuthOutcome()
}

object GoogleAuthService {

    private const val TAG = "GoogleAuthService"
    private const val WEAPP_WEB_CLIENT_ID =
        "492612351171-o7qugtl16qmh5cfc5i5uvp3jlmmj13nh.apps.googleusercontent.com"

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun isValidClientId(clientId: String): Boolean =
        clientId.isNotEmpty() &&
            !clientId.startsWith("YOUR_", ignoreCase = true) &&
            !clientId.startsWith("MY_", ignoreCase = true) &&
            clientId.endsWith(".apps.googleusercontent.com")

    fun resolveClientId(context: Context): String {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId != 0) {
            val fromGoogleServices = runCatching { context.getString(resId).trim() }.getOrDefault("")
            if (isValidClientId(fromGoogleServices)) {
                return fromGoogleServices
            }
        }
        val fromSecrets = BuildConfig.GOOGLE_CLIENT_ID.trim()
        if (isValidClientId(fromSecrets)) {
            return fromSecrets
        }
        return WEAPP_WEB_CLIENT_ID
    }

    fun isConfigured(): Boolean = true

    fun isConfigured(context: Context): Boolean = resolveClientId(context).isNotEmpty()

    suspend fun clearGoogleCredentialState(context: Context) {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
        runCatching {
            if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
                Firebase.auth.signOut()
            }
        }
    }

    private suspend fun requestGoogleCredential(
        credentialManager: CredentialManager,
        activity: Activity,
        clientId: String
    ): GetCredentialResponse {
        // Note: Do NOT pass an unused random nonce here. Passing an unverified nonce
        // causes mismatches with Firebase Auth / Play Services on several Android versions.
        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(clientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        return try {
            credentialManager.getCredential(
                request = primaryRequest,
                context = activity
            )
        } catch (primaryError: CancellationException) {
            throw primaryError
        } catch (primaryError: GetCredentialCancellationException) {
            throw primaryError
        } catch (primaryError: GetCredentialInterruptedException) {
            throw primaryError
        } catch (primaryError: GetCredentialException) {
            Log.w(TAG, "Primary GetSignInWithGoogleOption failed: ${primaryError.type} / ${primaryError.errorMessage}")
            // Fallback to GetGoogleIdOption (works reliably on wider Play Services & multi-account setups)
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(false)
                .build()
            val fallbackRequest = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            try {
                credentialManager.getCredential(
                    request = fallbackRequest,
                    context = activity
                )
            } catch (fallbackError: CancellationException) {
                throw fallbackError
            } catch (fallbackError: GetCredentialCancellationException) {
                throw fallbackError
            } catch (fallbackError: GetCredentialException) {
                Log.w(TAG, "Fallback GetGoogleIdOption failed: ${fallbackError.type} / ${fallbackError.errorMessage}")
                throw if (fallbackError is NoCredentialException && primaryError !is NoCredentialException) {
                    primaryError
                } else {
                    fallbackError
                }
            }
        }
    }

    suspend fun signInWithGoogle(
        context: Context,
        country: CountryInfo,
        language: String
    ): GoogleAuthOutcome {
        val activity = context.findActivity()
            ?: return GoogleAuthOutcome.Failure("Unable to launch Google Sign-In from this screen.")

        val clientId = resolveClientId(activity)
        if (clientId.isEmpty()) {
            return GoogleAuthOutcome.Failure(
                "Google Sign-In needs default_web_client_id in google-services.json or GOOGLE_CLIENT_ID configured."
            )
        }

        return try {
            val credentialManager = CredentialManager.create(activity)
            val result = requestGoogleCredential(
                credentialManager = credentialManager,
                activity = activity,
                clientId = clientId
            )

            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val googleIdToken = googleIdTokenCredential.idToken

                // Authenticate with WeApp backend FIRST using the Google ID token directly
                // so Sign In / Sign Up never stalls waiting on Firebase Auth linking.
                val googleRequest = GoogleAuthRequest(
                    idToken = googleIdToken,
                    firebaseIdToken = "",
                    countryCode = country.code,
                    countryName = country.name,
                    countryFlag = country.flag,
                    state = country.defaultState,
                    city = country.defaultCity,
                    currencyCode = country.currencyCode,
                    language = language,
                    deviceName = ApiClient.currentDeviceName(),
                    deviceKey = ApiClient.currentDeviceKey()
                )

                val authResponse = ApiClient.withColdStartRetry {
                    ApiClient.service().googleAuth(googleRequest)
                }

                val user = authResponse.user
                if (authResponse.resolvedAccessToken().isBlank() || user == null) {
                    GoogleAuthOutcome.Failure("Unable to complete Google sign-in. Please try again.")
                } else {
                    ApiClient.setTokens(authResponse.resolvedAccessToken(), authResponse.refreshToken)

                    // Best-effort Firebase Auth & directory sync (short timeout, never blocks success)
                    withContext(Dispatchers.IO) {
                        withTimeoutOrNull(4_000L) {
                            runCatching {
                                if (FirebaseApp.getApps(activity.applicationContext).isEmpty()) {
                                    FirebaseApp.initializeApp(activity.applicationContext)
                                }
                                if (FirebaseApp.getApps(activity.applicationContext).isNotEmpty()) {
                                    suspendCancellableCoroutine { cont ->
                                        Firebase.auth.signInWithCredential(
                                            GoogleAuthProvider.getCredential(googleIdToken, null)
                                        ).addOnCompleteListener {
                                            if (cont.isActive) cont.resume(Unit)
                                        }
                                    }
                                    val fbToken = FirebaseAuthSyncService.currentFirebaseIdToken(activity)
                                    if (fbToken.isNotBlank()) {
                                        FirebaseAuthSyncService.ensureFirebaseUserLinkedWithBackend(
                                            context = activity,
                                            backendToken = authResponse.token,
                                            user = user,
                                            firebaseIdToken = fbToken
                                        )
                                    }
                                    FirebaseAuthSyncService.syncDirectoryProfileIfSignedIn(activity, user)
                                }
                            }
                        }
                    }

                    GoogleAuthOutcome.Success(
                        token = authResponse.token,
                        user = user,
                        isNewUser = authResponse.isNewUser
                    )
                }
            } else {
                GoogleAuthOutcome.Failure("Unexpected credential type received from Google.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            GoogleAuthOutcome.Cancelled
        } catch (_: GetCredentialInterruptedException) {
            GoogleAuthOutcome.Failure("Google Sign-In was interrupted. Please try again.")
        } catch (_: NoCredentialException) {
            GoogleAuthOutcome.Failure(
                "No Google account found on this device. Add a Google account in device Settings or sign in with Email / Phone."
            )
        } catch (_: GetCredentialProviderConfigurationException) {
            GoogleAuthOutcome.Failure(
                "Google Play Services is unavailable or needs updating on this device. Please update Google Play Services or use Email / Phone."
            )
        } catch (_: GetCredentialUnsupportedException) {
            GoogleAuthOutcome.Failure(
                "Google Sign-In is not supported on this device. Please sign in with Email or Phone."
            )
        } catch (_: GoogleIdTokenParsingException) {
            GoogleAuthOutcome.Failure("Could not verify Google account details. Please try again.")
        } catch (e: GetCredentialException) {
            val detail = listOfNotNull(
                e.errorMessage?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                e.message?.trim()?.takeIf { it.isNotEmpty() },
                e.type.takeIf { it.isNotBlank() }
            ).firstOrNull().orEmpty()
            Log.e(TAG, "GetCredentialException: type=${e.type} msg=${e.errorMessage}", e)
            val message = when {
                detail.contains("28436") || detail.contains("temporarily", ignoreCase = true) -> {
                    "Google Sign-In is cooling down briefly after dismissing. Wait a moment and try again, or use Email / Phone."
                }
                detail.contains("reauth", ignoreCase = true) ||
                    detail.contains("developer", ignoreCase = true) ||
                    detail.contains("28444") ||
                    detail.contains("[10]") ||
                    detail.equals("10") -> {
                    "Google Sign-In config error ($detail). Confirm Google Sign-In is enabled and this build's SHA-1 is added in Firebase Console for com.shahid.weapp."
                }
                detail.isNotBlank() -> detail
                else -> "Google Sign-In could not be completed. Please try again."
            }
            GoogleAuthOutcome.Failure(message)
        } catch (e: Exception) {
            Log.e(TAG, "Google sign-in backend/unexpected error", e)
            GoogleAuthOutcome.Failure(
                ApiClient.parseErrorMessage(e, "Google Sign-In failed. Please try again.")
            )
        }
    }

    suspend fun linkFirebaseWithGoogle(context: Context): Result<Unit> {
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Unable to launch Google Sign-In from this screen."))
        val clientId = resolveClientId(activity)
        if (clientId.isEmpty()) {
            return Result.failure(IllegalStateException("Google Client ID is not configured."))
        }
        return try {
            val credentialManager = CredentialManager.create(activity)
            val result = requestGoogleCredential(credentialManager, activity, clientId)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                if (FirebaseApp.getApps(activity.applicationContext).isEmpty()) {
                    FirebaseApp.initializeApp(activity.applicationContext)
                }
                if (FirebaseApp.getApps(activity.applicationContext).isEmpty()) {
                    return Result.failure(IllegalStateException("Firebase is not initialized in this build."))
                }
                val authErr = suspendCancellableCoroutine<Throwable?> { cont ->
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                        .addOnSuccessListener { if (cont.isActive) cont.resume(null) }
                        .addOnFailureListener { exc -> if (cont.isActive) cont.resume(exc) }
                }
                if (authErr != null) Result.failure(authErr) else Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Unexpected credential type returned by Google."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Google Sign-In cancelled"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Google Sign-In failed", e))
        }
    }
}
