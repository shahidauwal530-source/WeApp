const test = require('node:test');
const assert = require('node:assert/strict');
const {
  sanitizeInputs,
  hasAttackSignature,
  cleanString,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload,
  MAX_IMAGE_BYTES
} = require('../src/middleware/sanitize');
const {
  signAuthToken,
  verifyAuthTokenFull,
  signChallengeToken,
  verifyChallengeToken,
  requireEmailVerified
} = require('../src/middleware/auth');
const { toPublicUser, serializeEntity } = require('../src/models');
const uploadRouter = require('../src/routes/uploads');

test('sanitizeInputs removes prototype pollution and NoSQL operator keys', () => {
  const req = {
    body: JSON.parse('{"username":"amina","$ne":"","__proto__":{"admin":true},"nested":{"a.b":1,"ok":2}}'),
    query: { '$where': '1==1', page: '1' },
    params: { id: 'abc' }
  };
  let nextCalled = false;
  sanitizeInputs(req, {}, () => {
    nextCalled = true;
  });
  assert.equal(nextCalled, true);
  assert.equal(req.body.username, 'amina');
  assert.equal(Object.prototype.hasOwnProperty.call(req.body, '$ne'), false);
  assert.equal(Object.prototype.hasOwnProperty.call(req.body, '__proto__'), false);
  assert.equal(Object.prototype.hasOwnProperty.call(req.body.nested, 'a.b'), false);
  assert.equal(req.body.nested.ok, 2);
  assert.equal(Object.prototype.hasOwnProperty.call(req.query, '$where'), false);
});

test('XSS and SQL injection signatures are detected and stripped cleanly', () => {
  assert.equal(hasAttackSignature('<script>alert(1)</script>'), true);
  assert.equal(hasAttackSignature("'; DROP TABLE users; --"), true);
  assert.equal(hasAttackSignature("admin' OR '1'='1"), true);
  assert.equal(hasAttackSignature('javascript:alert(document.cookie)'), true);
  assert.equal(hasAttackSignature('Hello Kano friends!'), false);

  const sanitized = cleanString('<b>Hi</b><script>evil()</script> world', 100);
  assert.equal(sanitized.includes('<script>'), false);
  assert.equal(sanitized.includes('evil()'), false);
  assert.equal(sanitized, 'Hi world');
});

test('sanitizeHttpsMediaUrl enforces HTTPS-only and blocks dangerous extensions and oversized images', () => {
  assert.equal(sanitizeHttpsMediaUrl('http://cdn.weapp.example/photo.jpg'), '');
  assert.equal(sanitizeHttpsMediaUrl('https://cdn.weapp.example/payload.exe'), '');
  assert.equal(sanitizeHttpsMediaUrl('https://cdn.weapp.example/app.js'), '');
  assert.equal(sanitizeHttpsMediaUrl('https://cdn.weapp.example/page.html'), '');
  assert.equal(sanitizeHttpsMediaUrl('https://cdn.weapp.example/icon.svg'), '');
  assert.equal(
    sanitizeHttpsMediaUrl('https://res.cloudinary.com/demo/image/upload/v1/sample.jpg'),
    'https://res.cloudinary.com/demo/image/upload/v1/sample.jpg'
  );

  // Oversized > 5MB data URI rejected
  const hugeBase64 = 'A'.repeat(Math.ceil(((MAX_IMAGE_BYTES + 1024) * 4) / 3));
  assert.equal(sanitizeHttpsMediaUrl(`data:image/jpeg;base64,${hugeBase64}`, { allowDataImage: true }), '');
});

