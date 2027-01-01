const { User, Post, VideoReel } = require('../models');

const SEED_CREATORS = [
  {
    userId: 'weapp_seed_aminu',
    username: 'aminu_kano',
    name: 'Aminu Bello',
    displayName: 'Aminu Bello',
    country: 'Nigeria',
    countryCode: 'NG',
    countryName: 'Nigeria',
    countryFlag: '🇳🇬',
    state: 'Kano',
    city: 'Kano',
    currency: 'NGN',
    currencyCode: 'NGN',
    bio: 'Tech builder & gaming captain from Kano. Sharing everyday tips and Arewa vibes.',
    work: 'Mobile Developer',
    plan: 'PRO',
    isPRO: true,
    rankPoints: 420
  },
  {
    userId: 'weapp_seed_kausar',
    username: 'kausar_auwal',
    name: 'Kausar Auwal',
    displayName: 'Kausar Auwal',
    country: 'Nigeria',
    countryCode: 'NG',
    countryName: 'Nigeria',
    countryFlag: '🇳🇬',
    state: 'Lagos',
    city: 'Lagos',
    currency: 'NGN',
    currencyCode: 'NGN',
    bio: 'Food, lifestyle & creative storytelling across Lagos.',
    work: 'Content Creator',
    plan: 'VIP',
    isPRO: true,
    rankPoints: 510
  },
  {
    userId: 'weapp_seed_yusuf',
    username: 'yusuf_gaming',
    name: 'Yusuf Ibrahim',
    displayName: 'Yusuf Ibrahim',
    country: 'Nigeria',
    countryCode: 'NG',
    countryName: 'Nigeria',
    countryFlag: '🇳🇬',
    state: 'FCT',
    city: 'Abuja',
    currency: 'NGN',
    currencyCode: 'NGN',
    bio: 'Free Fire, PUBG & EAFC squad leader. Catch me in the Global Arena!',
    work: 'Esports Streamer',
    plan: 'PRO',
    isPRO: true,
    rankPoints: 680
  },
  {
    userId: 'weapp_seed_fatima',
    username: 'fatima_sadiq',
    name: 'Fatima Sadiq',
    displayName: 'Fatima Sadiq',
    country: 'Nigeria',
    countryCode: 'NG',
    countryName: 'Nigeria',
    countryFlag: '🇳🇬',
    state: 'Kaduna',
    city: 'Kaduna',
    currency: 'NGN',
    currencyCode: 'NGN',
    bio: 'Entrepreneurship, productivity, and daily encouragement for young creators.',
    work: 'Small Business Coach',
    plan: 'FREE',
    isPRO: false,
    rankPoints: 260
  },
  {
    userId: 'weapp_seed_chidi',
    username: 'chidi_okonkwo',
    name: 'Chidi Okonkwo',
    displayName: 'Chidi Okonkwo',
    country: 'Ghana',
    countryCode: 'GH',
    countryName: 'Ghana',
    countryFlag: '🇬🇭',
    state: 'Greater Accra',
    city: 'Accra',
    currency: 'GHS',
    currencyCode: 'GHS',
    bio: 'Music producer & football fan linking up creators across West Africa.',
    work: 'Music Producer',
    plan: 'PRO',
    isPRO: true,
    rankPoints: 390
  },
  {
    userId: 'weapp_seed_zainab',
    username: 'zainab_musa',
    name: 'Zainab Musa',
    displayName: 'Zainab Musa',
    country: 'United Kingdom',
    countryCode: 'GB',
    countryName: 'United Kingdom',
    countryFlag: '🇬🇧',
    state: 'Greater London',
    city: 'London',
    currency: 'GBP',
    currencyCode: 'GBP',
    bio: 'Travel, books, and connecting the global WeApp family.',
    work: 'UX Designer',
    plan: 'VIP',
    isPRO: true,
    rankPoints: 450
  }
];

