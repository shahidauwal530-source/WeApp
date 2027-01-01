const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const Module = require('node:module');

const serverRoot = path.resolve(__dirname, '..');
const srcRoot = path.join(serverRoot, 'src');

function clone(val) {
  if (val === null || val === undefined) return val;
  if (val instanceof Date) return new Date(val.getTime());
  if (Array.isArray(val)) return val.map(clone);
  if (typeof val === 'object') {
    const out = {};
    for (const [k, v] of Object.entries(val)) out[k] = clone(v);
    return out;
  }
  return val;
}

function getPath(obj, dotPath) {
  const parts = String(dotPath).split('.');
  let cur = obj;
  for (const p of parts) {
    if (cur == null) return undefined;
    cur = cur[p];
  }
  return cur;
}

function setPath(obj, dotPath, value) {
  const parts = String(dotPath).split('.');
  let cur = obj;
  for (let i = 0; i < parts.length - 1; i++) {
    const p = parts[i];
    if (!cur[p] || typeof cur[p] !== 'object') cur[p] = {};
    cur = cur[p];
  }
  cur[parts[parts.length - 1]] = clone(value);
}

function matchesQuery(doc, query = {}) {
  for (const [k, cond] of Object.entries(query)) {
    if (k === '$or') {
      if (!cond.some((sub) => matchesQuery(doc, sub))) return false;
      continue;
    }
    if (k === '$and') {
      if (!cond.every((sub) => matchesQuery(doc, sub))) return false;
      continue;
    }
    const val = getPath(doc, k);
    if (cond && typeof cond === 'object' && !Array.isArray(cond) && !(cond instanceof Date)) {
      if ('$in' in cond) {
        const arr = cond.$in;
        if (Array.isArray(val)) {
          if (!val.some((v) => arr.includes(v))) return false;
        } else if (!arr.includes(val)) {
          return false;
        }
      }
      if ('$nin' in cond) {
        const arr = cond.$nin;
        if (Array.isArray(val)) {
          if (val.some((v) => arr.includes(v))) return false;
        } else if (arr.includes(val)) {
          return false;
        }
      }
      if ('$ne' in cond) {
        if (Array.isArray(val)) {
          if (val.includes(cond.$ne)) return false;
        } else if (val === cond.$ne) {
          return false;
        }
      }
      if ('$gt' in cond) {
        const cmp = cond.$gt instanceof Date ? cond.$gt.getTime() : cond.$gt;
        const vcmp = val instanceof Date ? val.getTime() : val;
        if (!(vcmp > cmp)) return false;
      }
      if ('$gte' in cond) {
        const cmp = cond.$gte instanceof Date ? cond.$gte.getTime() : cond.$gte;
        const vcmp = val instanceof Date ? val.getTime() : val;
        if (!(vcmp >= cmp)) return false;
      }
      if ('$exists' in cond) {
        if (Boolean(val !== undefined) !== Boolean(cond.$exists)) return false;
      }
    } else if (Array.isArray(val)) {
      if (!val.includes(cond)) return false;
    } else if (val !== cond) {
      return false;
    }
  }
  return true;
}

function applyUpdate(doc, update = {}) {
  if (update.$set) {
    for (const [k, v] of Object.entries(update.$set)) setPath(doc, k, v);
  }
  if (update.$setOnInsert && doc.__isNew) {
    for (const [k, v] of Object.entries(update.$setOnInsert)) setPath(doc, k, v);
  }
  if (update.$inc) {
    for (const [k, v] of Object.entries(update.$inc)) {
      setPath(doc, k, Number(getPath(doc, k) || 0) + Number(v));
    }
  }
  if (update.$addToSet) {
    for (const [k, v] of Object.entries(update.$addToSet)) {
      const cur = Array.isArray(getPath(doc, k)) ? [...getPath(doc, k)] : [];
      if (!cur.includes(v)) cur.push(v);
      setPath(doc, k, cur);
    }
  }
  if (update.$pull) {
    for (const [k, v] of Object.entries(update.$pull)) {
      const cur = Array.isArray(getPath(doc, k)) ? getPath(doc, k) : [];
      setPath(doc, k, cur.filter((x) => x !== v));
    }
  }
  delete doc.__isNew;
  return doc;
}

function makeQuery(store, getRows, mode = 'find', filter = {}) {
  let sortSpec = null;
  let limitNum = null;
  const exec = async () => {
    let rows = getRows().filter((d) => matchesQuery(d, filter));
    if (sortSpec) {
      const [sk, sd] = Object.entries(sortSpec)[0];
      rows = [...rows].sort((a, b) => {
        const av = a[sk] instanceof Date ? a[sk].getTime() : (a[sk] || 0);
        const bv = b[sk] instanceof Date ? b[sk].getTime() : (b[sk] || 0);
        return sd < 0 ? bv - av : av - bv;
      });
    }
    if (limitNum !== null) rows = rows.slice(0, limitNum);
    if (mode === 'findOne') return rows[0] ? wrapDoc(store, rows[0]) : null;
    return rows.map((r) => wrapDoc(store, r));
  };
  const q = {
    select() { return q; },
    sort(spec) { sortSpec = spec; return q; },
    limit(n) { limitNum = n; return q; },
    lean() {
      return exec().then((res) => (Array.isArray(res) ? res.map((d) => d.toObject()) : res ? res.toObject() : null));
    },
    then(onFulfilled, onRejected) {
      return exec().then(onFulfilled, onRejected);
    }
  };
  return q;
}

function wrapDoc(store, raw) {
  if (!raw) return null;
  const wrapper = {
    ...raw,
    toObject() { return clone(raw); },
    markModified() {},
    async save() {
      for (const [k, v] of Object.entries(wrapper)) {
        if (typeof v !== 'function' && k !== '__col') raw[k] = clone(v);
      }
      return wrapper;
    }
  };
  return wrapper;
}

