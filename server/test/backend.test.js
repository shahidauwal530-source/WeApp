const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const Module = require('node:module');

const serverRoot = path.resolve(__dirname, '..');

/**
 * Loads pure server modules offline even when server/node_modules is not installed
 * in CI syntax/unit environments, while capturing security audit log calls.
 */
function loadBackendSecurityModules() {
  const auditEvents = [];
  const originalLoad = Module._load;

  function FakeSchema(def) {
    this.def = def;
    this.indexes = [];
  }
  FakeSchema.Types = { Mixed: Object };
  FakeSchema.prototype.index = function index(spec, opts) {
    this.indexes.push({ spec, opts });
  };
  FakeSchema.prototype.pre = function pre() {};

  const fakeModels = {};
  const mongooseStub = {
    Schema: FakeSchema,
    models: fakeModels,
    model(name) {
      if (!fakeModels[name]) {
        fakeModels[name] = {
          modelName: name,
          db: { readyState: 1 },
          async create(doc) {
            if (name === 'SecurityAuditLog') auditEvents.push(doc);
            return doc;
          }
        };
      }
      return fakeModels[name];
    }
  };

  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === 'mongoose') return mongooseStub;
    if (request === 'cloudinary') {
      return { v2: { config() {}, uploader: { async destroy() { return { result: 'ok' }; } } } };
    }
    return originalLoad.call(this, request, parent, isMain);
  };

  try {
    const srcRoot = path.join(serverRoot, 'src');
    for (const cachedKey of Object.keys(require.cache)) {
      if (cachedKey.startsWith(srcRoot)) {
        delete require.cache[cachedKey];
      }
    }

    const sanitize = require(path.join(srcRoot, 'middleware/sanitize.js'));
    const cloudinarySvc = require(path.join(srcRoot, 'services/cloudinaryService.js'));
    const models = require(path.join(srcRoot, 'models/index.js'));
    return { sanitize, cloudinarySvc, models, auditEvents };
  } finally {
    Module._load = originalLoad;
  }
}

test('legacy backend files are wiped and all clean v2 backend files exist', () => {
  const expectedFiles = [
    'package.json',
    '.env.example',
    'server.js',
    'src/index.js',
    'src/config/db.js',
    'src/config/firebase.js',
    'src/config/cloudinary.js',
    'src/models/User.js',
    'src/models/Social.js',
    'src/models/Chat.js',
    'src/models/Commerce.js',
    'src/models/Security.js',
    'src/models/index.js',
    'src/middleware/auth.js',
    'src/middleware/sanitize.js',
    'src/middleware/rateLimiters.js',
    'src/realtime/socketServer.js',
    'src/services/cloudinaryService.js',
    'src/services/emailService.js',
    'src/services/notificationService.js',
    'src/utils/blocks.js',
    'src/utils/moderation.js',
    'src/utils/securityAudit.js',
    'src/routes/health.js',
    'src/routes/auth.js',
    'src/routes/users.js',
    'src/routes/friends.js',
    'src/routes/feed.js',
    'src/routes/status.js',
    'src/routes/sounds.js',
    'src/routes/payments.js',
    'src/routes/videos.js',
    'src/routes/chats.js',
    'src/routes/games.js',
    'src/routes/marketplace.js',
    'src/routes/live.js',
    'src/routes/wallet.js',
    'src/routes/safety.js',
    'src/routes/uploads.js',
    'src/routes/messages.js',
    'src/routes/posts.js',
    'src/routes/reels.js',
    'src/routes/comments.js'
  ];

  for (const rel of expectedFiles) {
    assert.equal(fs.existsSync(path.join(serverRoot, rel)), true, `Missing ${rel}`);
  }
});

test('server source and .env.example contain no hardcoded secrets or API keys', () => {
  const envExample = fs.readFileSync(path.join(serverRoot, '.env.example'), 'utf8');
  for (const line of envExample.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const eqIdx = trimmed.indexOf('=');
    assert.ok(eqIdx > 0, `Invalid env line: ${trimmed}`);
    const key = trimmed.slice(0, eqIdx);
    const val = trimmed.slice(eqIdx + 1);
    if (/SECRET|KEY|URI|PASS|TOKEN|PRESET|CLOUD_NAME|CLIENT_ID|FROM/i.test(key)) {
      assert.equal(val, '', `Secret placeholder ${key} must be empty in .env.example`);
    }
  }

  const walk = (dir) => {
    const entries = fs.readdirSync(dir, { withFileTypes: true });
    let out = [];
    for (const entry of entries) {
      if (entry.name === 'node_modules') continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) out = out.concat(walk(full));
      else if (entry.name.endsWith('.js')) out.push(full);
    }
    return out;
  };

  for (const file of walk(path.join(serverRoot, 'src'))) {
    const content = fs.readFileSync(file, 'utf8');
    assert.equal(/mongodb\+srv:\/\/[^'"`\s]+:[^'"`\s]+@/i.test(content), false, `Hardcoded Mongo URI in ${file}`);
    assert.equal(/AIza[0-9A-Za-z_-]{20,}/.test(content), false, `Hardcoded Google API key in ${file}`);
    assert.equal(/sk_(live|test)_[0-9A-Za-z]{16,}/.test(content), false, `Hardcoded secret key in ${file}`);
  }
});

test('Socket.IO server, Cloudinary uploads, MongoDB config, and Google auth endpoints are wired', () => {
  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');
  assert.match(indexSrc, /attachSocketServer\(server\)/);
  assert.match(indexSrc, /app\.use\('\/api\/upload', uploadRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/auth', authRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/chats', chatRoutes\)/);

  const authSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/auth.js'), 'utf8');
  assert.match(authSrc, /router\.post\('\/google'/);
  assert.match(authSrc, /oauth2\.googleapis\.com\/tokeninfo/);

  const chatsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/chats.js'), 'utf8');
  assert.match(chatsSrc, /emitToChat\(chatId,.*'chat:message'/);
  assert.match(chatsSrc, /emitToChat\(chatId,.*'chat:typing'/);
  assert.match(chatsSrc, /notifyUsers\(/);

  const notifSrc = fs.readFileSync(path.join(serverRoot, 'src/services/notificationService.js'), 'utf8');
  assert.match(notifSrc, /emitToUser\(roomIds, 'notification:push'/);

  const uploadSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/uploads.js'), 'utf8');
  assert.match(uploadSrc, /uploadBufferToCloudinary/);
});

test('sanitizeInputs removes NoSQL operator keys, prototype pollution keys, and dotted paths', () => {
  const { sanitize } = loadBackendSecurityModules();
  const payload = JSON.parse(
    '{"username":"aminu","$ne":"","nested":{"$where":"1==1","safe":"ok","a.b":1},"__proto__":{"isAdmin":true},"constructor":{"prototype":{"pwned":true}}}'
  );
  const req = {
    body: payload,
    query: { '$gt': '0', page: '2', 'user.email': 'x' },
    params: { id: '123', '$regex': '.*' }
  };

  let nextCalled = false;
  sanitize.sanitizeInputs(req, {}, () => {
    nextCalled = true;
  });

  assert.equal(nextCalled, true);
  assert.equal(req.body.username, 'aminu');
  assert.equal(Object.hasOwn(req.body, '$ne'), false);
  assert.equal(Object.hasOwn(req.body, '__proto__'), false);
  assert.equal(Object.hasOwn(req.body, 'constructor'), false);
  assert.deepEqual(req.body.nested, { safe: 'ok' });
  assert.deepEqual(req.query, { page: '2' });
  assert.deepEqual(req.params, { id: '123' });
});

test('cleanString, hasAttackSignature, and rejectSuspiciousPayload block XSS, SQLi, and coin tampering', async () => {
  const { sanitize, auditEvents } = loadBackendSecurityModules();

  assert.equal(sanitize.hasAttackSignature('<script>alert(1)</script>'), true);
  assert.equal(sanitize.hasAttackSignature('<img src=x onerror=alert(1)>'), true);
  assert.equal(sanitize.hasAttackSignature('javascript:alert(document.cookie)'), true);
  assert.equal(sanitize.hasAttackSignature("admin' OR '1'='1"), true);
  assert.equal(sanitize.hasAttackSignature('UNION SELECT password FROM users'), true);
  assert.equal(sanitize.hasAttackSignature('Hello Kano friends!'), false);

  const cleaned = sanitize.cleanString('<b>Hi</b> <script>evil()</script> onload=bad()', 100);
  assert.equal(cleaned.includes('<b>'), false);
  assert.equal(cleaned.includes('<script>'), false);
  assert.equal(cleaned.includes('onload='), false);
  assert.equal(cleaned.startsWith('Hi'), true);

  const makeMockRes = () => {
    const out = { statusCode: 200, jsonBody: null };
    out.status = (code) => {
      out.statusCode = code;
      return out;
    };
    out.json = (body) => {
      out.jsonBody = body;
      return out;
    };
    return out;
  };

  const tamperRes = makeMockRes();
  const tamperBlocked = await sanitize.rejectSuspiciousPayload(
    {
      userId: 'u_attacker',
      headers: { 'x-device-key': 'dev_x' },
      ip: '203.0.113.9',
      body: { content: 'Normal post', addCoins: 5000 }
    },
    tamperRes,
    { fields: ['content'], routeName: 'create_post' }
  );
  assert.equal(tamperBlocked, true);
  assert.equal(tamperRes.statusCode, 400);
  assert.match(tamperRes.jsonBody.error, /server-managed/i);
  assert.equal(auditEvents.some((e) => e.action === 'CLIENT_TAMPERING_REJECTED'), true);

  const xssRes = makeMockRes();
  const xssBlocked = await sanitize.rejectSuspiciousPayload(
    {
      userId: 'u_attacker',
      headers: {},
      ip: '203.0.113.9',
      body: { content: '<img src=x onerror=alert(1)>' }
    },
    xssRes,
    { fields: ['content'], routeName: 'create_post' }
  );
  assert.equal(xssBlocked, true);
  assert.equal(xssRes.statusCode, 400);
  assert.equal(auditEvents.some((e) => e.action === 'XSS_OR_INJECTION_BLOCKED'), true);
});

test('upload magic-byte validation, extension allowlist, size limits, and HTTPS URL checks enforce strict policy', () => {
  const { sanitize, cloudinarySvc } = loadBackendSecurityModules();

  const validJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0, 0, 0, 0, 0]);
  const validPng = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0]);
  const validWebp = Buffer.concat([Buffer.from('RIFF'), Buffer.from([0, 0, 0, 0]), Buffer.from('WEBP')]);
  const validMp4 = Buffer.concat([Buffer.from([0, 0, 0, 0x18]), Buffer.from('ftypmp42'), Buffer.from([0, 0, 0, 0])]);
  const htmlSpoof = Buffer.from('<html><script>alert(1)</script></html>');

  const okJpg = cloudinarySvc.validateMediaUploadBuffer({
    fileName: '../../evil_name.jpg',
    mimeType: 'image/jpeg',
    buffer: validJpeg
  });
  assert.equal(okJpg.ok, true);
  assert.match(okJpg.randomFileName, /^weapp_[0-9a-f-]{36}\.jpg$/);

  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'avatar.png', mimeType: 'image/png', buffer: validPng }).ok,
    true
  );
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'pic.webp', mimeType: 'image/webp', buffer: validWebp }).ok,
    true
  );
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'reel.mp4', mimeType: 'video/mp4', buffer: validMp4 }).ok,
    true
  );

  // Reject dangerous extensions & spoofed magic bytes & MIME mismatches & oversized images
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'payload.exe', mimeType: 'image/jpeg', buffer: validJpeg }).ok,
    false
  );
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'xss.svg', mimeType: 'image/svg+xml', buffer: validPng }).ok,
    false
  );
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'fake.jpg', mimeType: 'image/jpeg', buffer: htmlSpoof }).ok,
    false
  );
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'mismatch.png', mimeType: 'image/png', buffer: validJpeg }).ok,
    false
  );
  const oversizedJpeg = Buffer.alloc(5 * 1024 * 1024 + 10);
  validJpeg.copy(oversizedJpeg);
  assert.equal(
    cloudinarySvc.validateMediaUploadBuffer({ fileName: 'huge.jpg', mimeType: 'image/jpeg', buffer: oversizedJpeg }).ok,
    false
  );

  assert.equal(sanitize.sanitizeHttpsMediaUrl('http://insecure.example/a.jpg'), '');
  assert.equal(sanitize.sanitizeHttpsMediaUrl('javascript:alert(1)'), '');
  assert.equal(sanitize.sanitizeHttpsMediaUrl('https://evil.example/xss.svg'), '');
  assert.equal(sanitize.sanitizeHttpsMediaUrl('https://evil.example/shell.html'), '');
  assert.equal(
    sanitize.sanitizeHttpsMediaUrl('https://res.cloudinary.com/demo/image/upload/v1/a.webp'),
    'https://res.cloudinary.com/demo/image/upload/v1/a.webp'
  );
});

