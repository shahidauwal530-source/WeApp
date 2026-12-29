package com.example.data.remote

import android.os.Build
import com.example.BuildConfig
import com.example.data.normalizeApiBaseUrl
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {

    private const val HEADER_AUTH_RETRY = "X-WeApp-Auth-Retry"

    sealed class RefreshResult {
        data class Success(
            val accessToken: String,
            val refreshToken: String,
            val user: com.example.data.PrivateUser?
        ) : RefreshResult()
        data object Unauthorized : RefreshResult()
        data object TransientError : RefreshResult()
    }

    private val refreshLock = Any()

    @Volatile
    private var currentBaseUrl: String = BuildConfig.WEAPP_API_BASE_URL

    @Volatile
    private var currentToken: String? = null

    @Volatile
    private var currentRefreshToken: String? = null

    @Volatile
    private var cachedService: WeAppApiService? = null

    @Volatile
    var onTokensRotated: ((accessToken: String, refreshToken: String) -> Unit)? = null

    @Volatile
    var onSessionExpired: (() -> Unit)? = null

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val errorAdapter = moshi.adapter(ApiErrorEnvelope::class.java)
    private val refreshRequestAdapter = moshi.adapter(RefreshTokenRequest::class.java)
    private val authResponseAdapter = moshi.adapter(AuthResponse::class.java)

    private val refreshHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun shouldSkipAuthRefresh(path: String): Boolean {
        val lower = path.lowercase()
        return lower.contains("/api/auth/login") ||
            lower.contains("/api/auth/register") ||
            lower.contains("/api/auth/refresh") ||
            lower.contains("/api/auth/logout") ||
            lower.contains("/api/auth/google") ||
            lower.contains("/api/auth/send-phone-otp") ||
            lower.contains("/api/auth/verify-phone-otp") ||
            lower.contains("/api/auth/send-email-otp") ||
            lower.contains("/api/auth/verify-email-otp") ||
            lower.contains("/api/auth/forgot-password") ||
            lower.contains("/api/auth/sync-user") ||
            lower.contains("/api/health")
    }

    private fun executeRefreshSync(tokenToUse: String): RefreshResult {
        val cleanRefresh = tokenToUse.trim()
        if (cleanRefresh.isEmpty()) return RefreshResult.Unauthorized

        return try {
            val base = normalizeApiBaseUrl(currentBaseUrl)
            val jsonBody = refreshRequestAdapter.toJson(
                RefreshTokenRequest(
                    refreshToken = cleanRefresh,
                    deviceKey = currentDeviceKey()
                )
            )
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val req = okhttp3.Request.Builder()
                .url("${base}api/auth/refresh")
                .header("Accept", "application/json")
                .post(jsonBody.toRequestBody(mediaType))
                .build()

            refreshHttpClient.newCall(req).execute().use { resp ->
                when {
                    resp.isSuccessful -> {
                        val raw = resp.body?.string().orEmpty()
                        val parsed = runCatching { authResponseAdapter.fromJson(raw) }.getOrNull()
                        val newAccess = parsed?.resolvedAccessToken().orEmpty().trim()
                        val newRefresh = parsed?.refreshToken.orEmpty().trim().ifBlank { cleanRefresh }
                        if (newAccess.isBlank()) {
                            RefreshResult.TransientError
                        } else {
                            synchronized(this) {
                                currentToken = newAccess
                                currentRefreshToken = newRefresh
                            }
                            onTokensRotated?.invoke(newAccess, newRefresh)
                            RefreshResult.Success(newAccess, newRefresh, parsed?.user)
                        }
                    }
                    resp.code == 401 || resp.code == 403 -> {
                        RefreshResult.Unauthorized
                    }
                    else -> RefreshResult.TransientError
                }
            }
        } catch (_: Exception) {
            RefreshResult.TransientError
        }
    }

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        }
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val token = currentToken
                val requestBuilder = request.newBuilder()
                    .header("Accept", "application/json")
                if (request.header("Authorization").isNullOrBlank() && !token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }
                chain.proceed(requestBuilder.build())
            }
            .authenticator { _, response ->
                val request = response.request
                if (response.code != 401) return@authenticator null
                if (request.header(HEADER_AUTH_RETRY) != null) return@authenticator null
                if (shouldSkipAuthRefresh(request.url.encodedPath)) return@authenticator null
                val requestAuthHeader = request.header("Authorization")

                synchronized(refreshLock) {
                    val activeToken = currentToken
                    // Another concurrent call already refreshed the token: retry with it
                    if (!activeToken.isNullOrBlank() &&
                        !requestAuthHeader.isNullOrBlank() &&
                        requestAuthHeader != "Bearer $activeToken"
                    ) {
                        return@authenticator request.newBuilder()
                            .header("Authorization", "Bearer $activeToken")
                            .header(HEADER_AUTH_RETRY, "1")
                            .build()
                    }

                    val refreshToUse = currentRefreshToken?.trim().orEmpty()
                    if (refreshToUse.isEmpty()) {
                        return@authenticator null
                    }

                    when (val result = executeRefreshSync(refreshToUse)) {
                        is RefreshResult.Success -> {
                            request.newBuilder()
                                .header("Authorization", "Bearer ${result.accessToken}")
                                .header(HEADER_AUTH_RETRY, "1")
                                .build()
                        }
                        RefreshResult.Unauthorized -> {
                            synchronized(this@ApiClient) {
                                currentToken = null
                                currentRefreshToken = null
                            }
                            onSessionExpired?.invoke()
                            null
                        }
                        RefreshResult.TransientError -> null
                    }
                }
            }
            .addInterceptor(logging)
            .build()
    }

    suspend fun refreshSessionNow(explicitRefreshToken: String? = null): RefreshResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            synchronized(refreshLock) {
                val tokenToUse = explicitRefreshToken?.trim()?.takeIf { it.isNotEmpty() }
                    ?: currentRefreshToken?.trim().orEmpty()
                if (tokenToUse.isEmpty()) return@withContext RefreshResult.Unauthorized
                when (val res = executeRefreshSync(tokenToUse)) {
                    is RefreshResult.Success -> res
                    RefreshResult.Unauthorized -> {
                        synchronized(this@ApiClient) {
                            currentToken = null
                            currentRefreshToken = null
                        }
                        RefreshResult.Unauthorized
                    }
                    RefreshResult.TransientError -> RefreshResult.TransientError
                }
            }
        }

    @Synchronized
    fun configure(baseUrl: String, authToken: String?, refreshToken: String? = currentRefreshToken) {
        val normalizedUrl = normalizeApiBaseUrl(baseUrl)
        val cleanToken = authToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRefresh = refreshToken?.trim()?.takeIf { it.isNotEmpty() }
        currentToken = cleanToken
        if (refreshToken != null) {
            currentRefreshToken = cleanRefresh
        }
        if (normalizedUrl != currentBaseUrl || cachedService == null) {
            currentBaseUrl = normalizedUrl
            cachedService = buildService(normalizedUrl)
        }
    }

    @Synchronized
    fun setAuthToken(authToken: String?) {
        currentToken = authToken?.trim()?.takeIf { it.isNotEmpty() }
    }

    @Synchronized
    fun setTokens(accessToken: String?, refreshToken: String? = currentRefreshToken) {
        currentToken = accessToken?.trim()?.takeIf { it.isNotEmpty() }
        if (refreshToken != null) {
            currentRefreshToken = refreshToken.trim().takeIf { it.isNotEmpty() }
        }
    }

    @Synchronized
    fun clearTokens() {
        currentToken = null
        currentRefreshToken = null
    }

    fun getBaseUrl(): String = currentBaseUrl

    fun getAuthToken(): String? = currentToken

    fun getRefreshToken(): String? = currentRefreshToken

    @Synchronized
    fun service(): WeAppApiService {
        val existing = cachedService
        if (existing != null) return existing
        val created = buildService(currentBaseUrl)
        cachedService = created
        return created
    }

    fun buildService(baseUrl: String): WeAppApiService {
        val normalized = normalizeApiBaseUrl(baseUrl)
        val retrofit = Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        return retrofit.create(WeAppApiService::class.java)
    }

    suspend fun <T> withColdStartRetry(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (io: IOException) {
            runCatching { service().getHealth() }
            delay(750L)
            block()
        } catch (http: HttpException) {
            if (http.code() == 502 || http.code() == 504) {
                runCatching { service().getHealth() }
                delay(1000L)
                block()
            } else {
                throw http
            }
        }
    }

    fun currentDeviceName(): String {
        val mfg = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return "$mfg $model".trim().ifBlank { "Android Device" }.take(80)
    }

    fun currentDeviceKey(): String {
        val brand = Build.BRAND.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val model = Build.MODEL.orEmpty()
        return "${brand}_${device}_${model}".lowercase().replace(Regex("[^a-z0-9_]+"), "_").take(80)
            .ifBlank { "android_device" }
    }

    fun parseErrorEnvelope(error: Throwable): ApiErrorEnvelope? {
        if (error !is HttpException) return null
        val raw = runCatching { error.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        if (raw.isBlank()) return null
        return runCatching { errorAdapter.fromJson(raw) }.getOrNull()
    }

    fun parseErrorMessage(error: Throwable, fallback: String = "Request failed. Please try again."): String {
        val envelopeError = parseErrorEnvelope(error)?.error
        if (!envelopeError.isNullOrBlank()) {
            return envelopeError
        }
        if (error is HttpException) {
            return when (error.code()) {
                401 -> "Session expired or invalid credentials. Please Sign In again."
                403 -> "You are not authorized to perform this action."
                404 -> "Requested item was not found."
                503 -> "Service is temporarily unavailable. Please try again shortly."
                else -> "Request error (${error.code()}). Please try again."
            }
        }
        if (error is IOException) {
            return "Unable to connect. Please check your internet connection and try again."
        }
        return error.localizedMessage ?: fallback
    }
}