function createFakeModel(store, name) {
  if (!store[name]) store[name] = [];
  let seq = 1;
  let nameHash = 0;
  for (let i = 0; i < name.length; i += 1) {
    nameHash = (nameHash * 31 + name.charCodeAt(i)) & 0xffffff;
  }
  const prefix = nameHash.toString(16).padStart(6, '0');
  const nextId = () => `${prefix}${Date.now().toString(16).slice(-12).padStart(12, '0')}${(seq++).toString(16).padStart(6, '0')}`;
  return {
    modelName: name,
    db: { readyState: 1 },
    find(filter = {}) {
      return makeQuery(store, () => store[name], 'find', filter);
    },
    findOne(filter = {}) {
      return makeQuery(store, () => store[name], 'findOne', filter);
    },
    findById(id) {
      return makeQuery(store, () => store[name], 'findOne', { _id: String(id) });
    },
    async exists(filter = {}) {
      return store[name].some((d) => matchesQuery(d, filter)) ? { _id: 'exists' } : null;
    },
    async countDocuments(filter = {}) {
      return store[name].filter((d) => matchesQuery(d, filter)).length;
    },
    async create(doc) {
      const saved = { _id: doc._id ? String(doc._id) : nextId(), createdAt: new Date(), updatedAt: new Date(), ...clone(doc) };
      store[name].push(saved);
      return wrapDoc(store, saved);
    },
    async updateOne(filter, update, opts = {}) {
      let doc = store[name].find((d) => matchesQuery(d, filter));
      if (!doc && opts.upsert) {
        doc = { _id: nextId(), createdAt: new Date(), updatedAt: new Date(), __isNew: true, ...clone(filter) };
        applyUpdate(doc, update);
        store[name].push(doc);
        return { matchedCount: 0, modifiedCount: 0, upsertedCount: 1 };
      }
      if (!doc) return { matchedCount: 0, modifiedCount: 0, upsertedCount: 0 };
      applyUpdate(doc, update);
      return { matchedCount: 1, modifiedCount: 1, upsertedCount: 0 };
    },
    async updateMany(filter, update) {
      let count = 0;
      for (const d of store[name]) {
        if (matchesQuery(d, filter)) {
          applyUpdate(d, update);
          count += 1;
        }
      }
      return { matchedCount: count, modifiedCount: count };
    },
    findOneAndUpdate(filter, update, opts = {}) {
      const run = async () => {
        let doc = store[name].find((d) => matchesQuery(d, filter));
        if (!doc && opts.upsert) {
          doc = { _id: nextId(), createdAt: new Date(), updatedAt: new Date(), __isNew: true };
          applyUpdate(doc, { $set: filter });
          applyUpdate(doc, update);
          store[name].push(doc);
        } else if (doc) {
          applyUpdate(doc, update);
        }
        return doc ? wrapDoc(store, doc) : null;
      };
      const q = {
        lean() { return run().then((r) => (r ? r.toObject() : null)); },
        then(res, rej) { return run().then(res, rej); }
      };
      return q;
    },
    async findOneAndDelete(filter) {
      const idx = store[name].findIndex((d) => matchesQuery(d, filter));
      if (idx === -1) return null;
      const [removed] = store[name].splice(idx, 1);
      return wrapDoc(store, removed);
    },
    async deleteOne(filter) {
      const idx = store[name].findIndex((d) => matchesQuery(d, filter));
      if (idx === -1) return { deletedCount: 0 };
      store[name].splice(idx, 1);
      return { deletedCount: 1 };
    },
    async deleteMany(filter) {
      const before = store[name].length;
      store[name] = store[name].filter((d) => !matchesQuery(d, filter));
      return { deletedCount: before - store[name].length };
    }
  };
}

function createFakeExpress() {
  function Router() {
    const routes = [];
    const register = (method, routePath, ...handlers) => {
      routes.push({ method: method.toUpperCase(), path: routePath, handlers });
    };
    const router = {
      routes,
      get: (p, ...h) => register('GET', p, ...h),
      post: (p, ...h) => register('POST', p, ...h),
      put: (p, ...h) => register('PUT', p, ...h),
      patch: (p, ...h) => register('PATCH', p, ...h),
      delete: (p, ...h) => register('DELETE', p, ...h),
      async invoke(method, routePath, req = {}) {
        const entry = routes.find((r) => r.method === method.toUpperCase() && r.path === routePath);
        assert.ok(entry, `Route not found: ${method} ${routePath}`);
        const resState = { statusCode: 200, body: null };
        const res = {
          status(code) { resState.statusCode = code; return res; },
          json(payload) { resState.body = payload; return res; },
          send(payload) { resState.body = payload; return res; },
          setHeader() {}
        };
        const fullReq = {
          params: {},
          query: {},
          body: {},
          headers: {},
          ...req
        };
        const finalHandler = entry.handlers[entry.handlers.length - 1];
        let nextErr = null;
        await finalHandler(fullReq, res, (err) => { nextErr = err; });
        if (nextErr) throw nextErr;
        return resState;
      }
    };
    return router;
  }
  return { Router };
}

function createPrivacyTestEnv() {
  const store = {};
  const broadcasts = [];
  const directEmits = [];
  const originalLoad = Module._load;

  function FakeSchema(def) {
    this.def = def;
    this.indexes = [];
  }
  FakeSchema.Types = { Mixed: Object };
  FakeSchema.prototype.index = function index(spec, opts) { this.indexes.push({ spec, opts }); };
  FakeSchema.prototype.pre = function pre() {};

  const fakeModels = {};
  const mongooseStub = {
    Schema: FakeSchema,
    models: fakeModels,
    model(name) {
      if (!fakeModels[name]) fakeModels[name] = createFakeModel(store, name);
      return fakeModels[name];
    }
  };

  const fakeExpress = createFakeExpress();
  const fakeSocket = {
    attachSocketServer() {},
    getIo() { return null; },
    isUserOnline() { return false; },
    isUserViewingChat() { return false; },
    getOnlineUserIds() { return []; },
    emitToUser(ids, event, payload) { directEmits.push({ ids, event, payload }); return true; },
    emitToChat() { return true; },
    emitToLiveRoom() { return true; },
    emitBroadcast(event, payload) { broadcasts.push({ event, payload }); return true; }
  };

  const noopMiddleware = (req, res, next) => next();
  Module._load = function patchedLoad(request, parent, isMain) {
    if (request === 'mongoose') return mongooseStub;
    if (request === 'express') return fakeExpress;
    if (request === 'bcryptjs') return { async compare() { return true; }, async hash() { return 'hash'; } };
    if (request === 'jsonwebtoken') return { sign() { return 'tok'; }, verify() { return {}; } };
    if (request === 'firebase-admin') return { apps: [], initializeApp() {}, messaging() { return { async send() {} }; } };
    if (request === 'cloudinary') return { v2: { config() {}, uploader: { async destroy() { return { result: 'ok' }; } } } };
    if (request === '../realtime/socketServer' || request === './realtime/socketServer') return fakeSocket;
    if (request === '../middleware/auth') {
      return { requireAuth: noopMiddleware, requireEmailVerified: noopMiddleware, verifyChallengeToken() { return {}; }, signAuthToken() { return 'tok'; } };
    }
    if (request === '../middleware/rateLimiters') {
      return { postRateLimiter: noopMiddleware, commentRateLimiter: noopMiddleware, chatMessageRateLimiter: noopMiddleware };
    }
    if (request === '../config/firebase') return { admin: null, hasServiceAccount: false };
    return originalLoad.call(this, request, parent, isMain);
  };

  try {
    for (const key of Object.keys(require.cache)) {
      if (key.startsWith(srcRoot)) delete require.cache[key];
    }

    const models = require(path.join(srcRoot, 'models/index.js'));
    const privacy = require(path.join(srcRoot, 'utils/privacy.js'));
    const moderation = require(path.join(srcRoot, 'utils/moderation.js'));
    const notifService = require(path.join(srcRoot, 'services/notificationService.js'));
    const usersRouter = require(path.join(srcRoot, 'routes/users.js'));
    const friendsRouter = require(path.join(srcRoot, 'routes/friends.js'));
    const chatsRouter = require(path.join(srcRoot, 'routes/chats.js'));
    const feedRouter = require(path.join(srcRoot, 'routes/feed.js'));
    const postsRouter = require(path.join(srcRoot, 'routes/posts.js'));
    const safetyRouter = require(path.join(srcRoot, 'routes/safety.js'));
    const statusRouter = require(path.join(srcRoot, 'routes/status.js'));
    const commentsRouter = require(path.join(srcRoot, 'routes/comments.js'));
    const videosRouter = require(path.join(srcRoot, 'routes/videos.js'));
    const reelsRouter = require(path.join(srcRoot, 'routes/reels.js'));

    return {
      store,
      models,
      privacy,
      moderation,
      notifService,
      broadcasts,
      directEmits,
      routers: { usersRouter, friendsRouter, chatsRouter, feedRouter, postsRouter, safetyRouter, statusRouter, commentsRouter, videosRouter, reelsRouter }
    };
  } finally {
    Module._load = originalLoad;
  }
}

