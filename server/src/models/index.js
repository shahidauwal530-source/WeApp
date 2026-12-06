const mongoose = require('mongoose');

const { Schema } = mongoose;

const UserSchema = new Schema(
  {
    userId: { type: String, required: true, unique: true, index: true },
    googleId: { type: String, default: undefined, unique: true, sparse: true, index: true },
    username: { type: String, required: true, unique: true, lowercase: true, trim: true, index: true },
    displayName: { type: String, required: true, trim: true },
    email: { type: String, default: undefined, unique: true, sparse: true, lowercase: true, trim: true, index: true },
    emailVerified: { type: Boolean, default: false },
    emailVerifiedAt: { type: Date, default: null },
    phone: { type: String, default: undefined, unique: true, sparse: true, trim: true, index: true },
    phoneVerified: { type: Boolean, default: false },
    countryCode: { type: String, default: 'US' },
    countryName: { type: String, default: 'United States' },
    countryFlag: { type: String, default: '🇺🇸' },
    state: { type: String, default: '' },
    city: { type: String, default: 'New York' },
    currencyCode: { type: String, default: 'USD' },
    bio: { type: String, default: '' },
    dateOfBirth: { type: String, default: '' },
    gender: { type: String, default: '' },
    website: { type: String, default: '' },
    work: { type: String, default: '' },
    education: { type: String, default: '' },
    relationshipStatus: { type: String, default: '' },
    photoUrl: { type: String, default: '' },
    coverPhotoUrl: { type: String, default: '' },
    plan: { type: String, enum: ['FREE', 'PRO', 'VIP'], default: 'FREE' },
    coins: { type: Number, default: 100, min: 0 },
    lastDailyClaimAt: { type: Date, default: null },
    rankPoints: { type: Number, default: 10, min: 0 },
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
    twoFactorEnabled: { type: Boolean, default: false },
    loginAlertsEnabled: { type: Boolean, default: true },
    passwordLockEnabled: { type: Boolean, default: false },
    passwordHash: { type: String, default: '' },
    passwordUpdatedAt: { type: Date, default: null },
    failedLoginAttempts: { type: Number, default: 0, min: 0 },
    loginLockedUntil: { type: Date, default: null },
    tokenVersion: { type: Number, default: 0, min: 0 },
    registrationIp: { type: String, default: '' },
    lastIp: { type: String, default: '' },
    lastDeviceKey: { type: String, default: '' },
    accountStatus: { type: String, enum: ['active', 'deactivated', 'deleted'], default: 'active' },
    privacyPosts: { type: String, default: 'Everyone' },
    privacyFollow: { type: String, default: 'Everyone' },
    privacyMessage: { type: String, default: 'Everyone' },
    privacyFriends: { type: String, default: 'Everyone' },
    privacyTag: { type: String, default: 'Everyone' },
    privacyContact: { type: String, default: 'Only Me' },
    privacyBirthday: { type: String, default: 'Friends' },
    searchableByEmail: { type: Boolean, default: true },
    searchableByPhone: { type: Boolean, default: true },
    searchableByUsername: { type: Boolean, default: true },
    notifLikes: { type: Boolean, default: true },
    notifComments: { type: Boolean, default: true },
    notifFollows: { type: Boolean, default: true },
    notifMessages: { type: Boolean, default: true },
    notifChallenges: { type: Boolean, default: true },
    notifLive: { type: Boolean, default: true },
    notifFriendRequests: { type: Boolean, default: true },
    notifPush: { type: Boolean, default: true },
    notifSound: { type: Boolean, default: true },
    notifVibration: { type: Boolean, default: true },
    notifEmail: { type: Boolean, default: false },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

const StorySchema = new Schema(
  {
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorCity: { type: String, default: 'Global' },
    caption: { type: String, required: true },
    accentStyle: { type: String, default: 'purple' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const PostSchema = new Schema(
  {
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorCity: { type: String, default: 'Global' },
    authorCountryCode: { type: String, default: 'US' },
    authorCountryFlag: { type: String, default: '🇺🇸' },
    authorPlan: { type: String, default: 'FREE' },
    content: { type: String, default: '', maxlength: 5000 },
    mediaUrl: { type: String, default: '' },
    mediaType: { type: String, enum: ['none', 'image', 'video'], default: 'none' },
    category: { type: String, default: 'Social' },
    postPrivacy: { type: String, default: 'Everyone' },
    visibility: { type: String, default: 'public', index: true },
    likesCount: { type: Number, default: 0 },
    commentsCount: { type: Number, default: 0 },
    sharesCount: { type: Number, default: 0 }
  },
  { timestamps: true }
);

const CommentSchema = new Schema(
  {
    parentType: { type: String, enum: ['post', 'video'], required: true, index: true },
    parentId: { type: String, required: true, index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    likesCount: { type: Number, default: 0 },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

const VideoReelSchema = new Schema(
  {
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorPhotoUrl: { type: String, default: '' },
    authorCity: { type: String, default: 'Global' },
    authorCountryCode: { type: String, default: 'US' },
    authorCountryFlag: { type: String, default: '🇺🇸' },
    title: { type: String, required: true },
    caption: { type: String, default: '', maxlength: 5000 },
    category: { type: String, default: 'Trending' },
    durationLabel: { type: String, default: '0:30' },
    videoUrl: { type: String, default: null },
    musicId: { type: String, default: '' },
    musicName: { type: String, default: '' },
    filterType: { type: String, default: 'normal' },
    reelMode: { type: String, enum: ['normal', 'duet', 'stitch'], default: 'normal' },
    sourceVideoId: { type: String, default: '' },
    sourceVideoUrl: { type: String, default: '' },
    sourceAuthorName: { type: String, default: '' },
    accentTheme: { type: String, default: 'purple_blue' },
    visibility: { type: String, default: 'public', index: true },
    likesCount: { type: Number, default: 0 },
    commentsCount: { type: Number, default: 0 },
    sharesCount: { type: Number, default: 0 }
  },
  { timestamps: true }
);

const GameChallengeSchema = new Schema(
  {
    gameName: { type: String, default: 'Free Fire' },
    mode: { type: String, default: 'Challenge' },
    creatorId: { type: String, required: true, index: true },
    creatorName: { type: String, required: true },
    creatorIp: { type: String, default: '' },
    creatorDeviceKey: { type: String, default: '' },
    city: { type: String, default: 'Global' },
    note: { type: String, default: '' },
    stakeCoins: { type: Number, default: 0 },
    status: { type: String, enum: ['open', 'accepted', 'completed'], default: 'open' },
    opponentId: { type: String, default: null },
    opponentName: { type: String, default: null },
    opponentIp: { type: String, default: '' },
    opponentDeviceKey: { type: String, default: '' },
    winnerId: { type: String, default: null },
    completionIdempotencyKey: { type: String, default: '' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const ChatThreadSchema = new Schema(
  {
    chatId: { type: String, required: true, unique: true, index: true },
    participantIds: { type: [String], required: true, index: true },
    creatorId: { type: String, required: true },
    creatorName: { type: String, required: true },
    peerId: { type: String, required: true },
    peerName: { type: String, required: true },
    isGroup: { type: Boolean, default: false },
    groupName: { type: String, default: '' },
    lastMessage: { type: String, default: '' },
    lastSenderId: { type: String, default: '' },
    typingUserIds: { type: [String], default: [] }
  },
  { timestamps: true }
);

const ChatMessageSchema = new Schema(
  {
    chatId: { type: String, required: true, index: true },
    participantIds: { type: [String], required: true },
    senderId: { type: String, required: true },
    senderName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    replyToMessageId: { type: String, default: '' },
    replyToSenderName: { type: String, default: '' },
    replyToText: { type: String, default: '' },
    starredBy: { type: [String], default: [] },
    deletedFor: { type: [String], default: [] },
    deletedForEveryone: { type: Boolean, default: false }
  },
  { timestamps: true }
);

const MarketplaceListingSchema = new Schema(
  {
    sellerId: { type: String, required: true, index: true },
    sellerName: { type: String, required: true },
    sellerCity: { type: String, default: 'Global' },
    sellerCountryCode: { type: String, default: 'US' },
    sellerCountryFlag: { type: String, default: '🇺🇸' },
    currencyCode: { type: String, default: 'USD' },
    title: { type: String, required: true },
    description: { type: String, required: true },
    category: { type: String, default: 'Electronics' },
    priceNgn: { type: Number, default: 0 },
    status: { type: String, enum: ['available', 'sold'], default: 'available' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const LiveRoomSchema = new Schema(
  {
    hostId: { type: String, required: true, index: true },
    hostName: { type: String, required: true },
    title: { type: String, required: true },
    topic: { type: String, default: 'General' },
    status: { type: String, enum: ['live', 'ended'], default: 'live' },
    viewerCount: { type: Number, default: 1 },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const LiveMessageSchema = new Schema(
  {
    roomId: { type: String, required: true, index: true },
    senderId: { type: String, required: true },
    senderName: { type: String, required: true },
    text: { type: String, required: true },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

const WalletTransactionSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    title: { type: String, required: true },
    txType: { type: String, enum: ['earn', 'spend', 'withdraw'], default: 'earn' },
    amount: { type: Number, required: true },
    idempotencyKey: { type: String, default: undefined }
  },
  { timestamps: true }
);
WalletTransactionSchema.index({ userId: 1, idempotencyKey: 1 }, { unique: true, sparse: true });

const WithdrawRecordSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    amountCoins: { type: Number, required: true, min: 1000 },
    payoutMethod: { type: String, default: 'bank_transfer' },
    destinationMasked: { type: String, required: true },
    status: { type: String, enum: ['pending', 'completed', 'rejected'], default: 'pending' },
    ip: { type: String, default: '' },
    deviceKey: { type: String, default: '' },
    accountAgeHours: { type: Number, default: 0 },
    idempotencyKey: { type: String, required: true }
  },
  { timestamps: true }
);
WithdrawRecordSchema.index({ userId: 1, idempotencyKey: 1 }, { unique: true });

const SafetyListEntrySchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetUserId: { type: String, required: true, index: true },
    targetName: { type: String, required: true },
    listType: { type: String, enum: ['blocked', 'muted', 'restricted'], default: 'blocked' }
  },
  { timestamps: true }
);
SafetyListEntrySchema.index({ userId: 1, targetUserId: 1 }, { unique: true });

const UserNotificationSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    actorId: { type: String, required: true },
    actorName: { type: String, required: true },
    notifType: { type: String, default: 'system' },
    title: { type: String, required: true },
    body: { type: String, required: true },
    readFlag: { type: Boolean, default: false }
  },
  { timestamps: true }
);

const LoginSessionSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    deviceKey: { type: String, required: true },
    deviceName: { type: String, required: true },
    city: { type: String, default: 'Global' },
    countryName: { type: String, default: 'Global' },
    activeFlag: { type: Boolean, default: true }
  },
  { timestamps: true }
);
LoginSessionSchema.index({ userId: 1, deviceKey: 1 }, { unique: true });

const ContentReportSchema = new Schema(
  {
    reporterId: { type: String, required: true, index: true },
    targetType: { type: String, enum: ['post', 'user', 'comment'], default: 'post' },
    targetId: { type: String, required: true },
    reason: { type: String, default: 'Spam' },
    details: { type: String, default: '' }
  },
  { timestamps: true }
);

const UserLikeSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetType: { type: String, enum: ['post', 'video', 'comment'], required: true },
    targetId: { type: String, required: true }
  },
  { timestamps: true }
);
UserLikeSchema.index({ userId: 1, targetType: 1, targetId: 1 }, { unique: true });

const UserFollowSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetUserId: { type: String, required: true },
    targetName: { type: String, required: true }
  },
  { timestamps: true }
);
UserFollowSchema.index({ userId: 1, targetUserId: 1 }, { unique: true });

const HiddenPostSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetId: { type: String, required: true }
  },
  { timestamps: true }
);
HiddenPostSchema.index({ userId: 1, targetId: 1 }, { unique: true });

const SavedPostSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    postId: { type: String, required: true }
  },
  { timestamps: true }
);
SavedPostSchema.index({ userId: 1, postId: 1 }, { unique: true });