const SEED_POSTS = [
  {
    clientPostId: 'seed_post_01',
    authorId: 'weapp_seed_aminu',
    category: 'Social',
    content: 'Barka da zuwa WeApp! Wane birni kake? Ka rubuta sunan garinka a comment mu hadu mu zama abokai.',
    likesCount: 48,
    commentsCount: 14,
    sharesCount: 6,
    hoursAgo: 2
  },
  {
    clientPostId: 'seed_post_02',
    authorId: 'weapp_seed_yusuf',
    category: 'Gaming',
    content: 'Who is ready for a Free Fire 4v4 room tonight at 9 PM? Drop your username or challenge me directly in Global Arena!',
    likesCount: 72,
    commentsCount: 23,
    sharesCount: 11,
    hoursAgo: 4
  },
  {
    clientPostId: 'seed_post_03',
    authorId: 'weapp_seed_kausar',
    category: 'Lifestyle',
    content: 'Friday mood in Lagos: fresh Masa and Miyan Taushe still wins over fast food every single time. Me kuka fi so?',
    likesCount: 95,
    commentsCount: 31,
    sharesCount: 9,
    hoursAgo: 6
  },
  {
    clientPostId: 'seed_post_04',
    authorId: 'weapp_seed_fatima',
    category: 'Business',
    content: 'Karamar shawara ta yau: Fara kasuwancinka da abin da kake da shi yau, kar ka jira komai ya cika dari bisa dari kafin ka fara.',
    likesCount: 120,
    commentsCount: 18,
    sharesCount: 27,
    hoursAgo: 9
  },
  {
    clientPostId: 'seed_post_05',
    authorId: 'weapp_seed_chidi',
    category: 'Sports',
    content: 'Weekend EAFC debate: Which team is actually unbeatable right now when playing with friends? Real Madrid, Man City, or Arsenal?',
    likesCount: 64,
    commentsCount: 29,
    sharesCount: 5,
    hoursAgo: 12
  },
  {
    clientPostId: 'seed_post_06',
    authorId: 'weapp_seed_zainab',
    category: 'Motivation',
    content: 'Small consistent steps beat sudden bursts of motivation. Pick one goal for this week and give it 30 focused minutes every day.',
    likesCount: 88,
    commentsCount: 12,
    sharesCount: 19,
    hoursAgo: 16
  },
  {
    clientPostId: 'seed_post_07',
    authorId: 'weapp_seed_aminu',
    category: 'Tech',
    content: 'Kun gwada sabon tsarin Privacy a WeApp? Yanzu kana da cikakken iko kan wanda zai ga posts dinka, wanda zai tura maka sako, da jerin abokanka.',
    likesCount: 53,
    commentsCount: 9,
    sharesCount: 14,
    hoursAgo: 20
  },
  {
    clientPostId: 'seed_post_08',
    authorId: 'weapp_seed_yusuf',
    category: 'Gaming',
    content: 'PUBG Mobile tip: Always keep smoke grenades for the final circle. A well-placed smoke has saved more ranked matches than any sniper rifle.',
    likesCount: 81,
    commentsCount: 16,
    sharesCount: 13,
    hoursAgo: 24
  },
  {
    clientPostId: 'seed_post_09',
    authorId: 'weapp_seed_kausar',
    category: 'Music',
    content: 'Built-in Afrobeat Pulse da Arewa Kalangu Groove a cikin Reels suna bada kyakkyawan sauti sosai. Wane sauti kuka fi amfani da shi?',
    likesCount: 67,
    commentsCount: 15,
    sharesCount: 8,
    hoursAgo: 28
  },
  {
    clientPostId: 'seed_post_10',
    authorId: 'weapp_seed_fatima',
    category: 'Lifestyle',
    content: 'How do you manage your phone screen time while still building your online brand? Share your best habit below!',
    likesCount: 44,
    commentsCount: 11,
    sharesCount: 4,
    hoursAgo: 32
  },
  {
    clientPostId: 'seed_post_11',
    authorId: 'weapp_seed_chidi',
    category: 'Music',
    content: 'Working on a clean late-night lo-fi beat inspired by Accra rain and Lagos traffic energy. Should we drop a remix challenge on WeApp?',
    likesCount: 77,
    commentsCount: 21,
    sharesCount: 10,
    hoursAgo: 36
  },
  {
    clientPostId: 'seed_post_12',
    authorId: 'weapp_seed_zainab',
    category: 'Social',
    content: 'Kullum ka yi kokarin yada alheri da gaskiya a social media. A single kind comment can brighten someone else’s entire day.',
    likesCount: 109,
    commentsCount: 17,
    sharesCount: 22,
    hoursAgo: 40
  },
  {
    clientPostId: 'seed_post_13',
    authorId: 'weapp_seed_aminu',
    category: 'Tech',
    content: 'Marketplace tip: Write a clear title, honest condition, and realistic price so buyers can message you fast and close deals safely.',
    likesCount: 39,
    commentsCount: 7,
    sharesCount: 6,
    hoursAgo: 44
  },
  {
    clientPostId: 'seed_post_14',
    authorId: 'weapp_seed_yusuf',
    category: 'Gaming',
    content: 'Rank Points reset grind! Tag your favorite teammate and let’s climb the WeApp Global Arena leaderboard together this week.',
    likesCount: 58,
    commentsCount: 19,
    sharesCount: 7,
    hoursAgo: 48
  },
  {
    clientPostId: 'seed_post_15',
    authorId: 'weapp_seed_kausar',
    category: 'Lifestyle',
    content: 'Morning reminder from Lagos: drink water, call your family, stay focused, and claim your daily WeCoins reward.',
    likesCount: 91,
    commentsCount: 13,
    sharesCount: 11,
    hoursAgo: 52
  }
];

