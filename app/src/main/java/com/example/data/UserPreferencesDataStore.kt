package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.security.PasswordSecurity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.weAppDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "weapp_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

fun normalizeApiBaseUrl(raw: String): String {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase()
    if (trimmed.isBlank() ||
        lower.contains("localhost") ||
        lower.contains("127.0.0.1") ||
        lower.contains("10.0.2.2") ||
        lower.contains("weapp-backend.onrender.com")
    ) {
        return BuildConfig.WEAPP_API_BASE_URL
    }
    val withScheme = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
        else -> "https://$trimmed"
    }
    return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
}

data class SavedAccountRecord(
    val userId: String,
    val username: String,
    val displayName: String,
    val email: String,
    val phone: String,
    val countryCode: String,
    val countryName: String,
    val countryFlag: String,
    val state: String,
    val city: String,
    val currencyCode: String,
    val bio: String,
    val dateOfBirth: String,
    val gender: String,
    val photoUrl: String,
    val plan: String,
    val coins: Long,
    val rankPoints: Long,
    val darkMode: Boolean,
    val themeMode: String,
    val fontSize: String,
    val language: String,
    val passwordHash: String,
    val passwordSalt: String,
    val passwordLockEnabled: Boolean,
    val hasPassword: Boolean = false,
    val emailVerified: Boolean,
    val dataSaver: Boolean = false,
    val batterySaver: Boolean = false
) {
    fun toPrivateUser(): PrivateUser = PrivateUser(
        id = userId,
        userId = userId,
        username = username,
        displayName = displayName,
        email = email,
        emailVerified = emailVerified,
        phone = phone,
        countryCode = countryCode,
        countryName = countryName,
        countryFlag = countryFlag,
        state = state,
        city = city,
        currencyCode = currencyCode,
        bio = bio,
        dateOfBirth = dateOfBirth,
        gender = gender,
        photoUrl = photoUrl,
        plan = plan,
        coins = coins,
        rankPoints = rankPoints,
        darkMode = darkMode,
        themeMode = themeMode,
        fontSize = fontSize,
        language = language,
        passwordLockEnabled = passwordLockEnabled,
        hasPassword = hasPassword,
        passwordHash = passwordHash,
        passwordSalt = passwordSalt,
        dataSaver = dataSaver,
        batterySaver = batterySaver
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("userId", userId)
        put("username", username)
        put("displayName", displayName)
        put("email", email)
        put("phone", phone)
        put("countryCode", countryCode)
        put("countryName", countryName)
        put("countryFlag", countryFlag)
        put("state", state)
        put("city", city)
        put("currencyCode", currencyCode)
        put("bio", bio)
        put("dateOfBirth", dateOfBirth)
        put("gender", gender)
        put("photoUrl", photoUrl)
        put("plan", plan)
        put("coins", coins)
        put("rankPoints", rankPoints)
        put("darkMode", darkMode)
        put("themeMode", themeMode)
        put("fontSize", fontSize)
        put("language", language)
        put("passwordHash", passwordHash)
        put("passwordSalt", passwordSalt)
        put("passwordLockEnabled", passwordLockEnabled)
        put("hasPassword", hasPassword)
        put("emailVerified", emailVerified)
        put("dataSaver", dataSaver)
        put("batterySaver", batterySaver)
    }

    companion object {
        fun fromPrivateUser(user: PrivateUser): SavedAccountRecord = SavedAccountRecord(
            userId = user.userId.ifBlank { user.id },
            username = user.username,
            displayName = user.displayName,
            email = user.email,
            phone = user.phone,
            countryCode = user.countryCode,
            countryName = user.countryName,
            countryFlag = user.countryFlag,
            state = user.state,
            city = user.city,
            currencyCode = user.currencyCode,
            bio = user.bio,
            dateOfBirth = user.dateOfBirth,
            gender = user.gender,
            photoUrl = user.photoUrl,
            plan = user.plan,
            coins = user.coins,
            rankPoints = user.rankPoints,
            darkMode = user.darkMode,
            themeMode = user.themeMode,
            fontSize = user.fontSize,
            language = user.language,
            passwordHash = user.passwordHash,
            passwordSalt = user.passwordSalt,
            passwordLockEnabled = user.passwordLockEnabled,
            hasPassword = user.hasPassword || user.passwordHash.isNotBlank(),
            emailVerified = user.emailVerified,
            dataSaver = user.dataSaver,
            batterySaver = user.batterySaver
        )

        fun fromJson(obj: JSONObject): SavedAccountRecord? {
            val uid = obj.optString("userId", "")
            if (uid.isBlank()) return null
            return SavedAccountRecord(
                userId = uid,
                username = obj.optString("username", ""),
                displayName = obj.optString("displayName", ""),
                email = obj.optString("email", ""),
                phone = obj.optString("phone", ""),
                countryCode = obj.optString("countryCode", "US"),
                countryName = obj.optString("countryName", "United States"),
                countryFlag = obj.optString("countryFlag", "🇺🇸"),
                state = obj.optString("state", ""),
                city = obj.optString("city", "New York"),
                currencyCode = obj.optString("currencyCode", "USD"),
                bio = obj.optString("bio", ""),
                dateOfBirth = obj.optString("dateOfBirth", ""),
                gender = obj.optString("gender", ""),
                photoUrl = obj.optString("photoUrl", ""),
                plan = obj.optString("plan", "FREE"),
                coins = obj.optLong("coins", 0L),
                rankPoints = obj.optLong("rankPoints", 0L),
                darkMode = obj.optBoolean("darkMode", false),
                themeMode = obj.optString("themeMode", "light"),
                fontSize = obj.optString("fontSize", "medium"),
                language = obj.optString("language", "en"),
                passwordHash = obj.optString("passwordHash", ""),
                passwordSalt = obj.optString("passwordSalt", ""),
                passwordLockEnabled = obj.optBoolean("passwordLockEnabled", false),
                hasPassword = obj.optBoolean("hasPassword", obj.optString("passwordHash", "").isNotBlank()),
                emailVerified = obj.optBoolean("emailVerified", false),
                dataSaver = obj.optBoolean("dataSaver", false),
                batterySaver = obj.optBoolean("batterySaver", false)
            )
        }

        fun decodeList(raw: String): List<SavedAccountRecord> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { obj ->
                            fromJson(obj)?.let { add(it) }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun encodeList(records: List<SavedAccountRecord>): String {
            val arr = JSONArray()
            records.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }
    }
}

sealed class LocalCredentialAuthResult {
    data class Success(val user: PrivateUser) : LocalCredentialAuthResult()
    data class Failure(val message: String) : LocalCredentialAuthResult()
}

object LocalCredentialAuthenticator {
    fun authenticate(
        savedAccounts: List<SavedAccountRecord>,
        identifier: String,
        phoneDigits: String,
        dialCode: String,
        password: String
    ): LocalCredentialAuthResult {
        if (savedAccounts.isEmpty()) {
            return LocalCredentialAuthResult.Failure(
                "No account found for these credentials. Please Sign Up first."
            )
        }
        val usingPhone = phoneDigits.isNotBlank() && identifier.isBlank()
        val matchingAccount = savedAccounts.firstOrNull { record ->
            if (usingPhone) {
                PasswordSecurity.verifyPhoneMatch(phoneDigits, dialCode, record.phone)
            } else {
                PasswordSecurity.verifyEmailOrUsernameMatch(identifier, record.email, record.username)
            }
        } ?: return LocalCredentialAuthResult.Failure(
            if (usingPhone) {
                "No account found for this phone number. Check your number or Sign Up."
            } else {
                "No account found for this email or username. Check your email or Sign Up."
            }
        )

        if (matchingAccount.passwordHash.isBlank() || matchingAccount.passwordSalt.isBlank()) {
            return LocalCredentialAuthResult.Failure(
                "This account has no local password set yet. Set a password in Security Settings."
            )
        }

        if (!PasswordSecurity.verifyPassword(password, matchingAccount.passwordHash, matchingAccount.passwordSalt)) {
            return LocalCredentialAuthResult.Failure(
                "Incorrect password. Please check your password and try again."
            )
        }

        return LocalCredentialAuthResult.Success(matchingAccount.toPrivateUser())
    }
}

data class LocalAppPrefs(
    val onboardingCompleted: Boolean = false,
    val permissionsPrompted: Boolean = false,
    val rememberSession: Boolean = true,
    val lastSignedInHint: String = "",
    val authToken: String = "",
    val refreshToken: String = "",
    val authUserId: String = "",
    val apiBaseUrl: String = BuildConfig.WEAPP_API_BASE_URL,
    val themeMode: String = "light",
    val fontSize: String = "medium",
    val language: String = GlobalLanguages.detectDeviceLanguage(),
    val dataSaver: Boolean = false,
    val batterySaver: Boolean = false,
    val autoPlayVideos: Boolean = true,
    val showFewerAds: Boolean = false,
    val fcmToken: String = "",
    val cloudinaryCloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
    val cloudinaryUploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET,
    val savedAccounts: List<SavedAccountRecord> = emptyList()
)

class UserPreferencesDataStore(context: Context) {
    private val dataStore = context.applicationContext.weAppDataStore

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PERMISSIONS_PROMPTED = booleanPreferencesKey("permissions_prompted")
        val REMEMBER_SESSION = booleanPreferencesKey("remember_session")
        val LAST_SIGN_IN_HINT = stringPreferencesKey("last_sign_in_hint")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val AUTH_USER_ID = stringPreferencesKey("auth_user_id")
        val API_BASE_URL = stringPreferencesKey("api_base_url")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FONT_SIZE = stringPreferencesKey("font_size")
        val LANGUAGE = stringPreferencesKey("language")
        val DATA_SAVER = booleanPreferencesKey("data_saver")
        val BATTERY_SAVER = booleanPreferencesKey("battery_saver")
        val AUTO_PLAY = booleanPreferencesKey("auto_play_videos")
        val FEWER_ADS = booleanPreferencesKey("show_fewer_ads")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val SAVED_ACCOUNTS_JSON = stringPreferencesKey("saved_accounts_json")
    }

    val prefsFlow: Flow<LocalAppPrefs> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                emit(emptyPreferences())
            }
        }
        .map { prefs ->
            LocalAppPrefs(
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                permissionsPrompted = prefs[Keys.PERMISSIONS_PROMPTED] ?: false,
                rememberSession = prefs[Keys.REMEMBER_SESSION] ?: true,
                lastSignedInHint = prefs[Keys.LAST_SIGN_IN_HINT] ?: "",
                authToken = prefs[Keys.AUTH_TOKEN] ?: "",
                refreshToken = prefs[Keys.REFRESH_TOKEN] ?: "",
                authUserId = prefs[Keys.AUTH_USER_ID] ?: "",
                apiBaseUrl = normalizeApiBaseUrl(prefs[Keys.API_BASE_URL] ?: BuildConfig.WEAPP_API_BASE_URL),
                themeMode = prefs[Keys.THEME_MODE] ?: "light",
                fontSize = prefs[Keys.FONT_SIZE] ?: "medium",
                language = prefs[Keys.LANGUAGE] ?: GlobalLanguages.detectDeviceLanguage(),
                dataSaver = prefs[Keys.DATA_SAVER] ?: false,
                batterySaver = prefs[Keys.BATTERY_SAVER] ?: false,
                autoPlayVideos = prefs[Keys.AUTO_PLAY] ?: true,
                showFewerAds = prefs[Keys.FEWER_ADS] ?: false,
                fcmToken = prefs[Keys.FCM_TOKEN] ?: "",
                cloudinaryCloudName = BuildConfig.CLOUDINARY_CLOUD_NAME,
                cloudinaryUploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET,
                savedAccounts = SavedAccountRecord.decodeList(prefs[Keys.SAVED_ACCOUNTS_JSON].orEmpty())
            )
        }

    suspend fun saveAuthSession(token: String, userId: String, refreshToken: String? = null) {
        dataStore.edit { prefs ->
            prefs[Keys.AUTH_TOKEN] = token.trim()
            prefs[Keys.AUTH_USER_ID] = userId.trim()
            if (refreshToken != null) {
                val cleanRefresh = refreshToken.trim()
                if (cleanRefresh.isNotEmpty()) {
                    prefs[Keys.REFRESH_TOKEN] = cleanRefresh
                } else {
                    prefs.remove(Keys.REFRESH_TOKEN)
                }
            }
        }
    }

    suspend fun updateTokens(accessToken: String, refreshToken: String) {
        dataStore.edit { prefs ->
            prefs[Keys.AUTH_TOKEN] = accessToken.trim()
            val cleanRefresh = refreshToken.trim()
            if (cleanRefresh.isNotEmpty()) {
                prefs[Keys.REFRESH_TOKEN] = cleanRefresh
            }
        }
    }

    suspend fun clearAuthSession() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.AUTH_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.AUTH_USER_ID)
        }
    }

    suspend fun setApiBaseUrl(url: String) {
        dataStore.edit { prefs ->
            prefs[Keys.API_BASE_URL] = normalizeApiBaseUrl(url)
        }
    }

    suspend fun saveAccountSnapshot(profile: PrivateUser) {
        val uid = profile.userId.ifBlank { profile.id }
        if (uid.isBlank()) return
        val record = SavedAccountRecord.fromPrivateUser(profile)
        dataStore.edit { prefs ->
            val current = SavedAccountRecord.decodeList(prefs[Keys.SAVED_ACCOUNTS_JSON].orEmpty())
                .filterNot { it.userId == uid }
            prefs[Keys.SAVED_ACCOUNTS_JSON] = SavedAccountRecord.encodeList(listOf(record) + current.take(9))
        }
    }

    suspend fun removeAccountSnapshot(userId: String) {
        if (userId.isBlank()) return
        dataStore.edit { prefs ->
            val current = SavedAccountRecord.decodeList(prefs[Keys.SAVED_ACCOUNTS_JSON].orEmpty())
                .filterNot { it.userId == userId }
            prefs[Keys.SAVED_ACCOUNTS_JSON] = SavedAccountRecord.encodeList(current)
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setPermissionsPrompted(prompted: Boolean) {
        dataStore.edit { it[Keys.PERMISSIONS_PROMPTED] = prompted }
    }

    suspend fun setRememberSession(remember: Boolean, signInHint: String? = null) {
        dataStore.edit {
            it[Keys.REMEMBER_SESSION] = remember
            if (signInHint != null) {
                it[Keys.LAST_SIGN_IN_HINT] = if (remember) signInHint.trim() else ""
            }
        }
    }

    suspend fun setThemeMode(mode: String) {
        val safe = if (mode in listOf("dark", "light", "system")) mode else "light"
        dataStore.edit { it[Keys.THEME_MODE] = safe }
    }

    suspend fun setFontSize(size: String) {
        val safe = if (size in listOf("small", "medium", "large")) size else "medium"
        dataStore.edit { it[Keys.FONT_SIZE] = safe }
    }

    suspend fun setLanguage(lang: String) {
        val safe = if (GlobalLanguages.supported.any { it.first == lang }) lang else "en"
        dataStore.edit { it[Keys.LANGUAGE] = safe }
    }

    suspend fun setDataSaver(enabled: Boolean) {
        dataStore.edit { it[Keys.DATA_SAVER] = enabled }
    }

    suspend fun setBatterySaver(enabled: Boolean) {
        dataStore.edit { it[Keys.BATTERY_SAVER] = enabled }
    }

    suspend fun setAutoPlayVideos(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_PLAY] = enabled }
    }

    suspend fun setShowFewerAds(enabled: Boolean) {
        dataStore.edit { it[Keys.FEWER_ADS] = enabled }
    }

    suspend fun setFcmToken(token: String) {
        dataStore.edit { it[Keys.FCM_TOKEN] = token.trim() }
    }

    suspend fun syncAccountAppearancePrefs(user: PrivateUser) {
        val safeTheme = if (user.themeMode in listOf("dark", "light", "system")) user.themeMode else "light"
        val safeFont = if (user.fontSize in listOf("small", "medium", "large")) user.fontSize else "medium"
        val safeLang = if (GlobalLanguages.supported.any { it.first == user.language }) user.language else "en"
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = safeTheme
            prefs[Keys.FONT_SIZE] = safeFont
            prefs[Keys.LANGUAGE] = safeLang
            prefs[Keys.DATA_SAVER] = user.dataSaver
            prefs[Keys.BATTERY_SAVER] = user.batterySaver
            prefs[Keys.AUTO_PLAY] = user.autoPlayVideos
            prefs[Keys.FEWER_ADS] = user.showFewerAds
        }
    }
}
