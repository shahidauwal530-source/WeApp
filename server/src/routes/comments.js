const express = require('express');
const {
  Post,
  VideoReel,
  Comment,
  UserLike,
  ContentReport,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { areUsersBlocked } = require('../utils/blocks');
const { canView, canViewerAccessPost } = require('../utils/privacy');
const { emitBroadcast } = require('../realtime/socketServer');

const router = express.Router();

const ALLOWED_COMMENT_REACTIONS = new Set(['❤️', '😂', '😮', '😢', '👍', '🙏']);

router.patch('/:id', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text'],
        routeName: 'edit_comment'
      })
    ) {
      return;
    }

    const commentId = cleanString(req.params.id, 64);
    const nextText = cleanString(req.body.text, 1000);
    if (!nextText) {
      return res.status(400).json({ error: 'Comment text cannot be empty.' });
    }

    const comment = await Comment.findById(commentId);
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });
    if (comment.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only edit your own comments.' });
    }

    comment.text = nextText;
    comment.isEdited = true;
    comment.editedAt = new Date();
    await comment.save();

    return res.json({ ok: true, comment: serializeEntity(comment.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id', requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.id, 64);
    const comment = await Comment.findById(commentId);
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });

    let isParentOwner = false;
    if (comment.authorId !== req.userId) {
      if (comment.parentType === 'post') {
        const parentPost = await Post.findById(comment.parentId).select('authorId').lean();
        isParentOwner = Boolean(parentPost && parentPost.authorId === req.userId);
      } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
        const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
          ? { _id: comment.parentId }
          : { clientReelId: String(comment.parentId || '') };
        const parentReel = await VideoReel.findOne(reelFilter).select('authorId').lean();
        isParentOwner = Boolean(parentReel && parentReel.authorId === req.userId);
      }
      if (!isParentOwner) {
        return res.status(403).json({ error: 'You can only delete your own comments or comments on your own content.' });
      }
    }

    comment.isDeleted = true;
    comment.deletedAt = new Date();
    comment.visibility = 'deleted';
    await comment.save();

    let updatedCount = 0;
    if (comment.parentType === 'post') {
      const updatedPost = await Post.findOneAndUpdate(
        { _id: comment.parentId, commentsCount: { $gt: 0 } },
        { $inc: { commentsCount: -1 } },
        { returnDocument: 'after' }
      )
        .select('commentsCount')
        .lean();
      updatedCount = updatedPost?.commentsCount || 0;
    } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
      const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
        ? { _id: comment.parentId, commentsCount: { $gt: 0 } }
        : { clientReelId: String(comment.parentId || ''), commentsCount: { $gt: 0 } };
      const updatedReel = await VideoReel.findOneAndUpdate(
        reelFilter,
        { $inc: { commentsCount: -1 } },
        { returnDocument: 'after' }
      )
        .select('commentsCount')
        .lean();
      updatedCount = updatedReel?.commentsCount || 0;
    }

    await UserLike.deleteMany({ targetType: 'comment', targetId: commentId });

    emitBroadcast('comment:deleted', {
      commentId,
      parentType: comment.parentType,
      parentId: comment.parentId,
      commentsCount: updatedCount
    });

    return res.json({ ok: true, commentId, commentsCount: updatedCount });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/react', requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.id, 64);
    const emoji = cleanString(req.body.emoji, 16);
    if (!ALLOWED_COMMENT_REACTIONS.has(emoji)) {
      return res.status(400).json({ error: 'Unsupported reaction emoji.' });
    }

    const comment = await Comment.findById(commentId);
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });
    if (await areUsersBlocked(req.userId, comment.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }
    if (comment.parentType === 'post') {
      const parentPost = await Post.findById(comment.parentId).lean();
      if (parentPost) {
        const access = await canViewerAccessPost(parentPost, req.userId);
        if (!access.allowed) {
          return res.status(403).json({ error: access.reason || 'Post unavailable.' });
        }
      }
    } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
      const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
        ? { _id: comment.parentId }
        : { clientReelId: String(comment.parentId || '') };
      const parentReel = await VideoReel.findOne(reelFilter).select('authorId privacy isDeleted').lean();
      if (parentReel && !parentReel.isDeleted && parentReel.authorId !== req.userId) {
        const allowed = await canView(req.userId, parentReel.authorId, 'reels', {
          itemPrivacy: parentReel.privacy || 'Public'
        });
        if (!allowed) {
          return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
        }
      }
    }

    const current = Array.isArray(comment.reactions) ? comment.reactions : [];
    const existing = current.find((r) => r.userId === req.userId);
    if (existing && existing.emoji === emoji) {
      comment.reactions = current.filter((r) => r.userId !== req.userId);
    } else {
      comment.reactions = [
        ...current.filter((r) => r.userId !== req.userId),
        { userId: req.userId, emoji, createdAt: Date.now() }
      ];
    }
    await comment.save();

    return res.json({
      ok: true,
      reactions: comment.reactions,
      comment: serializeEntity(comment.toObject())
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/report', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'details'],
        routeName: 'report_comment'
      })
    ) {
      return;
    }

    const commentId = cleanString(req.params.id, 64);
    const comment = await Comment.findById(commentId).lean();
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });
    if (comment.authorId === req.userId) {
      return res.status(400).json({ error: 'You cannot report your own comment.' });
    }
    if (await areUsersBlocked(req.userId, comment.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }
    if (comment.parentType === 'post') {
      const parentPost = await Post.findById(comment.parentId).lean();
      if (parentPost && !parentPost.isDeleted) {
        const access = await canViewerAccessPost(parentPost, req.userId);
        if (!access.allowed) {
          return res.status(403).json({ error: access.reason || 'Post unavailable.' });
        }
      }
    } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
      const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
        ? { _id: comment.parentId }
        : { clientReelId: String(comment.parentId || '') };
      const parentReel = await VideoReel.findOne(reelFilter).select('authorId privacy isDeleted').lean();
      if (parentReel && !parentReel.isDeleted && parentReel.authorId !== req.userId) {
        const allowed = await canView(req.userId, parentReel.authorId, 'reels', {
          itemPrivacy: parentReel.privacy || 'Public'
        });
        if (!allowed) {
          return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
        }
      }
    }

    const reason = cleanString(req.body.reason, 80, 'Harassment');
    const details = cleanString(req.body.details, 500, '');

    await ContentReport.create({
      reporterId: req.userId,
      targetType: 'comment',
      targetId: commentId,
      reason,
      details
    });

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
