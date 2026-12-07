'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  registerSchema,
  loginSchema,
  resetSchema,
  syncSchema,
  updateProfileSchema,
  deleteAccountSchema,
} = require('../src/lib/validation');

test('registration accepts a strong password and normalizes email', () => {
  const parsed = registerSchema.parse({
    email: '  Person@Example.COM ',
    password: 'Secure123',
    name: '  Asha  ',
  });
  assert.equal(parsed.email, 'person@example.com');
  assert.equal(parsed.name, 'Asha');
});

test('registration rejects weak passwords and invalid email', () => {
  assert.throws(() => registerSchema.parse({ email: 'bad', password: 'Secure123', name: 'A' }));
  assert.throws(() => registerSchema.parse({ email: 'a@b.com', password: 'short', name: 'A' }));
  assert.throws(() => registerSchema.parse({ email: 'a@b.com', password: 'onlyletters', name: 'A' }));
  assert.throws(() => registerSchema.parse({ email: 'a@b.com', password: '12345678', name: 'A' }));
});

test('login schema rejects extra owner fields', () => {
  assert.throws(() =>
    loginSchema.parse({ email: 'a@b.com', password: 'Secure123', userId: 'attacker' })
  );
});

test('reset schema requires a six digit code', () => {
  assert.throws(() =>
    resetSchema.parse({ email: 'a@b.com', code: '123', newPassword: 'Secure123' })
  );
  const parsed = resetSchema.parse({
    email: 'a@b.com',
    code: '012345',
    newPassword: 'Secure123',
  });
  assert.equal(parsed.code, '012345');
});

test('sync schema accepts known collections and rejects unknown ones', () => {
  const parsed = syncSchema.parse({
    records: { persons: [{ id: 'p1', name: 'Asha', createdAt: 1, updatedAt: 2 }] },
    tombstones: [{ entityType: 'credits', entityId: 'c1', deletedAt: 5 }],
  });
  assert.equal(parsed.records.persons.length, 1);
  assert.throws(() =>
    syncSchema.parse({ records: { owners: [{ id: 'x' }] } })
  );
});

test('profile updates must use HTTPS photo URLs', () => {
  assert.throws(() => updateProfileSchema.parse({ photoUrl: 'http://example.com/a.jpg' }));
  const parsed = updateProfileSchema.parse({ photoUrl: 'https://example.com/a.jpg' });
  assert.equal(parsed.photoUrl, 'https://example.com/a.jpg');
});

test('account deletion requires literal confirmation', () => {
  assert.throws(() => deleteAccountSchema.parse({ confirmation: 'yes' }));
  assert.equal(deleteAccountSchema.parse({ confirmation: 'DELETE' }).confirmation, 'DELETE');
});
