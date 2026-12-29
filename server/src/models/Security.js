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
    targetId: { type: String, default: '' },
    postId: { type: String, default: '' },
    isRead: { type: Boolean, default: false },
    readFlag: { type: Boolean, default: false }
  },
  { timestamps: true }
);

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

const ContentReportSchema = new Schema(
  {
    reporterId: { type: String, required: true, index: true },
    targetType: { type: String, enum: ['post', 'user', 'comment', 'reel', 'message'], default: 'post' },
    targetId: { type: String, required: true },
    reason: { type: String, required: true },
    details: { type: String, default: '' },
    status: { type: String, enum: ['pending', 'reviewed', 'dismissed'], default: 'pending' }
  },
  { timestamps: true }
);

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

const RefreshTokenSchema = new Schema(
  {
    tokenHash: { type: String, required: true, unique: true, index: true },
    jti: { type: String, required: true, unique: true, index: true },
    userId: { type: String, required: true, index: true },
    tokenVersion: { type: Number, default: 0 },
    deviceKey: { type: String, default: '' },
    expiresAt: { type: Date, required: true, index: { expireAfterSeconds: 0 } },
    revokedAt: { type: Date, default: null },
    replacedByJti: { type: String, default: '' }
  },
  { timestamps: true }
);
RefreshTokenSchema.index({ userId: 1, revokedAt: 1 });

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

module.exports = {
  UserNotification:
    mongoose.models.UserNotification || mongoose.model('UserNotification', UserNotificationSchema),
  SafetyListEntry: mongoose.models.SafetyListEntry || mongoose.model('SafetyListEntry', SafetyListEntrySchema),
  LoginSession: mongoose.models.LoginSession || mongoose.model('LoginSession', LoginSessionSchema),
  ContentReport: mongoose.models.ContentReport || mongoose.model('ContentReport', ContentReportSchema),
  VerificationCode:
    mongoose.models.VerificationCode || mongoose.model('VerificationCode', VerificationCodeSchema),
  RevokedToken: mongoose.models.RevokedToken || mongoose.model('RevokedToken', RevokedTokenSchema),
  RefreshToken: mongoose.models.RefreshToken || mongoose.model('RefreshToken', RefreshTokenSchema),
  SecurityAuditLog:
    mongoose.models.SecurityAuditLog || mongoose.model('SecurityAuditLog', SecurityAuditLogSchema)
};
