const express = require('express');
const {
  User,
  Post,
  SavedPost,
  HiddenPost,
  ContentReport,
  AminciSignal,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { detectBadLanguage } = require('../utils/moderation');
const { normalizePostPrivacy, canViewerAccessPost } = require('../utils/privacy');
const { emitBroadcast } = require('../realtime/socketServer');
const { buildThumbnailUrl } = require('../utils/mediaUrls');

const router = express.Router();

function serializePost(doc) {
  return serializeEntity(doc, (base, raw) => {
    base.content = raw.content || raw.text || '';
    base.mediaUrl = raw.mediaUrl || (Array.isArray(raw.images) && raw.images[0]) || '';
    base.mediaType = raw.mediaType || (base.mediaUrl ? 'image' : 'none');
    base.thumbnailUrl =
      base.mediaType === 'none'
        ? ''
        : buildThumbnailUrl(base.mediaUrl, base.mediaType, raw.thumbnailUrl || '');
    base.clientPostId = raw.clientPostId || '';
    base.postPrivacy = normalizePostPrivacy(raw.privacy || raw.postPrivacy || 'Public');
    base.privacy = base.postPrivacy;
  });
}

router.patch('/:id', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['content', 'caption'],
        routeName: 'edit_post'
      })
    ) {
      return;
    }

    const postId = cleanString(req.params.id, 64);
    const nextContent = cleanString(req.body.content ?? req.body.caption, 5000);
    if (!nextContent) {
      return res.status(400).json({ error: 'Post caption cannot be empty.' });
    }

    const post = await Post.findById(postId);
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only edit your own posts.' });
    }

    const modCheck = detectBadLanguage(nextContent);
    post.content = nextContent;
    post.text = nextContent;
    post.isEdited = true;
    post.editedAt = new Date();
    if (req.body.privacy || req.body.postPrivacy) {
      const privacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy);
      post.privacy = privacy;
      post.postPrivacy = privacy;
    }
    if (modCheck.flagged) {
      post.visibility = 'hidden';
      post.moderationStatus = 'hidden_moderation';
      post.moderationReason = `Flagged terms: ${modCheck.matchedTerms.join(', ')}`;
    }
    await post.save();

    return res.json({ ok: true, post: serializePost(post.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.id, 64);
    const post = await Post.findById(postId);
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own posts.' });
    }

    post.isDeleted = true;
    post.deletedAt = new Date();
    post.visibility = 'deleted';
    await Promise.all([
      post.save(),
      SavedPost.deleteMany({ postId }),
      User.updateOne({ userId: req.userId, postsCount: { $gt: 0 } }, { $inc: { postsCount: -1 } })
    ]);

    emitBroadcast('post:deleted', { postId });

    return res.json({ ok: true, postId });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/save', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.id, 64);
    const post = await Post.findById(postId);
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Cannot save this post.' });
    }

    const currentlySaved =
      (Array.isArray(post.savedBy) && post.savedBy.includes(req.userId)) ||
      Boolean(await SavedPost.exists({ userId: req.userId, postId }));
    const shouldSave = typeof req.body?.saved === 'boolean' ? req.body.saved : !currentlySaved;

    if (shouldSave) {
      await Promise.all([
        Post.updateOne({ _id: postId }, { $addToSet: { savedBy: req.userId } }),
        SavedPost.findOneAndUpdate(
          { userId: req.userId, postId },
          { $setOnInsert: { userId: req.userId, postId } },
          { upsert: true }
        )
      ]);
    } else {
      await Promise.all([
        Post.updateOne({ _id: postId }, { $pull: { savedBy: req.userId } }),
        SavedPost.deleteOne({ userId: req.userId, postId })
      ]);
    }

    const updated = await Post.findById(postId).select('savedBy').lean();
    return res.json({ ok: true, saved: shouldSave, savedBy: updated?.savedBy || [] });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/hide', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.id, 64);
    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });

    await Promise.all([
      Post.updateOne({ _id: postId }, { $addToSet: { hiddenBy: req.userId } }),
      HiddenPost.findOneAndUpdate(
        { userId: req.userId, targetId: postId },
        { $setOnInsert: { userId: req.userId, targetId: postId } },
        { upsert: true }
      ),
      AminciSignal.findOneAndUpdate(
        { userId: req.userId, targetType: 'post', targetId: postId },
        {
          $set: {
            authorId: post.authorId || '',
            category: post.category || 'Social',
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
        routeName: 'report_post'
      })
    ) {
      return;
    }

    const postId = cleanString(req.params.id, 64);
    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId === req.userId) {
      return res.status(400).json({ error: 'You cannot report your own post.' });
    }
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Post unavailable due to privacy or block settings.' });
    }

    const reason = cleanString(req.body.reason, 80, 'Spam');
    const details = cleanString(req.body.details, 500, '');

    await ContentReport.create({
      reporterId: req.userId,
      targetType: 'post',
      targetId: postId,
      reason,
      details
    });

    const updatedPost = await Post.findOneAndUpdate(
      { _id: postId, reportedBy: { $ne: req.userId } },
      { $addToSet: { reportedBy: req.userId }, $inc: { reportCount: 1 } },
      { new: true }
    );
    if (updatedPost && Number(updatedPost.reportCount || 0) >= 3) {
      updatedPost.moderationStatus = 'hidden_reports';
      updatedPost.visibility = 'hidden';
      updatedPost.moderationReason = 'Auto-hidden after 3+ user reports';
      await updatedPost.save();
    }

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
