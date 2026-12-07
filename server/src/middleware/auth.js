'use strict';

const { pool } = require('../db');
const { ApiError, asyncHandler } = require('../lib/errors');
const { verifyAccessToken } = require('../lib/tokens');

/**
 * Authentication middleware. The user id always comes from the verified JWT,
 * never from a request body, query parameter or header supplied by the client.
 */
const requireAuth = asyncHandler(async (req, _res, next) => {
  const header = req.get('authorization') || '';
  const match = /^Bearer\s+(.+)$/i.exec(header);
  if (!match) {
    throw new ApiError(401, 'AUTH_REQUIRED', 'Please sign in to continue.');
  }
  const payload = verifyAccessToken(match[1].trim());
  const result = await pool.query(
    `SELECT id, email, name, provider, photo_url, email_verified, created_at, updated_at
       FROM users WHERE id = $1 AND deleted_at IS NULL`,
    [payload.sub]
  );
  if (result.rowCount === 0) {
    throw new ApiError(401, 'ACCOUNT_NOT_FOUND', 'This account no longer exists.');
  }
  req.user = result.rows[0];
  req.auth = payload;
  next();
});

module.exports = { requireAuth };
