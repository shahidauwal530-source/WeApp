const mongoose = require('mongoose');

const { Schema } = mongoose;

const ChatMemberStateSchema = new Schema(
  {
    userId: { type: String, required: true },
    lastReadAt: { type: Date, default: null },
    isMuted: { type: Boolean, default: false },
    isArchived: { type: Boolean, default: false },
    clearedAt: { type: Date, default: null }
  },
  { _id: false }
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
    lastMessageAt: { type: Date, default: null, index: true },
    memberStates: { type: [ChatMemberStateSchema], default: [] },
    typingUserIds: { type: [String], default: [] },
    pinnedMessageId: { type: String, default: '' },
    pinnedMessageText: { type: String, default: '' },
    pinnedMessageSender: { type: String, default: '' }
  },
  { timestamps: true }
);

const MessageReactionSchema = new Schema(
  {
    userId: { type: String, required: true },
    emoji: { type: String, required: true },
    createdAt: { type: Number, default: () => Date.now() }
  },
  { _id: false }
);

const ChatMessageSchema = new Schema(
  {
    chatId: { type: String, required: true, index: true },
    participantIds: { type: [String], required: true },
    senderId: { type: String, required: true },
    senderName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    messageType: {
      type: String,
      enum: ['text', 'audio', 'image', 'video', 'document', 'system', 'location', 'contact', 'call'],
      default: 'text'
    },
    callMeta: {
      callId: { type: String, default: '' },
      callType: { type: String, default: '' }, // voice | video
      status: { type: String, default: '' }, // completed | missed | rejected | busy | cancelled
      durationSec: { type: Number, default: 0, min: 0 }
    },
    mediaUrl: { type: String, default: '' },
    fileName: { type: String, default: '' },
    mimeType: { type: String, default: '' },
    audioDurationSec: { type: Number, default: 0, min: 0 },
    waveform: { type: [Number], default: [] },
    replyToMessageId: { type: String, default: '' },
    replyToSenderName: { type: String, default: '' },
    replyToText: { type: String, default: '' },
    starredBy: { type: [String], default: [] },
    deletedFor: { type: [String], default: [] },
    deletedForEveryone: { type: Boolean, default: false },
    deletedAt: { type: Date, default: null },
    isEdited: { type: Boolean, default: false },
    editedAt: { type: Date, default: null },
    reactions: { type: [MessageReactionSchema], default: [] },
    pinnedBy: { type: String, default: '' },
    pinnedAt: { type: Date, default: null },
    isForwarded: { type: Boolean, default: false },
    forwardedFrom: { type: String, default: '' },
    deliveredAt: { type: Date, default: null },
    readAt: { type: Date, default: null },
    clientMessageId: { type: String, default: undefined }
  },
  { timestamps: true }
);
ChatMessageSchema.index(
  { senderId: 1, clientMessageId: 1 },
  { unique: true, partialFilterExpression: { clientMessageId: { $type: 'string', $gt: '' } } }
);

module.exports = {
  ChatThread: mongoose.models.ChatThread || mongoose.model('ChatThread', ChatThreadSchema),
  ChatMessage: mongoose.models.ChatMessage || mongoose.model('ChatMessage', ChatMessageSchema)
};
