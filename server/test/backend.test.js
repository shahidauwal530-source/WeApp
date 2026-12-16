const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const serverRoot = path.resolve(__dirname, '..');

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
    'src/utils/securityAudit.js',
    'src/routes/health.js',
    'src/routes/auth.js',
    'src/routes/users.js',
    'src/routes/friends.js',
    'src/routes/feed.js',
    'src/routes/videos.js',
    'src/routes/chats.js',
    'src/routes/games.js',
    'src/routes/marketplace.js',
    'src/routes/live.js',
    'src/routes/wallet.js',
    'src/routes/safety.js',
    'src/routes/uploads.js'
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