test('upload validation allows valid JPG, PNG, MP4 magic signatures with UUID filename and blocks executables/oversize', () => {
  const jpegBuf = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01]);
  const jpgRes = uploadRouter.validateMediaUploadBuffer({
    fileName: 'avatar.jpg',
    mimeType: 'image/jpeg',
    buffer: jpegBuf
  });
  assert.equal(jpgRes.ok, true);
  assert.equal(jpgRes.mimeType, 'image/jpeg');
  assert.match(jpgRes.randomFileName, /^weapp_[0-9a-f-]{36}\.jpg$/);

  const pngBuf = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d]);
  const pngRes = uploadRouter.validateMediaUploadBuffer({
    fileName: 'cover.png',
    mimeType: 'image/png',
    buffer: pngBuf
  });
  assert.equal(pngRes.ok, true);
  assert.match(pngRes.randomFileName, /^weapp_[0-9a-f-]{36}\.png$/);

  const mp4Buf = Buffer.from([0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6d, 0x70, 0x34, 0x32]);
  const mp4Res = uploadRouter.validateMediaUploadBuffer({
    fileName: 'reel.mp4',
    mimeType: 'video/mp4',
    buffer: mp4Buf
  });
  assert.equal(mp4Res.ok, true);
  assert.match(mp4Res.randomFileName, /^weapp_[0-9a-f-]{36}\.mp4$/);

  const webpBuf = Buffer.from([
    0x52, 0x49, 0x46, 0x46,
    0x24, 0x00, 0x00, 0x00,
    0x57, 0x45, 0x42, 0x50,
    0x56, 0x50, 0x38, 0x20
  ]);
  const webpRes = uploadRouter.validateMediaUploadBuffer({
    fileName: 'compressed.webp',
    mimeType: 'image/webp',
    buffer: webpBuf
  });
  assert.equal(webpRes.ok, true);
  assert.equal(webpRes.mimeType, 'image/webp');
  assert.match(webpRes.randomFileName, /^weapp_[0-9a-f-]{36}\.webp$/);

  // Mismatched WebP payload rejected
  assert.equal(
    uploadRouter.validateMediaUploadBuffer({
      fileName: 'fake.webp',
      mimeType: 'image/webp',
      buffer: Buffer.from('not-a-webp-image-payload')
    }).ok,
    false
  );

  // Forbidden .exe / .js / .html rejected even if bytes pretend to be image
  assert.equal(
    uploadRouter.validateMediaUploadBuffer({ fileName: 'malware.exe', mimeType: 'image/jpeg', buffer: jpegBuf }).ok,
    false
  );
  assert.equal(
    uploadRouter.validateMediaUploadBuffer({ fileName: 'xss.html', mimeType: 'text/html', buffer: Buffer.from('<html><script>') }).ok,
    false
  );
  assert.equal(
    uploadRouter.validateMediaUploadBuffer({ fileName: 'script.js', mimeType: 'application/javascript', buffer: Buffer.from('console.log(1)') }).ok,
    false
  );

  // Oversize >5MB JPEG rejected
  const hugeJpg = Buffer.concat([jpegBuf, Buffer.alloc(MAX_IMAGE_BYTES + 100)]);
  assert.equal(
    uploadRouter.validateMediaUploadBuffer({ fileName: 'huge.jpg', mimeType: 'image/jpeg', buffer: hugeJpg }).ok,
    false
  );
});

test('toPublicUser and serializeEntity strip PII, coins, password hashes, and IP/device metadata', () => {
  const pub = toPublicUser({
    userId: 'u_1',
    username: 'zainab',
    displayName: 'Zainab',
    email: 'secret@example.com',
    phone: '+2348011112222',
    coins: 99999,
    passwordHash: '$2a$12$hash',
    countryCode: 'NG',
    countryName: 'Nigeria',
    countryFlag: '🇳🇬',
    city: 'Kano'
  });
  assert.equal(pub.username, 'zainab');
  assert.equal(pub.email, undefined);
  assert.equal(pub.phone, undefined);
  assert.equal(pub.coins, undefined);
  assert.equal(pub.passwordHash, undefined);

  const safeChallenge = serializeEntity({
    _id: 'c_1',
    gameName: 'Free Fire',
    creatorId: 'u_1',
    creatorIp: '197.210.1.5',
    creatorDeviceKey: 'dev_abc',
    opponentIp: '197.210.1.6',
    opponentDeviceKey: 'dev_xyz',
    completionIdempotencyKey: 'key_1'
  });
  assert.equal(safeChallenge.id, 'c_1');
  assert.equal(safeChallenge.creatorIp, undefined);
  assert.equal(safeChallenge.creatorDeviceKey, undefined);
  assert.equal(safeChallenge.opponentIp, undefined);
  assert.equal(safeChallenge.opponentDeviceKey, undefined);
  assert.equal(safeChallenge.completionIdempotencyKey, undefined);
});