async function seedAccounts(env) {
  const mkUser = (userId, displayName, overrides = {}) => ({
    userId,
    username: userId,
    displayName,
    accountStatus: 'active',
    privacyPosts: 'Everyone',
    privacyFollow: 'Everyone',
    privacyMessage: 'Everyone',
    privacyFriends: 'Everyone',
    searchableByUsername: true,
    blockedUsers: [],
    mutedUsers: [],
    following: [],
    followers: [],
    followingCount: 0,
    followersCount: 0,
    notifFollowingPosts: true,
    notifPush: true,
    ...overrides
  });

  const A = await env.models.User.create(mkUser('user_a', 'Alice'));
  const B = await env.models.User.create(mkUser('user_b', 'Bob Stranger'));
  const C = await env.models.User.create(mkUser('user_c', 'Carol Friend'));
  const D = await env.models.User.create(mkUser('user_d', 'Dan FoF'));

  // C is mutual friend with A; D is mutual friend with C (so D is FoF of A, B is stranger)
  await env.models.Friendship.create({
    pairKey: env.privacy.buildPairKey('user_a', 'user_c'),
    userIds: ['user_a', 'user_c'],
    user1Id: 'user_a',
    user2Id: 'user_c'
  });
  await env.models.Friendship.create({
    pairKey: env.privacy.buildPairKey('user_c', 'user_d'),
    userIds: ['user_c', 'user_d'],
    user1Id: 'user_c',
    user2Id: 'user_d'
  });

  // B follows A one-way (must NOT grant Friends access!)
  await env.models.UserFollow.create({ userId: 'user_b', targetUserId: 'user_a', targetName: 'Alice' });
  await env.models.UserFollow.create({ userId: 'user_c', targetUserId: 'user_a', targetName: 'Alice' });
  await env.models.UserFollow.create({ userId: 'user_a', targetUserId: 'user_c', targetName: 'Carol Friend' });
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { following: ['user_c'], followers: ['user_b', 'user_c'], followingCount: 1, followersCount: 2 } });
  await env.models.User.updateOne({ userId: 'user_b' }, { $set: { following: ['user_a'], followingCount: 1 } });
  await env.models.User.updateOne({ userId: 'user_c' }, { $set: { following: ['user_a'], followers: ['user_a'], followingCount: 1, followersCount: 1 } });

  return { A: A.toObject(), B: B.toObject(), C: C.toObject(), D: D.toObject() };
}

test('new user privacy defaults and Friends of Friends normalization', () => {
  const env = createPrivacyTestEnv();
  assert.equal(env.moderation.normalizePostPrivacy('Friends of Friends'), 'Friends of Friends');
  assert.equal(env.moderation.normalizePostPrivacy('fof'), 'Friends of Friends');
  assert.equal(env.moderation.normalizePostPrivacy('Friends Only'), 'Friends Only');
  assert.equal(env.moderation.normalizePostPrivacy('Only Me'), 'Only Me');
  assert.equal(env.moderation.normalizePostPrivacy('Everyone'), 'Public');

  const userSchema = env.models.User.db && fs.readFileSync(path.join(srcRoot, 'models/User.js'), 'utf8');
  assert.match(userSchema, /privacyPosts:\s*\{[^}]*default:\s*'Everyone'/);
  assert.match(userSchema, /privacyFollow:\s*\{[^}]*default:\s*'Everyone'/);
  assert.match(userSchema, /privacyMessage:\s*\{[^}]*default:\s*'Everyone'/);
  assert.match(userSchema, /privacyFriends:\s*\{[^}]*default:\s*'Everyone'/);
});

test('two-account posts privacy: Friends Only & Friends of Friends enforced across feed, profile, interactions, and notifications', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C, D } = await seedAccounts(env);

  // Account A creates Friends Only post and Friends of Friends post
  const friendsPostRes = await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a',
    user: A,
    body: { content: 'Secret friends post', privacy: 'Friends Only' }
  });
  assert.equal(friendsPostRes.statusCode, 201);
  const friendsPostId = friendsPostRes.body.post.id;

  // Non-public post must NOT trigger global broadcast
  assert.equal(env.broadcasts.length, 0);
  // Direct socket event only goes to C (mutual friend), NOT B (one-way follower)
  const sentIds = env.directEmits.flatMap((e) => e.ids);
  assert.ok(sentIds.includes('user_c'));
  assert.ok(!sentIds.includes('user_b'));

  // Wait briefly for fire-and-forget notification promise
  await new Promise((r) => setTimeout(r, 20));
  const notifsForB = env.store.UserNotification.filter((n) => n.userId === 'user_b');
  const notifsForC = env.store.UserNotification.filter((n) => n.userId === 'user_c');
  assert.equal(notifsForB.length, 0, 'Stranger follower B must not get notified about Friends Only post');
  assert.equal(notifsForC.length, 1, 'Mutual friend C must get notified about Friends Only post');

  const fofPostRes = await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a',
    user: A,
    body: { content: 'FoF post', privacy: 'Friends of Friends' }
  });
  assert.equal(fofPostRes.statusCode, 201);
  const fofPostId = fofPostRes.body.post.id;
  assert.equal(fofPostRes.body.post.privacy, 'Friends of Friends');

  // Feed visibility
  const bFeed = await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_b', user: B });
  const cFeed = await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_c', user: C });
  const dFeed = await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_d', user: D });
  assert.equal(bFeed.body.posts.length, 0, 'Stranger B must see neither post in Home');
  assert.equal(cFeed.body.posts.length, 2, 'Friend C must see both posts in Home');
  assert.deepEqual(dFeed.body.posts.map((p) => p.id), [fofPostId], 'FoF D must see only FoF post');

  // Profile visibility
  const bProf = await env.routers.usersRouter.invoke('GET', '/:userId/profile', { userId: 'user_b', user: B, params: { userId: 'user_a' } });
  const cProf = await env.routers.usersRouter.invoke('GET', '/:userId/profile', { userId: 'user_c', user: C, params: { userId: 'user_a' } });
  const dProf = await env.routers.usersRouter.invoke('GET', '/:userId/profile', { userId: 'user_d', user: D, params: { userId: 'user_a' } });
  assert.equal(bProf.body.posts.length, 0);
  assert.equal(cProf.body.posts.length, 2);
  assert.equal(dProf.body.posts.length, 1);
  assert.equal(dProf.body.posts[0].id, fofPostId);

  // Stranger B blocked from liking, commenting, reading comments, saving, and sharing Friends Only post
  const bLike = await env.routers.feedRouter.invoke('POST', '/posts/:postId/like', { userId: 'user_b', user: B, params: { postId: friendsPostId } });
  const bComment = await env.routers.feedRouter.invoke('POST', '/posts/:postId/comments', { userId: 'user_b', user: B, params: { postId: friendsPostId }, body: { text: 'Sneaking in' } });
  const bReadComments = await env.routers.feedRouter.invoke('GET', '/posts/:postId/comments', { userId: 'user_b', user: B, params: { postId: friendsPostId } });
  const bSave = await env.routers.feedRouter.invoke('POST', '/posts/:postId/save', { userId: 'user_b', user: B, params: { postId: friendsPostId } });
  const bSaveAlt = await env.routers.postsRouter.invoke('POST', '/:id/save', { userId: 'user_b', user: B, params: { id: friendsPostId } });
  const bShare = await env.routers.feedRouter.invoke('POST', '/posts/:postId/share', { userId: 'user_b', user: B, params: { postId: friendsPostId } });
  assert.equal(bLike.statusCode, 403);
  assert.equal(bComment.statusCode, 403);
  assert.equal(bReadComments.statusCode, 403);
  assert.equal(bSave.statusCode, 403);
  assert.equal(bSaveAlt.statusCode, 403);
  assert.equal(bShare.statusCode, 403);

  // Friend C CAN like & save
  const cLike = await env.routers.feedRouter.invoke('POST', '/posts/:postId/like', { userId: 'user_c', user: C, params: { postId: friendsPostId } });
  assert.equal(cLike.statusCode, 200);
});

