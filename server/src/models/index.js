const mongoose = require('mongoose');
const { User, toPrivateUser, toPublicUser, toMillis } = require('./User');
const { Post } = require('./Post');
const { Reel: VideoReel } = require('./Reel');
const { Comment } = require('./Comment');
const { Report: ContentReport } = require('./Report');
const { Notification: UserNotification } = require('./Notification');

const { Schema } = mongoose;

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

const FriendRequestSchema = new Schema(
  {
    senderId: { type: String, required: true, index: true },
    receiverId: { type: String, required: true, index: true },
    status: { type: String, enum: ['pending', 'accepted', 'rejected'], default: 'pending', index: true },
    senderName: { type: String, default: '' },
    senderPhotoUrl: { type: String, default: '' },
    receiverName: { type: String, default: '' },
    receiverPhotoUrl: { type: String, default: '' }
  },
  { timestamps: true }
);
FriendRequestSchema.index({ senderId: 1, receiverId: 1 }, { unique: true });

const FriendshipSchema = new Schema(
  {
    pairKey: { type: String, required: true, unique: true, index: true },
    userIds: { type: [String], required: true, index: true },
    user1Id: { type: String, required: true },
    user2Id: { type: String, required: true }
  },
  { timestamps: true }
);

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
  User,
  Story: mongoose.models.Story || mongoose.model('Story', StorySchema),
  Post,
  Comment,
  VideoReel,
  Reel: VideoReel,
  GameChallenge: mongoose.models.GameChallenge || mongoose.model('GameChallenge', GameChallengeSchema),
  ChatThread: mongoose.models.ChatThread || mongoose.model('ChatThread', ChatThreadSchema),
  ChatMessage: mongoose.models.ChatMessage || mongoose.model('ChatMessage', ChatMessageSchema),
  MarketplaceListing:
    mongoose.models.MarketplaceListing || mongoose.model('MarketplaceListing', MarketplaceListingSchema),
  LiveRoom: mongoose.models.LiveRoom || mongoose.model('LiveRoom', LiveRoomSchema),
  LiveMessage: mongoose.models.LiveMessage || mongoose.model('LiveMessage', LiveMessageSchema),
  WalletTransaction:
    mongoose.models.WalletTransaction || mongoose.model('WalletTransaction', WalletTransactionSchema),
  WithdrawRecord: mongoose.models.WithdrawRecord || mongoose.model('WithdrawRecord', WithdrawRecordSchema),
  SafetyListEntry: mongoose.models.SafetyListEntry || mongoose.model('SafetyListEntry', SafetyListEntrySchema),
  UserNotification,
  Notification: UserNotification,
  LoginSession: mongoose.models.LoginSession || mongoose.model('LoginSession', LoginSessionSchema),
  ContentReport,
  Report: ContentReport,
  UserLike: mongoose.models.UserLike || mongoose.model('UserLike', UserLikeSchema),
  UserFollow: mongoose.models.UserFollow || mongoose.model('UserFollow', UserFollowSchema),
  HiddenPost: mongoose.models.HiddenPost || mongoose.model('HiddenPost', HiddenPostSchema),
  SavedPost: mongoose.models.SavedPost || mongoose.model('SavedPost', SavedPostSchema),
  FriendRequest: mongoose.models.FriendRequest || mongoose.model('FriendRequest', FriendRequestSchema),
  Friendship: mongoose.models.Friendship || mongoose.model('Friendship', FriendshipSchema),
  VerificationCode:
    mongoose.models.VerificationCode || mongoose.model('VerificationCode', VerificationCodeSchema),
  RevokedToken: mongoose.models.RevokedToken || mongoose.model('RevokedToken', RevokedTokenSchema),
  SecurityAuditLog:
    mongoose.models.SecurityAuditLog || mongoose.model('SecurityAuditLog', SecurityAuditLogSchema),
  toPrivateUser,
  toPublicUser,
  serializeEntity,
  toMillis
};
