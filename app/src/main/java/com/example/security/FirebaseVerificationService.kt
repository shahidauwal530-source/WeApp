package com.example.security

import android.app.Activity
import android.content.Context
import com.example.data.GlobalCountries
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.MarkEmailVerifiedRequest
import com.example.data.remote.VerifyPhoneOtpRequest
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class FirebaseSmsSendResult {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken?
    ) : FirebaseSmsSendResult()

    data class AutoVerified(val user: PrivateUser) : FirebaseSmsSendResult()

    data class Error(val message: String) : FirebaseSmsSendResult()
}

sealed class FirebaseVerifyCodeResult {
    data class Success(val user: PrivateUser) : FirebaseVerifyCodeResult()
    data class InvalidCode(val message: String = "Incorrect code, try again") : FirebaseVerifyCodeResult()
    data class Error(val message: String) : FirebaseVerifyCodeResult()
}

object FirebaseVerificationService {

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

    suspend fun sendEmailVerificationCode(
        email: String,
        language: String = "en"
    ): EmailSendResult {
        return EmailVerificationService.sendVerification(
            email = email,
            language = language,
            purpose = "verify_email"
        )
    }

    suspend fun verifyEmailVerificationCode(
        email: String,
        code: String,
        currentUser: PrivateUser
    ): FirebaseVerifyCodeResult {
        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.length != 6) {
            return FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
        }
        return when (val result = EmailVerificationService.verifyOtpViaServer(email, cleanCode)) {
            is EmailVerifyResult.Verified -> {
                try {
                    val serverUser = ApiClient.withColdStartRetry {
                        ApiClient.service().markEmailVerified(
                            MarkEmailVerifiedRequest(
                                email = result.email,
                                verificationProof = result.verificationProof,
                                code = cleanCode
                            )
                        )
                    }.user
                    if (serverUser != null) {
                        FirebaseVerifyCodeResult.Success(serverUser)
                    } else {
                        FirebaseVerifyCodeResult.Error("Server did not return updated verified profile.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    FirebaseVerifyCodeResult.Error(
                        ApiClient.parseErrorMessage(e, "Failed to confirm email verification on server.")
                    )
                }
            }
            is EmailVerifyResult.Invalid -> {
                FirebaseVerifyCodeResult.InvalidCode(result.message.ifBlank { "Incorrect code, try again" })
            }
        }
    }

