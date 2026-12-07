'use strict';

const bcrypt = require('bcryptjs');
const crypto = require('node:crypto');
const config = require('../config');
const { ApiError } = require('./errors');

// Precomputed hash used to keep login timing similar for unknown emails.
const DUMMY_HASH = bcrypt.hashSync('credit-logger-dummy-password-1', 10);

function assertPasswordStrength(password) {
  if (typeof password !== 'string' || password.length < 8) {
    throw new ApiError(400, 'WEAK_PASSWORD', 'Password must be at least 8 characters.');
  }
  if (password.length > 128) {
    throw new ApiError(400, 'WEAK_PASSWORD', 'Password must be at most 128 characters.');
  }
  if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
    throw new ApiError(
      400,
      'WEAK_PASSWORD',
      'Password must include at least one letter and one number.'
    );
  }
}

async function hashPassword(password) {
  assertPasswordStrength(password);
  return bcrypt.hash(password, config.bcryptRounds);
}

async function verifyPassword(password, hash) {
  if (typeof password !== 'string' || !hash) {
    await bcrypt.compare(password || '', DUMMY_HASH).catch(() => false);
    return false;
  }
  return bcrypt.compare(password, hash);
}

async function burnPasswordComparison(password) {
  await bcrypt.compare(password || '', DUMMY_HASH).catch(() => false);
}

function generateResetCode() {
  return String(crypto.randomInt(100000, 1000000));
}

function hashResetCode(code) {
  return crypto
    .createHash('sha256')
    .update(`${config.jwtSecret}:reset:${String(code).trim()}`)
    .digest('hex');
}

function safeEqualHex(a, b) {
  const bufferA = Buffer.from(String(a), 'hex');
  const bufferB = Buffer.from(String(b), 'hex');
  return bufferA.length === bufferB.length && crypto.timingSafeEqual(bufferA, bufferB);
}

module.exports = {
  assertPasswordStrength,
  hashPassword,
  verifyPassword,
  burnPasswordComparison,
  generateResetCode,
  hashResetCode,
  safeEqualHex,
};
