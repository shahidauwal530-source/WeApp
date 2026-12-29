package com.example.data

import com.example.data.local.LocalSyncState

/**
 * In-app starter catalog mirroring server/src/utils/seedContent.js (15 posts + 15 reels = 30 total).
 *
 * Each starter item carries the exact same `clientPostId` / `clientReelId` as the server seed so
 * that once the backend serves the persisted MongoDB records, `WeAppRepository` automatically
 * omits the matching starter copy with zero duplicates.
 */
object StarterContentCatalog {
    const val ITEM_PREFIX = "starter_seed_"
    const val COMMENT_PREFIX = "starter_comment_"

    private val anchorMs: Long = System.currentTimeMillis()
    private const val HOUR_MS: Long = 3_600_000L

    fun isStarterId(id: String): Boolean = id.startsWith(ITEM_PREFIX)

    fun isStarterCommentId(id: String): Boolean = id.startsWith(COMMENT_PREFIX)

    private data class SeedCreator(
        val userId: String,
        val displayName: String,
        val city: String,
        val countryCode: String,
        val countryFlag: String,
        val plan: String
    )

    private val creators: Map<String, SeedCreator> = mapOf(
        "weapp_seed_aminu" to SeedCreator(
            userId = "weapp_seed_aminu",
            displayName = "Aminu Bello",
            city = "Kano",
            countryCode = "NG",
            countryFlag = "🇳🇬",
            plan = "PRO"
        ),
        "weapp_seed_kausar" to SeedCreator(
            userId = "weapp_seed_kausar",
            displayName = "Kausar Auwal",
            city = "Lagos",
            countryCode = "NG",
            countryFlag = "🇳🇬",
            plan = "VIP"
        ),
        "weapp_seed_yusuf" to SeedCreator(
            userId = "weapp_seed_yusuf",
            displayName = "Yusuf Ibrahim",
            city = "Abuja",
            countryCode = "NG",
            countryFlag = "🇳🇬",
            plan = "PRO"
        ),
        "weapp_seed_fatima" to SeedCreator(
            userId = "weapp_seed_fatima",
            displayName = "Fatima Sadiq",
            city = "Kaduna",
            countryCode = "NG",
            countryFlag = "🇳🇬",
            plan = "FREE"
        ),
        "weapp_seed_chidi" to SeedCreator(
            userId = "weapp_seed_chidi",
            displayName = "Chidi Okonkwo",
            city = "Accra",
            countryCode = "GH",
            countryFlag = "🇬🇭",
            plan = "PRO"
        ),
        "weapp_seed_zainab" to SeedCreator(
            userId = "weapp_seed_zainab",
            displayName = "Zainab Musa",
            city = "London",
            countryCode = "GB",
            countryFlag = "🇬🇧",
            plan = "VIP"
        )
    )

    private fun post(
        clientPostId: String,
        authorId: String,
        category: String,
        content: String,
        likesCount: Long,
        commentsCount: Long,
        sharesCount: Long,
        hoursAgo: Int
    ): Post {
        val creator = creators.getValue(authorId)
        val createdAt = anchorMs - hoursAgo * HOUR_MS
        return Post(
            id = "$ITEM_PREFIX$clientPostId",
            authorId = creator.userId,
            authorName = creator.displayName,
            authorCity = creator.city,
            authorCountryCode = creator.countryCode,
            authorCountryFlag = creator.countryFlag,
            authorPlan = creator.plan,
            content = content,
            mediaUrl = "",
            thumbnailUrl = "",
            clientPostId = clientPostId,
            mediaType = "none",
            category = category,
            postPrivacy = "Public",
            visibility = "public",
            likesCount = likesCount,
            commentsCount = commentsCount,
            sharesCount = sharesCount,
            localSyncState = LocalSyncState.SYNCED,
            createdAt = createdAt,
            updatedAt = createdAt
        )
    }

