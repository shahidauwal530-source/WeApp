package com.example.security

import android.app.Activity
import android.content.Context
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.MarkEmailVerifiedRequest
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
                val updatedUser = runCatching {
                    ApiClient.service().markEmailVerified(
                        MarkEmailVerifiedRequest(email = result.email)
                    ).user
                }.getOrNull() ?: currentUser.copy(
                    emailVerified = true,
                    emailVerifiedAt = System.currentTimeMillis()
                )
                FirebaseVerifyCodeResult.Success(updatedUser)
            }
            is EmailVerifyResult.Invalid -> {
                FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
            }
        }
    }

    suspend fun sendFirebaseSmsCode(
        activity: Activity,
        phoneE164: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        currentUser: PrivateUser
    ): FirebaseSmsSendResult {
        val normalizedPhone = phoneE164.trim()
        if (!normalizedPhone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            return FirebaseSmsSendResult.Error("Please enter a valid phone number with country code.")
        }
        if (!ensureFirebaseInitialized(activity)) {
            return FirebaseSmsSendResult.Error(
                "SMS verification requires google-services.json for Firebase project weapp-b149e."
            )
        }
        val auth = Firebase.auth

        return suspendCancellableCoroutine { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    auth.signInWithCredential(credential)
                        .addOnSuccessListener {
                            if (cont.isActive) {
                                val verifiedUser = currentUser.copy(
                                    emailVerified = true,
                                    emailVerifiedAt = System.currentTimeMillis()
                                )
                                cont.resume(FirebaseSmsSendResult.AutoVerified(verifiedUser))
                            }
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) {
                                cont.resume(
                                    FirebaseSmsSendResult.Error(
                                        exc.localizedMessage ?: "Unable to verify SMS code right now."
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
                    cont.resume(FirebaseSmsSendResult.Error(message))
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    if (cont.isActive) {
                        cont.resume(
                            FirebaseSmsSendResult.CodeSent(
                                verificationId = verificationId,
                                resendToken = token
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
                        FirebaseSmsSendResult.Error(
                            e.localizedMessage ?: "Unable to start SMS verification."
                        )
                    )
                }
            }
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
                    "SMS verification requires google-services.json for Firebase project weapp-b149e."
                )
            }
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            Firebase.auth.signInWithCredential(credential).awaitResult()
            val updatedUser = if (currentUser.email.isNotBlank()) {
                runCatching {
                    ApiClient.service().markEmailVerified(
                        MarkEmailVerifiedRequest(email = currentUser.email)
                    ).user
                }.getOrNull() ?: currentUser.copy(
                    emailVerified = true,
                    emailVerifiedAt = System.currentTimeMillis()
                )
            } else {
                currentUser.copy(
                    emailVerified = true,
                    emailVerifiedAt = System.currentTimeMillis()
                )
            }
            FirebaseVerifyCodeResult.Success(updatedUser)
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
        } catch (e: Exception) {
            FirebaseVerifyCodeResult.InvalidCode("Incorrect code, try again")
        }
    }
}
