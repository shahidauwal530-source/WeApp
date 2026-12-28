const mongoose = require('mongoose');

const { Schema } = mongoose;

const GameChallengeSchema = new Schema(
  {
    gameName: { type: String, default: 'Free Fire' },
    mode: { type: String, default: 'Challenge' },
    creatorId: { type: String, required: true, index: true },
    creatorName: { type: String, required: true },
    creatorIp: { type: String, default: '' },
    creatorDeviceKey: { type: String, default: '' },
    city: { type: String, default: 'Global' },
    note: { type: String, default: '' },
    stakeCoins: { type: Number, default: 0 },
    status: { type: String, enum: ['open', 'accepted', 'completed'], default: 'open' },
    opponentId: { type: String, default: null },
    opponentName: { type: String, default: null },
    opponentIp: { type: String, default: '' },
    opponentDeviceKey: { type: String, default: '' },
    winnerId: { type: String, default: null },
    creatorConfirmedWinnerId: { type: String, default: '' },
    opponentConfirmedWinnerId: { type: String, default: '' },
    completionIdempotencyKey: { type: String, default: '' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const MarketplaceListingSchema = new Schema(
  {
    sellerId: { type: String, required: true, index: true },
    sellerName: { type: String, required: true },
    sellerCity: { type: String, default: 'Global' },
    sellerCountryCode: { type: String, default: 'US' },
    sellerCountryFlag: { type: String, default: '🇺🇸' },
    currencyCode: { type: String, default: 'USD' },
    title: { type: String, required: true },
    description: { type: String, required: true },
    category: { type: String, default: 'General' },
    priceNgn: { type: Number, default: 0 },
    status: { type: String, enum: ['available', 'sold'], default: 'available' },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const LiveRoomSchema = new Schema(
  {
    hostId: { type: String, required: true, index: true },
    hostName: { type: String, required: true },
    title: { type: String, required: true },
    topic: { type: String, default: 'Hangout' },
    status: { type: String, enum: ['live', 'ended'], default: 'live' },
    viewerCount: { type: Number, default: 1, min: 0 },
    visibility: { type: String, default: 'public', index: true }
  },
  { timestamps: true }
);

const LiveMessageSchema = new Schema(
  {
    roomId: { type: String, required: true, index: true },
    senderId: { type: String, required: true },
    senderName: { type: String, required: true },
    text: { type: String, required: true, maxlength: 300 },
    visibility: { type: String, default: 'public' }
  },
  { timestamps: true }
);

const crypto = require('crypto');
const WalletTransactionSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    title: { type: String, required: true },
    txType: { type: String, enum: ['earn', 'spend', 'withdraw'], default: 'earn' },
    amount: { type: Number, required: true },
    idempotencyKey: { type: String, default: () => crypto.randomUUID() }
  },
  { timestamps: true }
);
WalletTransactionSchema.pre('validate', function ensureIdempotencyKey() {
  if (typeof this.idempotencyKey !== 'string' || !this.idempotencyKey.trim()) {
    this.idempotencyKey = crypto.randomUUID();
  } else {
    this.idempotencyKey = this.idempotencyKey.trim();
  }
});
WalletTransactionSchema.index(
  { userId: 1, idempotencyKey: 1 },
  { unique: true, partialFilterExpression: { idempotencyKey: { $type: 'string' } } }
);

const WithdrawRecordSchema = new Schema(
  {
    userId: { type: String, required: true, index: true },
    amountCoins: { type: Number, required: true, min: 1000 },
    payoutMethod: { type: String, default: 'bank_transfer' },
    destinationMasked: { type: String, required: true },
    status: { type: String, enum: ['pending', 'completed', 'rejected'], default: 'pending' },
    ip: { type: String, default: '' },
    deviceKey: { type: String, default: '' },
    accountAgeHours: { type: Number, default: 0 },
    idempotencyKey: { type: String, required: true }
  },
  { timestamps: true }
);
WithdrawRecordSchema.index({ userId: 1, idempotencyKey: 1 }, { unique: true });

const PaymentTransactionSchema = new Schema(
  {
    reference: { type: String, required: true, unique: true, index: true },
    userId: { type: String, required: true, index: true },
    email: { type: String, default: '' },
    plan: { type: String, enum: ['PRO', 'VIP'], required: true },
    amountNgn: { type: Number, required: true },
    bonusCoins: { type: Number, default: 300 },
    status: { type: String, enum: ['pending', 'success', 'failed'], default: 'pending', index: true },
    authorizationUrl: { type: String, default: '' },
    paidAt: { type: Date, default: null }
  },
  { timestamps: true }
);

module.exports = {
  GameChallenge: mongoose.models.GameChallenge || mongoose.model('GameChallenge', GameChallengeSchema),
  MarketplaceListing:
    mongoose.models.MarketplaceListing || mongoose.model('MarketplaceListing', MarketplaceListingSchema),
  LiveRoom: mongoose.models.LiveRoom || mongoose.model('LiveRoom', LiveRoomSchema),
  LiveMessage: mongoose.models.LiveMessage || mongoose.model('LiveMessage', LiveMessageSchema),
  WalletTransaction:
    mongoose.models.WalletTransaction || mongoose.model('WalletTransaction', WalletTransactionSchema),
  WithdrawRecord: mongoose.models.WithdrawRecord || mongoose.model('WithdrawRecord', WithdrawRecordSchema),
  PaymentTransaction:
    mongoose.models.PaymentTransaction || mongoose.model('PaymentTransaction', PaymentTransactionSchema)
};