test('two-account messaging, follow/request, friends list, and searchability privacy enforcement', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C, D } = await seedAccounts(env);

  // 1) A sets messages to No One
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyMessage: 'No One', privacy: { whoCanSeePosts: 'Everyone', whoCanMessage: 'No One' } } });
  const bStartNoOne = await env.routers.chatsRouter.invoke('POST', '/start', { userId: 'user_b', user: B, body: { peerId: 'user_a' } });
  const cStartNoOne = await env.routers.chatsRouter.invoke('POST', '/start', { userId: 'user_c', user: C, body: { peerId: 'user_a' } });
  assert.equal(bStartNoOne.statusCode, 403);
  assert.equal(cStartNoOne.statusCode, 403);

  // 2) A sets messages to Friends -> B (one-way follower) blocked, C (mutual friend) allowed
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyMessage: 'Friends', privacy: { whoCanSeePosts: 'Everyone', whoCanMessage: 'Friends' } } });
  const bStartFriends = await env.routers.chatsRouter.invoke('POST', '/start', { userId: 'user_b', user: B, body: { peerId: 'user_a' } });
  const cStartFriends = await env.routers.chatsRouter.invoke('POST', '/start', { userId: 'user_c', user: C, body: { peerId: 'user_a' } });
  assert.equal(bStartFriends.statusCode, 403);
  assert.equal(cStartFriends.statusCode, 200);

  // Direct send on an existing thread still checks privacyMessage
  const dmKeyAB = `dm_${['user_a', 'user_b'].sort().join('__')}`;
  await env.models.ChatThread.create({ chatId: dmKeyAB, participantIds: ['user_a', 'user_b'], isGroup: false });
  const bSend = await env.routers.chatsRouter.invoke('POST', '/:chatId/messages', {
    userId: 'user_b',
    user: B,
    params: { chatId: dmKeyAB },
    body: { text: 'Can I bypass?' }
  });
  assert.equal(bSend.statusCode, 403);

  // 3) A sets friends list to Only Me
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyFriends: 'Only Me' } });
  const cFriendsOnlyMe = await env.routers.usersRouter.invoke('GET', '/:userId/friends', { userId: 'user_c', user: C, params: { userId: 'user_a' } });
  const aFriendsSelf = await env.routers.usersRouter.invoke('GET', '/:userId/friends', { userId: 'user_a', user: A, params: { userId: 'user_a' } });
  const bProfileOnlyMe = await env.routers.usersRouter.invoke('GET', '/:userId/profile', { userId: 'user_b', user: B, params: { userId: 'user_a' } });
  assert.equal(cFriendsOnlyMe.statusCode, 403);
  assert.equal(aFriendsSelf.statusCode, 200);
  assert.equal(bProfileOnlyMe.body.canSeeFriendsList, false);
  assert.equal(bProfileOnlyMe.body.friendsCount, 0);
  assert.equal(bProfileOnlyMe.body.previewFriends.length, 0);

  // Friends list set to Friends -> B denied, C allowed
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyFriends: 'Friends' } });
  const bFriendsList = await env.routers.usersRouter.invoke('GET', '/:userId/friends', { userId: 'user_b', user: B, params: { userId: 'user_a' } });
  const cFriendsList = await env.routers.usersRouter.invoke('GET', '/:userId/friends', { userId: 'user_c', user: C, params: { userId: 'user_a' } });
  assert.equal(bFriendsList.statusCode, 403);
  assert.equal(cFriendsList.statusCode, 200);

  // 4) A sets privacyFollow to Friends of Friends -> B blocked, D allowed
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyFollow: 'Friends of Friends' } });
  const bReq = await env.routers.friendsRouter.invoke('POST', '/requests', { userId: 'user_b', user: B, body: { targetUserId: 'user_a' } });
  const bAdd = await env.routers.friendsRouter.invoke('POST', '/add', { userId: 'user_b', user: B, body: { targetUserId: 'user_a' } });
  const bFollow = await env.routers.usersRouter.invoke('POST', '/:targetId/follow', { userId: 'user_b', user: B, params: { targetId: 'user_a' } });
  const dReq = await env.routers.friendsRouter.invoke('POST', '/requests', { userId: 'user_d', user: D, body: { targetUserId: 'user_a' } });
  assert.equal(bReq.statusCode, 403);
  assert.equal(bAdd.statusCode, 403);
  assert.equal(bFollow.statusCode, 403);
  assert.equal(dReq.statusCode, 200);

  // 5) searchableByUsername = false hides A from /public for B, keeps for self
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { searchableByUsername: false } });
  const bPublic = await env.routers.usersRouter.invoke('GET', '/public', { userId: 'user_b', user: B });
  const aPublic = await env.routers.usersRouter.invoke('GET', '/public', { userId: 'user_a', user: A });
  assert.ok(!bPublic.body.users.some((u) => u.userId === 'user_a'));
  assert.ok(aPublic.body.users.some((u) => u.userId === 'user_a'));
});