    private fun reel(
        clientReelId: String,
        authorId: String,
        title: String,
        caption: String,
        category: String,
        durationLabel: String,
        accentTheme: String,
        musicId: String,
        musicName: String,
        filterType: String,
        likesCount: Long,
        commentsCount: Long,
        sharesCount: Long,
        hoursAgo: Int
    ): VideoReel {
        val creator = creators.getValue(authorId)
        val createdAt = anchorMs - hoursAgo * HOUR_MS
        return VideoReel(
            id = "$ITEM_PREFIX$clientReelId",
            authorId = creator.userId,
            authorName = creator.displayName,
            authorPhotoUrl = "",
            authorCity = creator.city,
            authorCountryCode = creator.countryCode,
            authorCountryFlag = creator.countryFlag,
            title = title,
            caption = caption,
            category = category,
            durationLabel = durationLabel,
            videoUrl = null,
            thumbnailUrl = "",
            clientReelId = clientReelId,
            musicId = musicId,
            musicName = musicName,
            filterType = filterType,
            reelMode = "normal",
            accentTheme = accentTheme,
            visibility = "public",
            allowDownload = true,
            likesCount = likesCount,
            commentsCount = commentsCount,
            sharesCount = sharesCount,
            localSyncState = LocalSyncState.SYNCED,
            createdAt = createdAt,
            updatedAt = createdAt
        )
    }

