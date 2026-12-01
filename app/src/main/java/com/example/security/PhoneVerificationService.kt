package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.example.data.CountryInfo
import com.example.data.PrivateUser
import com.example.data.remote.ApiClient
import com.example.data.remote.SendPhoneOtpRequest
import com.example.data.remote.VerifyPhoneOtpRequest
import kotlinx.coroutines.CancellationException

sealed class PhoneSendEvent {
    data class CodeSent(
        val e164Phone: String,
        val cooldownSeconds: Int = 60,
        val expiresMinutes: Int = 5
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

    suspend fun sendPhoneOtp(e164Phone: String): PhoneSendEvent {
        if (!e164Phone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            return PhoneSendEvent.Failed("Enter a valid international phone number (e.g. +2348012345678).")
        }
        return try {
            val res = ApiClient.service().sendPhoneOtp(SendPhoneOtpRequest(phone = e164Phone))
            if (res.sent) {
                PhoneSendEvent.CodeSent(
                    e164Phone = e164Phone,
                    cooldownSeconds = res.cooldownSeconds.coerceAtLeast(1),
                    expiresMinutes = res.expiresMinutes.coerceAtLeast(1)
                )
            } else {
                PhoneSendEvent.Failed("Unable to send verification SMS right now.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val envelope = ApiClient.parseErrorEnvelope(e)
            PhoneSendEvent.Failed(
                message = ApiClient.parseErrorMessage(e, "Failed to send SMS code. Please try again."),
                cooldownSeconds = envelope?.cooldownRemainingSeconds
            )
        }
    }

    suspend fun verifyPhoneOtp(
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
        return try {
            val res = ApiClient.service().verifyPhoneOtp(
                VerifyPhoneOtpRequest(
                    phone = e164Phone,
                    code = cleanCode,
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
            val user = res.user
            if (res.token.isBlank() || user == null) {
                PhoneVerifyOutcome.Failed("Could not complete phone verification.")
            } else {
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
                ApiClient.parseErrorMessage(e, "Invalid or expired SMS verification code.")
            )
        }
    }
}