test('blocking cleans up relationships and blocks reads, interactions, notifications, and presence', async () => {
  const env = createPrivacyTestEnv();
  const { A, C } = await seedAccounts(env);

  const dmKeyAC = `dm_${['user_a', 'user_c'].sort().join('__')}`;
  await env.models.ChatThread.create({ chatId: dmKeyAC, participantIds: ['user_a', 'user_c'], isGroup: false });
  await env.models.FriendRequest.create({ senderId: 'user_c', receiverId: 'user_a', status: 'pending' });
  const statusA = await env.models.Status.create({ authorId: 'user_a', text: 'Hi', mediaType: 'text', expiresAt: new Date(Date.now() + 60000) });
  const reelA = await env.models.VideoReel.create({ authorId: 'user_a', title: 'Reel', visibility: 'public' });
  const postA = await env.models.Post.create({ authorId: 'user_a', content: 'Public post', privacy: 'Public', visibility: 'public' });
  const commentC = await env.models.Comment.create({ parentType: 'post', parentId: String(postA._id), authorId: 'user_c', text: 'Old comment' });
  await env.models.UserNotification.create({ userId: 'user_a', actorId: 'user_c', title: 'From C', body: 'hi' });

  // A blocks C
  const blockRes = await env.routers.usersRouter.invoke('POST', '/:id/block', {
    userId: 'user_a',
    user: A,
    params: { id: 'user_c' }
  });
  assert.equal(blockRes.statusCode, 200);

  // Friendship, follows both ways, and pending requests removed
  assert.equal(await env.models.Friendship.exists({ pairKey: env.privacy.buildPairKey('user_a', 'user_c') }), null);
  assert.equal(await env.models.UserFollow.exists({ userId: 'user_a', targetUserId: 'user_c' }), null);
  assert.equal(await env.models.UserFollow.exists({ userId: 'user_c', targetUserId: 'user_a' }), null);
  assert.equal(await env.models.FriendRequest.exists({ senderId: 'user_c', receiverId: 'user_a' }), null);

  // C cannot read profile, friends, DM history, send DM, view status, share reel, react to comment, or find A
  const cProf = await env.routers.usersRouter.invoke('GET', '/:userId/profile', { userId: 'user_c', user: C, params: { userId: 'user_a' } });
  const cReadDm = await env.routers.chatsRouter.invoke('GET', '/:chatId/messages', { userId: 'user_c', user: C, params: { chatId: dmKeyAC } });
  const cSendDm = await env.routers.chatsRouter.invoke('POST', '/:chatId/messages', { userId: 'user_c', user: C, params: { chatId: dmKeyAC }, body: { text: 'hey' } });
  const cStatus = await env.routers.statusRouter.invoke('POST', '/:id/view', { userId: 'user_c', user: C, params: { id: String(statusA._id) } });
  const cShareReel = await env.routers.videosRouter.invoke('POST', '/:videoId/share', { userId: 'user_c', user: C, params: { videoId: String(reelA._id) } });
  const aReactC = await env.routers.commentsRouter.invoke('POST', '/:id/react', { userId: 'user_a', user: A, params: { id: String(commentC._id) }, body: { emoji: '👍' } });
  const cPublic = await env.routers.usersRouter.invoke('GET', '/public', { userId: 'user_c', user: C });
  const aNotifs = await env.routers.safetyRouter.invoke('GET', '/notifications', { userId: 'user_a', user: A });

  assert.equal(cProf.statusCode, 403);
  assert.equal(cReadDm.statusCode, 403);
  assert.equal(cSendDm.statusCode, 403);
  assert.equal(cStatus.statusCode, 403);
  assert.equal(cShareReel.statusCode, 403);
  assert.equal(aReactC.statusCode, 403);
  assert.ok(!cPublic.body.users.some((u) => u.userId === 'user_a'));
  assert.equal(aNotifs.body.notifications.length, 0);

  // Socket presence must not globally broadcast user:presence
  const socketSrc = fs.readFileSync(path.join(srcRoot, 'realtime/socketServer.js'), 'utf8');
  assert.equal(socketSrc.includes("io.emit('user:presence'"), false);
  assert.equal(socketSrc.includes('emitPresenceToAllowedUsers'), true);
});

test('reel upload privacy, account-level privacyPosts override, new-counts, and stories privacy', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C, D } = await seedAccounts(env);

  // 1) A sets privacyReels = 'Friends Only' and uploads a reel without explicit body.privacy
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyReels: 'Friends Only' } });
  const aUpdated = (await env.models.User.findOne({ userId: 'user_a' }).lean());
  env.broadcasts.length = 0;
  env.directEmits.length = 0;

  const reelRes = await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a',
    user: aUpdated,
    body: { title: 'Friends only reel', caption: 'Private clip' }
  });
  assert.equal(reelRes.statusCode, 201);
  assert.equal(reelRes.body.video.privacy, 'Friends Only');
  assert.equal(env.broadcasts.length, 0, 'Friends Only reel must not broadcast globally');
  const reelEmitIds = env.directEmits.flatMap((e) => e.ids);
  assert.ok(reelEmitIds.includes('user_c'), 'Friend C should receive reel event');
  assert.ok(!reelEmitIds.includes('user_b'), 'Stranger follower B must not receive reel event');

  // 2) A creates a Public post, then later switches account-level privacyPosts to 'Friends Only'
  const pubPost = await env.models.Post.create({
    authorId: 'user_a',
    content: 'Older public post',
    privacy: 'Public',
    postPrivacy: 'Public',
    visibility: 'public'
  });
  await env.models.SavedPost.create({ userId: 'user_b', postId: String(pubPost._id) });
  await env.models.User.updateOne(
    { userId: 'user_a' },
    { $set: { privacyPosts: 'Friends Only', privacy: { whoCanSeePosts: 'Friends Only', whoCanMessage: 'Everyone' } } }
  );

  // Stranger B blocked on profile, saved, like, comment, save, share
  const bProfile = await env.routers.usersRouter.invoke('GET', '/:userId/profile', {
    userId: 'user_b', user: B, params: { userId: 'user_a' }
  });
  const bSaved = await env.routers.feedRouter.invoke('GET', '/saved', { userId: 'user_b', user: B });
  const bLike = await env.routers.feedRouter.invoke('POST', '/posts/:postId/like', {
    userId: 'user_b', user: B, params: { postId: String(pubPost._id) }
  });
  const bComment = await env.routers.feedRouter.invoke('POST', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: String(pubPost._id) }, body: { text: 'Nope' }
  });
  assert.equal(bProfile.body.posts.length, 0, 'Account privacyPosts must hide older public posts on profile');
  assert.equal(bSaved.body.posts.length, 0, 'Account privacyPosts must hide older public posts in saved');
  assert.equal(bLike.statusCode, 403, 'Account privacyPosts must block stranger like');
  assert.equal(bComment.statusCode, 403, 'Account privacyPosts must block stranger comment');

  // Friend C CAN still access profile, like
  const cProfile = await env.routers.usersRouter.invoke('GET', '/:userId/profile', {
    userId: 'user_c', user: C, params: { userId: 'user_a' }
  });
  const cLike = await env.routers.feedRouter.invoke('POST', '/posts/:postId/like', {
    userId: 'user_c', user: C, params: { postId: String(pubPost._id) }
  });
  assert.equal(cProfile.body.posts.length, 1);
  assert.equal(cLike.statusCode, 200);

  // 3) new-counts respects account privacyPosts & privacyReels
  const bCounts = await env.routers.feedRouter.invoke('GET', '/new-counts', { userId: 'user_b', user: B });
  const cCounts = await env.routers.feedRouter.invoke('GET', '/new-counts', { userId: 'user_c', user: C });
  const dCounts = await env.routers.feedRouter.invoke('GET', '/new-counts', { userId: 'user_d', user: D });
  assert.equal(bCounts.body.newPosts, 0);
  assert.equal(bCounts.body.newReels, 0);
  assert.equal(dCounts.body.newPosts, 0);
  assert.equal(dCounts.body.newReels, 0);
  assert.equal(cCounts.body.newPosts, 1);
  assert.equal(cCounts.body.newReels, 1);

  // 4) Legacy /stories endpoint respects privacyStatus
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyStatus: 'Friends Only' } });
  await env.models.Story.create({ authorId: 'user_a', caption: 'Friends story', visibility: 'public' });
  const bStories = await env.routers.feedRouter.invoke('GET', '/stories', { userId: 'user_b', user: B });
  const cStories = await env.routers.feedRouter.invoke('GET', '/stories', { userId: 'user_c', user: C });
  assert.equal(bStories.body.stories.length, 0);
  assert.equal(cStories.body.stories.length, 1);
});

