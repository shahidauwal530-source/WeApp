const express = require('express');
const { MarketplaceListing, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor } = require('../utils/blocks');

const router = express.Router();

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const docs = await MarketplaceListing.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(100).lean();
    const listings = docs.filter((item) => !blocked.has(item.sellerId)).map((item) => serializeEntity(item));
    return res.json({ listings });
  } catch (err) {
    return next(err);
  }
});

router.post('/', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['title', 'description', 'category'],
        routeName: 'create_listing'
      })
    ) {
      return;
    }
    const title = cleanString(req.body.title, 100);
    const description = cleanString(req.body.description, 1000);
    const priceNgn = cleanInt(req.body.priceNgn, 0, 100000000, 0);
    if (!title || !description) {
      return res.status(400).json({ error: 'Listing title and description are required.' });
    }

    await MarketplaceListing.create({
      sellerId: req.userId,
      sellerName: req.user.displayName,
      sellerCity: req.user.city || 'Global',
      sellerCountryCode: req.user.countryCode || 'US',
      sellerCountryFlag: req.user.countryFlag || '🇺🇸',
      currencyCode: req.user.currencyCode || 'USD',
      title,
      description,
      category: cleanString(req.body.category, 40, 'General'),
      priceNgn,
      status: 'available'
    });

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/:itemId/sold', requireAuth, async (req, res, next) => {
  try {
    const itemId = cleanString(req.params.itemId, 64);
    const listing = await MarketplaceListing.findById(itemId);
    if (!listing) return res.status(404).json({ error: 'Listing not found.' });
    if (listing.sellerId !== req.userId) {
      return res.status(403).json({ error: 'Only the seller can mark this item as sold.' });
    }
    listing.status = 'sold';
    await listing.save();
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
