const mongoose = require('mongoose');

const { Schema } = mongoose;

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
    likes: { type: [String], default: [] },
    likesCount: { type: Number, default: 0 },
    commentsCount: { type: Number, default: 0 },
    sharesCount: { type: Number, default: 0 },
    views: { type: Number, default: 0 }
  },
  { timestamps: true }
);

const Reel = mongoose.models.VideoReel || mongoose.model('VideoReel', VideoReelSchema);

module.exports = Reel;
module.exports.Reel = Reel;
module.exports.VideoReel = Reel;
module.exports.VideoReelSchema = VideoReelSchema;