test('two-account reels feed, for-you feed, and reel comment like/react enforce privacy settings', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C, D } = await seedAccounts(env);

  // Public reel visible to B (stranger), C (friend), D (FoF) in both / and /for-you
  const pubReel = await env.models.VideoReel.create({
    authorId: 'user_a',
    title: 'Public reel',
    privacy: 'Public',
    visibility: 'public'
  });
  // Friends of Friends reel visible to C & D, hidden from B
  const fofReel = await env.models.VideoReel.create({
    authorId: 'user_a',
    title: 'FoF reel',
    privacy: 'Friends of Friends',
    visibility: 'public'
  });
  // Friends Only reel visible only to C (and owner A)
  const friendsReel = await env.models.VideoReel.create({
    authorId: 'user_a',
    title: 'Friends reel',
    privacy: 'Friends Only',
    visibility: 'public'
  });

  const bVideos = await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_b', user: B });
  const cVideos = await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_c', user: C });
  const dVideos = await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_d', user: D });
  assert.deepEqual(bVideos.body.videos.map((v) => v.id), [String(pubReel._id)]);
  assert.equal(cVideos.body.videos.length, 3);
  assert.equal(dVideos.body.videos.length, 2);
  assert.ok(dVideos.body.videos.some((v) => v.id === String(fofReel._id)));
  assert.ok(!dVideos.body.videos.some((v) => v.id === String(friendsReel._id)));

  const bForYou = await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_b', user: B });
  const cForYou = await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_c', user: C });
  const dForYou = await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_d', user: D });
  assert.deepEqual(bForYou.body.videos.map((v) => v.id), [String(pubReel._id)]);
  assert.equal(cForYou.body.videos.length, 3);
  assert.equal(dForYou.body.videos.length, 2);

  // Comment on Friends Only reel: stranger B cannot like or react; friend C can
  const reelComment = await env.models.Comment.create({
    parentType: 'video',
    parentId: String(friendsReel._id),
    authorId: 'user_c',
    text: 'Nice clip!'
  });
  const bLikeComment = await env.routers.feedRouter.invoke('POST', '/comments/:commentId/like', {
    userId: 'user_b',
    user: B,
    params: { commentId: String(reelComment._id) }
  });
  const bReactComment = await env.routers.commentsRouter.invoke('POST', '/:id/react', {
    userId: 'user_b',
    user: B,
    params: { id: String(reelComment._id) },
    body: { emoji: '👍' }
  });
  const cLikeComment = await env.routers.feedRouter.invoke('POST', '/comments/:commentId/like', {
    userId: 'user_c',
    user: C,
    params: { commentId: String(reelComment._id) }
  });
  const cReactComment = await env.routers.commentsRouter.invoke('POST', '/:id/react', {
    userId: 'user_c',
    user: C,
    params: { id: String(reelComment._id) },
    body: { emoji: '👍' }
  });
  assert.equal(bLikeComment.statusCode, 403);
  assert.equal(bReactComment.statusCode, 403);
  assert.equal(cLikeComment.statusCode, 200);
  assert.equal(cReactComment.statusCode, 200);

  // Account-level privacyReels = 'Friends' immediately hides even older Public reel from B and D
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyReels: 'Friends' } });
  const bAfter = await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_b', user: B });
  const dAfter = await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_d', user: D });
  const cAfter = await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_c', user: C });
  const aAfter = await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_a', user: A });
  assert.equal(bAfter.body.videos.length, 0);
  assert.equal(dAfter.body.videos.length, 0);
  assert.equal(cAfter.body.videos.length, 3);
  assert.equal(aAfter.body.videos.length, 3);
});

test('reporting private posts, reels, and comments is blocked for unauthorized viewers', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C } = await seedAccounts(env);

  const privatePost = await env.models.Post.create({
    authorId: 'user_a',
    authorName: 'Alice',
    content: 'Friends only post',
    privacy: 'Friends Only',
    postPrivacy: 'Friends Only',
    visibility: 'public'
  });
  const privateReel = await env.models.VideoReel.create({
    authorId: 'user_a',
    authorName: 'Alice',
    title: 'Friends only reel',
    privacy: 'Friends Only',
    visibility: 'public'
  });
  const privateComment = await env.models.Comment.create({
    parentType: 'post',
    parentId: String(privatePost._id),
    authorId: 'user_c',
    text: 'Friends comment'
  });

  // B (stranger) must receive 403 trying to report any of them
  const bReportPost = await env.routers.postsRouter.invoke('POST', '/:id/report', {
    userId: 'user_b',
    user: B,
    params: { id: String(privatePost._id) },
    body: { reason: 'Spam' }
  });
  const bReportReel = await env.routers.reelsRouter.invoke('POST', '/:id/report', {
    userId: 'user_b',
    user: B,
    params: { id: String(privateReel._id) },
    body: { reason: 'Spam' }
  });
  const bReportComment = await env.routers.commentsRouter.invoke('POST', '/:id/report', {
    userId: 'user_b',
    user: B,
    params: { id: String(privateComment._id) },
    body: { reason: 'Harassment' }
  });
  assert.equal(bReportPost.statusCode, 403);
  assert.equal(bReportReel.statusCode, 403);
  assert.equal(bReportComment.statusCode, 403);

  // C (friend) CAN report the post and reel they can view
  const cReportPost = await env.routers.postsRouter.invoke('POST', '/:id/report', {
    userId: 'user_c',
    user: C,
    params: { id: String(privatePost._id) },
    body: { reason: 'Spam' }
  });
  const cReportReel = await env.routers.reelsRouter.invoke('POST', '/:id/report', {
    userId: 'user_c',
    user: C,
    params: { id: String(privateReel._id) },
    body: { reason: 'Spam' }
  });
  assert.equal(cReportPost.statusCode, 201);
  assert.equal(cReportReel.statusCode, 201);
});

