const express = require('express');
const {
  VideoReel,
  ContentReport,
  AminciSignal,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor } = require('../utils/blocks');
const { canView, getFriendIdsFor, getFriendsOfFriendsIdsFor } = require('../utils/privacy');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { detectBadLanguage } = require('../utils/moderation');
const { emitBroadcast } = require('../realtime/socketServer');
const { normalizePostPrivacy } = require('../utils/privacy');
const { handleForYouReels, handleReelInteraction, findReelByAnyId } = require('./videos');

const router = express.Router();

router.get('/for-you', requireAuth, handleForYouReels);
router.post('/:id/interaction', requireAuth, handleReelInteraction);

router.get('/saved', requireAuth, async (req, res, next) => {
  try {
    const [blockedOrMuted, friendIds] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId)
    ]);
    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
    const docs = await VideoReel.find({
      savedBy: req.userId,
      isDeleted: { $ne: true },
      visibility: 'public',
      moderationStatus: { $in: ['active', undefined, null] }
    })
      .sort({ createdAt: -1 })
      .limit(100)
      .lean();
    const videos = [];
    for (const v of docs) {
      if (blockedOrMuted.has(v.authorId)) continue;
      if (v.authorId !== req.userId) {
        const allowed = await canView(req.userId, v.authorId, 'reels', {
          friendIds,
          fofIds,
          skipBlockCheck: true,
          itemPrivacy: v.privacy || 'Public'
        });
        if (!allowed) continue;
      }
      videos.push(serializeEntity(v));
    }
    return res.json({ videos });
  } catch (err) {
    return next(err);
  }
});