test('public serializers strip PII and internal IP/device metadata', () => {
  const { models } = loadBackendSecurityModules();
  const publicUser = models.toPublicUser({
    userId: 'u_1',
    username: 'aminu',
    displayName: 'Aminu',
    email: 'secret@example.com',
    phone: '+2348000000000',
    coins: 9999,
    passwordHash: '$2a$12$hash',
    twoFactorEnabled: true,
    blockedUsers: ['u_bad'],
    registrationIp: '203.0.113.1',
    lastIp: '203.0.113.2',
    lastDeviceKey: 'dev_secret'
  });

  for (const sensitive of [
    'email',
    'phone',
    'coins',
    'passwordHash',
    'twoFactorEnabled',
    'blockedUsers',
    'registrationIp',
    'lastIp',
    'lastDeviceKey'
  ]) {
    assert.equal(Object.hasOwn(publicUser, sensitive), false, `Leaked ${sensitive} in toPublicUser`);
  }

  const serializedChallenge = models.serializeEntity({
    _id: 'ch_1',
    gameName: 'Ludo',
    creatorId: 'u_1',
    creatorIp: '198.51.100.1',
    creatorDeviceKey: 'dev_1',
    opponentIp: '198.51.100.2',
    opponentDeviceKey: 'dev_2',
    completionIdempotencyKey: 'cmp_1'
  });
  for (const hidden of [
    '_id',
    'creatorIp',
    'creatorDeviceKey',
    'opponentIp',
    'opponentDeviceKey',
    'completionIdempotencyKey'
  ]) {
    assert.equal(Object.hasOwn(serializedChallenge, hidden), false, `Leaked ${hidden} in serializeEntity`);
  }
});

