package com.example.security

import com.example.data.remote.ApiClient
import com.example.data.remote.SendEmailOtpRequest
import com.example.data.remote.VerifyEmailOtpRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

sealed class EmailSendResult {
    data class OtpCodeSent(
        val email: String,
        val expiresMinutes: Int = 10,
        val cooldownSeconds: Int = 60
    ) : EmailSendResult()

    data class AlreadyVerified(val email: String) : EmailSendResult()

    data class Error(val message: String, val cooldownRemainingSeconds: Int = 0) : EmailSendResult()
}

sealed class EmailVerifyResult {
    data class Verified(
        val email: String,
        val method: String,
        val verificationProof: String = ""
    ) : EmailVerifyResult()
    data class Invalid(val message: String, val attemptsRemaining: Int? = null) : EmailVerifyResult()
}

data class EmailOtpChallenge(
    val normalizedEmail: String,
    val saltedHash: SaltedPasswordHash,
    val expiresAtMillis: Long,
    val lastSentAtMillis: Long,
    val attemptsRemaining: Int
)

class EmailOtpCoordinator(
    private val resendCooldownMs: Long = 60_000L,
    private val expiryMs: Long = 10 * 60_000L,
    private val maxAttempts: Int = 5
) {
    private val random = SecureRandom()
    private val challenges = ConcurrentHashMap<String, EmailOtpChallenge>()

    fun generateSixDigitCode(): String = (random.nextInt(900_000) + 100_000).toString()

    fun cooldownRemainingSeconds(email: String, nowMillis: Long = System.currentTimeMillis()): Int {
        val normalized = normalizeEmail(email)
        val existing = challenges[normalized] ?: return 0
        val elapsed = nowMillis - existing.lastSentAtMillis
        return if (elapsed in 0 until resendCooldownMs) {
            ((resendCooldownMs - elapsed + 999L) / 1000L).toInt()
        } else {
            0
        }
    }

    fun prepareChallenge(
        email: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<String> {
        val normalized = normalizeEmail(email)
        if (!EmailVerificationService.isValidEmail(normalized)) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        val remaining = cooldownRemainingSeconds(normalized, nowMillis)
        if (remaining > 0) {
            return Result.failure(
                CooldownException(
                    "Please wait ${remaining}s before requesting a new verification code.",
                    remaining
                )
            )
        }
        val code = generateSixDigitCode()
        val salted = PasswordSecurity.hashPassword("$normalized:$code")
        challenges[normalized] = EmailOtpChallenge(
            normalizedEmail = normalized,
            saltedHash = salted,
            expiresAtMillis = nowMillis + expiryMs,
            lastSentAtMillis = nowMillis,
            attemptsRemaining = maxAttempts
        )
        return Result.success(code)
    }

    fun rollbackChallenge(email: String) {
        challenges.remove(normalizeEmail(email))
    }

    fun verifyCode(
        email: String,
        enteredCode: String,
        nowMillis: Long = System.currentTimeMillis()
    ): EmailVerifyResult {
        val normalized = normalizeEmail(email)
        val cleanCode = enteredCode.trim()
        if (!cleanCode.matches(Regex("^\\d{6}$"))) {
            return EmailVerifyResult.Invalid("Enter the 6-digit verification code sent to your email.")
        }
        val current = challenges[normalized]
            ?: return EmailVerifyResult.Invalid("No active verification code for $normalized. Request a new code.")

        if (nowMillis > current.expiresAtMillis) {
            challenges.remove(normalized)
            return EmailVerifyResult.Invalid("Verification code expired. Please request a new code.")
        }
        if (current.attemptsRemaining <= 0) {
            challenges.remove(normalized)
            return EmailVerifyResult.Invalid("Too many incorrect attempts. Please request a new code.")
        }

        val matches = PasswordSecurity.verifyPassword(
            "$normalized:$cleanCode",
            current.saltedHash.hash,
            current.saltedHash.salt
        )
        return if (matches) {
            challenges.remove(normalized)
            EmailVerifyResult.Verified(email = normalized, method = "otp")
        } else {
            val nextAttempts = current.attemptsRemaining - 1
            if (nextAttempts <= 0) {
                challenges.remove(normalized)
                EmailVerifyResult.Invalid(
                    "Incorrect code. Maximum attempts reached; please request a new code.",
                    attemptsRemaining = 0
                )
            } else {
                challenges[normalized] = current.copy(attemptsRemaining = nextAttempts)
                EmailVerifyResult.Invalid(
                    "Incorrect verification code. $nextAttempts attempt(s) left.",
                    attemptsRemaining = nextAttempts
                )
            }
        }
    }

    fun normalizeEmail(email: String): String = email.trim().lowercase()

    class CooldownException(message: String, val remainingSeconds: Int) : IllegalStateException(message)
}

object EmailVerificationService {
    private val EMAIL_REGEX = Regex(
        "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    )

    val otpCoordinator = EmailOtpCoordinator()

    fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        return trimmed.length in 5..120 && EMAIL_REGEX.matches(trimmed)
    }

    suspend fun sendVerification(
        email: String,
        language: String = "en",
        purpose: String = "verify_email",
        challengeToken: String = ""
    ): EmailSendResult {
        val normalized = email.trim().lowercase()
        val hasChallenge = purpose == "2fa_login" && challengeToken.isNotBlank()
        if (!hasChallenge && !isValidEmail(normalized)) {
            val msg = if (language == "ha") {
                "Shigar da ingantaccen adireshin imel tukuna."
            } else {
                "Please enter a valid email address first."
            }
            return EmailSendResult.Error(msg)
        }

        val request = SendEmailOtpRequest(
            email = normalized,
            purpose = purpose,
            language = language,
            challengeToken = challengeToken
        )
        var lastError: Exception? = null
        for (attempt in 0..1) {
            try {
                val res = ApiClient.service().sendEmailOtp(request)
                return EmailSendResult.OtpCodeSent(
                    email = normalized,
                    expiresMinutes = res.expiresMinutes,
                    cooldownSeconds = res.cooldownSeconds
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt == 0) {
                    runCatching { ApiClient.service().getHealth() }
                    delay(1000L)
                    continue
                }
            } catch (e: Exception) {
                lastError = e
                break
            }
        }

        val err = lastError ?: IllegalStateException("Failed to send verification code email.")
        val envelope = ApiClient.parseErrorEnvelope(err)
        val cooldown = envelope?.cooldownRemainingSeconds ?: 0
        val msg = ApiClient.parseErrorMessage(err, "Failed to send verification code email.")
        return EmailSendResult.Error(message = msg, cooldownRemainingSeconds = cooldown)
    }

    suspend fun verifyOtpViaServer(email: String, code: String): EmailVerifyResult {
        val normalized = email.trim().lowercase()
        val cleanCode = code.trim()
        if (!cleanCode.matches(Regex("^\\d{6}$"))) {
            return EmailVerifyResult.Invalid("Enter the 6-digit verification code sent to your email.")
        }
        return try {
            val res = ApiClient.service().verifyEmailOtp(
                VerifyEmailOtpRequest(email = normalized, code = cleanCode)
            )
            if (res.verified) {
                EmailVerifyResult.Verified(
                    email = res.email.ifBlank { normalized },
                    method = "server_otp",
                    verificationProof = res.verificationProof
                )
            } else {
                EmailVerifyResult.Invalid("Verification code could not be confirmed.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EmailVerifyResult.Invalid(ApiClient.parseErrorMessage(e, "Invalid or expired verification code."))
        }
    }

    fun verifyOtpCode(email: String, code: String): EmailVerifyResult =
        otpCoordinator.verifyCode(email = email, enteredCode = code)
}
