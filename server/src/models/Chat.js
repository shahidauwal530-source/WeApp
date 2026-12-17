const mongoose = require('mongoose');

const { Schema } = mongoose;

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
    typingUserIds: { type: [String], default: [] }
  },
  { timestamps: true }
);

const ChatMessageSchema = new Schema(
  {
    chatId: { type: String, required: true, index: true },
    participantIds: { type: [String], required: true },
    senderId: { type: String, required: true },
    senderName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 1000 },
    messageType: { type: String, enum: ['text', 'audio', 'image', 'video'], default: 'text' },
    mediaUrl: { type: String, default: '' },
    audioDurationSec: { type: Number, default: 0, min: 0 },
    waveform: { type: [Number], default: [] },
    replyToMessageId: { type: String, default: '' },
    replyToSenderName: { type: String, default: '' },
    replyToText: { type: String, default: '' },
    starredBy: { type: [String], default: [] },
    deletedFor: { type: [String], default: [] },
    deletedForEveryone: { type: Boolean, default: false }
  },
  { timestamps: true }
);

module.exports = {
  ChatThread: mongoose.models.ChatThread || mongoose.model('ChatThread', ChatThreadSchema),
  ChatMessage: mongoose.models.ChatMessage || mongoose.model('ChatMessage', ChatMessageSchema)
};