test('separate likes and comments per post and reel (3 posts + 2 reels isolation)', async () => {
  const env = createPrivacyTestEnv();
  const { A, B } = await seedAccounts(env);

  const p1 = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Post 1', privacy: 'Public' }
  })).body.post;
  const p2 = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Post 2', privacy: 'Public' }
  })).body.post;
  const p3 = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Post 3', privacy: 'Public' }
  })).body.post;

  const r1 = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Reel 1', caption: 'Reel 1', privacy: 'Public' }
  })).body.video;
  const r2 = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Reel 2', caption: 'Reel 2', privacy: 'Public' }
  })).body.video;

  // Like only post 2 and reel 1
  const likeP2 = await env.routers.feedRouter.invoke('POST', '/posts/:postId/like', {
    userId: 'user_b', user: B, params: { postId: p2.id }
  });
  const likeR1 = await env.routers.videosRouter.invoke('POST', '/:videoId/like', {
    userId: 'user_b', user: B, params: { videoId: r1.id }
  });
  assert.equal(likeP2.statusCode, 200);
  assert.equal(likeR1.statusCode, 200);

  // Comment "A" post 1, "B" post 3, "C" reel 2
  const cA = await env.routers.feedRouter.invoke('POST', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: p1.id }, body: { text: 'A' }
  });
  const cB = await env.routers.feedRouter.invoke('POST', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: p3.id }, body: { text: 'B' }
  });
  const cC = await env.routers.videosRouter.invoke('POST', '/:videoId/comments', {
    userId: 'user_b', user: B, params: { videoId: r2.id }, body: { text: 'C' }
  });
  assert.equal(cA.statusCode, 201);
  assert.equal(cB.statusCode, 201);
  assert.equal(cC.statusCode, 201);
  assert.equal(cC.body.comment.text, 'C');
  assert.equal(cC.body.comment.parentType, 'video');
  assert.equal(cC.body.comment.parentId, r2.id);

  // Verify liked IDs do not leak across posts or reels
  const prefs = (await env.routers.feedRouter.invoke('GET', '/me/preferences', {
    userId: 'user_b', user: B
  })).body;
  assert.deepEqual(prefs.likedPostIds, [p2.id]);
  assert.deepEqual(prefs.likedVideoIds, [r1.id]);

  // Verify post counts
  const posts = (await env.routers.feedRouter.invoke('GET', '/posts', {
    userId: 'user_b', user: B
  })).body.posts;
  const postById = new Map(posts.map((p) => [p.id, p]));
  assert.equal(Number(postById.get(p1.id).likesCount || 0), 0);
  assert.equal(Number(postById.get(p1.id).commentsCount || 0), 1);
  assert.equal(Number(postById.get(p2.id).likesCount || 0), 1);
  assert.equal(Number(postById.get(p2.id).commentsCount || 0), 0);
  assert.equal(Number(postById.get(p3.id).likesCount || 0), 0);
  assert.equal(Number(postById.get(p3.id).commentsCount || 0), 1);

  // Verify reel counts
  const reels = (await env.routers.videosRouter.invoke('GET', '/', {
    userId: 'user_b', user: B
  })).body.videos;
  const reelById = new Map(reels.map((r) => [r.id, r]));
  assert.equal(Number(reelById.get(r1.id).likesCount || 0), 1);
  assert.equal(Number(reelById.get(r1.id).commentsCount || 0), 0);
  assert.equal(Number(reelById.get(r2.id).likesCount || 0), 0);
  assert.equal(Number(reelById.get(r2.id).commentsCount || 0), 1);

  // Verify each item's comments list contains only its own comment(s)
  const p1Comments = (await env.routers.feedRouter.invoke('GET', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: p1.id }
  })).body.comments;
  const p2Comments = (await env.routers.feedRouter.invoke('GET', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: p2.id }
  })).body.comments;
  const p3Comments = (await env.routers.feedRouter.invoke('GET', '/posts/:postId/comments', {
    userId: 'user_b', user: B, params: { postId: p3.id }
  })).body.comments;
  const r1Comments = (await env.routers.videosRouter.invoke('GET', '/:videoId/comments', {
    userId: 'user_b', user: B, params: { videoId: r1.id }
  })).body.comments;
  const r2Comments = (await env.routers.videosRouter.invoke('GET', '/:videoId/comments', {
    userId: 'user_b', user: B, params: { videoId: r2.id }
  })).body.comments;

  assert.deepEqual(p1Comments.map((c) => c.text), ['A']);
  assert.deepEqual(p2Comments.map((c) => c.text), []);
  assert.deepEqual(p3Comments.map((c) => c.text), ['B']);
  assert.deepEqual(r1Comments.map((c) => c.text), []);
  assert.deepEqual(r2Comments.map((c) => c.text), ['C']);
});

