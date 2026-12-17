const crypto = require('crypto');
const express = require('express');
const { Sound, SoundUsage } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');

const router = express.Router();
const AUDIUS_DISCOVERY_BASE = 'https://discoveryprovider.audius.co';

function computeTrendingScore(usesCount, likesCount, viewsCount) {
  return Number(usesCount || 0) * 10 + Number(likesCount || 0) * 5 + Number(viewsCount || 0);
}

function mapAudiusTrack(track) {
  if (!track || !track.id) return null;
  const id = `audius_${String(track.id)}`;
  const artwork = track.artwork && typeof track.artwork === 'object'
    ? (track.artwork['480x480'] || track.artwork['150x150'] || track.artwork['1000x1000'] || '')
    : '';
  const plays = Number(track.play_count || 0);
  const favs = Number(track.favorite_count || 0);
  const uses = Number(track.repost_count || 0);
  return {
    id,
    soundId: id,
    source: 'audius',
    title: cleanString(track.title || 'Audius Track', 120),
    artist: cleanString(track.user?.name || track.user?.handle || 'Audius Artist', 80),
    artworkUrl: typeof artwork === 'string' && artwork.startsWith('https://') ? artwork : '',
    streamUrl: `${AUDIUS_DISCOVERY_BASE}/v1/tracks/${encodeURIComponent(String(track.id))}/stream?app_name=WeApp`,
    durationSec: Math.min(180, Math.max(15, Number(track.duration || 30))),
    genre: cleanString(track.genre || 'Trending', 40),
    bpm: 112,
    usesCount: uses,
    likesCount: favs,
    viewsCount: plays,
    trendingScore: computeTrendingScore(uses, favs, plays),
    isSaved: false
  };
}

function serializeSound(doc, userId) {
  const uses = Number(doc.usesCount || 0);
  const likes = Number(doc.likesCount || 0);
  const views = Number(doc.viewsCount || 0);
  const savedBy = Array.isArray(doc.savedBy) ? doc.savedBy : [];
  return {
    id: doc.soundId || String(doc._id || ''),
    soundId: doc.soundId || String(doc._id || ''),
    source: doc.source || 'custom',
    title: doc.title || 'WeApp Sound',
    artist: doc.artist || 'Creator',
    artworkUrl: doc.artworkUrl || '',
    streamUrl: doc.streamUrl || '',
    durationSec: Number(doc.durationSec || 30),
    genre: doc.genre || 'Afrobeats',
    bpm: Number(doc.bpm || 112),
    usesCount: uses,
    likesCount: likes,
    viewsCount: views,
    trendingScore: computeTrendingScore(uses, likes, views),
    isSaved: Boolean(userId && savedBy.includes(userId))
  };
}

async function fetchAudiusTrending() {
  try {
    const resp = await fetch(`${AUDIUS_DISCOVERY_BASE}/v1/tracks/trending?app_name=WeApp&limit=20`, {
      signal: AbortSignal.timeout(8000)
    });
    if (!resp.ok) return [];
    const json = await resp.json().catch(() => ({}));
    return Array.isArray(json.data) ? json.data.map(mapAudiusTrack).filter(Boolean) : [];
  } catch (_) {
    return [];
  }
}

async function fetchAudiusSearch(query) {
  try {
    const resp = await fetch(
      `${AUDIUS_DISCOVERY_BASE}/v1/tracks/search?query=${encodeURIComponent(query)}&app_name=WeApp&limit=20`,
      { signal: AbortSignal.timeout(8000) }
    );
    if (!resp.ok) return [];
    const json = await resp.json().catch(() => ({}));
    return Array.isArray(json.data) ? json.data.map(mapAudiusTrack).filter(Boolean) : [];
  } catch (_) {
    return [];
  }
}