test('JWT access and challenge tokens carry jti/tv and enforce strict purpose separation', () => {
  const accessToken = signAuthToken('u_100', 3);
  const decoded = verifyAuthTokenFull(accessToken);
  assert.equal(decoded.sub, 'u_100');
  assert.equal(decoded.tv, 3);
  assert.equal(typeof decoded.jti, 'string');

  const challenge = signChallengeToken({ sub: 'u_100', purpose: '2fa_login' }, '5m');
  assert.throws(() => verifyAuthTokenFull(challenge), /Invalid token purpose/);
  const verifiedChallenge = verifyChallengeToken(challenge, '2fa_login');
  assert.equal(verifiedChallenge.sub, 'u_100');
  assert.throws(() => verifyChallengeToken(challenge, 'email_verified_proof'), /Invalid challenge token purpose/);
});

test('rejectSuspiciousPayload rejects client-tampered coin and verification fields', async () => {
  let statusCode = 0;
  let jsonBody = null;
  const fakeRes = {
    status(code) {
      statusCode = code;
      return this;
    },
    json(payload) {
      jsonBody = payload;
      return this;
    }
  };
  const rejected = await rejectSuspiciousPayload(
    { userId: 'u_1', body: { addCoins: 1000 }, headers: {}, ip: '127.0.0.1' },
    fakeRes,
    { routeName: 'test' }
  );
  assert.equal(rejected, true);
  assert.equal(statusCode, 400);
  assert.match(jsonBody.error, /server-managed/);
});

test('requireEmailVerified allows email-verified or phone-verified users and blocks unverified accounts', async () => {
  let nextEmail = false;
  await requireEmailVerified(
    { user: { emailVerified: true, phoneVerified: false }, userId: 'u_e', headers: {}, ip: '127.0.0.1' },
    {},
    () => { nextEmail = true; }
  );
  assert.equal(nextEmail, true);

  let nextPhone = false;
  await requireEmailVerified(
    { user: { emailVerified: false, phoneVerified: true }, userId: 'u_p', headers: {}, ip: '127.0.0.1' },
    {},
    () => { nextPhone = true; }
  );
  assert.equal(nextPhone, true);

  let statusCode = 0;
  let jsonBody = null;
  let nextUnverified = false;
  await requireEmailVerified(
    {
      user: { emailVerified: false, phoneVerified: false },
      userId: 'u_0',
      originalUrl: '/api/feed/posts',
      headers: {},
      ip: '127.0.0.1'
    },
    {
      status(code) { statusCode = code; return this; },
      json(payload) { jsonBody = payload; return this; }
    },
    () => { nextUnverified = true; }
  );
  assert.equal(nextUnverified, false);
  assert.equal(statusCode, 403);
  assert.equal(jsonBody.code, 'EMAIL_VERIFICATION_REQUIRED');
});

test('classifyDuplicateKeyError distinguishes stale/null unique index errors from real user conflicts', () => {
  const authRouter = require('../src/routes/auth');
  const classify = authRouter.classifyDuplicateKeyError;

  const staleFirebase = classify({
    code: 11000,
    keyPattern: { firebaseUid: 1 },
    keyValue: { firebaseUid: null },
    message: 'E11000 duplicate key error collection: weapp.users index: firebaseUid_1 dup key: { firebaseUid: null }'
  });
  assert.equal(staleFirebase.kind, 'stale_or_internal');
  assert.equal(staleFirebase.field, 'firebaseUid');

  const staleLegacyUid = classify({
    code: 11000,
    message: 'E11000 duplicate key error collection: weapp.users index: uid_1 dup key: { uid: null }'
  });
  assert.equal(staleLegacyUid.kind, 'stale_or_internal');
  assert.equal(staleLegacyUid.field, 'uid');

  const staleNullEmail = classify({
    code: 11000,
    keyPattern: { email: 1 },
    keyValue: { email: null },
    message: 'E11000 duplicate key error collection: weapp.users index: email_1 dup key: { email: null }'
  });
  assert.equal(staleNullEmail.kind, 'stale_or_internal');

  const realUsername = classify(
    {
      code: 11000,
      keyPattern: { username: 1 },
      keyValue: { username: 'amina_b' }
    },
    { username: 'amina_b' }
  );
  assert.equal(realUsername.kind, 'conflict');
  assert.equal(realUsername.field, 'username');
  assert.match(realUsername.message, /@amina_b/);

  const realEmail = classify({
    code: 11000,
    keyPattern: { email: 1 },
    keyValue: { email: 'amina@example.com' }
  });
  assert.equal(realEmail.kind, 'conflict');
  assert.equal(realEmail.field, 'email');
  assert.match(realEmail.message, /email already exists/i);
});