const SEED_REELS = [
  {
    clientReelId: 'seed_reel_01',
    authorId: 'weapp_seed_kausar',
    title: 'Arewa Kalangu Vibes',
    caption: 'Dandalin nishadi da Arewa Kalangu Groove! Ku bi mu domin sabbin bidiyoyi kullum. #WeApp #Arewa',
    category: 'Music',
    durationLabel: '0:25',
    accentTheme: 'sunset_fire',
    musicId: 'arewa_groove',
    musicName: 'Arewa Kalangu Groove',
    filterType: 'beauty',
    likesCount: 142,
    commentsCount: 24,
    sharesCount: 18,
    views: 980,
    hoursAgo: 1
  },
  {
    clientReelId: 'seed_reel_02',
    authorId: 'weapp_seed_yusuf',
    title: 'Free Fire Clutch Guide',
    caption: '3 quick movement tricks to win more 1v1 rooms in the Global Arena. #FreeFire #Gaming',
    category: 'Gaming',
    durationLabel: '0:30',
    accentTheme: 'neon_cyan',
    musicId: 'trap_hiphop',
    musicName: 'Street Trap Beat',
    filterType: 'normal',
    likesCount: 186,
    commentsCount: 31,
    sharesCount: 29,
    views: 1450,
    hoursAgo: 3
  },
  {
    clientReelId: 'seed_reel_03',
    authorId: 'weapp_seed_chidi',
    title: 'Afrobeat Weekend Energy',
    caption: 'Turn up the volume and feel the rhythm from Accra to Kano to Lagos! #Afrobeats #Dance',
    category: 'Music',
    durationLabel: '0:20',
    accentTheme: 'purple_blue',
    musicId: 'afrobeat_pulse',
    musicName: 'Afrobeat Pulse',
    filterType: 'vintage',
    likesCount: 164,
    commentsCount: 20,
    sharesCount: 22,
    views: 1210,
    hoursAgo: 5
  },
  {
    clientReelId: 'seed_reel_04',
    authorId: 'weapp_seed_fatima',
    title: 'Hanyoyin Samun Nasara',
    caption: 'Dabarun tsara lokaci guda uku da za su taimake ka ci gaba a kasuwanci da karatu. #Motivation',
    category: 'Education',
    durationLabel: '0:35',
    accentTheme: 'emerald_pulse',
    musicId: 'lofi_chill',
    musicName: 'Lo-Fi Night Chill',
    filterType: 'normal',
    likesCount: 138,
    commentsCount: 16,
    sharesCount: 34,
    views: 870,
    hoursAgo: 7
  },
  {
    clientReelId: 'seed_reel_05',
    authorId: 'weapp_seed_aminu',
    title: 'WeApp Privacy Walkthrough',
    caption: 'Yadda za ka rufe posts dinka zuwa Friends Only kuma ka kare account dinka cikin sauki. #WeAppTips',
    category: 'Tech',
    durationLabel: '0:28',
    accentTheme: 'purple_blue',
    musicId: 'lofi_chill',
    musicName: 'Lo-Fi Night Chill',
    filterType: 'normal',
    likesCount: 112,
    commentsCount: 14,
    sharesCount: 26,
    views: 760,
    hoursAgo: 10
  },
  {
    clientReelId: 'seed_reel_06',
    authorId: 'weapp_seed_zainab',
    title: 'Calm Evening Reset',
    caption: 'A quiet moment to breathe, reflect, and reset your mind for tomorrow. #Wellness #London',
    category: 'Lifestyle',
    durationLabel: '0:18',
    accentTheme: 'neon_cyan',
    musicId: 'lofi_chill',
    musicName: 'Lo-Fi Night Chill',
    filterType: 'bw',
    likesCount: 94,
    commentsCount: 9,
    sharesCount: 12,
    views: 640,
    hoursAgo: 14
  },
  {
    clientReelId: 'seed_reel_07',
    authorId: 'weapp_seed_yusuf',
    title: 'PUBG Final Circle Tips',
    caption: 'Keep cover, rotate early, and communicate with your squad to secure the win! #PUBG',
    category: 'Gaming',
    durationLabel: '0:32',
    accentTheme: 'emerald_pulse',
    musicId: 'trap_hiphop',
    musicName: 'Street Trap Beat',
    filterType: 'normal',
    likesCount: 155,
    commentsCount: 27,
    sharesCount: 21,
    views: 1180,
    hoursAgo: 18
  },
  {
    clientReelId: 'seed_reel_08',
    authorId: 'weapp_seed_kausar',
    title: 'Dance Pop Challenge',
    caption: 'Who can match this vibe? Tap Duet and show us your own moves! #WeAppDuet #Trending',
    category: 'Trending',
    durationLabel: '0:15',
    accentTheme: 'sunset_fire',
    musicId: 'dance_pop',
    musicName: 'Dance Pop Energy',
    filterType: 'funny',
    likesCount: 214,
    commentsCount: 38,
    sharesCount: 41,
    views: 1890,
    hoursAgo: 22
  },
  {
    clientReelId: 'seed_reel_09',
    authorId: 'weapp_seed_chidi',
    title: 'EAFC Skill Move Mix',
    caption: 'Clean stepovers and quick passes to unlock tight defenses online. #EAFC #Football',
    category: 'Sports',
    durationLabel: '0:24',
    accentTheme: 'neon_cyan',
    musicId: 'afrobeat_pulse',
    musicName: 'Afrobeat Pulse',
    filterType: 'normal',
    likesCount: 129,
    commentsCount: 19,
    sharesCount: 15,
    views: 920,
    hoursAgo: 26
  },
  {
    clientReelId: 'seed_reel_10',
    authorId: 'weapp_seed_aminu',
    title: 'Kano Tech Corner',
    caption: 'Fasahar zamani na bude kofofin aiki ga matasa a ko ina. Koyi sabuwar fasaha daya a wannan watan!',
    category: 'Tech',
    durationLabel: '0:30',
    accentTheme: 'purple_blue',
    musicId: 'dance_pop',
    musicName: 'Dance Pop Energy',
    filterType: 'vintage',
    likesCount: 103,
    commentsCount: 13,
    sharesCount: 17,
    views: 710,
    hoursAgo: 30
  },
  {
    clientReelId: 'seed_reel_11',
    authorId: 'weapp_seed_fatima',
    title: 'Online Selling Mistakes',
    caption: 'Avoid these 3 mistakes when listing items on the WeApp Marketplace so buyers trust your shop.',
    category: 'Business',
    durationLabel: '0:27',
    accentTheme: 'sunset_fire',
    musicId: 'afrobeat_pulse',
    musicName: 'Afrobeat Pulse',
    filterType: 'beauty',
    likesCount: 118,
    commentsCount: 15,
    sharesCount: 25,
    views: 830,
    hoursAgo: 34
  },
  {
    clientReelId: 'seed_reel_12',
    authorId: 'weapp_seed_zainab',
    title: 'Vintage City Stories',
    caption: 'Black and white mood capturing timeless moments across busy city streets. #Photography',
    category: 'Lifestyle',
    durationLabel: '0:22',
    accentTheme: 'purple_blue',
    musicId: 'lofi_chill',
    musicName: 'Lo-Fi Night Chill',
    filterType: 'bw',
    likesCount: 89,
    commentsCount: 11,
    sharesCount: 9,
    views: 590,
    hoursAgo: 38
  },
  {
    clientReelId: 'seed_reel_13',
    authorId: 'weapp_seed_kausar',
    title: 'Hausa Proverbs Daily',
    caption: 'Hakuri maganin zaman duniya — kowace nasara tana bukatar lokaci da juriya. #Arewa #Wisdom',
    category: 'Trending',
    durationLabel: '0:19',
    accentTheme: 'emerald_pulse',
    musicId: 'arewa_groove',
    musicName: 'Arewa Kalangu Groove',
    filterType: 'normal',
    likesCount: 176,
    commentsCount: 28,
    sharesCount: 33,
    views: 1340,
    hoursAgo: 42
  },
  {
    clientReelId: 'seed_reel_14',
    authorId: 'weapp_seed_yusuf',
    title: 'Squad Challenge Hype',
    caption: 'Open Find Team, invite your squad, and battle for +15 Rank Points tonight! #GlobalArena',
    category: 'Gaming',
    durationLabel: '0:21',
    accentTheme: 'sunset_fire',
    musicId: 'trap_hiphop',
    musicName: 'Street Trap Beat',
    filterType: 'funny',
    likesCount: 147,
    commentsCount: 22,
    sharesCount: 19,
    views: 1090,
    hoursAgo: 46
  },
  {
    clientReelId: 'seed_reel_15',
    authorId: 'weapp_seed_chidi',
    title: 'Night Studio Jam',
    caption: 'Fresh Afrobeats melodies cooked up tonight. Drop a comment if you want to collaborate! #Music',
    category: 'Music',
    durationLabel: '0:26',
    accentTheme: 'neon_cyan',
    musicId: 'afrobeat_pulse',
    musicName: 'Afrobeat Pulse',
    filterType: 'vintage',
    likesCount: 161,
    commentsCount: 25,
    sharesCount: 20,
    views: 1150,
    hoursAgo: 50
  }
];

