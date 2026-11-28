package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed class PhoneSendEvent {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken,
        val e164Phone: String
    ) : PhoneSendEvent()

    data class AutoVerified(
        val credential: PhoneAuthCredential,
        val e164Phone: String
    ) : PhoneSendEvent()

    data class Failed(val message: String) : PhoneSendEvent()
}

object PhoneVerificationService {

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun formatE164Phone(dialCode: String, rawPhoneDigits: String): String {
        val cleanDial = dialCode.filter { it.isDigit() }
        val cleanRaw = rawPhoneDigits.trim()
        if (cleanRaw.startsWith("+")) {
            val digits = cleanRaw.filter { it.isDigit() }
            return if (digits.length >= 7) "+$digits" else ""
        }
        val digitsOnly = cleanRaw.filter { it.isDigit() }.trimStart('0')
        if (digitsOnly.length < 7 || cleanDial.isEmpty()) return ""
        return if (digitsOnly.startsWith(cleanDial) && digitsOnly.length >= cleanDial.length + 7) {
            "+$digitsOnly"
        } else {
            "+$cleanDial$digitsOnly"
        }
    }

    fun maskPhoneNumber(e164Phone: String): String {
        val clean = e164Phone.trim()
        if (clean.length <= 6) return clean
        val prefix = clean.take(4)
        val suffix = clean.takeLast(4)
        return "$prefix •••• $suffix"
    }

    fun sendSmsVerificationCode(
        activity: Activity,
        e164Phone: String,
        resendToken: PhoneAuthProvider.ForceResendingToken?,
        onEvent: (PhoneSendEvent) -> Unit
    ) {
        if (!e164Phone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            onEvent(PhoneSendEvent.Failed("Enter a valid international phone number (e.g. +2348012345678)."))
            return
        }
        try {
            val auth = Firebase.auth
            val builder = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(e164Phone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(
                    object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                            onEvent(PhoneSendEvent.AutoVerified(credential, e164Phone))
                        }

                        override fun onVerificationFailed(e: FirebaseException) {
                            val friendly = when {
                                e.message?.contains("TOO_SHORT", ignoreCase = true) == true ->
                                    "Phone number is too short for SMS verification."
                                e.message?.contains("INVALID_PHONE_NUMBER", ignoreCase = true) == true ->
                                    "Invalid phone number format. Check your country dial code and number."
                                e.message?.contains("QUOTA_EXCEEDED", ignoreCase = true) == true ||
                                    e.message?.contains("TOO_MANY_REQUESTS", ignoreCase = true) == true ->
                                    "Too many SMS requests. Please wait a bit before trying again."
                                else -> e.localizedMessage ?: "Unable to send SMS verification code."
                            }
                            onEvent(PhoneSendEvent.Failed(friendly))
                        }

                        override fun onCodeSent(
                            verificationId: String,
                            token: PhoneAuthProvider.ForceResendingToken
                        ) {
                            onEvent(PhoneSendEvent.CodeSent(verificationId, token, e164Phone))
                        }
                    }
                )
            if (resendToken != null) {
                builder.setForceResendingToken(resendToken)
            }
            PhoneAuthProvider.verifyPhoneNumber(builder.build())
        } catch (e: Exception) {
            onEvent(PhoneSendEvent.Failed(e.localizedMessage ?: "Failed to start SMS verification."))
        }
    }

    suspend fun verifySmsCode(
        verificationId: String,
        sixDigitCode: String
    ): Result<Unit> {
        val clean = sixDigitCode.trim()
        if (!clean.matches(Regex("^\\d{6}$"))) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit code sent via SMS."))
        }
        if (verificationId.isBlank()) {
            return Result.failure(IllegalStateException("Request an SMS verification code first."))
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, clean)
        return verifyPhoneCredential(credential)
    }

    suspend fun verifyPhoneCredential(credential: PhoneAuthCredential): Result<Unit> {
        val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
        if (currentUser == null) {
            return try {
                Firebase.auth.signInWithCredential(credential).await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(IllegalStateException(friendlyPhoneVerifyError(e)))
            }
        }
        return try {
            currentUser.linkWithCredential(credential).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthUserCollisionException) {
            if (e.errorCode == "ERROR_PROVIDER_ALREADY_LINKED") {
                try {
                    currentUser.updatePhoneNumber(credential).await()
                    Result.success(Unit)
                } catch (updateErr: CancellationException) {
                    throw updateErr
                } catch (updateErr: Exception) {
                    Result.failure(
                        IllegalStateException(
                            friendlyPhoneVerifyError(updateErr)
                        )
                    )
                }
            } else {
                Result.failure(
                    IllegalStateException("This phone number is already verified on another account.")
                )
            }
        } catch (e: FirebaseAuthException) {
            if (e.errorCode == "ERROR_PROVIDER_ALREADY_LINKED") {
                try {
                    currentUser.updatePhoneNumber(credential).await()
                    Result.success(Unit)
                } catch (updateErr: CancellationException) {
                    throw updateErr
                } catch (updateErr: Exception) {
                    Result.failure(IllegalStateException(friendlyPhoneVerifyError(updateErr)))
                }
            } else {
                Result.failure(IllegalStateException(friendlyPhoneVerifyError(e)))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(friendlyPhoneVerifyError(e)))
        }
    }

    private fun friendlyPhoneVerifyError(e: Exception): String {
        val code = (e as? FirebaseAuthException)?.errorCode.orEmpty()
        return when {
            code == "ERROR_INVALID_VERIFICATION_CODE" ||
                e.message?.contains("INVALID_CODE", ignoreCase = true) == true ->
                "Incorrect 6-digit SMS code. Please check the message and try again."
            code == "ERROR_SESSION_EXPIRED" ||
                e.message?.contains("SESSION_EXPIRED", ignoreCase = true) == true ->
                "This SMS verification code expired. Tap Resend to get a new code."
            else -> e.localizedMessage ?: "Phone verification failed. Please check the 6-digit code."
        }
    }
}
