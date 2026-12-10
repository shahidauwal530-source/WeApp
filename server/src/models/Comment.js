const mongoose = require('mongoose');

const { Schema } = mongoose;

const CommentSchema = new Schema(
  {
    postId: { type: String, default: '', index: true },
    reelId: { type: String, default: '', index: true },
    parentType: { type: String, enum: ['post', 'video', 'reel'], required: true, index: true },
    parentId: { type: String, required: true, index: true },
    authorUid: { type: String, default: '', index: true },
    authorId: { type: String, required: true, index: true },
    authorName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    likes: { type: [String], default: [] },
    likesCount: { type: Number, default: 0 },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

const Comment = mongoose.models.Comment || mongoose.model('Comment', CommentSchema);

module.exports = Comment;
module.exports.Comment = Comment;
module.exports.CommentSchema = CommentSchema;