const VerificationCodeSchema = new Schema(
  {
    target: { type: String, required: true, lowercase: true, trim: true, index: true },
    purpose: {
      type: String,
      enum: ['verify_email', 'reset_password', 'phone_auth', '2fa_login'],
      default: 'verify_email'
    },
    codeHash: { type: String, required: true },
    attemptsLeft: { type: Number, default: 5 },
    expiresAt: { type: Date, required: true, index: { expireAfterSeconds: 0 } },
    lastSentAt: { type: Date, default: Date.now }
  },
  { timestamps: true }
);
VerificationCodeSchema.index({ target: 1, purpose: 1 }, { unique: true });

const RevokedTokenSchema = new Schema(
  {
    jti: { type: String, required: true, unique: true, index: true },
    userId: { type: String, required: true, index: true },
    expiresAt: { type: Date, required: true, index: { expireAfterSeconds: 0 } }
  },
  { timestamps: true }
);

const SecurityAuditLogSchema = new Schema(
  {
    userId: { type: String, default: 'anonymous', index: true },
    action: { type: String, required: true, index: true },
    severity: { type: String, enum: ['info', 'warn', 'critical'], default: 'warn' },
    ip: { type: String, default: '' },
    deviceKey: { type: String, default: '' },
    details: { type: Schema.Types.Mixed, default: {} }
  },
  { timestamps: true }
);

