const mongoose = require('mongoose');

const { Schema } = mongoose;

const UserSchema = new Schema(
  {
    firebaseUid: { type: String, default: undefined, unique: true, sparse: true, index: true },
    userId: { type: String, required: true, unique: true, index: true },
    googleId: { type: String, default: undefined, unique: true, sparse: true, index: true },
    username: { type: String, required: true, unique: true, lowercase: true, trim: true, index: true },
    name: { type: String, default: '', trim: true },
    displayName: { type: String, required: true, trim: true },
    email: { type: String, default: undefined, unique: true, sparse: true, lowercase: true, trim: true, index: true },
    emailVerified: { type: Boolean, default: false },
    emailVerifiedAt: { type: Date, default: null },
    phone: { type: String, default: undefined, unique: true, sparse: true, trim: true, index: true },
    phoneVerified: { type: Boolean, default: false },
    country: { type: String, default: 'United States' },
    countryCode: { type: String, default: 'US' },
    countryName: { type: String, default: 'United States' },
    countryFlag: { type: String, default: '🇺🇸' },
    state: { type: String, default: '' },
    city: { type: String, default: 'New York' },
    currency: { type: String, default: 'USD' },
    currencyCode: { type: String, default: 'USD' },
    bio: { type: String, default: '' },
    dateOfBirth: { type: String, default: '' },
    gender: { type: String, default: '' },
    website: { type: String, default: '' },
    work: { type: String, default: '' },
    education: { type: String, default: '' },
    relationshipStatus: { type: String, default: '' },
    photoURL: { type: String, default: '' },
    photoUrl: { type: String, default: '' },
    coverPhoto: { type: String, default: '' },
    coverPhotoUrl: { type: String, default: '' },
    isPRO: { type: Boolean, default: false },
    plan: { type: String, enum: ['FREE', 'PRO', 'VIP'], default: 'FREE' },
    coins: { type: Number, default: 0, min: 0 },
    lastDailyClaimAt: { type: Date, default: null },
    rankPoints: { type: Number, default: 0, min: 0 },
    followers: { type: [String], default: [] },
    following: { type: [String], default: [] },
    blockedUsers: { type: [String], default: [] },
    mutedUsers: { type: [String], default: [] },
    followersCount: { type: Number, default: 0, min: 0 },
    followingCount: { type: Number, default: 0, min: 0 },
    postsCount: { type: Number, default: 0, min: 0 },
    darkMode: { type: Boolean, default: false },
    themeMode: { type: String, default: 'light' },
    fontSize: { type: String, default: 'medium' },
    language: { type: String, default: 'en' },
    dataSaver: { type: Boolean, default: false },
    batterySaver: { type: Boolean, default: false },
    autoPlayVideos: { type: Boolean, default: true },
    showFewerAds: { type: Boolean, default: false },
    fcmToken: { type: String, default: '' },
    fcmTokens: { type: [String], default: [] },
    twoFactorEnabled: { type: Boolean, default: false },
    loginAlertsEnabled: { type: Boolean, default: true },
    passwordLockEnabled: { type: Boolean, default: false },
    passwordHash: { type: String, default: '', select: false },
    passwordUpdatedAt: { type: Date, default: null },
    failedLoginAttempts: { type: Number, default: 0, min: 0 },
    loginLockedUntil: { type: Date, default: null },
    tokenVersion: { type: Number, default: 0, min: 0 },
    registrationIp: { type: String, default: '' },
    lastIp: { type: String, default: '' },
    lastDeviceKey: { type: String, default: '' },
    accountStatus: { type: String, enum: ['active', 'deactivated', 'deleted'], default: 'active' },
    privacy: {
      whoCanSeePosts: { type: String, default: 'Everyone' },
      whoCanMessage: { type: String, default: 'Everyone' }
    },
    privacyPosts: { type: String, default: 'Everyone' },
    privacyReels: { type: String, default: 'Everyone' },
    privacyStatus: { type: String, default: 'Everyone' },
    privacyFollow: { type: String, default: 'Everyone' },
    privacyMessage: { type: String, default: 'Everyone' },
    privacyFriends: { type: String, default: 'Everyone' },
    privacyLastSeen: { type: String, default: 'Everyone' },
    privacyLeaderboard: { type: String, default: 'Everyone' },
    privacyProfileInfo: { type: String, default: 'Everyone' },
    privacyTag: { type: String, default: 'Everyone' },
    privacyContact: { type: String, default: 'Only Me' },
    privacyBirthday: { type: String, default: 'Friends' },
    searchableByEmail: { type: Boolean, default: true },
    searchableByPhone: { type: Boolean, default: true },
    searchableByUsername: { type: Boolean, default: true },
    notifLikes: { type: Boolean, default: true },
    notifComments: { type: Boolean, default: true },
    notifFollows: { type: Boolean, default: true },
    notifFollowingPosts: { type: Boolean, default: false },
    notifMessages: { type: Boolean, default: true },
    notifGroupMessages: { type: Boolean, default: true },
    notifChallenges: { type: Boolean, default: true },
    notifLive: { type: Boolean, default: true },
    notifFriendRequests: { type: Boolean, default: true },
    notifPush: { type: Boolean, default: true },
    notifSound: { type: Boolean, default: true },
    notifVibration: { type: Boolean, default: true },
    notifEmail: { type: Boolean, default: false },
    lastSeenAt: { type: Date, default: null },
    lastSeenHomeAt: { type: Date, default: null },
    lastSeenVideoAt: { type: Date, default: null },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

UserSchema.pre('validate', function normalizeSparseUniqueFields() {
  for (const field of ['firebaseUid', 'googleId', 'email', 'phone']) {
    if (this[field] === null || this[field] === '') {
      this[field] = undefined;
    }
  }
});

function toMillis(val) {
  if (!val) return null;
  if (typeof val === 'number') return val;
  const d = val instanceof Date ? val : new Date(val);
  const t = d.getTime();
  return Number.isFinite(t) ? t : null;
}

function toPrivateUser(doc) {
  if (!doc) return null;
  const uid = doc.firebaseUid || doc.userId || '';
  const photo = doc.photoURL || doc.photoUrl || '';
  const cover = doc.coverPhoto || doc.coverPhotoUrl || '';
  const country = doc.country || doc.countryName || 'United States';
  const currency = doc.currency || doc.currencyCode || 'USD';
  const plan = doc.plan || (doc.isPRO ? 'PRO' : 'FREE');
  const whoCanSeePosts = doc.privacy?.whoCanSeePosts || doc.privacyPosts || 'Everyone';
  const whoCanMessage = doc.privacy?.whoCanMessage || doc.privacyMessage || 'Everyone';

  return {
    id: doc.userId || uid,
    userId: doc.userId || uid,
    firebaseUid: doc.firebaseUid || '',
    uid,
    username: doc.username || '',
    name: doc.name || doc.displayName || '',
    displayName: doc.displayName || doc.name || '',
    email: doc.email || '',
    emailVerified: Boolean(doc.emailVerified),
    emailVerifiedAt: toMillis(doc.emailVerifiedAt),
    phone: doc.phone || '',
    phoneVerified: Boolean(doc.phoneVerified),
    googleLinked: Boolean(doc.googleId),
    country,
    countryCode: doc.countryCode || 'US',
    countryName: doc.countryName || country,
    countryFlag: doc.countryFlag || '🇺🇸',
    state: doc.state || '',
    city: doc.city || 'New York',
    currency,
    currencyCode: doc.currencyCode || currency,
    bio: doc.bio || '',
    dateOfBirth: doc.dateOfBirth || '',
    gender: doc.gender || '',
    website: doc.website || '',
    work: doc.work || '',
    education: doc.education || '',
    relationshipStatus: doc.relationshipStatus || '',
    photoURL: photo,
    photoUrl: photo,
    coverPhoto: cover,
    coverPhotoUrl: cover,
    isPRO: Boolean(doc.isPRO || plan === 'PRO' || plan === 'VIP'),
    plan,
    coins: Number(doc.coins || 0),
    rankPoints: Number(doc.rankPoints || 0),
    followers: Array.isArray(doc.followers) ? doc.followers : [],
    following: Array.isArray(doc.following) ? doc.following : [],
    blockedUsers: Array.isArray(doc.blockedUsers) ? doc.blockedUsers : [],
    mutedUsers: Array.isArray(doc.mutedUsers) ? doc.mutedUsers : [],
    followersCount: Number(doc.followersCount ?? (Array.isArray(doc.followers) ? doc.followers.length : 0)),
    followingCount: Number(doc.followingCount ?? (Array.isArray(doc.following) ? doc.following.length : 0)),
    postsCount: Number(doc.postsCount || 0),
    darkMode: Boolean(doc.darkMode),
    themeMode: doc.themeMode || 'light',
    fontSize: doc.fontSize || 'medium',
    language: doc.language || 'en',
    dataSaver: Boolean(doc.dataSaver),
    batterySaver: Boolean(doc.batterySaver),
    autoPlayVideos: doc.autoPlayVideos !== false,
    showFewerAds: Boolean(doc.showFewerAds),
    twoFactorEnabled: Boolean(doc.twoFactorEnabled),
    loginAlertsEnabled: doc.loginAlertsEnabled !== false,
    passwordLockEnabled: Boolean(doc.passwordLockEnabled),
    hasPassword: Boolean(doc.passwordHash),
    passwordUpdatedAt: toMillis(doc.passwordUpdatedAt),
    accountStatus: doc.accountStatus || 'active',
    privacy: { whoCanSeePosts, whoCanMessage },
    privacyPosts: whoCanSeePosts,
    privacyReels: doc.privacyReels || 'Everyone',
    privacyStatus: doc.privacyStatus || 'Everyone',
    privacyFollow: doc.privacyFollow || 'Everyone',
    privacyMessage: whoCanMessage,
    privacyFriends: doc.privacyFriends || 'Everyone',
    privacyLastSeen: doc.privacyLastSeen || 'Everyone',
    privacyLeaderboard: doc.privacyLeaderboard || 'Everyone',
    privacyProfileInfo: doc.privacyProfileInfo || 'Everyone',
    privacyTag: doc.privacyTag || 'Everyone',
    privacyContact: doc.privacyContact || 'Only Me',
    privacyBirthday: doc.privacyBirthday || 'Friends',
    searchableByEmail: doc.searchableByEmail !== false,
    searchableByPhone: doc.searchableByPhone !== false,
    searchableByUsername: doc.searchableByUsername !== false,
    notifLikes: doc.notifLikes !== false,
    notifComments: doc.notifComments !== false,
    notifFollows: doc.notifFollows !== false,
    notifFollowingPosts: Boolean(doc.notifFollowingPosts),
    notifMessages: doc.notifMessages !== false,
    notifGroupMessages: doc.notifGroupMessages !== false,
    notifChallenges: doc.notifChallenges !== false,
    notifLive: doc.notifLive !== false,
    notifFriendRequests: doc.notifFriendRequests !== false,
    notifPush: doc.notifPush !== false,
    notifSound: doc.notifSound !== false,
    notifVibration: doc.notifVibration !== false,
    notifEmail: Boolean(doc.notifEmail),
    lastSeenHomeAt: toMillis(doc.lastSeenHomeAt),
    lastSeenVideoAt: toMillis(doc.lastSeenVideoAt),
    createdAt: toMillis(doc.createdAt),
    updatedAt: toMillis(doc.updatedAt)
  };
}

function toPublicUser(doc) {
  if (!doc) return null;
  const uid = doc.firebaseUid || doc.userId || '';
  const photo = doc.photoURL || doc.photoUrl || '';
  const cover = doc.coverPhoto || doc.coverPhotoUrl || '';
  const plan = doc.plan || (doc.isPRO ? 'PRO' : 'FREE');

  return {
    id: doc.userId || uid,
    userId: doc.userId || uid,
    firebaseUid: uid,
    uid,
    username: doc.username || '',
    name: doc.name || doc.displayName || '',
    displayName: doc.displayName || doc.name || '',
    bio: doc.bio || '',
    country: doc.country || doc.countryName || 'United States',
    countryCode: doc.countryCode || 'US',
    countryName: doc.countryName || 'United States',
    countryFlag: doc.countryFlag || '🇺🇸',
    city: doc.city || 'New York',
    photoURL: photo,
    photoUrl: photo,
    coverPhoto: cover,
    coverPhotoUrl: cover,
    isPRO: Boolean(doc.isPRO || plan === 'PRO' || plan === 'VIP'),
    plan,
    rankPoints: Number(doc.rankPoints || 0),
    followersCount: Number(doc.followersCount ?? (Array.isArray(doc.followers) ? doc.followers.length : 0)),
    followingCount: Number(doc.followingCount ?? (Array.isArray(doc.following) ? doc.following.length : 0)),
    postsCount: Number(doc.postsCount || 0),
    privacyMessage: doc.privacy?.whoCanMessage || doc.privacyMessage || 'Everyone',
    privacyFollow: doc.privacyFollow || 'Everyone',
    privacyFriends: doc.privacyFriends || 'Everyone',
    searchableByUsername: doc.searchableByUsername !== false,
    accountStatus: doc.accountStatus || 'active',
    visibility: doc.visibility || 'public'
  };
}

const User = mongoose.models.User || mongoose.model('User', UserSchema);

module.exports = {
  User,
  UserSchema,
  toPrivateUser,
  toPublicUser,
  toMillis
};
