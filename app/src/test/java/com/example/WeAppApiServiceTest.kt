package com.example

import com.example.data.CloudinaryUploader
import com.example.data.normalizeApiBaseUrl
import com.example.data.remote.ApiClient
import com.example.data.remote.CreateCommentRequest
import com.example.data.remote.CreateGroupChatRequest
import com.example.data.remote.CreatePostRequest
import com.example.data.remote.CreateStoryRequest
import com.example.data.remote.CreateVideoRequest
import com.example.data.remote.GoogleAuthRequest
import com.example.data.remote.LoginRequest
import com.example.data.remote.LogoutRequest
import com.example.data.remote.MarkEmailVerifiedRequest
import com.example.data.remote.RegisterPushTokenRequest
import com.example.data.remote.RegisterRequest
import com.example.data.remote.SendFriendRequestBody
import com.example.data.remote.SendMessageRequest
import com.example.data.remote.SendPhoneOtpRequest
import com.example.data.remote.SyncUserRequest
import com.example.data.remote.UpdateAppearanceRequest
import com.example.data.remote.UpdatePostRequest
import com.example.data.remote.UploadMediaRequest
import com.example.data.remote.VerifyEmailOtpRequest
import com.example.data.remote.VerifyPhoneOtpRequest
import com.example.data.remote.VerifyTwoFactorRequest
import com.example.data.remote.WatchVideoRewardRequest
import com.example.data.remote.WeAppApiService
import com.example.data.remote.WeAppSocketManager
import com.example.data.remote.WithdrawRequest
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
                    authHeader = req.header("Authorization") ?: tokenProvider()?.let { "Bearer $it" },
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

    @Test
    fun `saved posts post edit delete comment options and chat message options serialize cleanly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_social_actions" }) { req ->
            when {
                req.method == "PUT" && req.path == "/api/feed/posts/p1" -> 200 to """
                    {"post":{"id":"p1","authorId":"u_01","authorName":"Aminu","content":"Updated caption"}}
                """.trimIndent()
                req.method == "DELETE" && req.path == "/api/feed/posts/p1" -> 200 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/feed/posts/p2/save" -> 200 to """{"saved":true}"""
                req.method == "DELETE" && req.path == "/api/feed/posts/p2/save" -> 200 to """{"saved":false}"""
                req.method == "GET" && req.path == "/api/feed/saved" -> 200 to """
                    {"posts":[{"id":"p2","authorId":"u_02","authorName":"Zainab","content":"Saved post"}]}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/feed/comments/c1/like" -> 200 to """{"liked":true}"""
                req.method == "DELETE" && req.path == "/api/feed/comments/c1/like" -> 200 to """{"liked":false}"""
                req.method == "DELETE" && req.path == "/api/feed/comments/c1" -> 200 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/chats/c_12/messages" -> 201 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/chats/c_12/messages/m1/star" -> 200 to """{"starred":true}"""
                req.method == "DELETE" && req.path == "/api/chats/c_12/messages/m1/star" -> 200 to """{"starred":false}"""
                req.method == "DELETE" && req.path == "/api/chats/c_12/messages/m1" -> 200 to """{"ok":true}"""
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val updatedPost = service.updatePost("p1", UpdatePostRequest("Updated caption")).post
        assertEquals("Updated caption", updatedPost?.content)
        assertTrue(service.deletePost("p1").ok)

        assertTrue(service.savePost("p2").saved)
        val saved = service.getSavedPosts().posts
        assertEquals(1, saved.size)
        assertEquals("p2", saved.single().id)
        assertFalse(service.unsavePost("p2").saved)

        assertTrue(service.likeComment("c1").liked)
        assertFalse(service.unlikeComment("c1").liked)
        assertTrue(service.deleteComment("c1").ok)

        val replySend = service.sendChatMessage(
            "c_12",
            SendMessageRequest(
                text = "Sounds great!",
                replyToMessageId = "m0",
                replyToSenderName = "Zainab",
                replyToText = "How is the build?"
            )
        )
        assertTrue(replySend.ok)
        assertTrue(recorded.last().body.contains("\"replyToMessageId\":\"m0\""))

        assertTrue(service.starChatMessage("c_12", "m1").starred)
        assertFalse(service.unstarChatMessage("c_12", "m1").starred)
        assertTrue(service.deleteChatMessage("c_12", "m1", scope = "everyone").ok)
        assertTrue(service.deleteChatMessage("c_12", "m1", scope = "me").ok)
    }

    @Test
    fun `paginated feed, battery saver settings, and push token registration serialize properly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_eff_1" }) { req ->
            when {
                req.method == "GET" && req.path == "/api/feed/posts" -> 200 to """
                    {
                      "posts": [{"id":"p11","authorId":"u_01","authorName":"Aminu","content":"Page 2 post"}],
                      "page": 2,
                      "limit": 10,
                      "hasMore": false
                    }
                """.trimIndent()
                req.method == "PUT" && req.path == "/api/users/me/appearance" -> 200 to """
                    {
                      "user": {
                        "id": "u_01",
                        "userId": "u_01",
                        "username": "aminu",
                        "themeMode": "dark",
                        "dataSaver": true,
                        "batterySaver": true,
                        "autoPlayVideos": false
                      }
                    }
                """.trimIndent()
                req.method == "PUT" && req.path == "/api/safety/push-token" -> 200 to """{"ok":true}"""
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val pageRes = service.getPosts(page = 2, limit = 10)
        assertEquals(2, pageRes.page)
        assertEquals(10, pageRes.limit)
        assertFalse(pageRes.hasMore)
        assertEquals("p11", pageRes.posts.single().id)

        val appearanceRes = service.updateAppearance(
            UpdateAppearanceRequest(
                themeMode = "dark",
                fontSize = "medium",
                language = "en",
                dataSaver = true,
                batterySaver = true,
                autoPlayVideos = false,
                showFewerAds = false
            )
        )
        assertTrue(appearanceRes.user?.dataSaver == true)
        assertTrue(appearanceRes.user?.batterySaver == true)
        assertTrue(recorded[1].body.contains("\"batterySaver\":true"))

        val pushRes = service.registerPushToken(RegisterPushTokenRequest(fcmToken = "fcm_token_sample_xyz"))
        assertTrue(pushRes.ok)
        assertTrue(recorded[2].body.contains("\"fcmToken\":\"fcm_token_sample_xyz\""))
    }

    @Test
    fun `2fa verify, logout, verificationProof, withdraw, https enforcement and upload filters work properly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_hardened_1" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/auth/login" -> 200 to """
                    {"requiresTwoFactor":true,"challengeToken":"chk_2fa","twoFactorEmailMasked":"am***@example.com","userId":"u_01"}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/login/verify-2fa" -> 200 to """
                    {"token":"jwt_after_2fa","user":{"id":"u_01","userId":"u_01","username":"aminu","coins":1200,"emailVerified":true}}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/verify-email-otp" -> 200 to """
                    {"verified":true,"email":"aminu@example.com","verificationProof":"proof_tok_123"}
                """.trimIndent()
                req.method == "PUT" && req.path == "/api/users/me/email-verified" -> 200 to """
                    {"user":{"id":"u_01","userId":"u_01","email":"aminu@example.com","emailVerified":true}}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/wallet/withdraw" -> 201 to """
                    {
                      "user":{"id":"u_01","userId":"u_01","coins":200,"emailVerified":true},
                      "withdraw":{"id":"w_1","userId":"u_01","amountCoins":1000,"payoutMethod":"bank_transfer","destinationMasked":"01***890","status":"pending","accountAgeHours":48}
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/logout" -> 200 to """{"ok":true}"""
                req.method == "PUT" && req.path == "/api/auth/password" -> 200 to """{"ok":true,"token":"jwt_rotated_pwd"}"""
                req.method == "DELETE" && req.path == "/api/users/me/sessions/others" -> 200 to """{"ok":true,"token":"jwt_rotated_sess"}"""
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val challenge = service.login(
            LoginRequest("aminu@example.com", "", "WeApp2026", "Pixel", "dev_1")
        )
        assertTrue(challenge.requiresTwoFactor)
        assertEquals("chk_2fa", challenge.challengeToken)

        val verified2fa = service.verifyTwoFactor(
            VerifyTwoFactorRequest("chk_2fa", "123456", "Pixel", "dev_1")
        )
        assertEquals("jwt_after_2fa", verified2fa.token)
        assertEquals(1200L, verified2fa.user?.coins)

        val otpRes = service.verifyEmailOtp(VerifyEmailOtpRequest("aminu@example.com", "654321"))
        assertTrue(otpRes.verified)
        assertEquals("proof_tok_123", otpRes.verificationProof)

        val marked = service.markEmailVerified(
            MarkEmailVerifiedRequest("aminu@example.com", otpRes.verificationProof, "654321")
        )
        assertTrue(marked.user?.emailVerified == true)

        val withdrawRes = service.withdrawCoins(
            WithdrawRequest(1000L, "bank_transfer", "0123456890", "idem-uuid-1")
        )
        assertEquals(200L, withdrawRes.user?.coins)
        assertEquals("pending", withdrawRes.withdraw?.status)
        assertEquals("01***890", withdrawRes.withdraw?.destinationMasked)

        val pwdRotated = service.updatePassword(
            com.example.data.remote.UpdatePasswordRequest("OldPass123", "NewPass456", "NewPass456")
        )
        assertTrue(pwdRotated.ok)
        assertEquals("jwt_rotated_pwd", pwdRotated.token)

        val sessRotated = service.revokeOtherSessions("dev_1")
        assertTrue(sessRotated.ok)
        assertEquals("jwt_rotated_sess", sessRotated.token)

        val logoutRes = service.logout(LogoutRequest("dev_1", allDevices = false))
        assertTrue(logoutRes.ok)
        assertTrue(recorded.last().body.contains("\"deviceKey\":\"dev_1\""))

        // HTTPS normalization check
        assertEquals("https://api.weapp.com/", normalizeApiBaseUrl("http://api.weapp.com"))
        assertTrue(normalizeApiBaseUrl("https://weapp-ynwd.onrender.com/").startsWith("https://"))

        // Safe upload extension + MIME check
        assertTrue(CloudinaryUploader.isSafeUploadExtensionAndMime("photo.jpg", "image/jpeg", isVideo = false))
        assertTrue(CloudinaryUploader.isSafeUploadExtensionAndMime("photo.webp", "image/webp", isVideo = false))
        assertTrue(CloudinaryUploader.isSafeUploadExtensionAndMime("reel.mp4", "video/mp4", isVideo = true))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("bad.exe", "image/jpeg", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("xss.html", "text/html", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("code.js", "application/javascript", isVideo = false))
    }

    @Test
    fun `friends endpoints, watch-video reward, and upload endpoint serialize properly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_friends_1" }) { req ->
            when {
                req.method == "GET" && req.path == "/api/friends/state" -> 200 to """
                    {
                      "confirmedFriendIds": ["u_10"],
                      "incomingRequests": [
                        {
                          "id": "fr_1",
                          "senderId": "u_20",
                          "receiverId": "u_01",
                          "status": "pending",
                          "senderName": "Amina Bello",
                          "senderPhotoUrl": "",
                          "mutualFriendsCount": 4
                        }
                      ],
                      "outgoingRequestUserIds": ["u_30"],
                      "mutualCountsByUser": {"u_20": 4, "u_30": 2}
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/friends/requests" -> 201 to """
                    {"ok":true,"request":{"id":"fr_2","senderId":"u_01","receiverId":"u_40","status":"pending"}}
                """.trimIndent()
                req.method == "DELETE" && req.path == "/api/friends/requests/u_40" -> 200 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/friends/requests/fr_1/confirm" -> 200 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/friends/requests/fr_2/reject" -> 200 to """{"ok":true}"""
                req.method == "POST" && req.path == "/api/wallet/watch-video" -> 200 to """
                    {"user":{"id":"u_01","userId":"u_01","coins":305},"awardedCoins":5}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/upload" -> 201 to """
                    {"ok":true,"fileName":"weapp_123.webp","mimeType":"image/webp","sizeBytes":1024,"secureUrl":"https://res.cloudinary.com/demo/image/upload/weapp_123.webp"}
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val state = service.getFriendsState()
        assertEquals(listOf("u_10"), state.confirmedFriendIds)
        assertEquals(1, state.incomingRequests.size)
        assertEquals(4, state.incomingRequests.single().mutualFriendsCount)
        assertEquals(listOf("u_30"), state.outgoingRequestUserIds)
        assertEquals(2, state.mutualCountsByUser["u_30"])

        val sendRes = service.sendFriendRequest(SendFriendRequestBody("u_40"))
        assertTrue(sendRes.ok)
        assertEquals("u_40", sendRes.request?.receiverId)

        assertTrue(service.cancelFriendRequest("u_40").ok)
        assertTrue(service.confirmFriendRequest("fr_1").ok)
        assertTrue(service.rejectFriendRequest("fr_2").ok)

        val rewardRes = service.watchVideoReward(WatchVideoRewardRequest("vid_01", 12))
        assertEquals(5L, rewardRes.awardedCoins)
        assertEquals(305L, rewardRes.user?.coins)

        val uploadRes = service.uploadMedia(UploadMediaRequest("pic.webp", "image/webp", "UklGRg=="))
        assertTrue(uploadRes.ok)
        assertEquals("https://res.cloudinary.com/demo/image/upload/weapp_123.webp", uploadRes.secureUrl)
        assertEquals(7, recorded.size)
    }

    @Test
    fun `firebase sync-user endpoint preserves firebase bearer header and deserializes custom tokens`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "backend_jwt_should_not_override" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/auth/sync-user" -> 200 to """
                    {
                      "token": "weapp_jwt_synced_1",
                      "user": {
                        "id": "u_fb_1",
                        "userId": "u_fb_1",
                        "firebaseUid": "fb_uid_999",
                        "username": "zainab_fb",
                        "displayName": "Zainab Musa",
                        "email": "zainab@example.com",
                        "coins": 100
                      },
                      "isNewUser": true
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/auth/login" -> 200 to """
                    {
                      "token": "weapp_jwt_login_1",
                      "firebaseCustomToken": "fb_custom_tok_abc",
                      "user": {
                        "id": "u_02",
                        "userId": "u_02",
                        "firebaseUid": "fb_uid_02",
                        "username": "musa_ali",
                        "displayName": "Musa Ali",
                        "email": "musa@example.com"
                      }
                    }
                """.trimIndent()
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val syncRes = service.syncFirebaseUser(
            bearerFirebaseToken = "Bearer firebase_id_token_xyz",
            body = SyncUserRequest(
                name = "Zainab Musa",
                displayName = "Zainab Musa",
                username = "zainab_fb",
                country = "Nigeria",
                countryName = "Nigeria",
                countryCode = "NG",
                countryFlag = "🇳🇬",
                city = "Kano",
                language = "ha",
                currency = "NGN",
                currencyCode = "NGN"
            )
        )
        assertEquals("weapp_jwt_synced_1", syncRes.token)
        assertTrue(syncRes.isNewUser)
        assertEquals("fb_uid_999", syncRes.user?.firebaseUid)
        assertEquals("Bearer firebase_id_token_xyz", recorded[0].authHeader)
        assertTrue(recorded[0].body.contains("\"username\":\"zainab_fb\""))

        val loginRes = service.login(
            LoginRequest(
                identifier = "musa@example.com",
                phone = "",
                password = "Password1",
                deviceName = "Pixel 8",
                deviceKey = "google_husky",
                firebaseIdToken = "firebase_optional_id_tok"
            )
        )
        assertEquals("fb_custom_tok_abc", loginRes.firebaseCustomToken)
        assertTrue(recorded[1].body.contains("\"firebaseIdToken\":\"firebase_optional_id_tok\""))
    }

    @Test
    fun `socket manager builds wss socket io url and parses chat and push event frames`() {
        assertEquals(
            "wss://weapp-ynwd.onrender.com/socket.io/?EIO=4&transport=websocket",
            WeAppSocketManager.buildSocketWsUrl("https://weapp-ynwd.onrender.com/")
        )
        assertEquals(
            "wss://api.weapp.example/socket.io/?EIO=4&transport=websocket",
            WeAppSocketManager.buildSocketWsUrl("http://api.weapp.example")
        )

        val chatEvent = WeAppSocketManager.parseSocketIoEventFrame(
            """42["chat:message",{"chatId":"dm_1","senderId":"u_2","senderName":"Zainab","text":"Sannu"}]"""
        )
        assertNotNull(chatEvent)
        assertEquals("chat:message", chatEvent?.first)
        assertEquals("dm_1", chatEvent?.second?.get("chatId"))
        assertEquals("Sannu", chatEvent?.second?.get("text"))

        val pushEvent = WeAppSocketManager.parseSocketIoEventFrame(
            """42["notification:push",{"title":"New Like","body":"Musa liked your post"}]"""
        )
        assertNotNull(pushEvent)
        assertEquals("notification:push", pushEvent?.first)
        assertEquals("New Like", pushEvent?.second?.get("title"))
        assertEquals("Musa liked your post", pushEvent?.second?.get("body"))

        assertEquals(null, WeAppSocketManager.parseSocketIoEventFrame("2"))
        assertEquals(null, WeAppSocketManager.parseSocketIoEventFrame("40{\"sid\":\"abc\"}"))
    }

    @Test
    fun `security guards enforce wss transport, block local or cleartext hosts, reject unsafe uploads, and omit privilege DTO fields`() {
        // 1. Cleartext HTTP / localhost / emulator hosts are upgraded or redirected to HTTPS production host
        val fromHttp = normalizeApiBaseUrl("http://api.weapp.example")
        assertTrue(fromHttp.startsWith("https://"))
        assertFalse(normalizeApiBaseUrl("http://10.0.2.2:5000").contains("10.0.2.2"))
        assertFalse(normalizeApiBaseUrl("http://localhost:5000").contains("localhost"))
        assertFalse(normalizeApiBaseUrl("http://127.0.0.1:5000").contains("127.0.0.1"))

        // 2. Socket manager always uses wss:// even if passed an http:// URL, and ignores corrupt Socket.IO frames safely
        assertTrue(WeAppSocketManager.buildSocketWsUrl("http://weapp-ynwd.onrender.com").startsWith("wss://"))
        assertEquals(null, WeAppSocketManager.parseSocketIoEventFrame("42not-json"))
        assertEquals(null, WeAppSocketManager.parseSocketIoEventFrame("42[]"))
        assertEquals(null, WeAppSocketManager.parseSocketIoEventFrame("42[123,{}]"))

        // 3. Upload extension + MIME guard blocks double extensions, SVG scripts, HTML, and cross-type spoofing
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("photo.jpg.html", "text/html", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("vector.svg", "image/svg+xml", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("app.apk", "application/vnd.android.package-archive", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("video.mp4", "video/mp4", isVideo = false))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("photo.jpg", "image/jpeg", isVideo = true))

        // 4. Client account DTOs never serialize server-managed fields (coins, emailVerified, plan)
        val regJson = ApiClient.moshi.adapter(RegisterRequest::class.java).toJson(
            RegisterRequest(
                username = "aminu",
                displayName = "Aminu",
                email = "aminu@example.com",
                phone = "+2348012345678",
                password = "Password123",
                countryCode = "NG",
                countryName = "Nigeria",
                countryFlag = "🇳🇬",
                state = "Kano",
                city = "Kano",
                currencyCode = "NGN",
                bio = "",
                dateOfBirth = "",
                gender = "",
                photoUrl = "",
                themeMode = "light",
                language = "en",
                passwordLockEnabled = false,
                deviceName = "Pixel",
                deviceKey = "dev_1"
            )
        )
        assertFalse(regJson.contains("\"coins\""))
        assertFalse(regJson.contains("\"emailVerified\""))
        assertFalse(regJson.contains("\"plan\""))
    }

    @Test
    fun `2fa resend challengeToken, extended privacy options, and reel safety reports serialize cleanly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_align_1" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/auth/send-email-otp" -> 200 to """
                    {"sent":true,"cooldownSeconds":60,"expiresMinutes":10}
                """.trimIndent()
                req.method == "PUT" && req.path == "/api/users/me/privacy" -> 200 to """
                    {
                      "user": {
                        "id": "u_01",
                        "userId": "u_01",
                        "privacyPosts": "Friends of Friends",
                        "privacyFollow": "Friends of Friends",
                        "privacyMessage": "No One",
                        "privacyTag": "No One"
                      }
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/safety/reports" -> 201 to """{"ok":true}"""
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        val resend2fa = service.sendEmailOtp(
            com.example.data.remote.SendEmailOtpRequest(
                email = "",
                purpose = "2fa_login",
                language = "ha",
                challengeToken = "chk_2fa_tok"
            )
        )
        assertTrue(resend2fa.sent)
        assertTrue(recorded[0].body.contains("\"purpose\":\"2fa_login\""))
        assertTrue(recorded[0].body.contains("\"challengeToken\":\"chk_2fa_tok\""))

        val privacyRes = service.updatePrivacy(
            com.example.data.remote.UpdatePrivacyRequest(
                privacyPosts = "Friends of Friends",
                privacyFollow = "Friends of Friends",
                privacyMessage = "No One",
                privacyFriends = "Friends",
                privacyTag = "No One",
                privacyContact = "Only Me",
                privacyBirthday = "Friends",
                searchableByEmail = true,
                searchableByPhone = false,
                searchableByUsername = true
            )
        )
        assertEquals("Friends of Friends", privacyRes.user?.privacyPosts)
        assertEquals("No One", privacyRes.user?.privacyMessage)

        val reportRes = service.submitReport(
            com.example.data.remote.ContentReportRequest(
                targetType = "reel",
                targetId = "reel_99",
                reason = "Spam",
                details = "Misleading clip"
            )
        )
        assertTrue(reportRes.ok)
        assertTrue(recorded[2].body.contains("\"targetType\":\"reel\""))
    }

    @Test
    fun `status 24h, paystack checkout, sounds, friend profile, codm, and voice waveform serialize properly`() = runTest {
        val (service, recorded) = createMockService(tokenProvider = { "jwt_v2_999" }) { req ->
            when {
                req.method == "POST" && req.path == "/api/status" -> 201 to """
                    {"status":{"id":"st_1","authorId":"u_01","authorName":"Aminu","mediaType":"text","text":"Sannu WeApp","backgroundColor":"#7C3AED","expiresAt":1800000000000}}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/status/feed" -> 200 to """
                    {"statuses":[{"id":"st_1","authorId":"u_01","authorName":"Aminu","mediaType":"text","text":"Sannu WeApp","viewsCount":3,"viewedByMe":false}]}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/status/st_1/view" -> 200 to """
                    {"status":{"id":"st_1","viewsCount":4,"viewedByMe":true}}
                """.trimIndent()
                req.method == "POST" && req.path == "/api/payments/initialize" -> 200 to """
                    {"authorizationUrl":"https://checkout.paystack.com/xyz123","accessCode":"acc_123","reference":"weapp_pro_ref_1","plan":"PRO"}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/payments/verify/weapp_pro_ref_1" -> 200 to """
                    {"verified":true,"status":"success","plan":"PRO","user":{"id":"u_01","userId":"u_01","plan":"PRO","coins":500}}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/sounds/trending" -> 200 to """
                    {"sounds":[{"id":"snd_1","title":"Arewa Vibe","artist":"DJ Kano","plays":200,"usesCount":12,"likesCount":30,"viewsCount":100,"trendingScore":370,"streamUrl":"https://discoveryprovider.audius.co/v1/tracks/1/stream"}]}
                """.trimIndent()
                req.method == "GET" && req.path == "/api/users/u_02/profile" -> 200 to """
                    {
                      "user":{"id":"u_02","userId":"u_02","username":"zainab","displayName":"Zainab Musa"},
                      "friendshipStatus":"friends",
                      "friendsCount":1200,
                      "previewFriends":[{"id":"u_03","userId":"u_03","username":"musa","displayName":"Musa"}],
                      "posts":[{"id":"p_9","authorId":"u_02","content":"Friends only post","postPrivacy":"Friends Only"}],
                      "photos":["https://res.cloudinary.com/demo/image/upload/p1.jpg"],
                      "canSeeFriendsOnlyPosts":true
                    }
                """.trimIndent()
                req.method == "POST" && req.path == "/api/chats/c_1/messages" -> 201 to """{"ok":true}"""
                else -> 404 to """{"error":"Not found"}"""
            }
        }

        // Game catalog verifies CODM (not truncated "CO")
        assertTrue(com.example.data.SupportedGames.all.contains("CODM"))
        assertFalse(com.example.data.SupportedGames.all.contains("CO"))

        val createdStatus = service.createStatus(
            com.example.data.remote.CreateStatusRequest(
                mediaType = "text",
                text = "Sannu WeApp",
                backgroundColor = "#7C3AED"
            )
        ).status
        assertEquals("st_1", createdStatus?.id)
        assertEquals("#7C3AED", createdStatus?.backgroundColor)

        val feedStatuses = service.getStatusFeed().statuses
        assertEquals(1, feedStatuses.size)
        val viewedStatus = service.markStatusViewed("st_1").status
        assertEquals(4, viewedStatus?.viewsCount)
        assertTrue(viewedStatus?.viewedByMe == true)

        val payInit = service.initializePaystackPayment(com.example.data.remote.PaystackInitRequest("PRO"))
        assertEquals("https://checkout.paystack.com/xyz123", payInit.authorizationUrl)
        assertEquals("weapp_pro_ref_1", payInit.reference)

        val payVerify = service.verifyPaystackPayment("weapp_pro_ref_1")
        assertTrue(payVerify.verified)
        assertEquals("PRO", payVerify.user?.plan)
        assertEquals(500L, payVerify.user?.coins)

        val sounds = service.getTrendingSounds().sounds
        assertEquals("Arewa Vibe", sounds.single().title)
        assertEquals(370L, sounds.single().trendingScore)

        val fp = service.getUserProfile("u_02")
        assertEquals("friends", fp.friendshipStatus)
        assertEquals(1200, fp.friendsCount)
        assertEquals(1, fp.photos.size)
        assertEquals("Friends Only", fp.posts.single().postPrivacy)

        val audioSend = service.sendChatMessage(
            "c_1",
            SendMessageRequest(
                text = "Voice note (0:04)",
                messageType = "audio",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/voice.m4a",
                audioDurationSec = 4,
                waveform = listOf(12, 48, 82, 34)
            )
        )
        assertTrue(audioSend.ok)
        assertTrue(recorded.last().body.contains("\"messageType\":\"audio\""))
        assertTrue(recorded.last().body.contains("\"waveform\":[12,48,82,34]"))

        // Audio upload allowlist validation
        assertTrue(CloudinaryUploader.isSafeUploadExtensionAndMime("beat.mp3", "audio/mpeg", isVideo = false, isAudio = true))
        assertTrue(CloudinaryUploader.isSafeUploadExtensionAndMime("voice.m4a", "audio/mp4", isVideo = false, isAudio = true))
        assertFalse(CloudinaryUploader.isSafeUploadExtensionAndMime("script.html", "text/html", isVideo = false, isAudio = true))
    }

    @Test
    fun `chat edit 15m window, media save check, socket action events, and ha-en localization work properly`() {
        val now = 1_750_000_000_000L
        val editableMsg = com.example.data.ChatMessage(
            id = "m1",
            chatId = "c1",
            senderId = "u_me",
            senderName = "Aminu",
            text = "Sannu",
            messageType = "text",
            createdAt = now - (14L * 60L * 1000L)
        )
        assertTrue(com.example.ui.components.canEditChatMessage(editableMsg, "u_me", now))
        assertFalse(com.example.ui.components.canEditChatMessage(editableMsg, "u_other", now))
        assertFalse(
            com.example.ui.components.canEditChatMessage(
                editableMsg.copy(createdAt = now - (16L * 60L * 1000L)),
                "u_me",
                now
            )
        )
        assertFalse(
            com.example.ui.components.canEditChatMessage(
                editableMsg.copy(messageType = "image", mediaUrl = "https://res.cloudinary.com/demo/image/upload/a.jpg"),
                "u_me",
                now
            )
        )
        assertFalse(
            com.example.ui.components.canEditChatMessage(
                editableMsg.copy(deletedForEveryone = true),
                "u_me",
                now
            )
        )

        assertFalse(com.example.ui.components.canSaveMessageMediaToPhone(editableMsg))
        assertTrue(
            com.example.ui.components.canSaveMessageMediaToPhone(
                editableMsg.copy(messageType = "image", mediaUrl = "https://res.cloudinary.com/demo/image/upload/a.jpg")
            )
        )
        assertTrue(
            com.example.ui.components.canSaveMessageMediaToPhone(
                editableMsg.copy(messageType = "video", mediaUrl = "https://res.cloudinary.com/demo/video/upload/v.mp4")
            )
        )
        assertTrue(
            com.example.ui.components.canSaveMessageMediaToPhone(
                editableMsg.copy(messageType = "audio", mediaUrl = "https://res.cloudinary.com/demo/video/upload/a.m4a")
            )
        )
        assertTrue(
            com.example.ui.components.canSaveMessageMediaToPhone(
                editableMsg.copy(messageType = "document", mediaUrl = "https://res.cloudinary.com/demo/raw/upload/doc.pdf")
            )
        )
        assertFalse(
            com.example.ui.components.canSaveMessageMediaToPhone(
                editableMsg.copy(
                    messageType = "document",
                    mediaUrl = "https://res.cloudinary.com/demo/raw/upload/doc.pdf",
                    deletedForEveryone = true
                )
            )
        )

        // Socket.IO action event frames
        val editedEvent = WeAppSocketManager.parseSocketIoEventFrame(
            """42["message:edited",{"chatId":"c1","messageId":"m1","text":"Updated"}]"""
        )
        assertEquals("message:edited", editedEvent?.first)
        assertEquals("Updated", editedEvent?.second?.get("text"))

        val deletedEvent = WeAppSocketManager.parseSocketIoEventFrame(
            """42["message:deleted",{"chatId":"c1","messageId":"m1","text":"An goge wannan sakon"}]"""
        )
        assertEquals("message:deleted", deletedEvent?.first)
        assertEquals("An goge wannan sakon", deletedEvent?.second?.get("text"))

        // English & Hausa localization keys
        val en = com.example.localization.stringsFor("en")
        val ha = com.example.localization.stringsFor("ha")
        assertEquals("An goge wannan sakon", en.deletedMessageText)
        assertEquals("An goge wannan sakon", ha.deletedMessageText)
        assertTrue(en.copied.isNotBlank())
        assertTrue(ha.copied.isNotBlank())
        assertTrue(ha.copyCaption != en.copyCaption || ha.deleteForEveryone != en.deleteForEveryone)
    }
}