function toMillis(val) {
  if (!val) return null;
  if (typeof val === 'number') return val;
  const d = val instanceof Date ? val : new Date(val);
  const t = d.getTime();
  return Number.isFinite(t) ? t : null;
}

function toPrivateUser(doc) {
  if (!doc) return null;
  return {
    id: doc.userId,
    userId: doc.userId,
    username: doc.username || '',
    displayName: doc.displayName || '',
    email: doc.email || '',
    emailVerified: Boolean(doc.emailVerified),
    emailVerifiedAt: toMillis(doc.emailVerifiedAt),
    phone: doc.phone || '',
    phoneVerified: Boolean(doc.phoneVerified),
    googleLinked: Boolean(doc.googleId),
    countryCode: doc.countryCode || 'US',
    countryName: doc.countryName || 'United States',
    countryFlag: doc.countryFlag || '🇺🇸',
    state: doc.state || '',
    city: doc.city || 'New York',
    currencyCode: doc.currencyCode || 'USD',
    bio: doc.bio || '',
    dateOfBirth: doc.dateOfBirth || '',
    gender: doc.gender || '',
    website: doc.website || '',
    work: doc.work || '',
    education: doc.education || '',
    relationshipStatus: doc.relationshipStatus || '',
    photoUrl: doc.photoUrl || '',
    coverPhotoUrl: doc.coverPhotoUrl || '',
    plan: doc.plan || 'FREE',
    coins: Number(doc.coins || 0),
    rankPoints: Number(doc.rankPoints || 0),
    followersCount: Number(doc.followersCount || 0),
    followingCount: Number(doc.followingCount || 0),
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
    privacyPosts: doc.privacyPosts || 'Everyone',
    privacyFollow: doc.privacyFollow || 'Everyone',
    privacyMessage: doc.privacyMessage || 'Everyone',
    privacyFriends: doc.privacyFriends || 'Everyone',
    privacyTag: doc.privacyTag || 'Everyone',
    privacyContact: doc.privacyContact || 'Only Me',
    privacyBirthday: doc.privacyBirthday || 'Friends',
    searchableByEmail: doc.searchableByEmail !== false,
    searchableByPhone: doc.searchableByPhone !== false,
    searchableByUsername: doc.searchableByUsername !== false,
    notifLikes: doc.notifLikes !== false,
    notifComments: doc.notifComments !== false,
    notifFollows: doc.notifFollows !== false,
    notifMessages: doc.notifMessages !== false,
    notifChallenges: doc.notifChallenges !== false,
    notifLive: doc.notifLive !== false,
    notifFriendRequests: doc.notifFriendRequests !== false,
    notifPush: doc.notifPush !== false,
    notifSound: doc.notifSound !== false,
    notifVibration: doc.notifVibration !== false,
    notifEmail: Boolean(doc.notifEmail),
    createdAt: toMillis(doc.createdAt),
    updatedAt: toMillis(doc.updatedAt)
  };
}

