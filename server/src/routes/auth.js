'use strict';

const express = require('express');
const rateLimit = require('express-rate-limit');
const { OAuth2Client } = require('google-auth-library');
const config = require('../config');
const { pool, withTransaction } = require('../db');
const { ApiError, asyncHandler } = require('../lib/errors');
const {
  hashPassword,
  verifyPassword,
  burnPasswordComparison,
  generateResetCode,
  hashResetCode,
  safeEqualHex,
} = require('../lib/passwords');
const { hashRefreshToken } = require('../lib/tokens');
const { sendPasswordResetCode } = require('../lib/mail');
const { issueSession, mapUser } = require('../lib/session');
const {
  registerSchema,
  loginSchema,
  refreshSchema,
  logoutSchema,
  googleSchema,
  forgotSchema,
  resetSchema,
} = require('../lib/validation');

const router = express.Router();
const googleClient = new OAuth2Client();

const authLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 20,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: { code: 'RATE_LIMITED', message: 'Too many attempts. Please wait and retry.' } },
});

const resetLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 8,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: { code: 'RATE_LIMITED', message: 'Too many attempts. Please wait and retry.' } },
});

router.post(
  '/register',
  authLimiter,
  asyncHandler(async (req, res) => {
    const body = registerSchema.parse(req.body);
    const passwordHash = await hashPassword(body.password);
    const result = await withTransaction(async (client) => {
      const existing = await client.query(
        'SELECT id FROM users WHERE lower(email) = $1 AND deleted_at IS NULL',
        [body.email]
      );
      if (existing.rowCount > 0) {
        throw new ApiError(409, 'ACCOUNT_EXISTS', 'An account with this email already exists.');
      }
      const inserted = await client.query(
        `INSERT INTO users (email, name, password_hash, provider, email_verified)
         VALUES ($1, $2, $3, 'local', false)
         RETURNING id, email, name, provider, photo_url, email_verified, created_at, updated_at`,
        [body.email, body.name, passwordHash]
      );
      await client.query('DELETE FROM refresh_tokens WHERE user_id = $1 AND expires_at < now()', [
        inserted.rows[0].id,
      ]);
      return issueSession(client, inserted.rows[0], body.deviceName);
    });
    res.status(201).json(result);
  })
);

router.post(
  '/login',
  authLimiter,
  asyncHandler(async (req, res) => {
    const body = loginSchema.parse(req.body);
    const found = await pool.query(
      `SELECT id, email, name, password_hash, provider, photo_url, email_verified, created_at, updated_at
         FROM users WHERE lower(email) = $1 AND deleted_at IS NULL`,
      [body.email]
    );
    if (found.rowCount === 0) {
      await burnPasswordComparison(body.password);
      throw new ApiError(401, 'INVALID_CREDENTIALS', 'Email or password is incorrect.');
    }
    const user = found.rows[0];
    if (!user.password_hash) {
      // Do not disclose that the address exists but uses Google Sign-In.
      await burnPasswordComparison(body.password);
      throw new ApiError(401, 'INVALID_CREDENTIALS', 'Email or password is incorrect.');
    }
    const valid = await verifyPassword(body.password, user.password_hash);
    if (!valid) {
      throw new ApiError(401, 'INVALID_CREDENTIALS', 'Email or password is incorrect.');
    }
    const session = await withTransaction((client) => issueSession(client, user, body.deviceName));
    res.json(session);
  })
);

