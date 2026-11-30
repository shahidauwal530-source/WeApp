package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

sealed class PhoneSendEvent {
    data class CodeSent(
        val verificationId: String,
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
        e164Phone: String,
        onEvent: (PhoneSendEvent) -> Unit
    ) {
        if (!e164Phone.matches(Regex("^\\+[1-9]\\d{6,14}$"))) {
            onEvent(PhoneSendEvent.Failed("Enter a valid international phone number (e.g. +2348012345678)."))
            return
        }
        onEvent(
            PhoneSendEvent.Failed(
                "SMS gateway is not attached on this server yet. Please use Email verification."
            )
        )
    }
}