function mergeSounds(dbDocs, audiusList, userId) {
  const byId = new Map();
  for (const doc of dbDocs) {
    const s = serializeSound(doc, userId);
    byId.set(s.soundId, s);
  }
  for (const track of audiusList) {
    if (!byId.has(track.soundId)) {
      byId.set(track.soundId, track);
    } else {
      const existing = byId.get(track.soundId);
      byId.set(track.soundId, {
        ...track,
        usesCount: existing.usesCount + track.usesCount,
        likesCount: existing.likesCount + track.likesCount,
        viewsCount: existing.viewsCount + track.viewsCount,
        trendingScore: computeTrendingScore(
          existing.usesCount + track.usesCount,
          existing.likesCount + track.likesCount,
          existing.viewsCount + track.viewsCount
        ),
        isSaved: existing.isSaved
      });
    }
  }
  return Array.from(byId.values());
}

router.get('/trending', requireAuth, async (req, res, next) => {
  try {
    const [dbDocs, audiusTracks] = await Promise.all([
      Sound.find({}).sort({ trendingScore: -1, createdAt: -1 }).limit(40).lean(),
      fetchAudiusTrending()
    ]);

    const sounds = mergeSounds(dbDocs, audiusTracks, req.userId)
      .sort((a, b) => b.trendingScore - a.trendingScore)
      .slice(0, 40);

    return res.json({ sounds });
  } catch (err) {
    return next(err);
  }
});

router.get('/search', requireAuth, async (req, res, next) => {
  try {
    const q = cleanString(req.query.q || req.query.query || '', 80);
    if (!q) {
      const [dbDocs, audiusTracks] = await Promise.all([
        Sound.find({}).sort({ trendingScore: -1 }).limit(30).lean(),
        fetchAudiusTrending()
      ]);
      return res.json({ sounds: mergeSounds(dbDocs, audiusTracks, req.userId) });
    }

    const regex = new RegExp(q.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'i');
    const [dbDocs, audiusTracks] = await Promise.all([
      Sound.find({ $or: [{ title: regex }, { artist: regex }, { genre: regex }] }).limit(30).lean(),
      fetchAudiusSearch(q)
    ]);

    const sounds = mergeSounds(dbDocs, audiusTracks, req.userId)
      .sort((a, b) => b.trendingScore - a.trendingScore);
    return res.json({ sounds });
  } catch (err) {
    return next(err);
  }
});

router.get('/for-you', requireAuth, async (req, res, next) => {
  try {
    const [history, dbDocs, audiusTracks] = await Promise.all([
      SoundUsage.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(25).lean(),
      Sound.find({}).sort({ trendingScore: -1 }).limit(40).lean(),
      fetchAudiusTrending()
    ]);

    const likedGenres = new Set(history.map((h) => String(h.genre || '').toLowerCase()).filter(Boolean));
    const likedArtists = new Set(history.map((h) => String(h.artist || '').toLowerCase()).filter(Boolean));

    const sounds = mergeSounds(dbDocs, audiusTracks, req.userId)
      .map((s) => {
        let affinityBoost = 0;
        if (likedGenres.has(String(s.genre || '').toLowerCase())) affinityBoost += 50000;
        if (likedArtists.has(String(s.artist || '').toLowerCase())) affinityBoost += 80000;
        return { s, rank: affinityBoost + s.trendingScore };
      })
      .sort((a, b) => b.rank - a.rank)
      .map((item) => item.s);

    return res.json({ sounds });
  } catch (err) {
    return next(err);
  }
});

router.get('/saved', requireAuth, async (req, res, next) => {
  try {
    const docs = await Sound.find({ savedBy: req.userId }).sort({ updatedAt: -1 }).limit(50).lean();
    return res.json({ sounds: docs.map((d) => serializeSound(d, req.userId)) });
  } catch (err) {
    return next(err);
  }
});

