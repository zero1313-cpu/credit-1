'use strict';

/**
 * Full API integration test. Requires a disposable PostgreSQL database:
 *   DATABASE_URL=postgresql://postgres@127.0.0.1:5433/credit_logger_test?sslmode=disable \
 *   JWT_SECRET=integration-secret-integration-secret-123 \
 *   npm run test:integration
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const request = require('supertest');

process.env.NODE_ENV = process.env.NODE_ENV || 'test';
process.env.JWT_SECRET =
  process.env.JWT_SECRET || 'integration-secret-integration-secret-123';
if (!process.env.DATABASE_URL) {
  test('integration suite skipped: DATABASE_URL not set', () => {});
  return;
}

const { pool, runMigrations, closePool } = require('../src/db');
const { createApp } = require('../src/app');

const app = createApp();
const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;
const userA = { email: `a-${suffix}@example.com`, password: 'Secure123', name: 'Asha A' };
const userB = { email: `b-${suffix}@example.com`, password: 'Secure123', name: 'Bilal B' };

let tokenA;
let tokenB;
let refreshA;

test.before(async () => {
  await runMigrations({ info: () => {}, error: console.error });
});

test.after(async () => {
  await pool.query('DELETE FROM users WHERE email LIKE $1', [`%-${suffix}@example.com`]);
  await closePool();
});

test('health endpoint reports the database', async () => {
  const response = await request(app).get('/v1/health').expect(200);
  assert.equal(response.body.status, 'ok');
});

test('unauthenticated sync is rejected', async () => {
  await request(app).post('/v1/sync').send({}).expect(401);
});

test('registration returns a session', async () => {
  const response = await request(app).post('/v1/auth/register').send(userA).expect(201);
  assert.equal(response.body.user.email, userA.email);
  assert.ok(response.body.accessToken);
  assert.ok(response.body.refreshToken);
  tokenA = response.body.accessToken;
  refreshA = response.body.refreshToken;
});

test('duplicate registration is rejected', async () => {
  await request(app).post('/v1/auth/register').send(userA).expect(409);
});

test('wrong password is rejected', async () => {
  await request(app)
    .post('/v1/auth/login')
    .send({ email: userA.email, password: 'Wrong123' })
    .expect(401);
});

test('login works with correct credentials', async () => {
  const response = await request(app)
    .post('/v1/auth/login')
    .send({ email: userA.email, password: userA.password })
    .expect(200);
  tokenA = response.body.accessToken;
  refreshA = response.body.refreshToken;
});

test('account profile is available', async () => {
  const response = await request(app)
    .get('/v1/me')
    .set('Authorization', `Bearer ${tokenA}`)
    .expect(200);
  assert.equal(response.body.user.name, 'Asha A');
});

test('user A can sync records', async () => {
  const record = {
    id: 'person-shared-id',
    name: 'Shared Person',
    createdAt: 1000,
    updatedAt: 1000,
    ownerId: 'user-b-attacker',
  };
  const response = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({ records: { persons: [record] } })
    .expect(200);
  assert.equal(response.body.records.persons.length, 1);
  assert.equal(response.body.records.persons[0].ownerId, undefined);
});

test('user B cannot see user A records even with the same record id', async () => {
  const registered = await request(app).post('/v1/auth/register').send(userB).expect(201);
  tokenB = registered.body.accessToken;

  const empty = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenB}`)
    .send({})
    .expect(200);
  assert.equal(empty.body.records.persons.length, 0);

  await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenB}`)
    .send({
      records: {
        persons: [{ id: 'person-shared-id', name: 'B Person', createdAt: 1, updatedAt: 2000 }],
      },
    })
    .expect(200);

  const aView = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({})
    .expect(200);
  assert.equal(aView.body.records.persons[0].name, 'Shared Person');

  const bView = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenB}`)
    .send({})
    .expect(200);
  assert.equal(bView.body.records.persons[0].name, 'B Person');
});

test('tombstones delete only the owner record', async () => {
  const response = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({
      tombstones: [{ entityType: 'persons', entityId: 'person-shared-id', deletedAt: 3000 }],
    })
    .expect(200);
  assert.equal(response.body.records.persons.length, 0);
  assert.equal(response.body.tombstones[0].entityId, 'person-shared-id');

  const bView = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenB}`)
    .send({})
    .expect(200);
  assert.equal(bView.body.records.persons.length, 1);
});

test('an older update cannot overwrite a newer record', async () => {
  await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({
      records: {
        persons: [{ id: 'conflict-id', name: 'Newest', createdAt: 1, updatedAt: 5000 }],
      },
    })
    .expect(200);
  const response = await request(app)
    .post('/v1/sync')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({
      records: {
        persons: [{ id: 'conflict-id', name: 'Older', createdAt: 1, updatedAt: 4000 }],
      },
    })
    .expect(200);
  const row = response.body.records.persons.find((person) => person.id === 'conflict-id');
  assert.equal(row.name, 'Newest');
});

test('refresh rotates tokens', async () => {
  const response = await request(app)
    .post('/v1/auth/refresh')
    .send({ refreshToken: refreshA })
    .expect(200);
  assert.ok(response.body.accessToken);
  assert.notEqual(response.body.refreshToken, refreshA);
  await request(app).post('/v1/auth/refresh').send({ refreshToken: refreshA }).expect(401);
  refreshA = response.body.refreshToken;
});

test('password reset flow works in development', async () => {
  const forgot = await request(app)
    .post('/v1/auth/password/forgot')
    .send({ email: userA.email })
    .expect(202);
  assert.match(forgot.body.devCode, /^\d{6}$/);
  await request(app)
    .post('/v1/auth/password/reset')
    .send({ email: userA.email, code: forgot.body.devCode, newPassword: 'NewSecure123' })
    .expect(204);
  const login = await request(app)
    .post('/v1/auth/login')
    .send({ email: userA.email, password: 'NewSecure123' })
    .expect(200);
  tokenA = login.body.accessToken;
});

test('account deletion removes synchronized data', async () => {
  await request(app)
    .delete('/v1/me')
    .set('Authorization', `Bearer ${tokenA}`)
    .send({ password: 'NewSecure123', confirmation: 'DELETE' })
    .expect(204);
  const remaining = await pool.query('SELECT count(*)::int AS count FROM ledger_records WHERE entity_id = $1', [
    'conflict-id',
  ]);
  assert.equal(remaining.rows[0].count, 0);
});
