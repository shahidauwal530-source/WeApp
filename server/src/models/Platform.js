const mongoose = require('mongoose');

const { Schema } = mongoose;

const MediaUploadSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    uploadType: {
      type: String,
      enum: ['profile', 'cover', 'post', 'status', 'reel', 'chat', 'voice', 'document'],
      required: true,
      index: true
    },
    folder: { type: String, required: true },
    publicId: { type: String, required: true, unique: true, index: true },
    resourceType: { type: String, enum: ['image', 'video', 'raw'], default: 'image' },
    status: { type: String, enum: ['pending', 'completed', 'deleted'], default: 'pending', index: true },
    fileUrl: { type: String, default: '' },
    thumbnailUrl: { type: String, default: '' },
    mimeType: { type: String, default: '' },
    sizeBytes: { type: Number, default: 0, min: 0 },
    durationSec: { type: Number, default: 0, min: 0 },
    completedAt: { type: Date, default: null },
    deletedAt: { type: Date, default: null }
  },
  { timestamps: true }
);

const PresenceSchema = new Schema(
  {
    userId: { type: String, required: true, unique: true, index: true },
    isOnline: { type: Boolean, default: false, index: true },
    lastSeenAt: { type: Date, default: null },
    activeChatId: { type: String, default: '' }
  },
  { timestamps: true }
);

const UserInteractionSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    targetUserId: { type: String, default: '', index: true },
    contentType: { type: String, enum: ['post', 'reel', 'status', 'profile', 'game'], required: true, index: true },
    contentId: { type: String, default: '', index: true },
    action: {
      type: String,
      enum: ['view', 'like', 'comment', 'share', 'profile_tap', 'hide', 'watch', 'skip', 'follow', 'finish', 'rewatch'],
      required: true,
      index: true
    },
    watchSeconds: { type: Number, default: 0, min: 0 },
    finished: { type: Boolean, default: false },
    rewatch: { type: Boolean, default: false },
    dayKey: { type: String, default: '', index: true }
  },
  { timestamps: true }
);
UserInteractionSchema.index({ userId: 1, contentType: 1, contentId: 1, action: 1, dayKey: 1 });

const MatchSchema = new Schema(
  {
    gameName: { type: String, required: true, index: true },
    mode: { type: String, default: '1v1' },
    player1Id: { type: String, required: true, index: true },
    player2Id: { type: String, required: true, index: true },
    player1ConfirmedWinnerId: { type: String, default: '' },
    player2ConfirmedWinnerId: { type: String, default: '' },
    winnerId: { type: String, default: '' },
    status: { type: String, enum: ['pending', 'active', 'disputed', 'completed', 'cancelled'], default: 'pending', index: true },
    stakeCoins: { type: Number, default: 0, min: 0 },
    completedAt: { type: Date, default: null }
  },
  { timestamps: true }
);

const MatchResultSchema = new Schema(
  {
    matchId: { type: String, required: true, index: true },
    userId: { type: String, required: true, index: true },
    opponentId: { type: String, required: true },
    gameName: { type: String, required: true, index: true },
    outcome: { type: String, enum: ['win', 'loss', 'draw'], required: true },
    pointsBefore: { type: Number, required: true },
    pointsAfter: { type: Number, required: true },
    delta: { type: Number, required: true },
    weekKey: { type: String, default: '', index: true },
    monthKey: { type: String, default: '', index: true }
  },
  { timestamps: true }
);
MatchResultSchema.index({ matchId: 1, userId: 1 }, { unique: true });

const GameRatingSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    gameName: { type: String, default: 'ALL', index: true },
    rating: { type: Number, default: 1000, min: 0 },
    matchesPlayed: { type: Number, default: 0, min: 0 },
    wins: { type: Number, default: 0, min: 0 },
    losses: { type: Number, default: 0, min: 0 },
    weeklyPoints: { type: Number, default: 0 },
    monthlyPoints: { type: Number, default: 0 },
    weekKey: { type: String, default: '', index: true },
    monthKey: { type: String, default: '', index: true },
    lastMatchAt: { type: Date, default: null }
  },
  { timestamps: true }
);
GameRatingSchema.index({ userId: 1, gameName: 1 }, { unique: true });

module.exports = {
  MediaUpload: mongoose.models.MediaUpload || mongoose.model('MediaUpload', MediaUploadSchema, 'media_uploads'),
  Presence: mongoose.models.Presence || mongoose.model('Presence', PresenceSchema, 'presence'),
  UserInteraction:
    mongoose.models.UserInteraction || mongoose.model('UserInteraction', UserInteractionSchema, 'user_interactions'),
  Match: mongoose.models.Match || mongoose.model('Match', MatchSchema, 'matches'),
  MatchResult: mongoose.models.MatchResult || mongoose.model('MatchResult', MatchResultSchema, 'match_results'),
  GameRating: mongoose.models.GameRating || mongoose.model('GameRating', GameRatingSchema, 'game_ratings')
};