/**
 * Public projection returned to other authenticated users.
 * Strictly strips email, phone, password hashes, wallet coins, and blocked lists.
 */
function toPublicUser(doc) {
  if (!doc) return null;
  return {
    id: doc.userId,
    userId: doc.userId,
    username: doc.username || '',
    displayName: doc.displayName || '',
    countryCode: doc.countryCode || 'US',
    countryName: doc.countryName || 'United States',
    countryFlag: doc.countryFlag || '🇺🇸',
    city: doc.city || 'New York',
    photoUrl: doc.photoUrl || '',
    coverPhotoUrl: doc.coverPhotoUrl || '',
    plan: doc.plan || 'FREE',
    rankPoints: Number(doc.rankPoints || 0),
    followersCount: Number(doc.followersCount || 0),
    followingCount: Number(doc.followingCount || 0),
    postsCount: Number(doc.postsCount || 0),
    privacyMessage: doc.privacyMessage || 'Everyone',
    privacyFollow: doc.privacyFollow || 'Everyone',
    searchableByUsername: doc.searchableByUsername !== false,
    accountStatus: doc.accountStatus || 'active',
    visibility: doc.visibility || 'public'
  };
}

function serializeEntity(doc, extraMapper) {
  const id = doc._id ? String(doc._id) : doc.id || '';
  const base = { ...doc };
  delete base._id;
  delete base.__v;
  delete base.creatorIp;
  delete base.creatorDeviceKey;
  delete base.opponentIp;
  delete base.opponentDeviceKey;
  delete base.completionIdempotencyKey;
  base.id = id;
  if (doc.createdAt !== undefined) base.createdAt = toMillis(doc.createdAt);
  if (doc.updatedAt !== undefined) base.updatedAt = toMillis(doc.updatedAt);
  if (extraMapper) extraMapper(base, doc);
  return base;
}

