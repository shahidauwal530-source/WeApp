const mongoose = require('mongoose');

const { Schema } = mongoose;

const StorySchema = new Schema(
  {
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorCity: { type: String, default: 'Global' },
    caption: { type: String, required: true, maxlength: 200 },
    accentStyle: { type: String, default: 'purple' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const StatusSchema = new Schema(
  {
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorPhotoUrl: { type: String, default: '' },
    mediaType: { type: String, enum: ['image', 'video', 'text'], default: 'text' },
    mediaUrl: { type: String, default: '' },
    thumbnailUrl: { type: String, default: '' },
    clientStatusId: { type: String, default: undefined },
    text: { type: String, default: '', maxlength: 500 },
    backgroundColor: { type: String, default: '#7C3AED' },
    privacy: { type: String, enum: ['Public', 'Friends Only', 'Friends of Friends', 'Only Me'], default: 'Public', index: true },
    viewers: { type: [Schema.Types.Mixed], default: [] },
    viewsCount: { type: Number, default: 0, min: 0 },
    expiresAt: {
      type: Date,
      default: () => new Date(Date.now() + 24 * 60 * 60 * 1000)
    }
  },
  { timestamps: true }
);
StatusSchema.index({ expiresAt: 1 }, { expireAfterSeconds: 0 });
StatusSchema.index(
  { authorId: 1, clientStatusId: 1 },
  { unique: true, partialFilterExpression: { clientStatusId: { $type: 'string', $gt: '' } } }
);

const PostSchema = new Schema(
  {
    authorUid: { type: String, default: '', index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorPhotoUrl: { type: String, default: '' },
    authorCity: { type: String, default: 'Global' },
    authorCountryCode: { type: String, default: 'US' },
    authorCountryFlag: { type: String, default: '🇺🇸' },
    authorPlan: { type: String, default: 'FREE' },
    text: { type: String, default: '', maxlength: 5000 },
    content: { type: String, default: '', maxlength: 5000 },
    images: { type: [String], default: [] },
    mediaUrl: { type: String, default: '' },
    thumbnailUrl: { type: String, default: '' },
    clientPostId: { type: String, default: undefined },
    mediaType: { type: String, enum: ['none', 'image', 'video'], default: 'none' },
    category: { type: String, default: 'Social' },
    postPrivacy: { type: String, default: 'Public' },
    privacy: { type: String, enum: ['Public', 'Friends Only', 'Friends of Friends', 'Only Me'], default: 'Public', index: true },
    visibility: { type: String, default: 'public', index: true },
    moderationStatus: { type: String, enum: ['active', 'hidden_moderation', 'hidden_reports'], default: 'active', index: true },
    moderationReason: { type: String, default: '' },
    reportCount: { type: Number, default: 0, min: 0 },
    reportedBy: { type: [String], default: [] },
    likesCount: { type: Number, default: 0, min: 0 },
    commentsCount: { type: Number, default: 0, min: 0 },
    sharesCount: { type: Number, default: 0, min: 0 },
    savedBy: { type: [String], default: [] },
    hiddenBy: { type: [String], default: [] },
    isEdited: { type: Boolean, default: false },
    editedAt: { type: Date, default: null },
    isDeleted: { type: Boolean, default: false, index: true },
    deletedAt: { type: Date, default: null }
  },
  { timestamps: true }
);
PostSchema.index(
  { authorId: 1, clientPostId: 1 },
  { unique: true, partialFilterExpression: { clientPostId: { $type: 'string', $gt: '' } } }
);

const VideoReelSchema = new Schema(
  {
    authorUid: { type: String, default: '', index: true },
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
    thumbnailUrl: { type: String, default: '' },
    clientReelId: { type: String, default: undefined },
    musicId: { type: String, default: '' },
    musicName: { type: String, default: '' },
    filterType: { type: String, default: 'normal' },
    reelMode: { type: String, enum: ['normal', 'duet', 'stitch'], default: 'normal' },
    sourceVideoId: { type: String, default: '' },
    sourceVideoUrl: { type: String, default: '' },
    sourceAuthorName: { type: String, default: '' },
    accentTheme: { type: String, default: 'purple_blue' },
    privacy: { type: String, enum: ['Public', 'Friends Only', 'Friends of Friends', 'Only Me'], default: 'Public', index: true },
    visibility: { type: String, default: 'public', index: true },
    moderationStatus: { type: String, enum: ['active', 'hidden_moderation', 'hidden_reports'], default: 'active', index: true },
    moderationReason: { type: String, default: '' },
    reportCount: { type: Number, default: 0, min: 0 },
    reportedBy: { type: [String], default: [] },
    allowDownload: { type: Boolean, default: true },
    savedBy: { type: [String], default: [] },
    hiddenBy: { type: [String], default: [] },
    isEdited: { type: Boolean, default: false },
    editedAt: { type: Date, default: null },
    isDeleted: { type: Boolean, default: false, index: true },
    deletedAt: { type: Date, default: null },
    likesCount: { type: Number, default: 0, min: 0 },
    commentsCount: { type: Number, default: 0, min: 0 },
    sharesCount: { type: Number, default: 0, min: 0 },
    views: { type: Number, default: 0, min: 0 }
  },
  { timestamps: true }
);
VideoReelSchema.index(
  { authorId: 1, clientReelId: 1 },
  { unique: true, partialFilterExpression: { clientReelId: { $type: 'string', $gt: '' } } }
);

const SoundSchema = new Schema(
  {
    soundId: { type: String, required: true, unique: true, index: true },
    source: { type: String, enum: ['audius', 'custom', 'builtin'], default: 'custom' },
    title: { type: String, required: true },
    artist: { type: String, required: true },
    artworkUrl: { type: String, default: '' },
    streamUrl: { type: String, default: '' },
    durationSec: { type: Number, default: 30 },
    genre: { type: String, default: 'Afrobeats' },
    bpm: { type: Number, default: 112 },
    usesCount: { type: Number, default: 0, min: 0 },
    likesCount: { type: Number, default: 0, min: 0 },
    viewsCount: { type: Number, default: 0, min: 0 },
    trendingScore: { type: Number, default: 0, index: true },
    uploadedByUserId: { type: String, default: '' },
    savedBy: { type: [String], default: [] }
  },
  { timestamps: true }
);

const SoundUsageSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    soundId: { type: String, required: true },
    artist: { type: String, default: '' },
    genre: { type: String, default: '' }
  },
  { timestamps: true }
);

const CommentReactionSchema = new Schema(
  {
    userId: { type: String, required: true },
    emoji: { type: String, required: true },
    createdAt: { type: Number, default: () => Date.now() }
  },
  { _id: false }
);

const CommentSchema = new Schema(
  {
    parentType: { type: String, enum: ['post', 'video', 'reel'], required: true, index: true },
    parentId: { type: String, required: true, index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    likesCount: { type: Number, default: 0, min: 0 },
    visibility: { type: String, default: 'public' },
    replyToCommentId: { type: String, default: '' },
    replyToAuthorName: { type: String, default: '' },
    reactions: { type: [CommentReactionSchema], default: [] },
    isEdited: { type: Boolean, default: false },
    editedAt: { type: Date, default: null },
    isDeleted: { type: Boolean, default: false, index: true },
    deletedAt: { type: Date, default: null },
    clientCommentId: { type: String, default: undefined }
  },
  { timestamps: true }
);
CommentSchema.index(
  { authorId: 1, clientCommentId: 1 },
  { unique: true, partialFilterExpression: { clientCommentId: { $type: 'string', $gt: '' } } }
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

const AminciSignalSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetType: { type: String, enum: ['post', 'reel'], required: true },
    targetId: { type: String, required: true },
    authorId: { type: String, default: '' },
    category: { type: String, default: '' },
    signal: { type: String, enum: ['negative', 'positive'], default: 'negative' },
    weight: { type: Number, default: 1 }
  },
  { timestamps: true }
);
AminciSignalSchema.index({ userId: 1, targetType: 1, targetId: 1 }, { unique: true });

module.exports = {
  Story: mongoose.models.Story || mongoose.model('Story', StorySchema),
  Status: mongoose.models.Status || mongoose.model('Status', StatusSchema),
  Post: mongoose.models.Post || mongoose.model('Post', PostSchema),
  VideoReel: mongoose.models.VideoReel || mongoose.model('VideoReel', VideoReelSchema),
  Sound: mongoose.models.Sound || mongoose.model('Sound', SoundSchema),
  SoundUsage: mongoose.models.SoundUsage || mongoose.model('SoundUsage', SoundUsageSchema),
  Comment: mongoose.models.Comment || mongoose.model('Comment', CommentSchema),
  UserLike: mongoose.models.UserLike || mongoose.model('UserLike', UserLikeSchema),
  UserFollow: mongoose.models.UserFollow || mongoose.model('UserFollow', UserFollowSchema),
  HiddenPost: mongoose.models.HiddenPost || mongoose.model('HiddenPost', HiddenPostSchema),
  SavedPost: mongoose.models.SavedPost || mongoose.model('SavedPost', SavedPostSchema),
  FriendRequest: mongoose.models.FriendRequest || mongoose.model('FriendRequest', FriendRequestSchema),
  Friendship: mongoose.models.Friendship || mongoose.model('Friendship', FriendshipSchema),
  AminciSignal: mongoose.models.AminciSignal || mongoose.model('AminciSignal', AminciSignalSchema)
};
