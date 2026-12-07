'use strict';

const config = require('../config');
const {
  signAccessToken,
  generateRefreshToken,
  hashRefreshToken,
  refreshExpiryDate,
} = require('./tokens');

function mapUser(row) {
  return {
    id: row.id,
    email: row.email,
    name: row.name,
    provider: row.provider,
    photoUrl: row.photo_url || '',
    emailVerified: Boolean(row.email_verified),
    createdAt: row.created_at ? new Date(row.created_at).getTime() : 0,
    updatedAt: row.updated_at ? new Date(row.updated_at).getTime() : 0,
  };
}

async function issueSession(client, user, deviceName) {
  const accessToken = signAccessToken(user);
  const refreshToken = generateRefreshToken();
  const expiresAt = refreshExpiryDate();
  await client.query(
    `INSERT INTO refresh_tokens (user_id, token_hash, expires_at, user_agent)
     VALUES ($1, $2, $3, $4)`,
    [user.id, hashRefreshToken(refreshToken), expiresAt, deviceName || null]
  );
  return {
    user: mapUser(user),
    accessToken,
    refreshToken,
    expiresIn: config.accessTokenTtlSeconds,
    refreshExpiresAt: expiresAt.getTime(),
  };
}

module.exports = { mapUser, issueSession };