test('social visibility matrix: people see Public/FoF/Friends/Only Me posts & reels, own reel in for-you, firebaseUid authors, and effective broadcast privacy', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C, D } = await seedAccounts(env);

  // Give A a firebaseUid and test author lookup by firebaseUid as well
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { firebaseUid: 'fb_alice_uid' } });

  // A creates 4 posts (Public, FoF, Friends Only, Only Me) and 4 reels (Public, FoF, Friends Only, Only Me)
  const postPublic = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Pub post', privacy: 'Public' }
  })).body.post;
  const postFof = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'FoF post', privacy: 'Friends of Friends' }
  })).body.post;
  const postFriends = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Friends post', privacy: 'Friends Only' }
  })).body.post;
  const postOnlyMe = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Only me post', privacy: 'Only Me' }
  })).body.post;

  const reelPublic = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Pub reel', privacy: 'Public' }
  })).body.video;
  const reelFof = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'FoF reel', privacy: 'Friends of Friends' }
  })).body.video;
  const reelFriends = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Friends reel', privacy: 'Friends Only' }
  })).body.video;
  const reelOnlyMe = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Only me reel', privacy: 'Only Me' }
  })).body.video;

  // Legacy reel authored by firebaseUid (must still appear for B when Public, and respect privacy!)
  const fbUidReel = await env.models.VideoReel.create({
    authorId: 'fb_alice_uid',
    title: 'Firebase UID public reel',
    privacy: 'Public',
    visibility: 'public'
  });

  const idsOf = (arr) => new Set(arr.map((x) => x.id));

  // Posts feed visibility for A (owner), C (friend), D (FoF), B (stranger)
  const aPosts = idsOf((await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_a', user: A })).body.posts);
  const cPosts = idsOf((await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_c', user: C })).body.posts);
  const dPosts = idsOf((await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_d', user: D })).body.posts);
  const bPosts = idsOf((await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_b', user: B })).body.posts);

  assert.deepEqual(aPosts, new Set([postPublic.id, postFof.id, postFriends.id, postOnlyMe.id]));
  assert.deepEqual(cPosts, new Set([postPublic.id, postFof.id, postFriends.id]));
  assert.deepEqual(dPosts, new Set([postPublic.id, postFof.id]));
  assert.deepEqual(bPosts, new Set([postPublic.id]));

  // Reels For You visibility (including own reels for A AND firebaseUid public reel for B!)
  const aForYou = idsOf((await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_a', user: A })).body.videos);
  const cForYou = idsOf((await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_c', user: C })).body.videos);
  const dForYou = idsOf((await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_d', user: D })).body.videos);
  const bForYou = idsOf((await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_b', user: B })).body.videos);

  assert.ok(aForYou.has(reelPublic.id) && aForYou.has(reelOnlyMe.id), 'Owner A must still see own reels in For You');
  assert.deepEqual(cForYou, new Set([reelPublic.id, reelFof.id, reelFriends.id, String(fbUidReel._id)]));
  assert.deepEqual(dForYou, new Set([reelPublic.id, reelFof.id, String(fbUidReel._id)]));
  assert.deepEqual(bForYou, new Set([reelPublic.id, String(fbUidReel._id)]));

  // Account-level privacyReels = 'Friends' blocks even the firebaseUid public reel from stranger B
  await env.models.User.updateOne({ userId: 'user_a' }, { $set: { privacyReels: 'Friends' } });
  const bAfterFb = idsOf((await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_b', user: B })).body.videos);
  assert.equal(bAfterFb.size, 0, 'firebaseUid reel must honor owner account privacyReels');

  // Effective broadcast privacy: when account privacyPosts='Friends', creating a 'Public' post must NOT emit global broadcast
  env.broadcasts.length = 0;
  env.directEmits.length = 0;
  const aRestricted = { ...A, privacyPosts: 'Friends', privacy: { whoCanSeePosts: 'Friends', whoCanMessage: 'Everyone' } };
  await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: aRestricted, body: { content: 'Looks public but account is Friends', privacy: 'Public' }
  });
  assert.equal(env.broadcasts.length, 0, 'Account-level Friends privacy must prevent global post broadcast');
  const directPostIds = env.directEmits.flatMap((e) => e.ids);
  assert.ok(directPostIds.includes('user_c'));
  assert.ok(!directPostIds.includes('user_b'));

  // Effective broadcast privacy for reels
  env.broadcasts.length = 0;
  env.directEmits.length = 0;
  const aRestrictedReels = { ...A, privacyReels: 'Friends' };
  await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: aRestrictedReels, body: { title: 'Looks public reel', privacy: 'Public' }
  });
  assert.equal(env.broadcasts.length, 0, 'Account-level Friends privacy must prevent global reel broadcast');
  const directReelIds = env.directEmits.flatMap((e) => e.ids);
  assert.ok(directReelIds.includes('user_c'));
  assert.ok(!directReelIds.includes('user_b'));
});

test('two-account real-time post, 24h status, and reel flow: Account B receives events and sees all three immediately without refresh', async () => {
  const env = createPrivacyTestEnv();
  const { A, B, C } = await seedAccounts(env);

  env.broadcasts.length = 0;
  env.directEmits.length = 0;

  // Account A posts, adds a public status, and uploads a public reel
  const createdPost = (await env.routers.feedRouter.invoke('POST', '/posts', {
    userId: 'user_a', user: A, body: { content: 'Live post from Alice', privacy: 'Public' }
  })).body.post;
  const createdStatus = (await env.routers.statusRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { mediaType: 'text', text: 'Live 24h status!', privacy: 'Public' }
  })).body.status;
  const createdReel = (await env.routers.videosRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { title: 'Live reel from Alice', privacy: 'Public' }
  })).body.video;

  // All three public real-time events must broadcast so Account B updates immediately without manual refresh
  const eventNames = new Set(env.broadcasts.map((e) => e.event));
  assert.ok(eventNames.has('feed:new_post'), 'Missing feed:new_post live broadcast');
  assert.ok(eventNames.has('status:new'), 'Missing status:new live broadcast');
  assert.ok(eventNames.has('feed:new_reel'), 'Missing feed:new_reel live broadcast');

  // Account B reads Home feed, Status feed, and Reels (For You + Video tab)
  const bPosts = (await env.routers.feedRouter.invoke('GET', '/posts', { userId: 'user_b', user: B })).body.posts;
  const bStatuses = (await env.routers.statusRouter.invoke('GET', '/feed', { userId: 'user_b', user: B })).body.statuses;
  const bReelsForYou = (await env.routers.videosRouter.invoke('GET', '/for-you', { userId: 'user_b', user: B })).body.videos;
  const bReelsAll = (await env.routers.videosRouter.invoke('GET', '/', { userId: 'user_b', user: B })).body.videos;

  assert.ok(bPosts.some((p) => p.id === createdPost.id));
  assert.ok(bStatuses.some((s) => s.id === createdStatus.id && s.viewedByMe === false));
  assert.ok(bReelsForYou.some((r) => r.id === createdReel.id));
  assert.ok(bReelsAll.some((r) => r.id === createdReel.id));

  // Account B opens Account A's status -> marks as viewed -> ring becomes viewed (viewedByMe === true)
  const viewRes = await env.routers.statusRouter.invoke('POST', '/:id/view', {
    userId: 'user_b', user: B, params: { id: createdStatus.id }
  });
  assert.equal(viewRes.statusCode, 200);
  assert.equal(viewRes.body.viewsCount, 1);
  assert.equal(viewRes.body.status.viewedByMe, true);

  // Friends-only status must NOT broadcast globally; emits only to mutual friend C (not stranger B)
  env.broadcasts.length = 0;
  env.directEmits.length = 0;
  const friendsStatus = (await env.routers.statusRouter.invoke('POST', '/', {
    userId: 'user_a', user: A, body: { mediaType: 'text', text: 'Friends status', privacy: 'Friends Only' }
  })).body.status;
  assert.equal(env.broadcasts.length, 0);
  const directStatusIds = env.directEmits.filter((e) => e.event === 'status:new').flatMap((e) => e.ids);
  assert.ok(directStatusIds.includes('user_c'));
  assert.ok(!directStatusIds.includes('user_b'));

  const bStatusesAfter = (await env.routers.statusRouter.invoke('GET', '/feed', { userId: 'user_b', user: B })).body.statuses;
  const cStatusesAfter = (await env.routers.statusRouter.invoke('GET', '/feed', { userId: 'user_c', user: C })).body.statuses;
  assert.ok(!bStatusesAfter.some((s) => s.id === friendsStatus.id));
  assert.ok(cStatusesAfter.some((s) => s.id === friendsStatus.id));
});





