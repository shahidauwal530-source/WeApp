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

const PostSchema = new Schema(
  {
    authorUid: { type: String, default: '', index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    authorCity: { type: String, default: 'Global' },
    authorCountryCode: { type: String, default: 'US' },
    authorCountryFlag: { type: String, default: '🇺🇸' },
    authorPlan: { type: String, default: 'FREE' },
    text: { type: String, default: '', maxlength: 5000 },
    content: { type: String, default: '', maxlength: 5000 },
    images: { type: [String], default: [] },
    mediaUrl: { type: String, default: '' },
    mediaType: { type: String, enum: ['none', 'image', 'video'], default: 'none' },
    category: { type: String, default: 'Social' },
    postPrivacy: { type: String, default: 'Everyone' },
    visibility: { type: String, default: 'public', index: true },
    likesCount: { type: Number, default: 0, min: 0 },
    commentsCount: { type: Number, default: 0, min: 0 },
    sharesCount: { type: Number, default: 0, min: 0 }
  },
  { timestamps: true }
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
    musicId: { type: String, default: '' },
    musicName: { type: String, default: '' },
    filterType: { type: String, default: 'normal' },
    reelMode: { type: String, enum: ['normal', 'duet', 'stitch'], default: 'normal' },
    sourceVideoId: { type: String, default: '' },
    sourceVideoUrl: { type: String, default: '' },
    sourceAuthorName: { type: String, default: '' },
    accentTheme: { type: String, default: 'purple_blue' },
    visibility: { type: String, default: 'public', index: true },
    likesCount: { type: Number, default: 0, min: 0 },
    commentsCount: { type: Number, default: 0, min: 0 },
    sharesCount: { type: Number, default: 0, min: 0 },
    views: { type: Number, default: 0, min: 0 }
  },
  { timestamps: true }
);

const CommentSchema = new Schema(
  {
    parentType: { type: String, enum: ['post', 'video', 'reel'], required: true, index: true },
    parentId: { type: String, required: true, index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    likesCount: { type: Number, default: 0, min: 0 },
    visibility: { type: String, default: 'public' }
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

module.exports = {
  Story: mongoose.models.Story || mongoose.model('Story', StorySchema),
  Post: mongoose.models.Post || mongoose.model('Post', PostSchema),
  VideoReel: mongoose.models.VideoReel || mongoose.model('VideoReel', VideoReelSchema),
  Comment: mongoose.models.Comment || mongoose.model('Comment', CommentSchema),
  UserLike: mongoose.models.UserLike || mongoose.model('UserLike', UserLikeSchema),
  UserFollow: mongoose.models.UserFollow || mongoose.model('UserFollow', UserFollowSchema),
  HiddenPost: mongoose.models.HiddenPost || mongoose.model('HiddenPost', HiddenPostSchema),
  SavedPost: mongoose.models.SavedPost || mongoose.model('SavedPost', SavedPostSchema),
  FriendRequest: mongoose.models.FriendRequest || mongoose.model('FriendRequest', FriendRequestSchema),
  Friendship: mongoose.models.Friendship || mongoose.model('Friendship', FriendshipSchema)
};