router.patch('/:id', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['caption', 'title'],
        routeName: 'edit_reel'
      })
    ) {
      return;
    }

    const rawReelId = cleanString(req.params.id, 120);
    const caption = cleanString(req.body.caption, 5000);
    const hasTitle = typeof req.body.title === 'string' && req.body.title.trim().length > 0;
    const title = hasTitle ? cleanString(req.body.title, 120) : '';

    if (!caption && !hasTitle) {
      return res.status(400).json({ error: 'Reel caption or title is required.' });
    }

    const reel = await findReelByAnyId(rawReelId, { lean: false });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Reel not found.' });
    if (reel.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only edit your own reels.' });
    }

    const modCheck = detectBadLanguage(`${title} ${caption}`);
    if (caption || req.body.caption === '') {
      reel.caption = caption;
    }
    if (hasTitle) {
      reel.title = title;
    } else if (!reel.title && caption) {
      reel.title = caption.slice(0, 80);
    }
    reel.isEdited = true;
    reel.editedAt = new Date();
    if (req.body.privacy || req.body.postPrivacy) {
      reel.privacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy);
    }
    if (modCheck.flagged) {
      reel.visibility = 'hidden';
      reel.moderationStatus = 'hidden_moderation';
      reel.moderationReason = `Flagged terms: ${modCheck.matchedTerms.join(', ')}`;
    }
    await reel.save();

    return res.json({ ok: true, video: serializeEntity(reel.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id', requireAuth, async (req, res, next) => {
  try {
    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: false });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Reel not found.' });
    const reelId = String(reel._id);
    if (reel.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own reels.' });
    }

    reel.isDeleted = true;
    reel.deletedAt = new Date();
    reel.visibility = 'deleted';
    await reel.save();

    if (reel.videoUrl) {
      destroyCloudinaryMedia(reel.videoUrl, 'video').catch(() => {});
    }
    if (reel.thumbnailUrl && reel.thumbnailUrl !== reel.videoUrl) {
      destroyCloudinaryMedia(reel.thumbnailUrl, 'image').catch(() => {});
    }

    emitBroadcast('reel:deleted', { reelId });

    return res.json({ ok: true, reelId });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/save', requireAuth, async (req, res, next) => {
  try {
    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: false });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Reel not found.' });
    if (reel.authorId !== req.userId) {
      const allowed = await canView(req.userId, reel.authorId, 'reels', { itemPrivacy: reel.privacy || 'Public' });
      if (!allowed) {
        return res.status(403).json({ error: 'You cannot save this reel due to privacy or block settings.' });
      }
    }

    const currentlySaved = Array.isArray(reel.savedBy) && reel.savedBy.includes(req.userId);
    const shouldSave = typeof req.body?.saved === 'boolean' ? req.body.saved : !currentlySaved;

    const updated = await VideoReel.findByIdAndUpdate(
      reel._id,
      shouldSave ? { $addToSet: { savedBy: req.userId } } : { $pull: { savedBy: req.userId } },
      { returnDocument: 'after' }
    )
      .select('savedBy')
      .lean();

    return res.json({ ok: true, saved: shouldSave, savedBy: updated?.savedBy || [] });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/hide', requireAuth, async (req, res, next) => {
  try {
    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: true });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Reel not found.' });
    const reelId = String(reel._id);

    await Promise.all([
      VideoReel.updateOne({ _id: reel._id }, { $addToSet: { hiddenBy: req.userId } }),
      AminciSignal.findOneAndUpdate(
        { userId: req.userId, targetType: 'reel', targetId: reelId },
        {
          $set: {
            authorId: reel.authorId || '',
            category: reel.category || 'Trending',
            signal: 'negative',
            weight: 1
          }
        },
        { upsert: true }
      )
    ]);

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/report', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'details'],
        routeName: 'report_reel'
      })
    ) {
      return;
    }

    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: true });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Reel not found.' });
    const reelId = String(reel._id);
    if (reel.authorId === req.userId) {
      return res.status(400).json({ error: 'You cannot report your own reel.' });
    }
    const allowed = await canView(req.userId, reel.authorId, 'reels', {
      itemPrivacy: reel.privacy || 'Public'
    });
    if (!allowed) {
      return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
    }

    const reason = cleanString(req.body.reason, 80, 'Spam');
    const details = cleanString(req.body.details, 500, '');

    await ContentReport.create({
      reporterId: req.userId,
      targetType: 'reel',
      targetId: reelId,
      reason,
      details
    });

    const updated = await VideoReel.findOneAndUpdate(
      { _id: reel._id, reportedBy: { $ne: req.userId } },
      { $addToSet: { reportedBy: req.userId }, $inc: { reportCount: 1 } },
      { returnDocument: 'after' }
    );
    if (updated && Number(updated.reportCount || 0) >= 3) {
      updated.moderationStatus = 'hidden_reports';
      updated.visibility = 'hidden';
      updated.moderationReason = 'Auto-hidden after 3+ user reports';
      await updated.save();
    }

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:id/download', requireAuth, async (req, res, next) => {
  try {
    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: true });
    if (!reel || reel.isDeleted || reel.visibility === 'deleted') {
      return res.status(404).json({ error: 'Reel not found.' });
    }
    const reelId = String(reel._id);
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    if (blockedOrMuted.has(reel.authorId)) {
      return res.status(403).json({ error: 'You cannot download this reel.' });
    }
    if (reel.authorId !== req.userId) {
      const allowed = await canView(req.userId, reel.authorId, 'reels', {
        skipBlockCheck: true,
        itemPrivacy: reel.privacy || 'Public'
      });
      if (!allowed) {
        return res.status(403).json({ error: 'You cannot download this reel.' });
      }
    }
    if (reel.allowDownload === false) {
      return res.status(403).json({ error: 'Downloads are disabled for this reel.' });
    }
    if (!reel.videoUrl) {
      return res.status(404).json({ error: 'No downloadable video available for this reel.' });
    }
    return res.json({
      ok: true,
      reelId,
      downloadUrl: reel.videoUrl,
      title: reel.title || ''
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/:id', requireAuth, async (req, res, next) => {
  try {
    const rawReelId = cleanString(req.params.id, 120);
    const reel = await findReelByAnyId(rawReelId, { lean: true });
    if (!reel || reel.isDeleted || reel.visibility === 'deleted') {
      return res.status(404).json({ error: 'Reel not found.' });
    }
    if (reel.authorId !== req.userId) {
      const allowed = await canView(req.userId, reel.authorId, 'reels', {
        itemPrivacy: reel.privacy || 'Public'
      });
      if (!allowed) {
        return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
      }
    }
    return res.json({ ok: true, video: serializeEntity(reel) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
