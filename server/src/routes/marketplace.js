const express = require('express');
const mongoose = require('mongoose');
const { MarketplaceListing, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor } = require('../utils/blocks');

const router = express.Router();

// GET /api/marketplace
router.get('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.sellerId = { $nin: blockedIds };
    const docs = await MarketplaceListing.find(query).sort({ createdAt: -1 }).limit(60).lean();
    return res.json({ listings: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/marketplace
router.post('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['title', 'description', 'category'],
        routeName: 'marketplace/create'
      })
    ) {
      return;
    }
    const title = cleanString(req.body.title, 100);
    const description = cleanString(req.body.description, 500);
    if (!title || !description) {
      return res.status(400).json({ error: 'Title and description are required.' });
    }
    const doc = await MarketplaceListing.create({
      sellerId: req.userId,
      sellerName: req.user.displayName || req.user.username,
      sellerCity: req.user.city || 'Global',
      sellerCountryCode: req.user.countryCode || 'US',
      sellerCountryFlag: req.user.countryFlag || '🇺🇸',
      currencyCode: req.user.currencyCode || 'USD',
      title,
      description,
      category: cleanString(req.body.category, 40, 'General') || 'General',
      priceNgn: cleanInt(req.body.priceNgn, 0, 100000000, 0),
      status: 'available',
      visibility: 'public'
    });
    return res.status(201).json({ listing: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/marketplace/:itemId/sold
router.post('/:itemId/sold', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const itemId = cleanString(req.params.itemId, 64);
    if (!mongoose.isValidObjectId(itemId)) return res.status(404).json({ error: 'Listing not found.' });
    const item = await MarketplaceListing.findById(itemId);
    if (!item) return res.status(404).json({ error: 'Listing not found.' });
    if (item.sellerId !== req.userId) {
      return res.status(403).json({ error: 'Only the seller can mark this listing as sold.' });
    }
    item.status = 'sold';
    await item.save();
    return res.json({ listing: serializeEntity(item.toObject()) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
