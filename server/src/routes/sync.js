'use strict';

const express = require('express');
const { pool, withTransaction } = require('../db');
const { asyncHandler } = require('../lib/errors');
const { requireAuth } = require('../middleware/auth');
const { syncSchema, entityKeys } = require('../lib/validation');
const {
  normalizeRecord,
  normalizeTombstone,
  incomingRecordWins,
  incomingTombstoneWins,
  buildSyncResponse,
  fromTimestamp,
} = require('../lib/records');

const router = express.Router();
router.use(requireAuth);

/**
 * Bi-directional, last-write-wins synchronization.
 *
 * Security: `owner_id` is always req.user.id from the verified JWT. The request
 * and the records inside it have no way to select an owner.
 */
router.post(
  '/',
  asyncHandler(async (req, res) => {
    const body = syncSchema.parse(req.body || {});
    const ownerId = req.user.id;
    const now = Date.now();

    const incomingRecords = [];
    for (const key of entityKeys) {
      const list = body.records?.[key] || [];
      for (const raw of list) {
        incomingRecords.push(normalizeRecord(key, raw, now));
      }
    }
    const incomingTombstones = (body.tombstones || []).map((raw) => normalizeTombstone(raw, now));

    const payload = await withTransaction(async (client) => {
      // Serialize concurrent syncs for the same account.
      await client.query('SELECT id FROM users WHERE id = $1 FOR UPDATE', [ownerId]);

      const existingRecords = await client.query(
        `SELECT entity_type, entity_id, record_updated_at
           FROM ledger_records WHERE owner_id = $1`,
        [ownerId]
      );
      const existingTombstones = await client.query(
        `SELECT entity_type, entity_id, deleted_at
           FROM ledger_tombstones WHERE owner_id = $1`,
        [ownerId]
      );

      const recordMap = new Map();
      for (const row of existingRecords.rows) {
        recordMap.set(`${row.entity_type}:${row.entity_id}`, fromTimestamp(row.record_updated_at));
      }
      const tombstoneMap = new Map();
      for (const row of existingTombstones.rows) {
        tombstoneMap.set(`${row.entity_type}:${row.entity_id}`, fromTimestamp(row.deleted_at));
      }

      for (const record of incomingRecords) {
        const key = `${record.entityType}:${record.entityId}`;
        const existingUpdatedAt = recordMap.get(key) || 0;
        const tombstoneDeletedAt = tombstoneMap.get(key) || 0;
        if (!incomingRecordWins(record.updatedAt, existingUpdatedAt, tombstoneDeletedAt)) {
          continue;
        }
        await client.query(
          `INSERT INTO ledger_records
             (owner_id, entity_type, entity_id, data, record_updated_at, updated_at)
           VALUES ($1, $2, $3, $4::jsonb, $5, now())
           ON CONFLICT (owner_id, entity_type, entity_id)
           DO UPDATE SET data = EXCLUDED.data,
                         record_updated_at = EXCLUDED.record_updated_at,
                         updated_at = now()`,
          [ownerId, record.entityType, record.entityId, JSON.stringify(record.data), record.updatedAtDate]
        );
        await client.query(
          `DELETE FROM ledger_tombstones
            WHERE owner_id = $1 AND entity_type = $2 AND entity_id = $3`,
          [ownerId, record.entityType, record.entityId]
        );
        recordMap.set(key, record.updatedAt);
        tombstoneMap.delete(key);
      }

      for (const tombstone of incomingTombstones) {
        const key = `${tombstone.entityType}:${tombstone.entityId}`;
        const existingUpdatedAt = recordMap.get(key) || 0;
        const existingTombstoneAt = tombstoneMap.get(key) || 0;
        if (
          !incomingTombstoneWins(
            tombstone.deletedAt,
            existingUpdatedAt,
            existingTombstoneAt
          )
        ) {
          continue;
        }
        await client.query(
          `DELETE FROM ledger_records
            WHERE owner_id = $1 AND entity_type = $2 AND entity_id = $3`,
          [ownerId, tombstone.entityType, tombstone.entityId]
        );
        await client.query(
          `INSERT INTO ledger_tombstones (owner_id, entity_type, entity_id, deleted_at)
           VALUES ($1, $2, $3, $4)
           ON CONFLICT (owner_id, entity_type, entity_id)
           DO UPDATE SET deleted_at = EXCLUDED.deleted_at`,
          [ownerId, tombstone.entityType, tombstone.entityId, tombstone.deletedAtDate]
        );
        recordMap.delete(key);
        tombstoneMap.set(key, tombstone.deletedAt);
      }

      const allRecords = await client.query(
        `SELECT entity_type, entity_id, data, record_updated_at
           FROM ledger_records WHERE owner_id = $1
          ORDER BY entity_type, entity_id`,
        [ownerId]
      );
      const allTombstones = await client.query(
        `SELECT entity_type, entity_id, deleted_at
           FROM ledger_tombstones WHERE owner_id = $1
          ORDER BY entity_type, entity_id`,
        [ownerId]
      );
      return buildSyncResponse(allRecords.rows, allTombstones.rows, Date.now());
    });

    res.json(payload);
  })
);

module.exports = router;
