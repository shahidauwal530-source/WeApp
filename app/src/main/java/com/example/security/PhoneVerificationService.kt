package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.example.data.CountryInfo
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class PhoneSendEvent {
    data class CodeSent(
        val e164Phone: String,
        val cooldownSeconds: Int = 60,
        val expiresMinutes: Int = 5
    ) : PhoneSendEvent()

    data class AutoVerified(
        val e164Phone: String,
        val firebaseIdToken: String
    ) : PhoneSendEvent()

    data class Failed(val message: String, val cooldownSeconds: Int? = null) : PhoneSendEvent()
}

sealed class PhoneVerifyOutcome {
    data class Verified(
        val token: String,
        val user: PrivateUser,
        val isNewUser: Boolean
    ) : PhoneVerifyOutcome()

    data class Failed(val message: String) : PhoneVerifyOutcome()
}

object PhoneVerificationService {

    private val verificationIds = ConcurrentHashMap<String, String>()
    private val resendTokens = ConcurrentHashMap<String, PhoneAuthProvider.ForceResendingToken>()

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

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

    fun formatE164Phone(dialCode: String, rawPhoneDigits: String): String {
        val cleanDial = dialCode.filter { it.isDigit() }.trimStart('0')
        val cleanRaw = rawPhoneDigits.trim()
        if (cleanRaw.startsWith("+") || cleanRaw.startsWith("00")) {
            val digits = cleanRaw.filter { it.isDigit() }.trimStart('0')
            return if (digits.length in 7..15) "+$digits" else ""
        }
        val rawDigitsOnly = cleanRaw.filter { it.isDigit() }
        val hadLeadingZero = rawDigitsOnly.startsWith("0")
        val digitsOnly = rawDigitsOnly.trimStart('0')
        if (digitsOnly.length < 7 || cleanDial.isEmpty()) return ""
        val minAlreadyPrefixedLength = if (cleanDial.length == 1) {
            cleanDial.length + 10
        } else {
            cleanDial.length + 7
        }
        val combined = if (!hadLeadingZero &&
            digitsOnly.startsWith(cleanDial) &&
            digitsOnly.length >= minAlreadyPrefixedLength
        ) {
            digitsOnly
        } else {
            "$cleanDial$digitsOnly"
        }
        return if (combined.length in 7..15 && !combined.startsWith("0")) "+$combined" else ""
    }

    fun maskPhoneNumber(e164Phone: String): String {
        val clean = e164Phone.trim()
        if (clean.length <= 6) return clean
        val prefix = clean.take(4)
        val suffix = clean.takeLast(4)
        return "$prefix •••• $suffix"
    }

