'use strict';

const express = require('express');
const { pool, withTransaction } = require('../db');
const { ApiError, asyncHandler } = require('../lib/errors');
const { requireAuth } = require('../middleware/auth');
const { hashPassword, verifyPassword } = require('../lib/passwords');
const { mapUser } = require('../lib/session');
const {
  updateProfileSchema,
  changePasswordSchema,
  deleteAccountSchema,
} = require('../lib/validation');

const router = express.Router();
router.use(requireAuth);

router.get(
  '/',
  asyncHandler(async (req, res) => {
    res.json({ user: mapUser(req.user) });
  })
);

router.patch(
  '/',
  asyncHandler(async (req, res) => {
    const body = updateProfileSchema.parse(req.body);
    const updated = await pool.query(
      `UPDATE users
          SET name = COALESCE($2, name),
              photo_url = COALESCE($3, photo_url),
              updated_at = now()
        WHERE id = $1 AND deleted_at IS NULL
        RETURNING id, email, name, provider, photo_url, email_verified, created_at, updated_at`,
      [req.user.id, body.name ?? null, body.photoUrl ?? null]
    );
    res.json({ user: mapUser(updated.rows[0]) });
  })
);

router.post(
  '/password',
  asyncHandler(async (req, res) => {
    const body = changePasswordSchema.parse(req.body);
    const found = await pool.query(
      'SELECT password_hash FROM users WHERE id = $1 AND deleted_at IS NULL',
      [req.user.id]
    );
    if (!found.rows[0]?.password_hash) {
      throw new ApiError(
        400,
        'NO_PASSWORD_SET',
        'This account signs in with Google. Add a password flow is not enabled.'
      );
    }
    const valid = await verifyPassword(body.currentPassword, found.rows[0].password_hash);
    if (!valid) {
      throw new ApiError(400, 'INVALID_CURRENT_PASSWORD', 'Current password is incorrect.');
    }
    const nextHash = await hashPassword(body.newPassword);
    await withTransaction(async (client) => {
      await client.query('UPDATE users SET password_hash = $2, updated_at = now() WHERE id = $1', [
        req.user.id,
        nextHash,
      ]);
      // Keep the current access token, but retire refresh tokens except the newest
      // one so other devices must sign in again.
      await client.query(
        `UPDATE refresh_tokens SET revoked_at = now()
          WHERE user_id = $1 AND revoked_at IS NULL
            AND id NOT IN (
              SELECT id FROM refresh_tokens
               WHERE user_id = $1 AND revoked_at IS NULL
               ORDER BY created_at DESC LIMIT 1
            )`,
        [req.user.id]
      );
    });
    res.status(204).end();
  })
);

router.delete(
  '/',
  asyncHandler(async (req, res) => {
    const body = deleteAccountSchema.parse(req.body || {});
    const found = await pool.query(
      'SELECT password_hash FROM users WHERE id = $1 AND deleted_at IS NULL',
      [req.user.id]
    );
    if (found.rowCount === 0) throw new ApiError(404, 'ACCOUNT_NOT_FOUND', 'Account not found.');
    const passwordHash = found.rows[0].password_hash;
    if (passwordHash) {
      const valid = await verifyPassword(body.password || '', passwordHash);
      if (!valid) {
        throw new ApiError(400, 'INVALID_PASSWORD', 'Enter your password to delete the account.');
      }
    }
    // Cascades remove refresh tokens, reset codes, ledger records and tombstones.
    await pool.query('DELETE FROM users WHERE id = $1', [req.user.id]);
    res.status(204).end();
  })
);

module.exports = router;
