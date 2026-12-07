'use strict';

process.env.DATABASE_URL = process.env.DATABASE_URL || 'postgresql://unused';
process.env.JWT_SECRET = process.env.JWT_SECRET || 'test-secret-test-secret-test-secret-1234';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  hashPassword,
  verifyPassword,
  assertPasswordStrength,
  generateResetCode,
  hashResetCode,
  safeEqualHex,
} = require('../src/lib/passwords');
const {
  signAccessToken,
  verifyAccessToken,
  generateRefreshToken,
  hashRefreshToken,
} = require('../src/lib/tokens');

test('passwords hash and verify', async () => {
  const hash = await hashPassword('Secure123');
  assert.notEqual(hash, 'Secure123');
  assert.equal(await verifyPassword('Secure123', hash), true);
  assert.equal(await verifyPassword('Wrong123', hash), false);
  assert.equal(await verifyPassword('Secure123', null), false);
});

test('password policy rejects weak values', () => {
  assert.throws(() => assertPasswordStrength('short1'));
  assert.throws(() => assertPasswordStrength('alllettersonly'));
  assert.throws(() => assertPasswordStrength('1234567890'));
  assert.doesNotThrow(() => assertPasswordStrength('GoodPass1'));
});

test('reset codes are numeric, hashed and timing-safe comparable', () => {
  const code = generateResetCode();
  assert.match(code, /^\d{6}$/);
  const hash = hashResetCode(code);
  assert.equal(hash.length, 64);
  assert.equal(safeEqualHex(hash, hashResetCode(code)), true);
  assert.equal(safeEqualHex(hash, hashResetCode('000000')), false);
});

test('access tokens round-trip and reject tampering', () => {
  const token = signAccessToken({
    id: '11111111-1111-4111-8111-111111111111',
    email: 'a@b.com',
    provider: 'local',
  });
  const payload = verifyAccessToken(token);
  assert.equal(payload.email, 'a@b.com');
  assert.equal(payload.type, 'access');
  assert.throws(() => verifyAccessToken(token.slice(0, -2) + 'xx'));
  assert.throws(() => verifyAccessToken('not-a-token'));
});

test('refresh tokens are opaque and hashed at rest', () => {
  const token = generateRefreshToken();
  assert.ok(token.length >= 60);
  assert.equal(hashRefreshToken(token), hashRefreshToken(token));
  assert.notEqual(hashRefreshToken(token), token);
});
