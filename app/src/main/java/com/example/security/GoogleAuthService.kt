package com.example.security

import android.content.Context
import android.content.ContextWrapper
import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.data.CountryInfo
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.GoogleAuthRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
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
        return if (isValidClientId(fromSecrets)) fromSecrets else ""
    }

    fun isConfigured(): Boolean = isValidClientId(BuildConfig.GOOGLE_CLIENT_ID.trim())

    fun isConfigured(context: Context): Boolean = resolveClientId(context).isNotEmpty()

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
            val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(clientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInWithGoogleOption)
                .build()

            val result = credentialManager.getCredential(
                request = request,
                context = activity
            )

            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                runCatching {
                    if (FirebaseApp.getApps(activity.applicationContext).isEmpty()) {
                        FirebaseApp.initializeApp(activity.applicationContext)
                    }
                    if (FirebaseApp.getApps(activity.applicationContext).isNotEmpty()) {
                        suspendCancellableCoroutine { cont ->
                            Firebase.auth.signInWithCredential(
                                GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                            ).addOnCompleteListener {
                                if (cont.isActive) cont.resume(Unit)
                            }
                        }
                    }
                }
                val authResponse = ApiClient.service().googleAuth(
                    GoogleAuthRequest(
                        idToken = googleIdTokenCredential.idToken,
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
                )
                val user = authResponse.user
                if (authResponse.token.isBlank() || user == null) {
                    GoogleAuthOutcome.Failure("Unable to complete Google sign-in. Please try again.")
                } else {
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
        } catch (_: NoCredentialException) {
            GoogleAuthOutcome.Failure("No Google account found on this device. Please add a Google account or use Email / Phone.")
        } catch (_: GoogleIdTokenParsingException) {
            GoogleAuthOutcome.Failure("Could not verify Google account details. Please try again.")
        } catch (e: Exception) {
            GoogleAuthOutcome.Failure(
                ApiClient.parseErrorMessage(e, "Google Sign-In failed. Please try again.")
            )
        }
    }
}
