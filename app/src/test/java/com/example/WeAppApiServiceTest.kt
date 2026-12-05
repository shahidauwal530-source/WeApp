package com.example

import com.example.data.remote.ApiClient
import com.example.data.remote.CreateCommentRequest
import com.example.data.remote.CreateGroupChatRequest
import com.example.data.remote.CreatePostRequest
import com.example.data.remote.CreateStoryRequest
import com.example.data.remote.CreateVideoRequest
import com.example.data.remote.GoogleAuthRequest
import com.example.data.remote.LoginRequest
import com.example.data.remote.RegisterRequest
import com.example.data.remote.SendPhoneOtpRequest
import com.example.data.remote.VerifyPhoneOtpRequest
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

    @Test
    fun `google auth phone otp group chat and media post serialize properly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_social_999" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/auth/google" -> 200 to """
                    {
                      "token": "jwt_google_1",
                      "isNewUser": true,
                      "user": {
                        "id": "u_g1",
                        "userId": "u_g1",
                        "username": "google_user",
                        "displayName": "Google User",
                        "email": "googleuser@example.com",
                        "emailVerified": true
                      }
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/send-phone-otp" -> 200 to """
                    {"sent":true,"cooldownSeconds":60,"expiresMinutes":5}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/verify-phone-otp" -> 200 to """
                    {
                      "token": "jwt_phone_1",
                      "isNewUser": false,
                      "user": {
                        "id": "u_p1",
                        "userId": "u_p1",
                        "username": "phone_user",
                        "displayName": "Phone User",
                        "phone": "+2348012345678"
                      }
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/chats/group" -> 201 to """
                    {
                      "chatId": "grp_123",
                      "chat": {
                        "id": "grp_123",
                        "participantIds": ["u_p1", "u_02", "u_03"],
                        "creatorId": "u_p1",
                        "creatorName": "Phone User",
                        "isGroup": true,
                        "groupName": "Creators Hub"
                      }
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/posts" -> 201 to """
                    {
                      "post": {
                        "id": "p_media",
                        "authorId": "u_p1",
                        "authorName": "Phone User",
                        "content": "Photo post",
                        "mediaUrl": "data:image/jpeg;base64,abc",
                        "mediaType": "image",
                        "category": "Social"
                      }
                    }
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val googleRes = service.googleAuth(
            GoogleAuthRequest(
                idToken = "google_id_token_xyz",
                countryCode = "NG",
                countryName = "Nigeria",
                countryFlag = "🇳🇬",
                state = "Lagos",
                city = "Lagos",
                currencyCode = "NGN",
                language = "en",
                deviceName = "Pixel",
                deviceKey = "pixel_key"
            )
        )
        assertEquals("jwt_google_1", googleRes.token)
        assertTrue(googleRes.isNewUser)
        assertEquals("u_g1", googleRes.user?.userId)

        val otpSendRes = service.sendPhoneOtp(SendPhoneOtpRequest(phone = "+2348012345678"))
        assertTrue(otpSendRes.sent)
        assertEquals(60, otpSendRes.cooldownSeconds)
        assertEquals(5, otpSendRes.expiresMinutes)

        val otpVerifyRes = service.verifyPhoneOtp(
            VerifyPhoneOtpRequest(
                phone = "+2348012345678",
                code = "123456",
                displayName = "Phone User",
                countryCode = "NG",
                countryName = "Nigeria",
                countryFlag = "🇳🇬",
                state = "Lagos",
                city = "Lagos",
                currencyCode = "NGN",
                language = "en",
                deviceName = "Pixel",
                deviceKey = "pixel_key"
            )
        )
        assertEquals("jwt_phone_1", otpVerifyRes.token)
        assertFalse(otpVerifyRes.isNewUser)
        assertEquals("+2348012345678", otpVerifyRes.user?.phone)

        val groupRes = service.createGroupChat(
            CreateGroupChatRequest(groupName = "Creators Hub", participantIds = listOf("u_02", "u_03"))
        )
        assertEquals("grp_123", groupRes.chatId)
        assertTrue(groupRes.chat?.isGroup == true)
        assertEquals("Creators Hub", groupRes.chat?.groupName)
        assertEquals(3, groupRes.chat?.participantIds?.size)

        val mediaPost = service.createPost(
            CreatePostRequest(
                content = "Photo post",
                category = "Social",
                mediaUrl = "data:image/jpeg;base64,abc",
                mediaType = "image"
            )
        ).post
        assertEquals("image", mediaPost?.mediaType)
        assertEquals("data:image/jpeg;base64,abc", mediaPost?.mediaUrl)
        assertEquals(5, recorded.size)
    }

    @Test
    fun `tiktok reels endpoints serialize duet stitch music filter and cloudinary videoUrl`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_reels_1" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/videos" -> 201 to """{"ok":true}"""
                req.method == "GET" && req.path == "/api/videos" -> 200 to """
                    {
                      "videos": [
                        {
                          "id": "v_duet_1",
                          "authorId": "u_01",
                          "authorName": "Amina",
                          "authorPhotoUrl": "https://res.cloudinary.com/demo/image/upload/a.jpg",
                          "title": "Kano Dance Duet",
                          "caption": "Duet challenge #arewa",
                          "category": "Dance",
                          "durationLabel": "0:15",
                          "videoUrl": "https://res.cloudinary.com/demo/video/upload/duet.mp4",
                          "musicId": "afrobeat_pulse",
                          "musicName": "Afrobeat Pulse • WeApp Sounds",
                          "filterType": "beauty",
                          "reelMode": "duet",
                          "sourceVideoId": "v_orig_0",
                          "sourceVideoUrl": "https://res.cloudinary.com/demo/video/upload/orig.mp4",
                          "sourceAuthorName": "Musa"
                        }
                      ]
                    }
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val createRes = service.createVideo(
            CreateVideoRequest(
                title = "Kano Dance Duet",
                caption = "Duet challenge #arewa",
                category = "Dance",
                durationLabel = "0:15",
                accentTheme = "purple_blue",
                videoUrl = "https://res.cloudinary.com/demo/video/upload/duet.mp4",
                musicId = "afrobeat_pulse",
                musicName = "Afrobeat Pulse • WeApp Sounds",
                filterType = "beauty",
                reelMode = "duet",
                sourceVideoId = "v_orig_0",
                sourceVideoUrl = "https://res.cloudinary.com/demo/video/upload/orig.mp4",
                sourceAuthorName = "Musa"
            )
        )
        assertTrue(createRes.ok)
        assertTrue(recorded[0].body.contains("https://res.cloudinary.com/demo/video/upload/duet.mp4"))
        assertTrue(recorded[0].body.contains("\"reelMode\":\"duet\""))
        assertTrue(recorded[0].body.contains("\"filterType\":\"beauty\""))

        val videos = service.getVideos().videos
        assertEquals(1, videos.size)
        val reel = videos.single()
        assertEquals("https://res.cloudinary.com/demo/video/upload/duet.mp4", reel.videoUrl)
        assertEquals("afrobeat_pulse", reel.musicId)
        assertEquals("beauty", reel.filterType)
        assertEquals("duet", reel.reelMode)
        assertEquals("Musa", reel.sourceAuthorName)
        assertEquals("https://res.cloudinary.com/demo/image/upload/a.jpg", reel.authorPhotoUrl)
    }
}
