const mongoose = require('mongoose');

const { Schema } = mongoose;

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
    likes: { type: [String], default: [] },
    likesCount: { type: Number, default: 0 },
    commentsCount: { type: Number, default: 0 },
    sharesCount: { type: Number, default: 0 }
  },
  { timestamps: true }
);

const Post = mongoose.models.Post || mongoose.model('Post', PostSchema);

module.exports = Post;
module.exports.Post = Post;
module.exports.PostSchema = PostSchema;