    suspend fun sendFirebaseSmsCode(
        activity: Activity,
        phoneE164: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        currentUser: PrivateUser
    ): FirebaseSmsSendResult {
        val digitsOnly = phoneE164.filter { it.isDigit() }
        val normalizedPhone = if (digitsOnly.length in 7..15) "+$digitsOnly" else phoneE164.trim()
        if (!normalizedPhone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            return FirebaseSmsSendResult.Error("Please enter a valid phone number with country code.")
        }
        if (!ensureFirebaseInitialized(activity)) {
            return FirebaseSmsSendResult.Error(
                "SMS verification requires google-services.json for Firebase project weapp-33ef6."
            )
        }
        val auth = Firebase.auth

        val autoVerifyToken = suspendCancellableCoroutine<Result<Any>> { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    auth.signInWithCredential(credential)
                        .addOnSuccessListener { result ->
                            val fbUser = result.user ?: auth.currentUser
                            if (fbUser == null) {
                                if (cont.isActive) {
                                    cont.resume(Result.success(FirebaseSmsSendResult.Error("Unable to complete SMS verification.")))
                                }
                                return@addOnSuccessListener
                            }
                            fbUser.getIdToken(false)
                                .addOnSuccessListener { tokenResult ->
                                    val idToken = tokenResult.token.orEmpty()
                                    if (!cont.isActive) return@addOnSuccessListener
                                    if (idToken.isBlank()) {
                                        cont.resume(Result.success(FirebaseSmsSendResult.Error("Unable to retrieve Firebase verification token.")))
                                    } else {
                                        cont.resume(Result.success(idToken))
                                    }
                                }
                                .addOnFailureListener { exc ->
                                    if (cont.isActive) {
                                        cont.resume(
                                            Result.success(
                                                FirebaseSmsSendResult.Error(
                                                    exc.localizedMessage ?: "Unable to verify SMS code right now."
                                                )
                                            )
                                        )
                                    }
                                }
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) {
                                cont.resume(
                                    Result.success(
                                        FirebaseSmsSendResult.Error(
                                            exc.localizedMessage ?: "Unable to verify SMS code right now."
                                        )
                                    )
                                )
                            }
                        }
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    if (!cont.isActive) return
                    val message = when (e) {
                        is FirebaseAuthInvalidCredentialsException ->
                            "Invalid phone number format. Please check your number."
                        is FirebaseTooManyRequestsException ->
                            "Too many SMS requests. Please wait a minute and try again."
                        is FirebaseAuthException ->
                            e.localizedMessage ?: "SMS verification is unavailable right now."
                        else ->
                            e.localizedMessage ?: "Failed to send SMS code. Please try again."
                    }
                    cont.resume(Result.success(FirebaseSmsSendResult.Error(message)))
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    if (cont.isActive) {
                        cont.resume(
                            Result.success(
                                FirebaseSmsSendResult.CodeSent(
                                    verificationId = verificationId,
                                    resendToken = token
                                )
                            )
                        )
                    }
                }
            }

            try {
                val builder = PhoneAuthOptions.newBuilder(auth)
                    .setPhoneNumber(normalizedPhone)
                    .setTimeout(60L, TimeUnit.SECONDS)
                    .setActivity(activity)
                    .setCallbacks(callbacks)

                if (resendToken != null) {
                    builder.setForceResendingToken(resendToken)
                }

                PhoneAuthProvider.verifyPhoneNumber(builder.build())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (cont.isActive) {
                    cont.resume(
                        Result.success(
                            FirebaseSmsSendResult.Error(
                                e.localizedMessage ?: "Unable to start SMS verification."
                            )
                        )
                    )
                }
            }
        }

        val outcome = autoVerifyToken.getOrNull()
        if (outcome is FirebaseSmsSendResult) {
            return outcome
        }
        val idToken = outcome as? String
            ?: return FirebaseSmsSendResult.Error("Unable to verify SMS code right now.")

        return when (val synced = syncVerifiedPhoneWithServer(activity, idToken, currentUser)) {
            is FirebaseVerifyCodeResult.Success -> FirebaseSmsSendResult.AutoVerified(synced.user)
            is FirebaseVerifyCodeResult.InvalidCode -> FirebaseSmsSendResult.Error(synced.message)
            is FirebaseVerifyCodeResult.Error -> FirebaseSmsSendResult.Error(synced.message)
        }
    }

    private suspend fun syncVerifiedPhoneWithServer(
        context: Context,
        idToken: String,
        currentUser: PrivateUser
    ): FirebaseVerifyCodeResult {
        return try {
            val country = GlobalCountries.byCode(currentUser.countryCode)
            val phoneRes = ApiClient.withColdStartRetry {
                ApiClient.service().verifyPhoneOtp(
                    VerifyPhoneOtpRequest(
                        phone = currentUser.phone,
                        code = "",
                        firebaseIdToken = idToken,
                        displayName = currentUser.displayName,
                        countryCode = country.code,
                        countryName = country.name,
                        countryFlag = country.flag,
                        state = currentUser.state.ifBlank { country.defaultState },
                        city = currentUser.city.ifBlank { country.defaultCity },
                        currencyCode = currentUser.currencyCode.ifBlank { country.currencyCode },
                        language = currentUser.language.ifBlank { "en" },
                        deviceName = ApiClient.currentDeviceName(),
                        deviceKey = ApiClient.currentDeviceKey()
                    )
                )
            }
            val serverUser = phoneRes.user
            if (phoneRes.token.isBlank() || serverUser == null) {
                FirebaseVerifyCodeResult.Error("Could not confirm phone verification with server.")
            } else {
                ApiClient.setTokens(phoneRes.resolvedAccessToken(), phoneRes.refreshToken)
                FirebaseAuthSyncService.ensureFirebaseUserLinkedWithBackend(
                    context = context,
                    backendToken = phoneRes.token,
                    user = serverUser,
                    firebaseIdToken = idToken
                )
                FirebaseAuthSyncService.syncDirectoryProfileIfSignedIn(context, serverUser)
                FirebaseVerifyCodeResult.Success(serverUser)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseVerifyCodeResult.Error(
                ApiClient.parseErrorMessage(e, "Failed to verify SMS code with server.")
            )
        }
    }

    suspend fun verifyFirebaseSmsCode(
        context: Context,
        verificationId: String,
        code: String,
        currentUser: PrivateUser
    ): FirebaseVerifyCodeResult {
        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.length != 6 || verificationId.isBlank()) {
            return FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
        }
        return try {
            if (!ensureFirebaseInitialized(context)) {
                return FirebaseVerifyCodeResult.Error(
                    "SMS verification requires google-services.json for Firebase project weapp-33ef6."
                )
            }
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            val authResult = Firebase.auth.signInWithCredential(credential).awaitResult()
            val firebaseUser = authResult.user ?: Firebase.auth.currentUser
                ?: return FirebaseVerifyCodeResult.Error("Firebase phone verification failed.")
            val idToken = firebaseUser.getIdToken(false).awaitResult().token.orEmpty()
            if (idToken.isBlank()) {
                return FirebaseVerifyCodeResult.Error("Unable to retrieve Firebase verification token.")
            }

            syncVerifiedPhoneWithServer(context, idToken, currentUser)
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
        } catch (e: Exception) {
            FirebaseVerifyCodeResult.Error(
                ApiClient.parseErrorMessage(e, "Failed to verify SMS code with server.")
            )
        }
    }
}