router.post(
  '/google',
  authLimiter,
  asyncHandler(async (req, res) => {
    if (config.googleClientIds.length === 0) {
      throw new ApiError(
        503,
        'GOOGLE_AUTH_NOT_CONFIGURED',
        'Google Sign-In is not configured on this server yet.'
      );
    }
    const body = googleSchema.parse(req.body);
    let payload;
    try {
      const ticket = await googleClient.verifyIdToken({
        idToken: body.idToken,
        audience: config.googleClientIds,
      });
      payload = ticket.getPayload();
    } catch (_) {
      throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'Google sign-in could not be verified.');
    }
    if (!payload?.sub || !payload.email || !payload.email_verified) {
      throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'This Google account has no verified email.');
    }
    const email = payload.email.toLowerCase();
    const name = (payload.name || email.split('@')[0]).slice(0, 80);

    const session = await withTransaction(async (client) => {
      let row = (
        await client.query(
          `SELECT id, email, name, provider, photo_url, email_verified, created_at, updated_at
             FROM users WHERE google_sub = $1 AND deleted_at IS NULL FOR UPDATE`,
          [payload.sub]
        )
      ).rows[0];

      if (!row) {
        const byEmail = (
          await client.query(
            `SELECT id, email, name, provider, google_sub, photo_url, email_verified, created_at, updated_at
               FROM users WHERE lower(email) = $1 AND deleted_at IS NULL FOR UPDATE`,
            [email]
          )
        ).rows[0];

        if (byEmail && !byEmail.google_sub) {
          row = (
            await client.query(
              `UPDATE users
                  SET google_sub = $2,
                      email_verified = true,
                      provider = CASE WHEN password_hash IS NULL THEN 'google' ELSE provider END,
                      photo_url = COALESCE(NULLIF(photo_url, ''), $3),
                      updated_at = now()
                WHERE id = $1
                RETURNING id, email, name, provider, photo_url, email_verified, created_at, updated_at`,
              [byEmail.id, payload.sub, payload.picture || null]
            )
          ).rows[0];
        } else if (byEmail) {
          throw new ApiError(
            409,
            'ACCOUNT_LINKED_ELSEWHERE',
            'This email is already linked to another sign-in method.'
          );
        } else {
          row = (
            await client.query(
              `INSERT INTO users (email, name, provider, google_sub, photo_url, email_verified)
               VALUES ($1, $2, 'google', $3, $4, true)
               RETURNING id, email, name, provider, photo_url, email_verified, created_at, updated_at`,
              [email, name, payload.sub, payload.picture || null]
            )
          ).rows[0];
        }
      }
      return issueSession(client, row, body.deviceName);
    });

    res.json(session);
  })
);

router.post(
  '/refresh',
  authLimiter,
  asyncHandler(async (req, res) => {
    const body = refreshSchema.parse(req.body);
    const tokenHash = hashRefreshToken(body.refreshToken);
    const session = await withTransaction(async (client) => {
      const found = await client.query(
        `SELECT t.id AS token_id, t.revoked_at, t.expires_at,
                u.id, u.email, u.name, u.provider, u.photo_url, u.email_verified,
                u.created_at, u.updated_at
           FROM refresh_tokens t
           JOIN users u ON u.id = t.user_id
          WHERE t.token_hash = $1 AND u.deleted_at IS NULL
          FOR UPDATE OF t`,
        [tokenHash]
      );
      if (found.rowCount === 0) {
        throw new ApiError(401, 'INVALID_REFRESH_TOKEN', 'Please sign in again.');
      }
      const row = found.rows[0];
      if (row.revoked_at || new Date(row.expires_at).getTime() <= Date.now()) {
        throw new ApiError(401, 'INVALID_REFRESH_TOKEN', 'Please sign in again.');
      }
      await client.query('UPDATE refresh_tokens SET revoked_at = now() WHERE id = $1', [
        row.token_id,
      ]);
      return issueSession(client, row, req.get('user-agent'));
    });
    res.json(session);
  })
);

router.post(
  '/logout',
  asyncHandler(async (req, res) => {
    const body = logoutSchema.parse(req.body || {});
    if (body.refreshToken) {
      await pool.query(
        'UPDATE refresh_tokens SET revoked_at = now() WHERE token_hash = $1 AND revoked_at IS NULL',
        [hashRefreshToken(body.refreshToken)]
      );
    }
    res.status(204).end();
  })
);

