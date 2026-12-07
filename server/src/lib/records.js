'use strict';

const { ApiError } = require('./errors');

const API_KEY_TO_ENTITY = {
  persons: 'PERSONS',
  credits: 'CREDITS',
  events: 'EVENTS',
  payments: 'PAYMENTS',
  adjustments: 'ADJUSTMENTS',
  reminders: 'REMINDERS',
};

const ENTITY_TO_API_KEY = Object.fromEntries(
  Object.entries(API_KEY_TO_ENTITY).map(([key, entity]) => [entity, key])
);

const REQUIRED_FIELDS = {
  PERSONS: ['name', 'createdAt'],
  CREDITS: ['personId', 'creditNumber', 'originalPrincipalPaise', 'startDate', 'createdAt'],
  EVENTS: ['personId', 'creditId', 'eventType', 'effectiveDate', 'createdAt'],
  PAYMENTS: ['personId', 'paymentType', 'amountPaise', 'paymentDate', 'receiptNumber', 'createdAt'],
  ADJUSTMENTS: ['creditId', 'personId', 'effectiveDate', 'createdAt'],
  REMINDERS: ['personId', 'reminderDate', 'reminderTime', 'createdAt'],
};

const MAX_RECORD_BYTES = 256 * 1024;

/**
 * Turns a client supplied object into the canonical server record shape.
 * The authenticated owner is NEVER read from the record.
 */
function normalizeRecord(apiKey, raw, now = Date.now()) {
  const entityType = API_KEY_TO_ENTITY[apiKey];
  if (!entityType) {
    throw new ApiError(400, 'UNKNOWN_ENTITY', `Unknown record collection: ${apiKey}`);
  }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    throw new ApiError(400, 'INVALID_RECORD', 'Each record must be a JSON object.');
  }

  const id = typeof raw.id === 'string' ? raw.id.trim() : '';
  if (!id || id.length > 160) {
    throw new ApiError(400, 'INVALID_RECORD_ID', 'Each record needs a valid id.');
  }

  const updatedAt = Number(raw.updatedAt);
  if (!Number.isSafeInteger(updatedAt) || updatedAt <= 0) {
    throw new ApiError(400, 'INVALID_RECORD_TIME', 'Each record needs a positive updatedAt timestamp.');
  }
  if (updatedAt > now + 24 * 60 * 60 * 1000) {
    throw new ApiError(400, 'INVALID_RECORD_TIME', 'Record timestamp is too far in the future.');
  }

  for (const field of REQUIRED_FIELDS[entityType]) {
    if (raw[field] === undefined || raw[field] === null || raw[field] === '') {
      throw new ApiError(400, 'INVALID_RECORD', `${entityType} record is missing ${field}.`);
    }
  }

  const serialized = JSON.stringify(raw);
  if (Buffer.byteLength(serialized, 'utf8') > MAX_RECORD_BYTES) {
    throw new ApiError(413, 'RECORD_TOO_LARGE', 'A single record is too large to sync.');
  }

  // Strip anything that looks like client supplied ownership metadata.
  const data = { ...raw };
  delete data.ownerId;
  delete data.userId;
  delete data.owner_id;

  return {
    entityType,
    entityId: id,
    updatedAt,
    updatedAtDate: new Date(updatedAt),
    data,
  };
}

function normalizeTombstone(raw, now = Date.now()) {
  const entityType = API_KEY_TO_ENTITY[raw.entityType];
  if (!entityType) {
    throw new ApiError(400, 'UNKNOWN_ENTITY', `Unknown tombstone collection: ${raw.entityType}`);
  }
  const entityId = String(raw.entityId || '').trim();
  if (!entityId || entityId.length > 160) {
    throw new ApiError(400, 'INVALID_TOMBSTONE', 'Tombstone needs a valid entityId.');
  }
  const deletedAt = Number(raw.deletedAt);
  if (!Number.isSafeInteger(deletedAt) || deletedAt <= 0) {
    throw new ApiError(400, 'INVALID_TOMBSTONE', 'Tombstone needs a positive deletedAt timestamp.');
  }
  if (deletedAt > now + 24 * 60 * 60 * 1000) {
    throw new ApiError(400, 'INVALID_TOMBSTONE', 'Tombstone timestamp is too far in the future.');
  }
  return { entityType, entityId, deletedAt, deletedAtDate: new Date(deletedAt) };
}

/** Last-write-wins decision. Returns true when the incoming record wins. */
function incomingRecordWins(incomingUpdatedAt, existingUpdatedAt, tombstoneDeletedAt) {
  const floor = Math.max(existingUpdatedAt || 0, tombstoneDeletedAt || 0);
  return incomingUpdatedAt > floor;
}

/** Last-write-wins decision for deletions. */
function incomingTombstoneWins(deletedAt, existingUpdatedAt, existingTombstoneDeletedAt) {
  const floor = Math.max(existingUpdatedAt || 0, existingTombstoneDeletedAt || 0);
  return deletedAt > floor;
}

function toIso(ms) {
  return new Date(ms).toISOString();
}

function fromTimestamp(value) {
  if (!value) return 0;
  const time = value instanceof Date ? value.getTime() : new Date(value).getTime();
  return Number.isFinite(time) ? time : 0;
}

function buildSyncResponse(rows, tombstones, now = Date.now()) {
  const records = {
    persons: [],
    credits: [],
    events: [],
    payments: [],
    adjustments: [],
    reminders: [],
  };
  for (const row of rows) {
    const key = ENTITY_TO_API_KEY[row.entity_type];
    if (!key) continue;
    records[key].push(row.data);
  }
  return {
    serverTime: now,
    records,
    tombstones: tombstones.map((row) => ({
      entityType: ENTITY_TO_API_KEY[row.entity_type],
      entityId: row.entity_id,
      deletedAt: fromTimestamp(row.deleted_at),
    })),
  };
}

module.exports = {
  API_KEY_TO_ENTITY,
  ENTITY_TO_API_KEY,
  normalizeRecord,
  normalizeTombstone,
  incomingRecordWins,
  incomingTombstoneWins,
  buildSyncResponse,
  toIso,
  fromTimestamp,
};