module.exports = {
  User: mongoose.model('User', UserSchema),
  Story: mongoose.model('Story', StorySchema),
  Post: mongoose.model('Post', PostSchema),
  Comment: mongoose.model('Comment', CommentSchema),
  VideoReel: mongoose.model('VideoReel', VideoReelSchema),
  GameChallenge: mongoose.model('GameChallenge', GameChallengeSchema),
  ChatThread: mongoose.model('ChatThread', ChatThreadSchema),
  ChatMessage: mongoose.model('ChatMessage', ChatMessageSchema),
  MarketplaceListing: mongoose.model('MarketplaceListing', MarketplaceListingSchema),
  LiveRoom: mongoose.model('LiveRoom', LiveRoomSchema),
  LiveMessage: mongoose.model('LiveMessage', LiveMessageSchema),
  WalletTransaction: mongoose.model('WalletTransaction', WalletTransactionSchema),
  WithdrawRecord: mongoose.model('WithdrawRecord', WithdrawRecordSchema),
  SafetyListEntry: mongoose.model('SafetyListEntry', SafetyListEntrySchema),
  UserNotification: mongoose.model('UserNotification', UserNotificationSchema),
  LoginSession: mongoose.model('LoginSession', LoginSessionSchema),
  ContentReport: mongoose.model('ContentReport', ContentReportSchema),
  UserLike: mongoose.model('UserLike', UserLikeSchema),
  UserFollow: mongoose.model('UserFollow', UserFollowSchema),
  HiddenPost: mongoose.model('HiddenPost', HiddenPostSchema),
  SavedPost: mongoose.model('SavedPost', SavedPostSchema),
  VerificationCode: mongoose.model('VerificationCode', VerificationCodeSchema),
  RevokedToken: mongoose.model('RevokedToken', RevokedTokenSchema),
  SecurityAuditLog: mongoose.model('SecurityAuditLog', SecurityAuditLogSchema),
  toPrivateUser,
  toPublicUser,
  serializeEntity,
  toMillis
};
