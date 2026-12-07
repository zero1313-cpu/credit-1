'use strict';

const crypto = require('node:crypto');
const jwt = require('jsonwebtoken');
const config = require('../config');
const { ApiError } = require('./errors');

function signAccessToken(user) {
  return jwt.sign(
    {
      sub: user.id,
      email: user.email,
      provider: user.provider,
      type: 'access',
    },
    config.jwtSecret,
    {
      algorithm: 'HS256',
      expiresIn: config.accessTokenTtlSeconds,
      issuer: config.jwtIssuer,
      audience: config.jwtAudience,
    }
  );
}

function verifyAccessToken(token) {
  try {
    const payload = jwt.verify(token, config.jwtSecret, {
      algorithms: ['HS256'],
      issuer: config.jwtIssuer,
      audience: config.jwtAudience,
    });
    if (payload.type !== 'access' || typeof payload.sub !== 'string') {
      throw new ApiError(401, 'INVALID_TOKEN', 'Invalid access token.');
    }
    return payload;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    if (error?.name === 'TokenExpiredError') {
      throw new ApiError(401, 'TOKEN_EXPIRED', 'Your session expired. Please sign in again.');
    }
    throw new ApiError(401, 'INVALID_TOKEN', 'Invalid access token.');
  }
}

function generateRefreshToken() {
  return crypto.randomBytes(48).toString('base64url');
}

function hashRefreshToken(token) {
  return crypto.createHash('sha256').update(String(token)).digest('hex');
}

function refreshExpiryDate() {
  return new Date(Date.now() + config.refreshTokenTtlDays * 24 * 60 * 60 * 1000);
}

module.exports = {
  signAccessToken,
  verifyAccessToken,
  generateRefreshToken,
  hashRefreshToken,
  refreshExpiryDate,
};