    suspend fun sendPhoneOtp(context: Context, e164Phone: String): PhoneSendEvent {
        if (!e164Phone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            return PhoneSendEvent.Failed("Enter a valid international phone number (e.g. +2348012345678).")
        }
        val activity = context.findActivity()
            ?: return PhoneSendEvent.Failed("Unable to launch Firebase phone verification from this screen.")

        if (!ensureFirebaseInitialized(activity)) {
            return PhoneSendEvent.Failed(
                "Phone verification requires google-services.json for Firebase project weapp-33ef6."
            )
        }
        val auth = Firebase.auth

        return suspendCancellableCoroutine { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    auth.signInWithCredential(credential)
                        .addOnSuccessListener { result ->
                            val user = result.user ?: auth.currentUser
                            if (user == null) {
                                if (cont.isActive) {
                                    cont.resume(PhoneSendEvent.Failed("Unable to complete Firebase phone sign-in."))
                                }
                                return@addOnSuccessListener
                            }
                            user.getIdToken(false)
                                .addOnSuccessListener { tokenRes ->
                                    val idToken = tokenRes.token.orEmpty()
                                    if (cont.isActive) {
                                        if (idToken.isNotBlank()) {
                                            cont.resume(PhoneSendEvent.AutoVerified(e164Phone, idToken))
                                        } else {
                                            cont.resume(PhoneSendEvent.Failed("Missing Firebase verification token."))
                                        }
                                    }
                                }
                                .addOnFailureListener { exc ->
                                    if (cont.isActive) {
                                        cont.resume(
                                            PhoneSendEvent.Failed(
                                                exc.localizedMessage ?: "Unable to verify Firebase phone token."
                                            )
                                        )
                                    }
                                }
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) {
                                cont.resume(
                                    PhoneSendEvent.Failed(
                                        exc.localizedMessage ?: "Failed to verify phone number with Firebase."
                                    )
                                )
                            }
                        }
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    if (!cont.isActive) return
                    val msg = when (e) {
                        is FirebaseAuthInvalidCredentialsException ->
                            "Invalid phone number format. Please include country code."
                        is FirebaseTooManyRequestsException ->
                            "Too many SMS requests. Please wait a minute and try again."
                        is FirebaseAuthException ->
                            e.localizedMessage ?: "Firebase phone verification is unavailable right now."
                        else ->
                            e.localizedMessage ?: "Failed to send SMS code via Firebase."
                    }
                    cont.resume(PhoneSendEvent.Failed(msg))
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    verificationIds[e164Phone] = verificationId
                    resendTokens[e164Phone] = token
                    if (cont.isActive) {
                        cont.resume(
                            PhoneSendEvent.CodeSent(
                                e164Phone = e164Phone,
                                cooldownSeconds = 60,
                                expiresMinutes = 5
                            )
                        )
                    }
                }
            }

            try {
                val builder = PhoneAuthOptions.newBuilder(auth)
                    .setPhoneNumber(e164Phone)
                    .setTimeout(60L, TimeUnit.SECONDS)
                    .setActivity(activity)
                    .setCallbacks(callbacks)

                resendTokens[e164Phone]?.let { builder.setForceResendingToken(it) }
                PhoneAuthProvider.verifyPhoneNumber(builder.build())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (cont.isActive) {
                    cont.resume(
                        PhoneSendEvent.Failed(
                            e.localizedMessage ?: "Unable to start Firebase SMS verification."
                        )
                    )
                }
            }
        }
    }

    suspend fun completePhoneAuthWithFirebaseToken(
        e164Phone: String,
        firebaseIdToken: String,
        displayName: String = "",
        country: CountryInfo,
        language: String,
        context: Context? = null
    ): PhoneVerifyOutcome {
        return try {
            val res = ApiClient.withColdStartRetry {
                ApiClient.service().verifyPhoneOtp(
                    VerifyPhoneOtpRequest(
                        phone = e164Phone,
                        code = "",
                        firebaseIdToken = firebaseIdToken,
                        displayName = displayName.trim(),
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
            }
            val user = res.user
            if (res.token.isBlank() || user == null) {
                PhoneVerifyOutcome.Failed("Could not complete phone verification.")
            } else {
                ApiClient.setTokens(res.resolvedAccessToken(), res.refreshToken)
                if (context != null) {
                    FirebaseAuthSyncService.ensureFirebaseUserLinkedWithBackend(
                        context = context,
                        backendToken = res.token,
                        user = user,
                        firebaseIdToken = firebaseIdToken
                    )
                    FirebaseAuthSyncService.syncDirectoryProfileIfSignedIn(context, user)
                }
                PhoneVerifyOutcome.Verified(
                    token = res.token,
                    user = user,
                    isNewUser = res.isNewUser
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PhoneVerifyOutcome.Failed(
                ApiClient.parseErrorMessage(e, "Failed to verify phone session with server.")
            )
        }
    }

    suspend fun verifyPhoneOtp(
        context: Context,
        e164Phone: String,
        code: String,
        displayName: String = "",
        country: CountryInfo,
        language: String
    ): PhoneVerifyOutcome {
        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.length != 6) {
            return PhoneVerifyOutcome.Failed("Enter the 6-digit SMS code sent to your phone.")
        }
        val verificationId = verificationIds[e164Phone]
            ?: return PhoneVerifyOutcome.Failed("No active Firebase SMS session. Please tap Send Code again.")

        return try {
            if (!ensureFirebaseInitialized(context)) {
                return PhoneVerifyOutcome.Failed(
                    "Phone verification requires google-services.json for Firebase project weapp-33ef6."
                )
            }
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            val authResult = Firebase.auth.signInWithCredential(credential).awaitResult()
            val firebaseUser = authResult.user ?: Firebase.auth.currentUser
                ?: return PhoneVerifyOutcome.Failed("Firebase phone verification failed.")
            val idToken = firebaseUser.getIdToken(false).awaitResult().token.orEmpty()
            if (idToken.isBlank()) {
                return PhoneVerifyOutcome.Failed("Unable to retrieve Firebase verification token.")
            }

            completePhoneAuthWithFirebaseToken(
                e164Phone = e164Phone,
                firebaseIdToken = idToken,
                displayName = displayName,
                country = country,
                language = language,
                context = context
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            PhoneVerifyOutcome.Failed("Incorrect code, try again")
        } catch (e: Exception) {
            PhoneVerifyOutcome.Failed(
                ApiClient.parseErrorMessage(e, "Invalid or expired SMS verification code.")
            )
        }
    }
}
