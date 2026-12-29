package com.example.data.remote

import android.os.Build
import com.example.BuildConfig
import com.example.data.normalizeApiBaseUrl
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {

    @Volatile
    private var currentBaseUrl: String = BuildConfig.WEAPP_API_BASE_URL

    @Volatile
    private var currentToken: String? = null

    @Volatile
    private var cachedService: WeAppApiService? = null

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val errorAdapter = moshi.adapter(ApiErrorEnvelope::class.java)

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
            .addInterceptor(logging)
            .build()
    }

    @Synchronized
    fun configure(baseUrl: String, authToken: String?) {
        val normalizedUrl = normalizeApiBaseUrl(baseUrl)
        val cleanToken = authToken?.trim()?.takeIf { it.isNotEmpty() }
        currentToken = cleanToken
        if (normalizedUrl != currentBaseUrl || cachedService == null) {
            currentBaseUrl = normalizedUrl
            cachedService = buildService(normalizedUrl)
        }
    }

    @Synchronized
    fun setAuthToken(authToken: String?) {
        currentToken = authToken?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun getBaseUrl(): String = currentBaseUrl

    fun getAuthToken(): String? = currentToken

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
