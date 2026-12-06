package com.example

import com.example.security.PasswordSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordSecurityTest {

    @Test
    fun `validateNewPassword enforces length complexity and confirmation match`() {
        assertNotNull(PasswordSecurity.validateNewPassword("short1", "short1"))
        assertNotNull(PasswordSecurity.validateNewPassword("onlyletters", "onlyletters"))
        assertNotNull(PasswordSecurity.validateNewPassword("12345678", "12345678"))
        assertNotNull(PasswordSecurity.validateNewPassword("weapp123", "weapp123"))
        assertNotNull(PasswordSecurity.validateNewPassword("WeApp2026", "Mismatch2026"))
        assertNull(PasswordSecurity.validateNewPassword("WeApp2026!", "WeApp2026!"))
    }

    @Test
    fun `hashPassword produces unique salted PBKDF2 hashes and verifies accurately`() {
        val secret = "WeAppPass2026!"
        val first = PasswordSecurity.hashPassword(secret)
        val second = PasswordSecurity.hashPassword(secret)

        assertTrue(first.hash.startsWith("pbkdf2_"))
        assertNotEquals(first.salt, second.salt)
        assertNotEquals(first.hash, second.hash)
        assertFalse(first.hash.contains(secret))

        assertTrue(PasswordSecurity.verifyPassword(secret, first.hash, first.salt))
        assertTrue(PasswordSecurity.verifyPassword(secret, second.hash, second.salt))
        assertFalse(PasswordSecurity.verifyPassword("WrongPass2026!", first.hash, first.salt))
        assertFalse(PasswordSecurity.verifyPassword(secret, first.hash, second.salt))
    }

    @Test
    fun `evaluateStrength distinguishes weak fair good and strong passwords`() {
        assertEquals("Weak", PasswordSecurity.evaluateStrength("abc").label)
        assertEquals("Good", PasswordSecurity.evaluateStrength("weapp123").label)
        assertEquals("Strong", PasswordSecurity.evaluateStrength("WeApp2026!").label)
    }

    @Test
    fun `verifyStoredCredentials checks email phone and password accurately`() {
        val secret = "WeAppPass2026!"
        val hashed = PasswordSecurity.hashPassword(secret)

        // Matching email + password
        assertNull(
            PasswordSecurity.verifyStoredCredentials(
                enteredIdentifier = "amina@gmail.com",
                enteredPhoneDigits = "",
                dialCode = "+234",
                enteredPassword = secret,
                storedEmail = "Amina@gmail.com",
                storedUsername = "amina_b",
                storedPhone = "+2348012345678",
                storedPasswordHash = hashed.hash,
                storedPasswordSalt = hashed.salt
            )
        )

        // Matching phone with leading zero + password
        assertNull(
            PasswordSecurity.verifyStoredCredentials(
                enteredIdentifier = "",
                enteredPhoneDigits = "08012345678",
                dialCode = "+234",
                enteredPassword = secret,
                storedEmail = "amina@gmail.com",
                storedUsername = "amina_b",
                storedPhone = "+2348012345678",
                storedPasswordHash = hashed.hash,
                storedPasswordSalt = hashed.salt
            )
        )

        // Mismatched email
        assertNotNull(
            PasswordSecurity.verifyStoredCredentials(
                enteredIdentifier = "wrong@gmail.com",
                enteredPhoneDigits = "",
                dialCode = "+234",
                enteredPassword = secret,
                storedEmail = "amina@gmail.com",
                storedUsername = "amina_b",
                storedPhone = "+2348012345678",
                storedPasswordHash = hashed.hash,
                storedPasswordSalt = hashed.salt
            )
        )

        // Mismatched phone
        assertNotNull(
            PasswordSecurity.verifyStoredCredentials(
                enteredIdentifier = "",
                enteredPhoneDigits = "8099999999",
                dialCode = "+234",
                enteredPassword = secret,
                storedEmail = "amina@gmail.com",
                storedUsername = "amina_b",
                storedPhone = "+2348012345678",
                storedPasswordHash = hashed.hash,
                storedPasswordSalt = hashed.salt
            )
        )

        // Mismatched password
        assertNotNull(
            PasswordSecurity.verifyStoredCredentials(
                enteredIdentifier = "amina@gmail.com",
                enteredPhoneDigits = "",
                dialCode = "+234",
                enteredPassword = "WrongPassword123",
                storedEmail = "amina@gmail.com",
                storedUsername = "amina_b",
                storedPhone = "+2348012345678",
                storedPasswordHash = hashed.hash,
                storedPasswordSalt = hashed.salt
            )
        )
    }

    @Test
    fun `LocalCredentialAuthenticator signs in matching email or phone without Google and rejects bad password`() {
        val secret = "WeAppPass2026!"
        val hashed = PasswordSecurity.hashPassword(secret)
        val saved = com.example.data.SavedAccountRecord(
            userId = "uid_1",
            username = "amina_b",
            displayName = "Amina Bello",
            email = "amina@gmail.com",
            phone = "+2348012345678",
            countryCode = "NG",
            countryName = "Nigeria",
            countryFlag = "🇳🇬",
            state = "Kano",
            city = "Kano",
            currencyCode = "NGN",
            bio = "",
            dateOfBirth = "1999-05-12",
            gender = "Female",
            photoUrl = "",
            plan = "FREE",
            coins = 100L,
            rankPoints = 10L,
            darkMode = true,
            themeMode = "dark",
            fontSize = "medium",
            language = "en",
            passwordHash = hashed.hash,
            passwordSalt = hashed.salt,
            passwordLockEnabled = true,
            emailVerified = true
        )

        val emailOk = com.example.data.LocalCredentialAuthenticator.authenticate(
            savedAccounts = listOf(saved),
            identifier = "amina@gmail.com",
            phoneDigits = "",
            dialCode = "+234",
            password = secret
        )
        assertTrue(emailOk is com.example.data.LocalCredentialAuthResult.Success)

        val phoneOk = com.example.data.LocalCredentialAuthenticator.authenticate(
            savedAccounts = listOf(saved),
            identifier = "",
            phoneDigits = "08012345678",
            dialCode = "+234",
            password = secret
        )
        assertTrue(phoneOk is com.example.data.LocalCredentialAuthResult.Success)

        val badPass = com.example.data.LocalCredentialAuthenticator.authenticate(
            savedAccounts = listOf(saved),
            identifier = "amina@gmail.com",
            phoneDigits = "",
            dialCode = "+234",
            password = "WrongPassword123"
        )
        assertTrue(badPass is com.example.data.LocalCredentialAuthResult.Failure)

        val noAccount = com.example.data.LocalCredentialAuthenticator.authenticate(
            savedAccounts = emptyList(),
            identifier = "amina@gmail.com",
            phoneDigits = "",
            dialCode = "+234",
            password = secret
        )
        assertTrue(noAccount is com.example.data.LocalCredentialAuthResult.Failure)
    }
}
