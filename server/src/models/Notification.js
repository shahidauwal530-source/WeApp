const mongoose = require('mongoose');

const { Schema } = mongoose;

const UserNotificationSchema = new Schema(
  {
    receiverUid: { type: String, default: '', index: true },
    userId: { type: String, required: true, index: true },
    senderUid: { type: String, default: '' },
    actorId: { type: String, required: true },
    actorName: { type: String, required: true },
    type: { type: String, default: 'system' },
    notifType: { type: String, default: 'system' },
    title: { type: String, required: true },
    body: { type: String, required: true },
    postId: { type: String, default: '' },
    isRead: { type: Boolean, default: false },
    readFlag: { type: Boolean, default: false }
  },
  { timestamps: true }
);

const Notification =
  mongoose.models.UserNotification || mongoose.model('UserNotification', UserNotificationSchema);

module.exports = Notification;
module.exports.Notification = Notification;
module.exports.UserNotification = Notification;
module.exports.UserNotificationSchema = UserNotificationSchema;