    fun posts(): List<Post> = listOf(
        post(
            clientPostId = "seed_post_01",
            authorId = "weapp_seed_aminu",
            category = "Social",
            content = "Barka da zuwa WeApp! Wane birni kake? Ka rubuta sunan garinka a comment mu hadu mu zama abokai.",
            likesCount = 48L,
            commentsCount = 14L,
            sharesCount = 6L,
            hoursAgo = 2
        ),
        post(
            clientPostId = "seed_post_02",
            authorId = "weapp_seed_yusuf",
            category = "Gaming",
            content = "Who is ready for a Free Fire 4v4 room tonight at 9 PM? Drop your username or challenge me directly in Global Arena!",
            likesCount = 72L,
            commentsCount = 23L,
            sharesCount = 11L,
            hoursAgo = 4
        ),
        post(
            clientPostId = "seed_post_03",
            authorId = "weapp_seed_kausar",
            category = "Lifestyle",
            content = "Friday mood in Lagos: fresh Masa and Miyan Taushe still wins over fast food every single time. Me kuka fi so?",
            likesCount = 95L,
            commentsCount = 31L,
            sharesCount = 9L,
            hoursAgo = 6
        ),
        post(
            clientPostId = "seed_post_04",
            authorId = "weapp_seed_fatima",
            category = "Business",
            content = "Karamar shawara ta yau: Fara kasuwancinka da abin da kake da shi yau, kar ka jira komai ya cika dari bisa dari kafin ka fara.",
            likesCount = 120L,
            commentsCount = 18L,
            sharesCount = 27L,
            hoursAgo = 9
        ),
        post(
            clientPostId = "seed_post_05",
            authorId = "weapp_seed_chidi",
            category = "Sports",
            content = "Weekend EAFC debate: Which team is actually unbeatable right now when playing with friends? Real Madrid, Man City, or Arsenal?",
            likesCount = 64L,
            commentsCount = 29L,
            sharesCount = 5L,
            hoursAgo = 12
        ),
        post(
            clientPostId = "seed_post_06",
            authorId = "weapp_seed_zainab",
            category = "Motivation",
            content = "Small consistent steps beat sudden bursts of motivation. Pick one goal for this week and give it 30 focused minutes every day.",
            likesCount = 88L,
            commentsCount = 12L,
            sharesCount = 19L,
            hoursAgo = 16
        ),
        post(
            clientPostId = "seed_post_07",
            authorId = "weapp_seed_aminu",
            category = "Tech",
            content = "Kun gwada sabon tsarin Privacy a WeApp? Yanzu kana da cikakken iko kan wanda zai ga posts dinka, wanda zai tura maka sako, da jerin abokanka.",
            likesCount = 53L,
            commentsCount = 9L,
            sharesCount = 14L,
            hoursAgo = 20
        ),
        post(
            clientPostId = "seed_post_08",
            authorId = "weapp_seed_yusuf",
            category = "Gaming",
            content = "PUBG Mobile tip: Always keep smoke grenades for the final circle. A well-placed smoke has saved more ranked matches than any sniper rifle.",
            likesCount = 81L,
            commentsCount = 16L,
            sharesCount = 13L,
            hoursAgo = 24
        ),
        post(
            clientPostId = "seed_post_09",
            authorId = "weapp_seed_kausar",
            category = "Music",
            content = "Built-in Afrobeat Pulse da Arewa Kalangu Groove a cikin Reels suna bada kyakkyawan sauti sosai. Wane sauti kuka fi amfani da shi?",
            likesCount = 67L,
            commentsCount = 15L,
            sharesCount = 8L,
            hoursAgo = 28
        ),
        post(
            clientPostId = "seed_post_10",
            authorId = "weapp_seed_fatima",
            category = "Lifestyle",
            content = "How do you manage your phone screen time while still building your online brand? Share your best habit below!",
            likesCount = 44L,
            commentsCount = 11L,
            sharesCount = 4L,
            hoursAgo = 32
        ),
        post(
            clientPostId = "seed_post_11",
            authorId = "weapp_seed_chidi",
            category = "Music",
            content = "Working on a clean late-night lo-fi beat inspired by Accra rain and Lagos traffic energy. Should we drop a remix challenge on WeApp?",
            likesCount = 77L,
            commentsCount = 21L,
            sharesCount = 10L,
            hoursAgo = 36
        ),
        post(
            clientPostId = "seed_post_12",
            authorId = "weapp_seed_zainab",
            category = "Social",
            content = "Kullum ka yi kokarin yada alheri da gaskiya a social media. A single kind comment can brighten someone else’s entire day.",
            likesCount = 109L,
            commentsCount = 17L,
            sharesCount = 22L,
            hoursAgo = 40
        ),
        post(
            clientPostId = "seed_post_13",
            authorId = "weapp_seed_aminu",
            category = "Tech",
            content = "Marketplace tip: Write a clear title, honest condition, and realistic price so buyers can message you fast and close deals safely.",
            likesCount = 39L,
            commentsCount = 7L,
            sharesCount = 6L,
            hoursAgo = 44
        ),
        post(
            clientPostId = "seed_post_14",
            authorId = "weapp_seed_yusuf",
            category = "Gaming",
            content = "Rank Points reset grind! Tag your favorite teammate and let’s climb the WeApp Global Arena leaderboard together this week.",
            likesCount = 58L,
            commentsCount = 19L,
            sharesCount = 7L,
            hoursAgo = 48
        ),
        post(
            clientPostId = "seed_post_15",
            authorId = "weapp_seed_kausar",
            category = "Lifestyle",
            content = "Morning reminder from Lagos: drink water, call your family, stay focused, and claim your daily WeCoins reward.",
            likesCount = 91L,
            commentsCount = 13L,
            sharesCount = 11L,
            hoursAgo = 52
        )
    )