async function seedInitialContent({ logger = console } = {}) {
  const creatorMap = new Map();
  for (const c of SEED_CREATORS) {
    creatorMap.set(c.userId, c);
    await User.updateOne(
      { userId: c.userId },
      {
        $setOnInsert: {
          ...c,
          passwordHash: '',
          emailVerified: false,
          phoneVerified: false,
          privacyPosts: 'Everyone',
          privacyReels: 'Everyone',
          privacyStatus: 'Everyone',
          privacyFollow: 'Everyone',
          privacyMessage: 'Everyone',
          privacyFriends: 'Everyone',
          privacy: { whoCanSeePosts: 'Everyone', whoCanMessage: 'Everyone' },
          searchableByUsername: true,
          accountStatus: 'active',
          visibility: 'public',
          coins: 100
        }
      },
      { upsert: true }
    );
  }

  const now = Date.now();
  let insertedPosts = 0;
  for (const p of SEED_POSTS) {
    const creator = creatorMap.get(p.authorId);
    if (!creator) continue;
    const createdAt = new Date(now - p.hoursAgo * 60 * 60 * 1000);
    const res = await Post.updateOne(
      { authorId: p.authorId, clientPostId: p.clientPostId },
      {
        $setOnInsert: {
          authorUid: p.authorId,
          authorId: creator.userId,
          authorName: creator.displayName,
          authorPhotoUrl: '',
          authorCity: creator.city,
          authorCountryCode: creator.countryCode,
          authorCountryFlag: creator.countryFlag,
          authorPlan: creator.plan,
          text: p.content,
          content: p.content,
          images: [],
          mediaUrl: '',
          thumbnailUrl: '',
          clientPostId: p.clientPostId,
          mediaType: 'none',
          category: p.category,
          postPrivacy: 'Public',
          privacy: 'Public',
          visibility: 'public',
          moderationStatus: 'active',
          likesCount: p.likesCount,
          commentsCount: p.commentsCount,
          sharesCount: p.sharesCount,
          isDeleted: false,
          createdAt,
          updatedAt: createdAt
        }
      },
      { upsert: true, timestamps: false }
    );
    if (res && res.upsertedCount > 0) {
      insertedPosts += 1;
      await User.updateOne({ userId: creator.userId }, { $inc: { postsCount: 1 } }).catch(() => {});
    }
  }

  let insertedReels = 0;
  for (const r of SEED_REELS) {
    const creator = creatorMap.get(r.authorId);
    if (!creator) continue;
    const createdAt = new Date(now - r.hoursAgo * 60 * 60 * 1000);
    const res = await VideoReel.updateOne(
      { authorId: r.authorId, clientReelId: r.clientReelId },
      {
        $setOnInsert: {
          authorUid: r.authorId,
          authorId: creator.userId,
          authorName: creator.displayName,
          authorPhotoUrl: '',
          authorCity: creator.city,
          authorCountryCode: creator.countryCode,
          authorCountryFlag: creator.countryFlag,
          title: r.title,
          caption: r.caption,
          category: r.category,
          durationLabel: r.durationLabel,
          videoUrl: null,
          thumbnailUrl: '',
          clientReelId: r.clientReelId,
          musicId: r.musicId,
          musicName: r.musicName,
          filterType: r.filterType,
          reelMode: 'normal',
          accentTheme: r.accentTheme,
          privacy: 'Public',
          visibility: 'public',
          moderationStatus: 'active',
          allowDownload: true,
          likesCount: r.likesCount,
          commentsCount: r.commentsCount,
          sharesCount: r.sharesCount,
          views: r.views,
          isDeleted: false,
          createdAt,
          updatedAt: createdAt
        }
      },
      { upsert: true, timestamps: false }
    );
    if (res && res.upsertedCount > 0) {
      insertedReels += 1;
    }
  }

  if (insertedPosts > 0 || insertedReels > 0) {
    logger.log(`[SEED] Added ${insertedPosts} posts and ${insertedReels} reels (total catalog: ${SEED_POSTS.length + SEED_REELS.length}).`);
  }
  return {
    insertedPosts,
    insertedReels,
    totalPostsCatalog: SEED_POSTS.length,
    totalReelsCatalog: SEED_REELS.length
  };
}

if (require.main === module) {
  require('dotenv').config();
  const { connectDatabase } = require('../config/db');
  const mongoose = require('mongoose');
  (async () => {
    const connected = await connectDatabase();
    if (!connected) {
      console.error('[SEED] MONGODB_URI is required to run seed.');
      process.exitCode = 1;
      return;
    }
    const result = await seedInitialContent();
    console.log('[SEED] Done:', result);
    await mongoose.disconnect();
  })().catch((err) => {
    console.error('[SEED] Failed:', err);
    process.exitCode = 1;
  });
}

module.exports = {
  SEED_CREATORS,
  SEED_POSTS,
  SEED_REELS,
  seedInitialContent
};
