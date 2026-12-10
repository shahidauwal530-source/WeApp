const mongoose = require('mongoose');

const { Schema } = mongoose;

const ContentReportSchema = new Schema(
  {
    reporterUid: { type: String, default: '', index: true },
    reporterId: { type: String, required: true, index: true },
    reportedUid: { type: String, default: '', index: true },
    postId: { type: String, default: '', index: true },
    targetType: { type: String, enum: ['post', 'user', 'comment', 'reel'], default: 'post' },
    targetId: { type: String, required: true },
    type: { type: String, default: 'post' },
    reason: { type: String, default: 'Spam' },
    details: { type: String, default: '' }
  },
  { timestamps: true }
);

const Report = mongoose.models.ContentReport || mongoose.model('ContentReport', ContentReportSchema);

module.exports = Report;
module.exports.Report = Report;
module.exports.ContentReport = Report;
module.exports.ContentReportSchema = ContentReportSchema;