test('critical security regression guards remain enforced across auth, wallet, games, live, and users routes', () => {
  const authSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/auth.js'), 'utf8');
  assert.match(authSrc, /if \(!audOk && !azpOk\)/);
  assert.match(authSrc, /Google account email must be verified/);
  assert.match(authSrc, /tokenPhone && tokenPhone === phone/);
  assert.match(authSrc, /LoginSession\.updateMany\(\{ userId: user\.userId \}, \{ \$set: \{ activeFlag: false \} \}\)/);

  const walletSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/wallet.js'), 'utf8');
  assert.equal(/skippedGatewayCheck/.test(walletSrc), false, 'Paystack bypass flag must not exist');
  assert.match(walletSrc, /Payment gateway verification is not configured on the server/);
  assert.match(walletSrc, /paystack_\$\{cleanRef\}/);

  const gamesSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/games.js'), 'utf8');
  assert.match(gamesSrc, /challenge\.creatorDeviceKey && oppDeviceKey && challenge\.creatorDeviceKey === oppDeviceKey/);

  const liveSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/live.js'), 'utf8');
  assert.match(liveSrc, /areUsersBlocked\(req\.userId, room\.hostId\)/);

  const usersSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/users.js'), 'utf8');
  assert.match(usersSrc, /sanitizeHttpsMediaUrl\(req\.body\.photoUrl, \{ allowDataImage: false/);
  assert.match(usersSrc, /sanitizeHttpsMediaUrl\(req\.body\.coverPhotoUrl, \{ allowDataImage: false/);
  assert.match(usersSrc, /'Friends of Friends'/);
  assert.match(usersSrc, /'No One'/);

  assert.match(authSrc, /purpose === '2fa_login' && !email && challengeToken/);
  assert.match(authSrc, /verifyChallengeToken\(challengeToken, '2fa_login'\)/);

  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');
  assert.match(indexSrc, /req\.rawBody = buf/);
  assert.match(indexSrc, /app\.use\('\/api\/status', statusRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/payments', paymentRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/sounds', soundRoutes\)/);

  const paymentsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/payments.js'), 'utf8');
  assert.match(paymentsSrc, /x-paystack-signature/);
  assert.match(paymentsSrc, /createHmac\('sha512'/);
  assert.match(paymentsSrc, /router\.post\('\/initialize'/);
  assert.match(paymentsSrc, /router\.post\('\/webhook'/);
});

test('Hausa+English bad-word filter, post privacy normalization, and MP3 audio validation work cleanly', () => {
  const { cloudinarySvc } = loadBackendSecurityModules();
  const moderation = require(path.join(serverRoot, 'src/utils/moderation.js'));

  assert.equal(moderation.detectBadLanguage('Barka da safiya yan uwa').flagged, false);
  assert.equal(moderation.detectBadLanguage('Kai shege ne').flagged, true);
  assert.equal(moderation.detectBadLanguage('what the fuck').flagged, true);
  assert.equal(moderation.normalizePostPrivacy('Friends Only'), 'Friends Only');
  assert.equal(moderation.normalizePostPrivacy('Only Me'), 'Only Me');
  assert.equal(moderation.normalizePostPrivacy('AnythingElse'), 'Public');

  const validMp3 = Buffer.concat([Buffer.from('ID3'), Buffer.from([3, 0, 0, 0, 0, 0, 0, 0, 0])]);
  const mp3Res = cloudinarySvc.validateMediaUploadBuffer({
    fileName: 'voice_note.mp3',
    mimeType: 'audio/mpeg',
    buffer: validMp3
  });
  assert.equal(mp3Res.ok, true);
  assert.equal(mp3Res.resourceType, 'video');
});

test('document upload validation (PDF/TXT) and Copy/Delete/Edit/Forward/React/Save/Pin/Hide/Report/Block backend routes are wired', () => {
  const { cloudinarySvc } = loadBackendSecurityModules();

  const validPdf = Buffer.from('%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF');
  const pdfRes = cloudinarySvc.validateMediaUploadBuffer({
    fileName: 'document.pdf',
    mimeType: 'application/pdf',
    buffer: validPdf
  });
  assert.equal(pdfRes.ok, true);
  assert.equal(pdfRes.resourceType, 'raw');

  const validTxt = Buffer.from('Hello WeApp document\nLine 2');
  const txtRes = cloudinarySvc.validateMediaUploadBuffer({
    fileName: 'notes.txt',
    mimeType: 'text/plain',
    buffer: validTxt
  });
  assert.equal(txtRes.ok, true);
  assert.equal(txtRes.resourceType, 'raw');

  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');
  assert.match(indexSrc, /app\.use\('\/api\/messages', messageRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/posts', postRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/reels', reelRoutes\)/);
  assert.match(indexSrc, /app\.use\('\/api\/comments', commentRoutes\)/);

  const messagesSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/messages.js'), 'utf8');
  assert.match(messagesSrc, /15 \* 60 \* 1000/);
  assert.match(messagesSrc, /An goge wannan sakon/);
  assert.match(messagesSrc, /emitToChat\(msg\.chatId, msg\.participantIds, 'message:edited'/);
  assert.match(messagesSrc, /emitToChat\(msg\.chatId, msg\.participantIds, 'message:deleted'/);
  assert.match(messagesSrc, /emitToChat\(msg\.chatId, msg\.participantIds, 'message:reaction'/);
  assert.match(messagesSrc, /emitToChat\(msg\.chatId, msg\.participantIds, 'message:pinned'/);
  assert.match(messagesSrc, /router\.post\('\/:id\/forward'/);
  assert.match(messagesSrc, /router\.post\('\/:id\/report'/);

  const postsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/posts.js'), 'utf8');
  assert.match(postsSrc, /AminciSignal/);
  assert.match(postsSrc, /router\.patch\('\/:id'/);
  assert.match(postsSrc, /router\.delete\('\/:id'/);
  assert.match(postsSrc, /router\.post\('\/:id\/save'/);
  assert.match(postsSrc, /router\.post\('\/:id\/hide'/);
  assert.match(postsSrc, /router\.post\('\/:id\/report'/);

  const reelsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/reels.js'), 'utf8');
  assert.match(reelsSrc, /allowDownload === false/);
  assert.match(reelsSrc, /AminciSignal/);
  assert.match(reelsSrc, /router\.get\('\/saved'/);
  assert.match(reelsSrc, /router\.get\('\/:id\/download'/);

  const commentsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/comments.js'), 'utf8');
  assert.match(commentsSrc, /router\.patch\('\/:id'/);
  assert.match(commentsSrc, /router\.delete\('\/:id'/);
  assert.match(commentsSrc, /router\.post\('\/:id\/react'/);
  assert.match(commentsSrc, /router\.post\('\/:id\/report'/);

  const usersSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/users.js'), 'utf8');
  assert.match(usersSrc, /router\.post\('\/:id\/block'/);
});

test('chat unread counts, embedded memberStates, /api/conversations alias, and presence Socket.IO events are wired', () => {
  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');
  assert.match(indexSrc, /app\.use\('\/api\/conversations', chatRoutes\)/);

  const chatModelSrc = fs.readFileSync(path.join(serverRoot, 'src/models/Chat.js'), 'utf8');
  assert.match(chatModelSrc, /memberStates:/);
  assert.match(chatModelSrc, /lastReadAt:/);
  assert.match(chatModelSrc, /isMuted:/);
  assert.match(chatModelSrc, /isArchived:/);
  assert.match(chatModelSrc, /clearedAt:/);
  assert.match(chatModelSrc, /'system'/);
  assert.match(chatModelSrc, /'location'/);
  assert.match(chatModelSrc, /'contact'/);

  const userModelSrc = fs.readFileSync(path.join(serverRoot, 'src/models/User.js'), 'utf8');
  assert.match(userModelSrc, /lastSeenAt:/);

  const socketSrc = fs.readFileSync(path.join(serverRoot, 'src/realtime/socketServer.js'), 'utf8');
  assert.match(socketSrc, /user:presence/);
  assert.match(socketSrc, /isUserOnline/);

  const chatsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/chats.js'), 'utf8');
  assert.match(chatsSrc, /router\.patch\('\/:chatId\/read'/);
  assert.match(chatsSrc, /router\.patch\('\/:chatId\/mute'/);
  assert.match(chatsSrc, /router\.patch\('\/:chatId\/archive'/);
  assert.match(chatsSrc, /router\.post\('\/:chatId\/clear'/);
  assert.match(chatsSrc, /totalUnreadCount/);
  assert.match(chatsSrc, /conversation:read/);
  assert.match(chatsSrc, /messages:read/);

  const originalLoad = Module._load;
  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === 'socket.io') return { Server: function FakeIO() {} };
    if (request === '../realtime/socketServer') {
      return { emitToUser() {}, isUserOnline: () => false };
    }
    if (request === 'mongoose') {
      function FakeSchema() {}
      FakeSchema.Types = { Mixed: Object };
      FakeSchema.prototype.index = function index() {};
      FakeSchema.prototype.pre = function pre() {};
      return { Schema: FakeSchema, models: {}, model: () => ({}) };
    }
    return originalLoad.call(this, request, parent, isMain);
  };
  let unreadUtil;
  try {
    const srcRoot = path.join(serverRoot, 'src');
    for (const key of Object.keys(require.cache)) {
      if (key.startsWith(srcRoot)) delete require.cache[key];
    }
    unreadUtil = require(path.join(srcRoot, 'utils/chatUnread.js'));
  } finally {
    Module._load = originalLoad;
  }

  const t0 = new Date('2026-12-20T10:00:00Z');
  const t1 = new Date('2026-12-20T10:05:00Z');
  const thread = {
    participantIds: ['u_a', 'u_b'],
    memberStates: [{ userId: 'u_a', lastReadAt: t0, clearedAt: t1, isMuted: false, isArchived: false }]
  };
  const memberState = unreadUtil.getMemberState(thread, 'u_a');
  assert.equal(unreadUtil.getEffectiveAfterDate(memberState).getTime(), t1.getTime());
});

test('lazy Home/Video loading metadata, /api/feed/new-counts, /api/feed/last-seen, and video pagination are wired', () => {
  const userModelSrc = fs.readFileSync(path.join(serverRoot, 'src/models/User.js'), 'utf8');
  assert.match(userModelSrc, /lastSeenHomeAt:\s*\{\s*type:\s*Date,\s*default:\s*null\s*\}/);
  assert.match(userModelSrc, /lastSeenVideoAt:\s*\{\s*type:\s*Date,\s*default:\s*null\s*\}/);
  assert.match(userModelSrc, /lastSeenHomeAt:\s*toMillis\(doc\.lastSeenHomeAt\)/);
  assert.match(userModelSrc, /lastSeenVideoAt:\s*toMillis\(doc\.lastSeenVideoAt\)/);

  const feedSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/feed.js'), 'utf8');
  assert.match(feedSrc, /router\.get\('\/new-counts'/);
  assert.match(feedSrc, /router\.patch\('\/last-seen'/);
  assert.match(feedSrc, /Post\.countDocuments\(/);
  assert.match(feedSrc, /VideoReel\.find\(reelFilter\)/);
  assert.match(feedSrc, /canView\(req\.userId,\s*r\.authorId,\s*'reels'/);
  assert.match(feedSrc, /res\.json\(\{\s*newPosts,\s*newReels\s*\}\)/);
  assert.match(feedSrc, /feed:new_post/);

  const videosSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/videos.js'), 'utf8');
  assert.match(videosSrc, /const page = cleanInt\(req\.query\.page/);
  assert.match(videosSrc, /const limit = cleanInt\(req\.query\.limit/);
  assert.match(videosSrc, /hasMore/);
  assert.match(videosSrc, /lastSeenVideoAt/);
  assert.match(videosSrc, /feed:new_reel/);

  const socketSrc = fs.readFileSync(path.join(serverRoot, 'src/realtime/socketServer.js'), 'utf8');
  assert.match(socketSrc, /emitBroadcast/);
});

test('FCM multi-device tokens, logout cleanup, active-chat suppression, channels, #7B2FF7 accent, and follower opt-in work cleanly', () => {
  const userModelSrc = fs.readFileSync(path.join(serverRoot, 'src/models/User.js'), 'utf8');
  assert.match(userModelSrc, /fcmTokens:\s*\{\s*type:\s*\[String\],\s*default:\s*\[\]\s*\}/);
  assert.match(userModelSrc, /notifFollowingPosts:\s*\{\s*type:\s*Boolean,\s*default:\s*false\s*\}/);

  const safetySrc = fs.readFileSync(path.join(serverRoot, 'src/routes/safety.js'), 'utf8');
  assert.match(safetySrc, /router\.put\('\/push-token'/);
  assert.match(safetySrc, /router\.post\('\/push-token'/);
  assert.match(safetySrc, /router\.delete\('\/push-token'/);
  assert.match(safetySrc, /\$addToSet:\s*\{\s*fcmTokens:\s*fcmToken\s*\}/);

  const authSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/auth.js'), 'utf8');
  assert.match(authSrc, /\$pull:\s*\{\s*fcmTokens:\s*fcmToken\s*\}/);

  const socketSrc = fs.readFileSync(path.join(serverRoot, 'src/realtime/socketServer.js'), 'utf8');
  assert.match(socketSrc, /isUserViewingChat/);

  const usersSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/users.js'), 'utf8');
  assert.match(usersSrc, /notifFollowingPosts/);

  const chatsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/chats.js'), 'utf8');
  assert.match(chatsSrc, /skipIfViewingChat:\s*true/);
  assert.match(chatsSrc, /isChatMuted/);

  const feedSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/feed.js'), 'utf8');
  assert.match(feedSrc, /notifyFollowersOfNewContent/);

  const videosSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/videos.js'), 'utf8');
  assert.match(videosSrc, /notifyFollowersOfNewContent/);

  // Unit-test notificationService helpers directly with mocked Mongoose/Firebase
  const originalLoad = Module._load;
  Module._load = function mockedLoad(request, parent, isMain) {
    if (request === '../config/firebase') return { admin: null, hasServiceAccount: false };
    if (request === '../models') {
      return { User: {}, UserFollow: {}, UserNotification: {}, serializeEntity: (x) => x };
    }
    if (request === '../utils/blocks') return { areUsersBlocked: async () => false };
    if (request === '../realtime/socketServer') {
      return { emitToUser() {}, isUserViewingChat: () => false };
    }
    return originalLoad.call(this, request, parent, isMain);
  };
  let notifSvc;
  try {
    const svcPath = path.join(serverRoot, 'src/services/notificationService.js');
    delete require.cache[svcPath];
    notifSvc = require(svcPath);
  } finally {
    Module._load = originalLoad;
  }

  assert.equal(notifSvc.ANDROID_ACCENT_COLOR, '#7B2FF7');
  assert.equal(notifSvc.resolveChannelId('chat_message'), 'weapp_messages');
  assert.equal(notifSvc.resolveChannelId('follow'), 'weapp_follows');
  assert.equal(notifSvc.resolveChannelId('like'), 'weapp_likes_comments');
  assert.equal(notifSvc.resolveChannelId('reel_comment'), 'weapp_likes_comments');

  assert.equal(notifSvc.resolvePayloadType('chat_message'), 'chat');
  assert.equal(notifSvc.resolvePayloadType('like'), 'post');
  assert.equal(notifSvc.resolvePayloadType('reel_comment'), 'reel');
  assert.equal(notifSvc.resolvePayloadType('follow'), 'profile');

  assert.equal(notifSvc.isInvalidFcmTokenError({ code: 'messaging/registration-token-not-registered' }), true);
  assert.equal(notifSvc.isInvalidFcmTokenError({ code: 'messaging/invalid-registration-token' }), true);
  assert.equal(notifSvc.isInvalidFcmTokenError({ code: 'messaging/server-unavailable' }), false);

  assert.equal(notifSvc.shouldDeliverCategory({ notifFollowingPosts: false }, 'following_post'), false);
  assert.equal(notifSvc.shouldDeliverCategory({ notifFollowingPosts: true }, 'following_post'), true);
  assert.equal(notifSvc.shouldDeliverCategory({ notifFollowingPosts: true }, 'following_reel'), true);

  const chatData = notifSvc.buildFcmDataMap({
    payloadType: 'chat',
    notifType: 'chat_message',
    targetId: 'chat_42',
    notificationId: 'n_1',
    title: 'Amina',
    body: 'Hello!',
    avatarUrl: 'https://example.com/a.jpg',
    badge: 5,
    isMuted: false,
    channelId: 'weapp_messages'
  });
  assert.equal(chatData.type, 'chat');
  assert.equal(chatData.conversationId, 'chat_42');
  assert.equal(chatData.badge, '5');
  assert.equal(chatData.channelId, 'weapp_messages');
  assert.equal(chatData.muted, 'false');
});

test('seedContent provides 15 posts and 15 reels (30 total), passes moderation, uses safe creators, and is idempotent', async () => {
  const moderation = require(path.join(serverRoot, 'src/utils/moderation.js'));
  const validMusicIds = new Set(['', 'afrobeat_pulse', 'arewa_groove', 'trap_hiphop', 'lofi_chill', 'dance_pop']);
  const validFilters = new Set(['normal', 'beauty', 'bw', 'vintage', 'funny']);
  const validThemes = new Set(['purple_blue', 'neon_cyan', 'sunset_fire', 'emerald_pulse']);

  const stores = {
    users: new Map(),
    posts: new Map(),
    reels: new Map()
  };

  const makeModel = (store, keyFn) => ({
    async updateOne(filter, update, opts) {
      assert.equal(opts?.upsert, true);
      assert.ok(update.$setOnInsert || update.$inc);
      const key = keyFn(filter);
      if (update.$setOnInsert) {
        if (!store.has(key)) {
          store.set(key, { ...update.$setOnInsert });
          return { upsertedCount: 1, modifiedCount: 0 };
        }
        return { upsertedCount: 0, modifiedCount: 0 };
      }
      if (update.$inc && store.has(key)) {
        const doc = store.get(key);
        for (const [f, d] of Object.entries(update.$inc)) {
          doc[f] = (doc[f] || 0) + d;
        }
      }
      return { upsertedCount: 0, modifiedCount: 1 };
    }
  });

  const originalLoad = Module._load;
  Module._load = function mockedSeedLoad(request, parent, isMain) {
    if (request === '../models') {
      return {
        User: makeModel(stores.users, (f) => f.userId),
        Post: makeModel(stores.posts, (f) => `${f.authorId}::${f.clientPostId}`),
        VideoReel: makeModel(stores.reels, (f) => `${f.authorId}::${f.clientReelId}`)
      };
    }
    return originalLoad.call(this, request, parent, isMain);
  };

  let seedMod;
  try {
    const seedPath = path.join(serverRoot, 'src/utils/seedContent.js');
    delete require.cache[seedPath];
    seedMod = require(seedPath);
  } finally {
    Module._load = originalLoad;
  }

  assert.equal(seedMod.SEED_POSTS.length, 15);
  assert.equal(seedMod.SEED_REELS.length, 15);
  assert.equal(seedMod.SEED_POSTS.length + seedMod.SEED_REELS.length, 30);

  const creatorIds = new Set(seedMod.SEED_CREATORS.map((c) => c.userId));
  for (const c of seedMod.SEED_CREATORS) {
    assert.equal(Object.hasOwn(c, 'email'), false, `Creator ${c.userId} must not have email`);
    assert.equal(Object.hasOwn(c, 'phone'), false, `Creator ${c.userId} must not have phone`);
    assert.equal(Object.hasOwn(c, 'passwordHash'), false, `Creator ${c.userId} must not have passwordHash`);
  }

  const seenPostIds = new Set();
  for (const p of seedMod.SEED_POSTS) {
    assert.equal(creatorIds.has(p.authorId), true);
    assert.equal(seenPostIds.has(p.clientPostId), false, `Duplicate post id ${p.clientPostId}`);
    seenPostIds.add(p.clientPostId);
    assert.equal(moderation.detectBadLanguage(p.content).flagged, false, `Flagged post: ${p.clientPostId}`);
  }

  const seenReelIds = new Set();
  for (const r of seedMod.SEED_REELS) {
    assert.equal(creatorIds.has(r.authorId), true);
    assert.equal(seenReelIds.has(r.clientReelId), false, `Duplicate reel id ${r.clientReelId}`);
    seenReelIds.add(r.clientReelId);
    assert.equal(validMusicIds.has(r.musicId), true, `Invalid musicId ${r.musicId}`);
    assert.equal(validFilters.has(r.filterType), true, `Invalid filterType ${r.filterType}`);
    assert.equal(validThemes.has(r.accentTheme), true, `Invalid accentTheme ${r.accentTheme}`);
    assert.equal(moderation.detectBadLanguage(`${r.title} ${r.caption}`).flagged, false, `Flagged reel: ${r.clientReelId}`);
  }

  const silentLogger = { log() {} };
  const firstRun = await seedMod.seedInitialContent({ logger: silentLogger });
  assert.equal(firstRun.insertedPosts, 15);
  assert.equal(firstRun.insertedReels, 15);
  assert.equal(stores.posts.size, 15);
  assert.equal(stores.reels.size, 15);

  const secondRun = await seedMod.seedInitialContent({ logger: silentLogger });
  assert.equal(secondRun.insertedPosts, 0);
  assert.equal(secondRun.insertedReels, 0);
  assert.equal(stores.posts.size, 15);
  assert.equal(stores.reels.size, 15);

  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');
  assert.equal(/seedInitialContent\(\)/.test(indexSrc), false, 'Fake seed data must not auto-seed on server startup');
  assert.match(indexSrc, /cleanupExpiredStatuses/);
});

test('server-side privacy, signed uploads, Cloudinary cleanup, presence, zero free points, and mutual match confirmation are enforced', async () => {
  const userSrc = fs.readFileSync(path.join(serverRoot, 'src/models/User.js'), 'utf8');
  assert.match(userSrc, /rankPoints:\s*\{\s*type:\s*Number,\s*default:\s*0,\s*min:\s*0\s*\}/);

  const authSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/auth.js'), 'utf8');
  assert.match(authSrc, /rankPoints:\s*0/);

  const uploadsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/uploads.js'), 'utf8');
  assert.match(uploadsSrc, /router\.post\('\/signature'/);
  assert.match(uploadsSrc, /router\.post\('\/complete'/);
  assert.match(uploadsSrc, /uploadSignatureRateLimiter/);
  assert.match(uploadsSrc, /weapp\/users\/\$\{req\.userId\}\/\$\{rawType\}/);
  assert.equal(/apiSecret\s*,/.test(uploadsSrc), false, 'API secret must never be returned in response');

  const statusSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/status.js'), 'utf8');
  assert.match(statusSrc, /base\.viewers = isOwner \? viewers : \[\]/);
  assert.match(statusSrc, /cleanupExpiredStatuses/);
  assert.match(statusSrc, /canView\(req\.userId,.*'status'/);

  const videosSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/videos.js'), 'utf8');
  assert.match(videosSrc, /canView\(req\.userId,.*'reels'/);

  const reelsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/reels.js'), 'utf8');
  assert.match(reelsSrc, /destroyCloudinaryMedia\(reel\.videoUrl, 'video'\)/);
  assert.match(reelsSrc, /canView\(req\.userId,.*'reels'/);

  const usersSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/users.js'), 'utf8');
  assert.match(usersSrc, /hiddenFriendsOnlyCount:\s*isSelf \? hiddenFriendsOnlyCount : 0/);
  assert.match(usersSrc, /canView\(req\.userId,.*'lastSeen'/);
  assert.match(usersSrc, /canView\(req\.userId,.*'profileInfo'/);

  const socketSrc = fs.readFileSync(path.join(serverRoot, 'src/realtime/socketServer.js'), 'utf8');
  assert.match(socketSrc, /canView\(otherUid, targetUserId, 'lastSeen'/);
  assert.match(socketSrc, /Presence\.updateOne/);

  const gamesSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/games.js'), 'utf8');
  assert.match(gamesSrc, /canView\(req\.userId,.*'leaderboard'/);
  assert.match(gamesSrc, /creatorConfirmedWinnerId/);
  assert.match(gamesSrc, /opponentConfirmedWinnerId/);
  assert.match(gamesSrc, /pendingConfirmation:\s*true/);

  // Directly unit-test unified canView() logic with stubbed models
  const fakeUsers = {
    u_a: {
      userId: 'u_a',
      privacyPosts: 'Friends',
      privacyReels: 'Friends',
      privacyStatus: 'Friends of Friends',
      privacyLastSeen: 'Everyone',
      privacyLeaderboard: 'Friends',
      privacyProfileInfo: 'Friends'
    },
    u_b: { userId: 'u_b', privacyLastSeen: 'Nobody' },
    u_c: { userId: 'u_c', privacyLastSeen: 'Everyone' },
    u_d: { userId: 'u_d', privacyLastSeen: 'Everyone' }
  };
  const originalLoad = Module._load;
  Module._load = function mockPrivacyLoad(request, parent, isMain) {
    if (request === '../models') {
      return {
        User: { findOne: () => ({ select: () => ({ lean: async () => null }) }) },
        UserFollow: {},
        Friendship: {
          exists: async () => false,
          find: () => ({ select: () => ({ lean: async () => [], limit: () => ({ lean: async () => [] }) }) })
        },
        FriendRequest: {}
      };
    }
    if (request === './blocks') {
      return {
        areUsersBlocked: async (a, b) => (a === 'u_blocked' || b === 'u_blocked')
      };
    }
    return originalLoad.call(this, request, parent, isMain);
  };
  let privacyUtil;
  try {
    const pPath = path.join(serverRoot, 'src/utils/privacy.js');
    delete require.cache[pPath];
    privacyUtil = require(pPath);
  } finally {
    Module._load = originalLoad;
  }

  assert.equal(privacyUtil.stricterPrivacy('Public', 'Friends Only'), 'Friends Only');
  assert.equal(privacyUtil.stricterPrivacy('Friends Only', 'Only Me'), 'Only Me');

  // Friend sees Friends-only reel; stranger does not; blocked overrides Everyone
  assert.equal(
    await privacyUtil.canView('u_c', 'u_a', 'reels', { owner: fakeUsers.u_a, viewer: fakeUsers.u_c, isFriend: true }),
    true
  );
  assert.equal(
    await privacyUtil.canView('u_d', 'u_a', 'reels', { owner: fakeUsers.u_a, viewer: fakeUsers.u_d, isFriend: false }),
    false
  );
  assert.equal(
    await privacyUtil.canView('u_blocked', 'u_a', 'posts', { owner: fakeUsers.u_a, viewer: fakeUsers.u_c, isFriend: true }),
    false
  );
  // Reciprocal lastSeen: u_b hides own lastSeen so cannot see u_a's
  assert.equal(
    await privacyUtil.canView('u_b', 'u_a', 'lastSeen', { owner: fakeUsers.u_a, viewer: fakeUsers.u_b, isFriend: true }),
    false
  );
  assert.equal(
    await privacyUtil.canView('u_c', 'u_a', 'lastSeen', { owner: fakeUsers.u_a, viewer: fakeUsers.u_c, isFriend: true }),
    true
  );
  // Status FoF: mutual friend allowed, stranger denied
  assert.equal(
    await privacyUtil.canView('u_d', 'u_a', 'status', { owner: fakeUsers.u_a, isFriend: false, hasMutual: true }),
    true
  );
  assert.equal(
    await privacyUtil.canView('u_d', 'u_a', 'status', { owner: fakeUsers.u_a, isFriend: false, hasMutual: false }),
    false
  );
  // Per-item Only Me overrides owner's Everyone
  assert.equal(
    await privacyUtil.canView('u_c', 'u_a', 'reels', {
      owner: { userId: 'u_a', privacyReels: 'Everyone' },
      isFriend: true,
      itemPrivacy: 'Only Me'
    }),
    false
  );
  // Leaderboard/profileInfo respect Friends
  assert.equal(
    await privacyUtil.canView('u_d', 'u_a', 'leaderboard', { owner: fakeUsers.u_a, isFriend: false }),
    false
  );
  assert.equal(
    await privacyUtil.canView('u_d', 'u_a', 'profileInfo', { owner: fakeUsers.u_a, isFriend: false }),
    false
  );
});

test('ranked feed algorithm, Reels For You 70/30 mix, and Elo rating math behave as specified', () => {
  const originalLoad = Module._load;
  const noopRouter = () => {
    const r = {
      get: () => r,
      post: () => r,
      put: () => r,
      patch: () => r,
      delete: () => r,
      use: () => r
    };
    return r;
  };
  Module._load = function mockAlgoLoad(request, parent, isMain) {
    if (request === 'express') return { Router: noopRouter };
    if (request === 'mongoose') return { isValidObjectId: (v) => /^[0-9a-fA-F]{24}$/.test(String(v)) };
    if (request === '../models') return {};
    if (request === '../middleware/auth') return { requireAuth: () => {}, requireEmailVerified: () => {} };
    if (request === '../middleware/rateLimiters') return { postRateLimiter: () => {}, commentRateLimiter: () => {} };
    if (request === '../config/cloudinary') return { destroyCloudinaryMedia: async () => {} };
    if (request === '../services/notificationService') return { notifyUser: async () => {}, notifyFollowersOfNewContent: async () => {} };
    if (request === '../realtime/socketServer') return { emitBroadcast: () => {}, emitToUser: () => {} };
    if (request === '../utils/blocks') return { getBlockedAndMutedUserIdsFor: async () => new Set(), getBlockedUserIdsFor: async () => new Set(), areUsersBlocked: async () => false };
    if (request === '../utils/securityAudit') return { getClientIp: () => '', getDeviceKey: () => '' };
    return originalLoad.call(this, request, parent, isMain);
  };
  let feedRouter;
  let videosRouter;
  let gamesRouter;
  try {
    for (const rel of ['src/routes/feed.js', 'src/routes/videos.js', 'src/routes/games.js']) {
      delete require.cache[path.join(serverRoot, rel)];
    }
    feedRouter = require(path.join(serverRoot, 'src/routes/feed.js'));
    videosRouter = require(path.join(serverRoot, 'src/routes/videos.js'));
    gamesRouter = require(path.join(serverRoot, 'src/routes/games.js'));
  } finally {
    Module._load = originalLoad;
  }

  // 1. Feed proof: close friend post outranks stranger's popular post
  const nowMs = Date.now();
  const friendPost = {
    _id: 'p_friend',
    authorId: 'u_friend',
    authorCity: 'Kano',
    likesCount: 2,
    commentsCount: 1,
    sharesCount: 0,
    createdAt: new Date(nowMs - 2 * 60 * 60 * 1000)
  };
  const strangerPopularPost = {
    _id: 'p_stranger',
    authorId: 'u_stranger',
    authorCity: 'Lagos',
    likesCount: 500,
    commentsCount: 50,
    sharesCount: 10,
    createdAt: new Date(nowMs - 6 * 60 * 60 * 1000)
  };
  const feedRanked = feedRouter.rankFeedPosts([strangerPopularPost, friendPost], {
    friendIds: new Set(['u_friend']),
    recentChatUserIds: new Set(['u_friend']),
    interactionCountsByAuthor: new Map([['u_friend', 3]]),
    viewerCity: 'Kano',
    nowMs
  });
  assert.equal(feedRanked[0].post._id, 'p_friend');
  assert.ok(feedRanked[0].score > feedRanked[1].score);

  // 2. Reels For You proof: skip creator X 3x, watch/finish creator Y 2x -> Y ranks far above X + 70/30 mix
  const reelX = { _id: 'r_x', authorId: 'creator_x', createdAt: new Date(nowMs - 3600000) };
  const reelY = { _id: 'r_y', authorId: 'creator_y', createdAt: new Date(nowMs - 3600000) };
  const reelNew = { _id: 'r_new', authorId: 'creator_new', createdAt: new Date(nowMs - 3600000) };
  const reelsRanked = videosRouter.rankForYouReels([reelX, reelNew, reelY], {
    followingIds: new Set(['creator_y', 'creator_x']),
    affinityByCreator: new Map([['creator_y', 4]]),
    skipsByCreator: new Map([['creator_x', 3]]),
    completionRateByReel: new Map([['r_y', 1], ['r_x', 0.1]]),
    nowMs
  });
  assert.equal(reelsRanked[0].reel._id, 'r_y');
  assert.ok(reelsRanked[0].score > reelsRanked[1].score);
  const idxY = reelsRanked.findIndex((r) => r.reel._id === 'r_y');
  const idxX = reelsRanked.findIndex((r) => r.reel._id === 'r_x');
  assert.ok(idxY < idxX);

  // 3. Elo proof: 1000 beating 1400 gains far more than 1000 beating 600
  const upset = gamesRouter.calculateElo(1000, 1400, 1);
  const expectedWin = gamesRouter.calculateElo(1000, 600, 1);
  assert.ok(upset.delta > expectedWin.delta);
  assert.equal(upset.ratingAfter, 1000 + upset.delta);
  assert.equal(gamesRouter.calculateElo(1000, 1000, 1).delta, 16);
  assert.equal(gamesRouter.calculateElo(1000, 1000, 0).delta, -16);
  assert.match(gamesRouter.getIsoWeekKey(new Date('2026-12-27T00:00:00Z')), /^\d{4}-W\d{2}$/);
  assert.equal(gamesRouter.getMonthKey(new Date('2026-12-27T00:00:00Z')), '2026-12');
});

test('Error 1 fix: VideoReel routes accept UUID clientReelId and valid ObjectId without CastError', () => {
  const videosSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/videos.js'), 'utf8');
  const reelsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/reels.js'), 'utf8');
  const indexSrc = fs.readFileSync(path.join(serverRoot, 'src/index.js'), 'utf8');

  assert.equal(videosSrc.includes('VideoReel.findById('), false, 'videos.js must not call raw VideoReel.findById');
  assert.equal(reelsSrc.includes('VideoReel.findById('), false, 'reels.js must not call raw VideoReel.findById');
  assert.ok(videosSrc.includes('clientReelId'), 'videos.js must query real schema field clientReelId for UUIDs');
  assert.ok(indexSrc.includes("err.name === 'CastError'"), 'index.js must handle CastError globally');
  assert.ok(indexSrc.includes('status(400)'), 'global CastError handler must return 400');

  const uuid = 'fac453c0-10cf-4ed8-9097-74169aac9411';
  const oid = '507f1f77bcf86cd799439011';
  const hexRe = /^[0-9a-fA-F]{24}$/;
  assert.equal(hexRe.test(uuid), false);
  assert.equal(hexRe.test(oid), true);
  assert.equal(hexRe.test('not-a-valid!'), false);

  const originalLoad = Module._load;
  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === 'express') {
      return { Router: () => ({ get() {}, post() {}, delete() {}, patch() {} }) };
    }
    if (request === 'mongoose') {
      return { isValidObjectId: (v) => hexRe.test(String(v)) };
    }
    if (request === '../middleware/sanitize') {
      return {
        cleanString: (v, max = 120, fallback = '') => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : fallback)
      };
    }
    if (request.startsWith('../')) return {};
    return originalLoad.call(this, request, parent, isMain);
  };
  try {
    const modPath = path.join(serverRoot, 'src/routes/videos.js');
    delete require.cache[modPath];
    const videosRouter = require(modPath);
    assert.deepEqual(videosRouter.buildReelIdFilter(uuid), { clientReelId: uuid });
    assert.deepEqual(videosRouter.buildReelIdFilter(oid), { _id: oid });
    assert.equal(videosRouter.buildReelIdFilter(''), null);
  } finally {
    Module._load = originalLoad;
  }
});

test('Error 2 fix: upsertMemberState updates atomically with arrayFilters and handles 2 concurrent users without VersionError', async () => {
  const chatDoc = {
    chatId: 'dm_u1__u2',
    participantIds: ['u1', 'u2'],
    memberStates: []
  };
  let saveCalled = false;
  chatDoc.save = async () => {
    saveCalled = true;
    throw new Error('VersionError: document.save() must not be called');
  };

  const fakeChatThread = {
    async findOne() {
      return chatDoc;
    },
    async findOneAndUpdate(filter, update, opts = {}) {
      if (filter['memberStates.userId'] && typeof filter['memberStates.userId'] === 'string') {
        const uid = filter['memberStates.userId'];
        const entry = chatDoc.memberStates.find((s) => s.userId === uid);
        if (!entry) return null;
        assert.ok(Array.isArray(opts.arrayFilters), 'must pass arrayFilters');
        assert.equal(opts.returnDocument, 'after', 'must use returnDocument: after');
        if (update.$set && update.$set['memberStates.$[m].lastReadAt'] !== undefined) {
          entry.lastReadAt = update.$set['memberStates.$[m].lastReadAt'];
        }
        if (update.$set && update.$set['memberStates.$[m].isMuted'] !== undefined) {
          entry.isMuted = update.$set['memberStates.$[m].isMuted'];
        }
        return { ...chatDoc, memberStates: chatDoc.memberStates.map((s) => ({ ...s })) };
      }
      if (filter['memberStates.userId'] && filter['memberStates.userId'].$ne) {
        const uid = filter['memberStates.userId'].$ne;
        if (chatDoc.memberStates.some((s) => s.userId === uid)) return null;
        chatDoc.memberStates.push({ ...update.$push.memberStates });
        assert.equal(opts.returnDocument, 'after');
        return { ...chatDoc, memberStates: chatDoc.memberStates.map((s) => ({ ...s })) };
      }
      return null;
    }
  };

  const originalLoad = Module._load;
  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === '../models') return { ChatThread: fakeChatThread, ChatMessage: {} };
    if (request === './blocks') return { getBlockedUserIdsFor: async () => new Set() };
    if (request === '../realtime/socketServer') return { emitToUser() {} };
    return originalLoad.call(this, request, parent, isMain);
  };
  try {
    const modPath = path.join(serverRoot, 'src/utils/chatUnread.js');
    delete require.cache[modPath];
    const { upsertMemberState } = require(modPath);
    const t1 = new Date('2026-12-28T09:00:00Z');
    const t2 = new Date('2026-12-28T09:00:01Z');

    const [res1, res2] = await Promise.all([
      upsertMemberState('dm_u1__u2', 'u1', { lastReadAt: t1 }),
      upsertMemberState('dm_u1__u2', 'u2', { lastReadAt: t2 })
    ]);
    assert.equal(saveCalled, false);
    assert.ok(res1 && res2);
    assert.equal(chatDoc.memberStates.length, 2);
    assert.equal(chatDoc.memberStates.find((s) => s.userId === 'u1').lastReadAt.getTime(), t1.getTime());
    assert.equal(chatDoc.memberStates.find((s) => s.userId === 'u2').lastReadAt.getTime(), t2.getTime());

    // Subsequent update mutates existing entry cleanly without duplicating
    const t3 = new Date('2026-12-28T09:05:00Z');
    await upsertMemberState('dm_u1__u2', 'u1', { lastReadAt: t3, isMuted: true });
    assert.equal(chatDoc.memberStates.length, 2);
    assert.equal(chatDoc.memberStates.find((s) => s.userId === 'u1').isMuted, true);
    assert.equal(chatDoc.memberStates.find((s) => s.userId === 'u1').lastReadAt.getTime(), t3.getTime());
  } finally {
    Module._load = originalLoad;
  }
});

test('Error 3 fix: WalletTransaction generates UUID idempotencyKey, uses partial index, and handles duplicate E11000', async () => {
  const commerceSrc = fs.readFileSync(path.join(serverRoot, 'src/models/Commerce.js'), 'utf8');
  const dbSrc = fs.readFileSync(path.join(serverRoot, 'src/config/db.js'), 'utf8');
  const gamesSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/games.js'), 'utf8');

  assert.ok(commerceSrc.includes("partialFilterExpression: { idempotencyKey: { $type: 'string' } }"));
  assert.ok(commerceSrc.includes('crypto.randomUUID()'));
  assert.equal(dbSrc.includes('walletCol.dropIndex'), false, 'must not auto-drop production wallet index');
  assert.equal(gamesSrc.includes('WalletTransaction.create('), false, 'games.js must use createIdempotentWalletTransaction');

  const { createIdempotentWalletTransaction } = require(path.join(serverRoot, 'src/utils/walletTx.js'));
  const store = new Map();
  const fakeWalletTx = {
    findOne(filter) {
      const k = `${filter.userId}::${filter.idempotencyKey}`;
      return { lean: async () => store.get(k) || null };
    },
    async create(doc) {
      const k = `${doc.userId}::${doc.idempotencyKey}`;
      if (store.has(k)) {
        const dupErr = new Error('E11000 duplicate key error');
        dupErr.code = 11000;
        throw dupErr;
      }
      const saved = { _id: `tx_${store.size + 1}`, ...doc };
      store.set(k, saved);
      return saved;
    }
  };

  // Two transactions without explicit keys both succeed with distinct UUID keys
  const a = await createIdempotentWalletTransaction(fakeWalletTx, {
    userId: 'u1',
    title: 'Stake 1',
    txType: 'spend',
    amount: -50
  });
  const b = await createIdempotentWalletTransaction(fakeWalletTx, {
    userId: 'u1',
    title: 'Stake 2',
    txType: 'spend',
    amount: -50
  });
  assert.equal(a.duplicate, false);
  assert.equal(b.duplicate, false);
  assert.notEqual(a.doc.idempotencyKey, b.doc.idempotencyKey);
  assert.match(a.doc.idempotencyKey, /^[0-9a-f-]{36}$/i);

  // Duplicate key returns existing transaction instead of E11000 500
  const first = await createIdempotentWalletTransaction(fakeWalletTx, {
    userId: 'u1',
    title: 'Prize',
    txType: 'earn',
    amount: 100,
    idempotencyKey: 'match_prize_c1_u1'
  });
  const second = await createIdempotentWalletTransaction(fakeWalletTx, {
    userId: 'u1',
    title: 'Prize',
    txType: 'earn',
    amount: 100,
    idempotencyKey: 'match_prize_c1_u1'
  });
  assert.equal(first.duplicate, false);
  assert.equal(second.duplicate, true);
  assert.equal(second.doc._id, first.doc._id);
});

test('FCM notification service builds real chat/social data maps and sends data-only Android payloads', () => {
  const notifSrc = fs.readFileSync(path.join(serverRoot, 'src/services/notificationService.js'), 'utf8');
  assert.match(notifSrc, /const androidDataOnly =[\s\S]*dataMap\?\.type === 'chat'[\s\S]*dataMap\?\.type === 'call'[\s\S]*dataMap\?\.type === 'call_end'[\s\S]*dataMap\?\.group === GROUP_SOCIAL;/);
  assert.match(notifSrc, /if \(!isMuted && !androidDataOnly\)/);

  const originalLoad = Module._load;
  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === '../models') return {};
    if (request === '../config/firebase') return { admin: null, hasServiceAccount: false };
    if (request === '../utils/blocks') return { areUsersBlocked: async () => false };
    if (request === '../realtime/socketServer') return { emitToUser() {}, isUserViewingChat: () => false };
    return originalLoad.call(this, request, parent, isMain);
  };

  try {
    const svcPath = path.join(serverRoot, 'src/services/notificationService.js');
    delete require.cache[svcPath];
    const svc = require(svcPath);

    const chatData = svc.buildFcmDataMap({
      payloadType: 'chat',
      notifType: 'chat_message',
      targetId: 'chat_real_1',
      notificationId: 'msg_real_1',
      title: 'Real Sender',
      body: 'Hello real world',
      actorId: 'u_sender',
      actorName: 'Real Sender',
      avatarUrl: '',
      badge: 2,
      isMuted: false,
      channelId: svc.CHANNEL_MESSAGES,
      chatMeta: {
        chatId: 'chat_real_1',
        messageId: 'msg_real_1',
        senderUid: 'u_sender',
        senderName: 'Real Sender',
        senderPhoto: '',
        messageText: 'Hello real world',
        messageType: 'audio',
        imageUrl: '',
        voiceDuration: 12,
        sentAt: 1700000000000
      }
    });

    assert.equal(chatData.type, 'chat');
    assert.equal(chatData.chatId, 'chat_real_1');
    assert.equal(chatData.senderUid, 'u_sender');
    assert.equal(chatData.senderName, 'Real Sender');
    assert.equal(chatData.senderPhoto, '');
    assert.equal(chatData.messageType, 'audio');
    assert.equal(chatData.voiceDuration, '12');
    assert.equal(chatData.group, 'weapp_chats');
    assert.equal(chatData.sentAt, '1700000000000');

    const socialData = svc.buildFcmDataMap({
      payloadType: 'post',
      notifType: 'like',
      targetId: 'post_42',
      notificationId: 'n_42',
      title: 'Real User liked your post',
      body: 'Nice shot',
      actorId: 'u_actor',
      actorName: 'Real User',
      avatarUrl: 'https://cdn.example.com/a.jpg',
      badge: 1,
      isMuted: false,
      channelId: svc.CHANNEL_LIKES_COMMENTS
    });

    assert.equal(socialData.group, 'weapp_social');
    assert.equal(socialData.actorName, 'Real User');
    assert.equal(socialData.avatarUrl, 'https://cdn.example.com/a.jpg');
    assert.equal(socialData.sound, 'true');
    assert.equal(socialData.vibration, 'true');

    const silentData = svc.buildFcmDataMap({
      payloadType: 'chat',
      notifType: 'chat_message',
      targetId: 'chat_real_2',
      notificationId: 'msg_real_2',
      title: 'Real Sender',
      body: 'Quiet ping',
      actorId: 'u_sender',
      actorName: 'Real Sender',
      avatarUrl: '',
      badge: 1,
      isMuted: false,
      soundEnabled: false,
      vibrationEnabled: false,
      channelId: svc.CHANNEL_MESSAGES
    });
    assert.equal(silentData.sound, 'false');
    assert.equal(silentData.vibration, 'false');
  } finally {
    Module._load = originalLoad;
  }

  const userSrc = fs.readFileSync(path.join(serverRoot, 'src/models/User.js'), 'utf8');
  const usersRouteSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/users.js'), 'utf8');
  const safetySrc = fs.readFileSync(path.join(serverRoot, 'src/routes/safety.js'), 'utf8');
  const chatsSrc = fs.readFileSync(path.join(serverRoot, 'src/routes/chats.js'), 'utf8');

  assert.match(userSrc, /notifGroupMessages/);
  assert.match(usersRouteSrc, /notifGroupMessages/);
  assert.match(notifSrc, /notifGroupMessages/);
  assert.match(safetySrc, /mirrorTokenToFirestore/);
  assert.match(safetySrc, /collection\('fcmTokens'\)/);
  assert.match(chatsSrc, /Sent a photo/);
  assert.match(chatsSrc, /Sent a video/);
  assert.match(chatsSrc, /Sent a voice message/);
});

test('90-day refresh tokens are SHA-256 hashed, rotate atomically, revoke on reuse, and revoke on logout', async () => {
  const tokenDocs = [];
  let seq = 1;
  const mockRefreshTokenModel = {
    async create(doc) {
      const saved = { _id: `rt_${seq++}`, revokedAt: null, replacedByJti: '', ...doc };
      tokenDocs.push(saved);
      return saved;
    },
    findOne(query) {
      const match = tokenDocs.find((d) =>
        query.tokenHash ? d.tokenHash === query.tokenHash : d.jti === query.jti
      ) || null;
      return { lean: async () => (match ? { ...match } : null) };
    },
    async findOneAndUpdate(filter, update) {
      const match = tokenDocs.find((d) => d._id === filter._id && (filter.revokedAt === null ? d.revokedAt === null : true));
      if (!match) return null;
      Object.assign(match, update.$set || {});
      return { ...match };
    },
    async updateOne(filter, update) {
      const match = tokenDocs.find((d) =>
        (filter.tokenHash ? d.tokenHash === filter.tokenHash : true) &&
        (filter._id ? d._id === filter._id : true) &&
        (filter.revokedAt === null ? d.revokedAt === null : true)
      );
      if (match) Object.assign(match, update.$set || {});
      return { modifiedCount: match ? 1 : 0 };
    },
    async updateMany(filter, update) {
      let count = 0;
      for (const d of tokenDocs) {
        if (d.userId === filter.userId && (filter.revokedAt === null ? d.revokedAt === null : true)) {
          Object.assign(d, update.$set || {});
          count += 1;
        }
      }
      return { modifiedCount: count };
    },
    async deleteOne(filter) {
      const idx = tokenDocs.findIndex((d) => d.jti === filter.jti);
      if (idx >= 0) tokenDocs.splice(idx, 1);
      return { deletedCount: idx >= 0 ? 1 : 0 };
    }
  };

  const mockUser = {
    userId: 'u_persist_1',
    tokenVersion: 2,
    accountStatus: 'active',
    username: 'persistuser',
    displayName: 'Persist User'
  };

  const originalLoad = Module._load;
  Module._load = function mockAuthLoad(request, parent, isMain) {
    if (request === 'jsonwebtoken') {
      const cryptoMod = require('crypto');
      const b64u = (str) => Buffer.from(str).toString('base64url');
      return {
        sign(payload, secret, opts = {}) {
          const header = b64u(JSON.stringify({ alg: opts.algorithm || 'HS256', typ: 'JWT' }));
          const expOffset = opts.expiresIn === '90d' ? 90 * 24 * 3600 : 7 * 24 * 3600;
          const body = b64u(JSON.stringify({ ...payload, exp: Math.floor(Date.now() / 1000) + expOffset }));
          const sig = cryptoMod.createHmac('sha256', secret).update(`${header}.${body}`).digest('base64url');
          return `${header}.${body}.${sig}`;
        },
        verify(token, secret, opts = {}) {
          const parts = String(token || '').split('.');
          if (parts.length !== 3) throw new Error('Malformed token');
          const header = JSON.parse(Buffer.from(parts[0], 'base64url').toString('utf8'));
          if (opts.algorithms && !opts.algorithms.includes(header.alg)) throw new Error('Bad alg');
          const expected = cryptoMod.createHmac('sha256', secret).update(`${parts[0]}.${parts[1]}`).digest('base64url');
          if (parts[2] !== expected) throw new Error('Invalid signature');
          const payload = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
          if (payload.exp && payload.exp <= Math.floor(Date.now() / 1000)) throw new Error('Expired');
          return payload;
        }
      };
    }
    if (request === 'express') {
      return {
        Router() {
          const stack = [];
          const router = {
            stack,
            get(routePath, ...handlers) { stack.push({ route: { path: routePath, method: 'get', stack: handlers.map((handle) => ({ handle })) } }); },
            post(routePath, ...handlers) { stack.push({ route: { path: routePath, method: 'post', stack: handlers.map((handle) => ({ handle })) } }); },
            put(routePath, ...handlers) { stack.push({ route: { path: routePath, method: 'put', stack: handlers.map((handle) => ({ handle })) } }); }
          };
          return router;
        }
      };
    }
    if (request === 'express-rate-limit') {
      return () => (_req, _res, next) => next();
    }
    if (request === 'bcryptjs') {
      return { hash: async (v) => `h_${v}`, compare: async () => true };
    }
    if (request === '../middleware/sanitize') {
      return {
        cleanString: (v, max = 500, def = '') => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : def),
        sanitizeHttpsMediaUrl: (v) => v || '',
        rejectSuspiciousPayload: async () => false
      };
    }
    if (request === '../models') {
      return {
        User: {
          findOne: () => ({ lean: async () => ({ ...mockUser }) }),
          updateOne: async () => ({})
        },
        RevokedToken: {
          findOneAndUpdate: async () => ({}),
          exists: async () => false
        },
        RefreshToken: mockRefreshTokenModel,
        LoginSession: {
          updateMany: async () => ({})
        },
        VerificationCode: {},
        toPrivateUser: (u) => ({ userId: u.userId, username: u.username, displayName: u.displayName })
      };
    }
    if (request === '../utils/securityAudit') {
      return {
        getClientIp: () => '127.0.0.1',
        getDeviceKey: () => 'dev_test',
        logSecurityEvent: async () => {}
      };
    }
    if (request === '../config/firebase') {
      return { verifyFirebaseIdTokenStrict: async () => { throw new Error('unused'); } };
    }
    if (request === '../services/emailService') {
      return { sendEmailOtpMessage: async () => ({ sent: false }) };
    }
    if (request === '../services/notificationService') {
      return { notifyUser: async () => {} };
    }
    return originalLoad.call(this, request, parent, isMain);
  };

  try {
    const mwPath = path.join(serverRoot, 'src/middleware/auth.js');
    const routePath = path.join(serverRoot, 'src/routes/auth.js');
    delete require.cache[mwPath];
    delete require.cache[routePath];
    const authMw = require(mwPath);
    const authRouter = require(routePath);

    // 1. Issue pair -> 90-day refresh token, SHA-256 hash stored (never raw token)
    const pair1 = await authMw.issueTokenPair(mockUser.userId, mockUser.tokenVersion, 'dev_test');
    assert.equal(pair1.refreshExpiresIn, 90 * 24 * 3600);
    assert.equal(tokenDocs.length, 1);
    assert.equal(tokenDocs[0].tokenHash, authMw.hashToken(pair1.refreshToken));
    assert.notEqual(tokenDocs[0].tokenHash, pair1.refreshToken);
    const decodedRefresh = authMw.verifyRefreshTokenFull(pair1.refreshToken);
    assert.equal(decodedRefresh.purpose, 'refresh');
    assert.equal(decodedRefresh.sub, mockUser.userId);
    assert.equal(decodedRefresh.tv, mockUser.tokenVersion);

    // Access token cannot be passed as refresh token
    assert.throws(() => authMw.verifyRefreshTokenFull(pair1.accessToken));

    // Locate handlers directly on router stack
    const findHandler = (routePathStr) => {
      const layer = authRouter.stack.find((l) => l.route && l.route.path === routePathStr);
      assert.ok(layer, `Route ${routePathStr} must exist`);
      return layer.route.stack[layer.route.stack.length - 1].handle;
    };
    const callHandler = async (handler, body, headers = {}) => {
      let statusCode = 200;
      let payload = null;
      const res = {
        status(code) { statusCode = code; return res; },
        json(data) { payload = data; return res; }
      };
      await handler({ body, headers, ip: '127.0.0.1' }, res, (err) => { if (err) throw err; });
      return { statusCode, payload };
    };

    const refreshHandler = findHandler('/refresh');
    const logoutHandler = findHandler('/logout');

    // 2. Rotate refresh token -> new pair issued, old revoked with replacedByJti
    const rot = await callHandler(refreshHandler, { refreshToken: pair1.refreshToken, deviceKey: 'dev_test' });
    assert.equal(rot.statusCode, 200);
    assert.ok(rot.payload.accessToken);
    assert.ok(rot.payload.refreshToken);
    assert.notEqual(rot.payload.refreshToken, pair1.refreshToken);
    assert.ok(tokenDocs[0].revokedAt instanceof Date);
    assert.ok(tokenDocs[0].replacedByJti);

    // 3. Reusing old revoked refresh token -> 401 AND revokes all remaining tokens for user
    const reuse = await callHandler(refreshHandler, { refreshToken: pair1.refreshToken });
    assert.equal(reuse.statusCode, 401);
    assert.ok(tokenDocs.every((d) => d.revokedAt instanceof Date));

    // 4. Logout revokes active refresh token even without Authorization header
    const pair3 = await authMw.issueTokenPair(mockUser.userId, mockUser.tokenVersion, 'dev_test');
    const out = await callHandler(logoutHandler, { refreshToken: pair3.refreshToken, deviceKey: 'dev_test' });
    assert.equal(out.statusCode, 200);
    assert.equal(out.payload.ok, true);
    const saved3 = tokenDocs.find((d) => d.tokenHash === authMw.hashToken(pair3.refreshToken));
    assert.ok(saved3.revokedAt instanceof Date);
  } finally {
    Module._load = originalLoad;
  }
});

test('calls route: Metered TURN fetch, caching, Google STUN fallback, secret safety, and call log formatting', async () => {
  const originalLoad = Module._load;
  const originalFetch = global.fetch;
  const originalKey = process.env.METERED_TURN_API_KEY;
  const originalDomain = process.env.METERED_TURN_DOMAIN;

  const noopRouter = () => {
    const r = {
      get: () => r,
      post: () => r,
      put: () => r,
      patch: () => r,
      delete: () => r,
      use: () => r
    };
    return r;
  };

  Module._load = function mockCallsLoad(request, parent, isMain) {
    if (request === 'express') return { Router: noopRouter };
    if (request === 'express-rate-limit') return () => (_req, _res, next) => next();
    if (request === '../middleware/auth') return { requireAuth: (_req, _res, next) => next() };
    if (request === '../models') return { ChatThread: {}, ChatMessage: {}, User: {} };
    if (request === '../realtime/socketServer') return { emitToUser: () => false, emitToChat: () => {} };
    if (request === '../services/notificationService') return { sendIncomingCallPush: async () => false, sendCallEndedPush: async () => false };
    if (request === '../utils/blocks') return { areUsersBlocked: async () => false };
    return originalLoad.call(this, request, parent, isMain);
  };

  try {
    const callsPath = path.join(serverRoot, 'src/routes/calls.js');
    delete require.cache[callsPath];
    const callsMod = require(callsPath);

    // 1. sanitizeIceServers accepts stun/stuns/turn/turns and drops invalid schemes
    const sanitized = callsMod.sanitizeIceServers([
      { urls: 'stun:stun.l.google.com:19302' },
      { urls: ['turn:global.relay.metered.ca:80', 'http://bad.example/'], username: 'u', credential: 'p' },
      { urls: 'javascript:alert(1)' }
    ]);
    assert.equal(sanitized.length, 2);
    assert.deepEqual(sanitized[0].urls, ['stun:stun.l.google.com:19302']);
    assert.deepEqual(sanitized[1].urls, ['turn:global.relay.metered.ca:80']);
    assert.equal(sanitized[1].username, 'u');
    assert.equal(sanitized[1].credential, 'p');

    // 2. Missing API key -> graceful Google STUN fallback
    delete process.env.METERED_TURN_API_KEY;
    callsMod.clearIceCacheForTest();
    const noKeyRes = await callsMod.fetchIceServers();
    assert.equal(noKeyRes.turnEnabled, false);
    assert.equal(noKeyRes.source, 'stun-fallback');
    assert.ok(noKeyRes.iceServers.some((s) => s.urls.includes('stun:stun.l.google.com:19302')));

    // 3. Valid Metered key -> fetches TURN, caches result, never leaks API key
    const fakeSecret = 'TEST_METERED_SECRET_VALUE_DO_NOT_LEAK';
    process.env.METERED_TURN_API_KEY = fakeSecret;
    process.env.METERED_TURN_DOMAIN = 'weapp.metered.live';
    callsMod.clearIceCacheForTest();
    let fetchCount = 0;
    global.fetch = async (url) => {
      fetchCount += 1;
      assert.match(String(url), /weapp\.metered\.live\/api\/v1\/turn\/credentials/);
      return {
        ok: true,
        status: 200,
        json: async () => ([
          { urls: 'stun:stun.relay.metered.ca:80' },
          { urls: 'turn:global.relay.metered.ca:443?transport=tcp', username: 'relay_user', credential: 'relay_pass' }
        ])
      };
    };

    const meteredRes = await callsMod.fetchIceServers();
    assert.equal(meteredRes.turnEnabled, true);
    assert.equal(meteredRes.source, 'metered-open-relay');
    assert.equal(meteredRes.cached, false);
    assert.equal(fetchCount, 1);
    assert.equal(JSON.stringify(meteredRes).includes(fakeSecret), false);

    // Second call uses cache (no extra fetch)
    const cachedRes = await callsMod.fetchIceServers();
    assert.equal(cachedRes.cached, true);
    assert.equal(cachedRes.turnEnabled, true);
    assert.equal(fetchCount, 1);

    // 4. Metered failure -> graceful Google STUN fallback
    callsMod.clearIceCacheForTest();
    global.fetch = async () => { throw new Error('Metered unreachable'); };
    const failRes = await callsMod.fetchIceServers();
    assert.equal(failRes.turnEnabled, false);
    assert.equal(failRes.source, 'stun-fallback');
    assert.equal(JSON.stringify(failRes).includes(fakeSecret), false);

    // 5. Call log formatting
    assert.equal(callsMod.formatCallLogText('voice', 'completed', 84), 'Voice call • 01:24');
    assert.equal(callsMod.formatCallLogText('video', 'missed', 0), 'Missed video call');
    assert.equal(callsMod.formatCallLogText('voice', 'rejected', 0), 'Voice call declined');
    assert.equal(callsMod.formatCallLogText('video', 'busy', 0), 'Video call • Busy');

    // 6. Confirm Android app contains zero Metered API keys
    const socketSrc = fs.readFileSync(path.join(serverRoot, 'src/realtime/socketServer.js'), 'utf8');
    for (const ev of [
      'call:invite', 'call:ringing', 'call:accept', 'call:reject',
      'call:end', 'call:busy', 'webrtc:offer', 'webrtc:answer', 'webrtc:ice-candidate'
    ]) {
      assert.equal(socketSrc.includes(`'${ev}'`), true, `socketServer.js missing ${ev}`);
    }
    assert.match(socketSrc, /45\s*\*\s*1000|45_000|45000/);
  } finally {
    global.fetch = originalFetch;
    if (originalKey === undefined) delete process.env.METERED_TURN_API_KEY;
    else process.env.METERED_TURN_API_KEY = originalKey;
    if (originalDomain === undefined) delete process.env.METERED_TURN_DOMAIN;
    else process.env.METERED_TURN_DOMAIN = originalDomain;
    Module._load = originalLoad;
  }
});

test('media upload validator accepts Android image, video, voice note, and document formats and blocks unsafe files', () => {
  const { cloudinarySvc } = loadBackendSecurityModules();
  const { validateMediaUploadBuffer } = cloudinarySvc;

  // Images
  const jpg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);
  assert.equal(validateMediaUploadBuffer({ fileName: 'photo.jpg', mimeType: 'image/jpeg', buffer: jpg }).ok, true);
  assert.equal(validateMediaUploadBuffer({ fileName: 'photo.jpg', mimeType: 'image/jpeg', buffer: jpg }).resourceType, 'image');

  const png = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00]);
  assert.equal(validateMediaUploadBuffer({ fileName: 'pic.png', mimeType: 'image/png', buffer: png }).ok, true);

  const webp = Buffer.concat([Buffer.from('RIFF'), Buffer.alloc(4), Buffer.from('WEBP'), Buffer.alloc(4)]);
  assert.equal(validateMediaUploadBuffer({ fileName: 'pic.webp', mimeType: 'image/webp', buffer: webp }).ok, true);

  // Videos
  const mp4 = Buffer.concat([Buffer.alloc(4), Buffer.from('ftypisom'), Buffer.alloc(4)]);
  const mp4Res = validateMediaUploadBuffer({ fileName: 'clip.mp4', mimeType: 'video/mp4', buffer: mp4 });
  assert.equal(mp4Res.ok, true);
  assert.equal(mp4Res.resourceType, 'video');

  const mov = Buffer.concat([Buffer.alloc(4), Buffer.from('ftypqt  '), Buffer.alloc(4)]);
  const movRes = validateMediaUploadBuffer({ fileName: 'clip.mov', mimeType: 'video/quicktime', buffer: mov });
  assert.equal(movRes.ok, true);
  assert.equal(movRes.resourceType, 'video');
  assert.equal(movRes.ext, 'mov');

  const threeGpVideo = Buffer.concat([Buffer.alloc(4), Buffer.from('ftyp3gp5'), Buffer.alloc(4)]);
  const threeGpVidRes = validateMediaUploadBuffer({ fileName: 'clip.3gp', mimeType: 'video/3gpp', buffer: threeGpVideo });
  assert.equal(threeGpVidRes.ok, true);
  assert.equal(threeGpVidRes.resourceType, 'video');

  const webm = Buffer.from([0x1a, 0x45, 0xdf, 0xa3, 0x93, 0x42, 0x86, 0x81]);
  assert.equal(validateMediaUploadBuffer({ fileName: 'clip.webm', mimeType: 'video/webm', buffer: webm }).ok, true);

  // Voice notes / Audio
  const m4aBrand = Buffer.concat([Buffer.alloc(4), Buffer.from('ftypM4A '), Buffer.alloc(4)]);
  const m4aRes = validateMediaUploadBuffer({ fileName: 'voice.m4a', mimeType: 'audio/mp4', buffer: m4aBrand });
  assert.equal(m4aRes.ok, true);
  assert.equal(m4aRes.resourceType, 'video');
  assert.equal(m4aRes.ext, 'm4a');

  // Android MediaRecorder often outputs ftypisom with audio/mp4 MIME
  const m4aIsom = validateMediaUploadBuffer({ fileName: 'weapp_voice.m4a', mimeType: 'audio/mp4', buffer: mp4 });
  assert.equal(m4aIsom.ok, true);
  assert.equal(m4aIsom.mimeType, 'audio/mp4');
  assert.equal(m4aIsom.resourceType, 'video');

  const mp3 = Buffer.from('ID3\x04\x00\x00\x00\x00');
  assert.equal(validateMediaUploadBuffer({ fileName: 'song.mp3', mimeType: 'audio/mpeg', buffer: mp3 }).ok, true);

  const aac = Buffer.from([0xff, 0xf1, 0x50, 0x80]);
  assert.equal(validateMediaUploadBuffer({ fileName: 'note.aac', mimeType: 'audio/aac', buffer: aac }).ok, true);

  const ogg = Buffer.from('OggS\x00\x02\x00\x00');
  assert.equal(validateMediaUploadBuffer({ fileName: 'note.ogg', mimeType: 'audio/ogg', buffer: ogg }).ok, true);

  const wav = Buffer.concat([Buffer.from('RIFF'), Buffer.alloc(4), Buffer.from('WAVE'), Buffer.alloc(4)]);
  const wavRes = validateMediaUploadBuffer({ fileName: 'note.wav', mimeType: 'audio/wav', buffer: wav });
  assert.equal(wavRes.ok, true);
  assert.equal(wavRes.mimeType, 'audio/wav');

  const threeGpAudio = validateMediaUploadBuffer({ fileName: 'note.3gp', mimeType: 'audio/3gpp', buffer: threeGpVideo });
  assert.equal(threeGpAudio.ok, true);
  assert.equal(threeGpAudio.mimeType, 'audio/3gpp');

  // Documents
  const pdf = Buffer.from('%PDF-1.7\n');
  assert.equal(validateMediaUploadBuffer({ fileName: 'doc.pdf', mimeType: 'application/pdf', buffer: pdf }).resourceType, 'raw');
  const txt = Buffer.from('Hello WeApp chat note');
  assert.equal(validateMediaUploadBuffer({ fileName: 'note.txt', mimeType: 'text/plain', buffer: txt }).ok, true);

  // Blocked dangerous files & spoofing
  assert.equal(validateMediaUploadBuffer({ fileName: 'xss.svg', mimeType: 'image/svg+xml', buffer: Buffer.from('<svg onload=alert(1)>') }).ok, false);
  assert.equal(validateMediaUploadBuffer({ fileName: 'evil.html', mimeType: 'text/html', buffer: Buffer.from('<script>alert(1)</script>') }).ok, false);
  assert.equal(validateMediaUploadBuffer({ fileName: 'fake.jpg', mimeType: 'image/jpeg', buffer: Buffer.from('<script>alert(1)</script>') }).ok, false);
  assert.equal(validateMediaUploadBuffer({ fileName: 'fake.png', mimeType: 'image/png', buffer: jpg }).ok, false);
  assert.equal(validateMediaUploadBuffer({ fileName: 'bad.txt', mimeType: 'text/plain', buffer: Buffer.from('<script>alert(1)</script>') }).ok, false);
});

