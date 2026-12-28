const crypto = require('crypto');

/**
 * Generates a unique idempotencyKey when absent and gracefully returns the
 * existing WalletTransaction on duplicate-key (E11000) conflicts instead of 500.
 */
async function createIdempotentWalletTransaction(WalletTransaction, data = {}) {
  const rawKey = typeof data.idempotencyKey === 'string' ? data.idempotencyKey.trim() : '';
  const hasClientKey = Boolean(rawKey);
  const idempotencyKey = hasClientKey ? rawKey : crypto.randomUUID();
  const payload = {
    ...data,
    idempotencyKey
  };

  if (hasClientKey && WalletTransaction && typeof WalletTransaction.findOne === 'function') {
    const existing = await WalletTransaction.findOne({ userId: data.userId, idempotencyKey }).lean();
    if (existing) {
      return { doc: existing, duplicate: true };
    }
  }

  try {
    const created = await WalletTransaction.create(payload);
    return { doc: created, duplicate: false };
  } catch (err) {
    if (err && err.code === 11000 && WalletTransaction && typeof WalletTransaction.findOne === 'function') {
      const existing = await WalletTransaction.findOne({ userId: data.userId, idempotencyKey }).lean();
      if (existing) {
        return { doc: existing, duplicate: true };
      }
      return { doc: null, duplicate: true };
    }
    throw err;
  }
}

module.exports = {
  createIdempotentWalletTransaction
};
