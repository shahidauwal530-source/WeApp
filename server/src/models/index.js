const { User, toPrivateUser, toPublicUser, toMillis } = require('./User');
const social = require('./Social');
const chat = require('./Chat');
const commerce = require('./Commerce');
const security = require('./Security');

function serializeEntity(doc, extraMapper) {
  const id = doc._id ? String(doc._id) : doc.id || '';
  const base = { ...doc };
  delete base._id;
  delete base.__v;
  delete base.creatorIp;
  delete base.creatorDeviceKey;
  delete base.opponentIp;
  delete base.opponentDeviceKey;
  delete base.completionIdempotencyKey;
  base.id = id;
  if (doc.createdAt !== undefined) base.createdAt = toMillis(doc.createdAt);
  if (doc.updatedAt !== undefined) base.updatedAt = toMillis(doc.updatedAt);
  if (extraMapper) extraMapper(base, doc);
  return base;
}

module.exports = {
  User,
  ...social,
  ...chat,
  ...commerce,
  ...security,
  toPrivateUser,
  toPublicUser,
  serializeEntity,
  toMillis
};