    fun reels(): List<VideoReel> = listOf(
        reel(
            clientReelId = "seed_reel_01",
            authorId = "weapp_seed_kausar",
            title = "Arewa Kalangu Vibes",
            caption = "Dandalin nishadi da Arewa Kalangu Groove! Ku bi mu domin sabbin bidiyoyi kullum. #WeApp #Arewa",
            category = "Music",
            durationLabel = "0:25",
            accentTheme = "sunset_fire",
            musicId = "arewa_groove",
            musicName = "Arewa Kalangu Groove",
            filterType = "beauty",
            likesCount = 142L,
            commentsCount = 24L,
            sharesCount = 18L,
            hoursAgo = 1
        ),
        reel(
            clientReelId = "seed_reel_02",
            authorId = "weapp_seed_yusuf",
            title = "Free Fire Clutch Guide",
            caption = "3 quick movement tricks to win more 1v1 rooms in the Global Arena. #FreeFire #Gaming",
            category = "Gaming",
            durationLabel = "0:30",
            accentTheme = "neon_cyan",
            musicId = "trap_hiphop",
            musicName = "Street Trap Beat",
            filterType = "normal",
            likesCount = 186L,
            commentsCount = 31L,
            sharesCount = 29L,
            hoursAgo = 3
        ),
        reel(
            clientReelId = "seed_reel_03",
            authorId = "weapp_seed_chidi",
            title = "Afrobeat Weekend Energy",
            caption = "Turn up the volume and feel the rhythm from Accra to Kano to Lagos! #Afrobeats #Dance",
            category = "Music",
            durationLabel = "0:20",
            accentTheme = "purple_blue",
            musicId = "afrobeat_pulse",
            musicName = "Afrobeat Pulse",
            filterType = "vintage",
            likesCount = 164L,
            commentsCount = 20L,
            sharesCount = 22L,
            hoursAgo = 5
        ),
        reel(
            clientReelId = "seed_reel_04",
            authorId = "weapp_seed_fatima",
            title = "Hanyoyin Samun Nasara",
            caption = "Dabarun tsara lokaci guda uku da za su taimake ka ci gaba a kasuwanci da karatu. #Motivation",
            category = "Education",
            durationLabel = "0:35",
            accentTheme = "emerald_pulse",
            musicId = "lofi_chill",
            musicName = "Lo-Fi Night Chill",
            filterType = "normal",
            likesCount = 138L,
            commentsCount = 16L,
            sharesCount = 34L,
            hoursAgo = 7
        ),
        reel(
            clientReelId = "seed_reel_05",
            authorId = "weapp_seed_aminu",
            title = "WeApp Privacy Walkthrough",
            caption = "Yadda za ka rufe posts dinka zuwa Friends Only kuma ka kare account dinka cikin sauki. #WeAppTips",
            category = "Tech",
            durationLabel = "0:28",
            accentTheme = "purple_blue",
            musicId = "lofi_chill",
            musicName = "Lo-Fi Night Chill",
            filterType = "normal",
            likesCount = 112L,
            commentsCount = 14L,
            sharesCount = 26L,
            hoursAgo = 10
        ),
        reel(
            clientReelId = "seed_reel_06",
            authorId = "weapp_seed_zainab",
            title = "Calm Evening Reset",
            caption = "A quiet moment to breathe, reflect, and reset your mind for tomorrow. #Wellness #London",
            category = "Lifestyle",
            durationLabel = "0:18",
            accentTheme = "neon_cyan",
            musicId = "lofi_chill",
            musicName = "Lo-Fi Night Chill",
            filterType = "bw",
            likesCount = 94L,
            commentsCount = 9L,
            sharesCount = 12L,
            hoursAgo = 14
        ),
        reel(
            clientReelId = "seed_reel_07",
            authorId = "weapp_seed_yusuf",
            title = "PUBG Final Circle Tips",
            caption = "Keep cover, rotate early, and communicate with your squad to secure the win! #PUBG",
            category = "Gaming",
            durationLabel = "0:32",
            accentTheme = "emerald_pulse",
            musicId = "trap_hiphop",
            musicName = "Street Trap Beat",
            filterType = "normal",
            likesCount = 155L,
            commentsCount = 27L,
            sharesCount = 21L,
            hoursAgo = 18
        ),
        reel(
            clientReelId = "seed_reel_08",
            authorId = "weapp_seed_kausar",
            title = "Dance Pop Challenge",
            caption = "Who can match this vibe? Tap Duet and show us your own moves! #WeAppDuet #Trending",
            category = "Trending",
            durationLabel = "0:15",
            accentTheme = "sunset_fire",
            musicId = "dance_pop",
            musicName = "Dance Pop Energy",
            filterType = "funny",
            likesCount = 214L,
            commentsCount = 38L,
            sharesCount = 41L,
            hoursAgo = 22
        ),
        reel(
            clientReelId = "seed_reel_09",
            authorId = "weapp_seed_chidi",
            title = "EAFC Skill Move Mix",
            caption = "Clean stepovers and quick passes to unlock tight defenses online. #EAFC #Football",
            category = "Sports",
            durationLabel = "0:24",
            accentTheme = "neon_cyan",
            musicId = "afrobeat_pulse",
            musicName = "Afrobeat Pulse",
            filterType = "normal",
            likesCount = 129L,
            commentsCount = 19L,
            sharesCount = 15L,
            hoursAgo = 26
        ),
        reel(
            clientReelId = "seed_reel_10",
            authorId = "weapp_seed_aminu",
            title = "Kano Tech Corner",
            caption = "Fasahar zamani na bude kofofin aiki ga matasa a ko ina. Koyi sabuwar fasaha daya a wannan watan!",
            category = "Tech",
            durationLabel = "0:30",
            accentTheme = "purple_blue",
            musicId = "dance_pop",
            musicName = "Dance Pop Energy",
            filterType = "vintage",
            likesCount = 103L,
            commentsCount = 13L,
            sharesCount = 17L,
            hoursAgo = 30
        ),
        reel(
            clientReelId = "seed_reel_11",
            authorId = "weapp_seed_fatima",
            title = "Online Selling Mistakes",
            caption = "Avoid these 3 mistakes when listing items on the WeApp Marketplace so buyers trust your shop.",
            category = "Business",
            durationLabel = "0:27",
            accentTheme = "sunset_fire",
            musicId = "afrobeat_pulse",
            musicName = "Afrobeat Pulse",
            filterType = "beauty",
            likesCount = 118L,
            commentsCount = 15L,
            sharesCount = 25L,
            hoursAgo = 34
        ),
        reel(
            clientReelId = "seed_reel_12",
            authorId = "weapp_seed_zainab",
            title = "Vintage City Stories",
            caption = "Black and white mood capturing timeless moments across busy city streets. #Photography",
            category = "Lifestyle",
            durationLabel = "0:22",
            accentTheme = "purple_blue",
            musicId = "lofi_chill",
            musicName = "Lo-Fi Night Chill",
            filterType = "bw",
            likesCount = 89L,
            commentsCount = 11L,
            sharesCount = 9L,
            hoursAgo = 38
        ),
        reel(
            clientReelId = "seed_reel_13",
            authorId = "weapp_seed_kausar",
            title = "Hausa Proverbs Daily",
            caption = "Hakuri maganin zaman duniya — kowace nasara tana bukatar lokaci da juriya. #Arewa #Wisdom",
            category = "Trending",
            durationLabel = "0:19",
            accentTheme = "emerald_pulse",
            musicId = "arewa_groove",
            musicName = "Arewa Kalangu Groove",
            filterType = "normal",
            likesCount = 176L,
            commentsCount = 28L,
            sharesCount = 33L,
            hoursAgo = 42
        ),
        reel(
            clientReelId = "seed_reel_14",
            authorId = "weapp_seed_yusuf",
            title = "Squad Challenge Hype",
            caption = "Open Find Team, invite your squad, and battle for +15 Rank Points tonight! #GlobalArena",
            category = "Gaming",
            durationLabel = "0:21",
            accentTheme = "sunset_fire",
            musicId = "trap_hiphop",
            musicName = "Street Trap Beat",
            filterType = "funny",
            likesCount = 147L,
            commentsCount = 22L,
            sharesCount = 19L,
            hoursAgo = 46
        ),
        reel(
            clientReelId = "seed_reel_15",
            authorId = "weapp_seed_chidi",
            title = "Night Studio Jam",
            caption = "Fresh Afrobeats melodies cooked up tonight. Drop a comment if you want to collaborate! #Music",
            category = "Music",
            durationLabel = "0:26",
            accentTheme = "neon_cyan",
            musicId = "afrobeat_pulse",
            musicName = "Afrobeat Pulse",
            filterType = "vintage",
            likesCount = 161L,
            commentsCount = 25L,
            sharesCount = 20L,
            hoursAgo = 50
        )
    )
}
