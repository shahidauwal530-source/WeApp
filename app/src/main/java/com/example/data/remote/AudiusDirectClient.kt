package com.example.data.remote

import com.example.data.SoundTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object AudiusDirectClient {
    private val bases = listOf(
        "https://api.audius.co",
        "https://discoveryprovider.audius.co"
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun fetchTrending(limit: Int = 20): List<SoundTrack> =
        fetchTracks("/v1/tracks/trending?app_name=WeApp&limit=$limit")

    suspend fun searchTracks(query: String, limit: Int = 20): List<SoundTrack> {
        val clean = query.trim()
        if (clean.isEmpty()) return fetchTrending(limit)
        val encoded = runCatching { URLEncoder.encode(clean, "UTF-8") }.getOrDefault(clean)
        return fetchTracks("/v1/tracks/search?query=$encoded&app_name=WeApp&limit=$limit")
    }

    private suspend fun fetchTracks(pathAndQuery: String): List<SoundTrack> = withContext(Dispatchers.IO) {
        for (base in bases) {
            val result = runCatching {
                val req = Request.Builder()
                    .url("$base$pathAndQuery")
                    .header("Accept", "application/json")
                    .header("User-Agent", "WeApp-Android/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@runCatching emptyList()
                    parseTracks(body, base)
                }
            }.getOrDefault(emptyList())
            if (result.isNotEmpty()) return@withContext result
        }
        emptyList()
    }

    private fun parseTracks(rawJson: String, base: String): List<SoundTrack> {
        val data = JSONObject(rawJson).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<SoundTrack>(data.length())
        for (i in 0 until data.length()) {
            val t = data.optJSONObject(i) ?: continue
            val rawId = t.optString("id").trim()
            if (rawId.isEmpty()) continue
            if (t.has("is_streamable") && !t.optBoolean("is_streamable", true)) continue
            if (t.optBoolean("is_stream_gated", false)) continue

            val artworkObj = t.optJSONObject("artwork")
            val artwork = artworkObj?.optString("480x480").orEmpty()
                .ifBlank { artworkObj?.optString("150x150").orEmpty() }
                .ifBlank { artworkObj?.optString("1000x1000").orEmpty() }
                .takeIf { it.startsWith("https://") }
                .orEmpty()

            val streamObj = t.optJSONObject("stream")
            val directStream = streamObj?.optString("url").orEmpty()
                .takeIf { it.startsWith("https://") }
                .orEmpty()
            val encodedId = runCatching { URLEncoder.encode(rawId, "UTF-8") }.getOrDefault(rawId)
            val fallbackStream = "$base/v1/tracks/$encodedId/stream?app_name=WeApp"

            val userObj = t.optJSONObject("user")
            val artist = userObj?.optString("name").orEmpty()
                .ifBlank { userObj?.optString("handle").orEmpty() }
                .ifBlank { "Audius Artist" }
                .take(80)

            val plays = t.optLong("play_count", 0L)
            val favs = t.optLong("favorite_count", 0L)
            val reposts = t.optLong("repost_count", 0L)
            val duration = t.optInt("duration", 30).coerceIn(15, 180)
            val soundId = "audius_$rawId"

            out.add(
                SoundTrack(
                    id = soundId,
                    soundId = soundId,
                    source = "audius",
                    title = t.optString("title", "Audius Track").take(120),
                    artist = artist,
                    artworkUrl = artwork,
                    streamUrl = directStream.ifBlank { fallbackStream },
                    durationSec = duration,
                    genre = t.optString("genre", "Trending").ifBlank { "Trending" }.take(40),
                    bpm = t.optInt("bpm", 112).takeIf { it > 0 } ?: 112,
                    usesCount = reposts,
                    likesCount = favs,
                    viewsCount = plays,
                    trendingScore = reposts * 10L + favs * 5L + plays,
                    isSaved = false
                )
            )
        }
        return out
    }
}
