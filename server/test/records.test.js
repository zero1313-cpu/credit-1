'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  normalizeRecord,
  normalizeTombstone,
  incomingRecordWins,
  incomingTombstoneWins,
  buildSyncResponse,
} = require('../src/lib/records');

test('record normalization strips client supplied ownership fields', () => {
  const record = normalizeRecord('persons', {
    id: 'p1',
    name: 'Asha',
    createdAt: 1,
    updatedAt: 2,
    ownerId: 'attacker',
    userId: 'attacker',
    owner_id: 'attacker',
  });
  assert.equal(record.entityType, 'PERSONS');
  assert.equal(record.entityId, 'p1');
  assert.equal(record.data.ownerId, undefined);
  assert.equal(record.data.userId, undefined);
});

test('record normalization validates required fields and timestamps', () => {
  assert.throws(() => normalizeRecord('persons', { id: 'p1', updatedAt: 2, createdAt: 1 }));
  assert.throws(() => normalizeRecord('persons', { id: '', name: 'A', updatedAt: 1, createdAt: 1 }));
  assert.throws(() => normalizeRecord('persons', { id: 'p1', name: 'A', updatedAt: 0, createdAt: 1 }));
  assert.throws(() =>
    normalizeRecord('persons', {
      id: 'p1',
      name: 'A',
      updatedAt: Date.now() + 10 * 24 * 60 * 60 * 1000,
      createdAt: 1,
    })
  );
});

test('record normalization accepts every supported collection', () => {
  const base = { id: 'x', updatedAt: 2, createdAt: 1 };
  assert.doesNotThrow(() =>
    normalizeRecord('credits', {
      ...base,
      personId: 'p',
      creditNumber: 'CL-1',
      originalPrincipalPaise: 100,
      startDate: '2026-01-01',
    })
  );
  assert.doesNotThrow(() =>
    normalizeRecord('payments', {
      ...base,
      personId: 'p',
      paymentType: 'CREDIT',
      amountPaise: 100,
      paymentDate: '2026-01-01',
      receiptNumber: 'RC-1',
    })
  );
  assert.doesNotThrow(() =>
    normalizeRecord('events', {
      ...base,
      personId: 'p',
      creditId: 'c',
      eventType: 'CREDIT_CREATED',
      effectiveDate: '2026-01-01',
    })
  );
});

test('tombstones are validated', () => {
  const tombstone = normalizeTombstone({ entityType: 'persons', entityId: 'p1', deletedAt: 5 });
  assert.equal(tombstone.entityType, 'PERSONS');
  assert.throws(() => normalizeTombstone({ entityType: 'nope', entityId: 'p', deletedAt: 1 }));
  assert.throws(() => normalizeTombstone({ entityType: 'persons', entityId: 'p', deletedAt: -1 }));
});

test('last write wins for records against records and tombstones', () => {
  assert.equal(incomingRecordWins(10, 9, 0), true);
  assert.equal(incomingRecordWins(10, 10, 0), false);
  assert.equal(incomingRecordWins(10, 1, 11), false);
  assert.equal(incomingRecordWins(12, 1, 11), true);
});

test('last write wins for tombstones', () => {
  assert.equal(incomingTombstoneWins(10, 9, 0), true);
  assert.equal(incomingTombstoneWins(10, 10, 0), false);
  assert.equal(incomingTombstoneWins(9, 10, 0), false);
});

test('sync response uses the API collection names', () => {
  const response = buildSyncResponse(
    [
      {
        entity_type: 'PERSONS',
        entity_id: 'p1',
        data: { id: 'p1', name: 'Asha', updatedAt: 2 },
      },
    ],
    [{ entity_type: 'CREDITS', entity_id: 'c1', deleted_at: new Date(5) }],
    100
  );
  assert.equal(response.records.persons[0].name, 'Asha');
  assert.equal(response.tombstones[0].entityType, 'credits');
  assert.equal(response.tombstones[0].deletedAt, 5);
  assert.equal(response.serverTime, 100);
});