router.post('/upload', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['title', 'artist', 'genre'], routeName: 'upload_sound' })) {
      return;
    }
    const title = cleanString(req.body.title, 120);
    const artist = cleanString(req.body.artist, 80, req.user.displayName);
    const genre = cleanString(req.body.genre, 40, 'Original');
    const streamUrl = sanitizeHttpsMediaUrl(req.body.streamUrl, { allowDataImage: false, maxLen: 2000 });
    const artworkUrl = sanitizeHttpsMediaUrl(req.body.artworkUrl || req.user.photoUrl || '', { allowDataImage: false, maxLen: 2000 });
    const durationSec = cleanInt(req.body.durationSec, 3, 180, 30);

    if (!title || !streamUrl) {
      return res.status(400).json({ error: 'Sound title and HTTPS MP3 streamUrl are required.' });
    }

    const soundId = `custom_${crypto.randomUUID().replace(/-/g, '').slice(0, 12)}`;
    const created = await Sound.create({
      soundId,
      source: 'custom',
      title,
      artist,
      artworkUrl,
      streamUrl,
      durationSec,
      genre,
      usesCount: 1,
      likesCount: 0,
      viewsCount: 1,
      trendingScore: computeTrendingScore(1, 0, 1),
      uploadedByUserId: req.userId
    });

    return res.status(201).json({ sound: serializeSound(created.toObject(), req.userId) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/use', requireAuth, async (req, res, next) => {
  try {
    const soundId = cleanString(req.params.id, 120);
    if (!soundId) return res.status(400).json({ error: 'Sound id is required.' });

    const title = cleanString(req.body.title, 120, 'WeApp Sound');
    const artist = cleanString(req.body.artist, 80, 'Creator');
    const artworkUrl = sanitizeHttpsMediaUrl(req.body.artworkUrl || '', { allowDataImage: false, maxLen: 2000 });
    const streamUrl = sanitizeHttpsMediaUrl(req.body.streamUrl || '', { allowDataImage: false, maxLen: 2000 });
    const genre = cleanString(req.body.genre, 40, 'Trending');
    const source = ['audius', 'custom', 'builtin'].includes(req.body.source) ? req.body.source : (soundId.startsWith('audius_') ? 'audius' : 'custom');

    const updated = await Sound.findOneAndUpdate(
      { soundId },
      {
        $setOnInsert: {
          soundId,
          source,
          title,
          artist,
          artworkUrl,
          streamUrl,
          genre
        },
        $inc: { usesCount: 1, viewsCount: 1, trendingScore: 11 }
      },
      { upsert: true, new: true }
    ).lean();

    await SoundUsage.create({
      userId: req.userId,
      soundId,
      artist: updated?.artist || artist,
      genre: updated?.genre || genre
    });

    return res.json({ ok: true, sound: serializeSound(updated, req.userId) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/save', requireAuth, async (req, res, next) => {
  try {
    const soundId = cleanString(req.params.id, 120);
    if (!soundId) return res.status(400).json({ error: 'Sound id is required.' });

    const existing = await Sound.findOne({ soundId });
    if (!existing) {
      const title = cleanString(req.body.title, 120, 'WeApp Sound');
      const artist = cleanString(req.body.artist, 80, 'Creator');
      const artworkUrl = sanitizeHttpsMediaUrl(req.body.artworkUrl || '', { allowDataImage: false, maxLen: 2000 });
      const streamUrl = sanitizeHttpsMediaUrl(req.body.streamUrl || '', { allowDataImage: false, maxLen: 2000 });
      const genre = cleanString(req.body.genre, 40, 'Trending');
      const created = await Sound.create({
        soundId,
        source: soundId.startsWith('audius_') ? 'audius' : 'custom',
        title,
        artist,
        artworkUrl,
        streamUrl,
        genre,
        likesCount: 1,
        trendingScore: computeTrendingScore(0, 1, 0),
        savedBy: [req.userId]
      });
      return res.json({ saved: true, sound: serializeSound(created.toObject(), req.userId) });
    }

    const alreadySaved = (existing.savedBy || []).includes(req.userId);
    if (alreadySaved) {
      existing.savedBy = existing.savedBy.filter((id) => id !== req.userId);
      existing.likesCount = Math.max(0, Number(existing.likesCount || 0) - 1);
    } else {
      existing.savedBy.push(req.userId);
      existing.likesCount = Number(existing.likesCount || 0) + 1;
    }
    existing.trendingScore = computeTrendingScore(existing.usesCount, existing.likesCount, existing.viewsCount);
    await existing.save();

    return res.json({ saved: !alreadySaved, sound: serializeSound(existing.toObject(), req.userId) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
