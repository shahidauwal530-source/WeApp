package com.example

import com.example.data.remote.ApiClient
import com.example.data.remote.CreateCommentRequest
import com.example.data.remote.CreatePostRequest
import com.example.data.remote.CreateStoryRequest
import com.example.data.remote.LoginRequest
import com.example.data.remote.RegisterRequest
import com.example.data.remote.WeAppApiService
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class WeAppApiServiceTest {

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val authHeader: String?,
        val body: String
    )

    private fun createMockService(
        tokenProvider: () -> String? = { null },
        handler: (RecordedRequest) -> Pair<Int, String>
    ): Pair<WeAppApiService, MutableList<RecordedRequest>> {
        val recorded = mutableListOf<RecordedRequest>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain: Interceptor.Chain ->
                val req = chain.request()
                val buffer = Buffer()
                req.body?.writeTo(buffer)
                val entry = RecordedRequest(
                    method = req.method,
                    path = req.url.encodedPath,
                    authHeader = tokenProvider()?.let { "Bearer $it" } ?: req.header("Authorization"),
                    body = buffer.readUtf8()
                )
                recorded.add(entry)
                val (code, json) = handler(entry)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val service = Retrofit.Builder()
            .baseUrl("http://localhost:5000/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(ApiClient.moshi))
            .build()
            .create(WeAppApiService::class.java)

        return service to recorded
    }

    @Test
    fun `health endpoint parses server and database status`() = runTest {
        val (service, recorded) = createMockService {
            200 to """{"ok":true,"server":"WeApp Node.js + MongoDB Atlas API","database":"connected","timestampMillis":1732994596000}"""
        }

        val health = service.getHealth()
        assertTrue(health.ok)
        assertEquals("WeApp Node.js + MongoDB Atlas API", health.server)
        assertEquals("connected", health.database)
        assertEquals(1732994596000L, health.timestampMillis)
        assertEquals("GET", recorded.single().method)
        assertEquals("/api/health", recorded.single().path)
    }

    @Test
    fun `authentication endpoints serialize credentials and deserialize jwt user payload`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_abc_123" }) { req ->
            when (req.path) {
                "/api/auth/check-username/aminu_dev" -> 200 to """{"available":true}"""
                "/api/auth/register", "/api/auth/login" -> 200 to """
                    {
                      "token": "jwt_abc_123",
                      "user": {
                        "id": "u_01",
                        "userId": "u_01",
                        "username": "aminu_dev",
                        "displayName": "Aminu Dev",
                        "email": "aminu@example.com",
                        "emailVerified": true,
                        "phone": "+2348012345678",
                        "countryCode": "NG",
                        "countryName": "Nigeria",
                        "countryFlag": "🇳🇬",
                        "city": "Kano",
                        "currencyCode": "NGN",
                        "plan": "PRO",
                        "coins": 250,
                        "hasPassword": true
                      }
                    }
                """.trimIndent()
                "/api/auth/me" -> 200 to """
                    {
                      "user": {
                        "id": "u_01",
                        "userId": "u_01",
                        "username": "aminu_dev",
                        "displayName": "Aminu Dev",
                        "email": "aminu@example.com"
                      }
                    }
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val check = service.checkUsername("aminu_dev")
        assertTrue(check.available)

        val regRes = service.register(
            RegisterRequest(
                username = "aminu_dev",
                displayName = "Aminu Dev",
                email = "aminu@example.com",
                phone = "+2348012345678",
                password = "Password123",
                countryCode = "NG",
                countryName = "Nigeria",
                countryFlag = "🇳🇬",
                state = "Kano",
                city = "Kano",
                currencyCode = "NGN",
                bio = "Builder",
                dateOfBirth = "1998-01-01",
                gender = "Male",
                photoUrl = "",
                themeMode = "dark",
                language = "en",
                passwordLockEnabled = true,
                deviceName = "Pixel 9",
                deviceKey = "google_pixel_9"
            )
        )
        assertEquals("jwt_abc_123", regRes.token)
        assertEquals("aminu_dev", regRes.user?.username)
        assertEquals("Kano", regRes.user?.city)

        val loginRes = service.login(
            LoginRequest(
                identifier = "aminu@example.com",
                phone = "",
                password = "Password123",
                deviceName = "Pixel 9",
                deviceKey = "google_pixel_9"
            )
        )
        assertEquals("jwt_abc_123", loginRes.token)
        assertEquals("PRO", loginRes.user?.plan)

        val meRes = service.getMe()
        assertEquals("u_01", meRes.user?.userId)

        assertEquals(listOf("GET", "POST", "POST", "GET"), recorded.map { it.method })
        assertTrue(recorded[1].body.contains("aminu@example.com"))
        assertTrue(recorded[2].body.contains("Password123"))
        assertEquals("Bearer jwt_abc_123", recorded[3].authHeader)
    }

    @Test
    fun `feed endpoints fetch posts stories comments and toggle likes`() = runTest {
        val (service, recorded) = createMockService { req ->
            when {
                req.method == "GET" && req.path == "/api/feed/stories" -> 200 to """
                    {"stories":[{"id":"s1","authorId":"u_01","authorName":"Aminu","authorCity":"Kano","caption":"Morning build","accentStyle":"purple"}]}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/stories" -> 201 to """
                    {"story":{"id":"s2","authorId":"u_01","authorName":"Aminu","authorCity":"Kano","caption":"Shipped!","accentStyle":"emerald"}}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/feed/posts" -> 200 to """
                    {"posts":[{"id":"p1","authorId":"u_01","authorName":"Aminu","authorCity":"Kano","authorCountryCode":"NG","authorCountryFlag":"🇳🇬","authorPlan":"FREE","content":"Hello Node.js + MongoDB Atlas!","category":"Tech","likesCount":4,"commentsCount":1,"sharesCount":0}]}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/posts" -> 201 to """
                    {"post":{"id":"p2","authorId":"u_01","authorName":"Aminu","content":"New post","category":"Social","likesCount":0}}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/posts/p1/like" -> 200 to """{"liked":true}"""
                req.method == "DELETE" && req.path == "/api/feed/posts/p1/like" -> 200 to """{"liked":false}"""
                req.method == "GET" && req.path == "/api/feed/posts/p1/comments" -> 200 to """
                    {"comments":[{"id":"c1","parentId":"p1","authorId":"u_02","authorName":"Zainab","text":"Awesome!"}]}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/posts/p1/comments" -> 201 to """
                    {"comment":{"id":"c2","parentId":"p1","authorId":"u_01","authorName":"Aminu","text":"Thanks!"}}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/feed/me/preferences" -> 200 to """
                    {"likedPostIds":["p1"],"likedVideoIds":[],"hiddenPostIds":[],"followingIds":["u_02"]}
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val stories = service.getStories().stories
        assertEquals(1, stories.size)
        assertEquals("Morning build", stories.first().caption)

        val createdStory = service.createStory(CreateStoryRequest("Shipped!", "emerald")).story
        assertNotNull(createdStory)
        assertEquals("s2", createdStory?.id)

        val posts = service.getPosts().posts
        assertEquals(1, posts.size)
        assertEquals("Hello Node.js + MongoDB Atlas!", posts.first().content)
        assertEquals(4L, posts.first().likesCount)

        val createdPost = service.createPost(CreatePostRequest("New post", "Social")).post
        assertEquals("p2", createdPost?.id)

        assertTrue(service.likePost("p1").liked)
        assertFalse(service.unlikePost("p1").liked)

        val comments = service.getPostComments("p1").comments
        assertEquals("Awesome!", comments.single().text)

        val addedComment = service.addPostComment("p1", CreateCommentRequest("Thanks!")).comment
        assertEquals("Thanks!", addedComment?.text)

        val prefs = service.getFeedPreferences()
        assertEquals(listOf("p1"), prefs.likedPostIds)
        assertEquals(listOf("u_02"), prefs.followingIds)
        assertEquals(9, recorded.size)
    }
}