router.post(
  '/password/forgot',
  resetLimiter,
  asyncHandler(async (req, res) => {
    const body = forgotSchema.parse(req.body);
    const found = await pool.query(
      `SELECT id, email, name FROM users
        WHERE lower(email) = $1 AND deleted_at IS NULL AND password_hash IS NOT NULL`,
      [body.email]
    );
    if (found.rowCount === 0) {
      // Deliberately identical response to prevent account enumeration.
      return res.status(202).json({
        message: 'If an account exists, a reset code has been sent.',
      });
    }
    const user = found.rows[0];
    const code = generateResetCode();
    const expiresAt = new Date(Date.now() + 15 * 60 * 1000);
    await withTransaction(async (client) => {
      await client.query(
        `UPDATE password_reset_codes SET used_at = now()
          WHERE user_id = $1 AND used_at IS NULL`,
        [user.id]
      );
      await client.query(
        `INSERT INTO password_reset_codes (user_id, code_hash, expires_at)
         VALUES ($1, $2, $3)`,
        [user.id, hashResetCode(code), expiresAt]
      );
    });
    let delivery;
    try {
      delivery = await sendPasswordResetCode({ to: user.email, code, name: user.name });
    } catch (error) {
      // Never reveal whether the address exists or whether mail delivery is
      // configured: both paths return the same public response. Operators see
      // the real cause in the server log.
      console.error('[auth] password reset delivery failed:', error.message);
      return res.status(202).json({
        message: 'If an account exists, a reset code has been sent.',
      });
    }
    const payload = { message: 'If an account exists, a reset code has been sent.' };
    if (!config.isProduction && delivery.devCode) payload.devCode = delivery.devCode;
    res.status(202).json(payload);
  })
);

router.post(
  '/password/reset',
  resetLimiter,
  asyncHandler(async (req, res) => {
    const body = resetSchema.parse(req.body);
    const passwordHash = await hashPassword(body.newPassword);
    await withTransaction(async (client) => {
      const user = (
        await client.query(
          `SELECT id FROM users
            WHERE lower(email) = $1 AND deleted_at IS NULL AND password_hash IS NOT NULL
            FOR UPDATE`,
          [body.email]
        )
      ).rows[0];
      if (!user) throw new ApiError(400, 'INVALID_RESET_CODE', 'The reset code is invalid.');

      const codeRow = (
        await client.query(
          `SELECT id, code_hash, attempts FROM password_reset_codes
            WHERE user_id = $1 AND used_at IS NULL AND expires_at > now()
            ORDER BY created_at DESC LIMIT 1
            FOR UPDATE`,
          [user.id]
        )
      ).rows[0];
      if (!codeRow) {
        throw new ApiError(400, 'INVALID_RESET_CODE', 'The reset code expired. Request a new one.');
      }
      if (codeRow.attempts >= 5) {
        throw new ApiError(429, 'TOO_MANY_RESET_ATTEMPTS', 'Request a new reset code.');
      }
      const matches = safeEqualHex(codeRow.code_hash, hashResetCode(body.code));
      if (!matches) {
        await client.query('UPDATE password_reset_codes SET attempts = attempts + 1 WHERE id = $1', [
          codeRow.id,
        ]);
        throw new ApiError(400, 'INVALID_RESET_CODE', 'The reset code is invalid.');
      }
      await client.query('UPDATE users SET password_hash = $2, updated_at = now() WHERE id = $1', [
        user.id,
        passwordHash,
      ]);
      await client.query('UPDATE password_reset_codes SET used_at = now() WHERE id = $1', [
        codeRow.id,
      ]);
      await client.query(
        'UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL',
        [user.id]
      );
    });
    res.status(204).end();
  })
);

// Exposed for tests to assert mapped account payloads stay stable.
router.get('/_me-shape', (req, res) => {
  res.json({ keys: Object.keys(mapUser({})) });
});

module.exports = router;
