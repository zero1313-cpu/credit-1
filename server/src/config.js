'use strict';

const path = require('node:path');
const dotenv = require('dotenv');

dotenv.config({ path: path.resolve(__dirname, '..', '.env') });

function required(name, { minLength = 1 } = {}) {
  const value = (process.env[name] || '').trim();
  if (value.length < minLength) {
    throw new Error(
      `Missing required environment variable ${name}. ` +
        'See server/.env.example and configure it in your hosting provider.'
    );
  }
  return value;
}

function optional(name, fallback = '') {
  return (process.env[name] || fallback).trim();
}

function bool(name, fallback = false) {
  const raw = optional(name);
  if (!raw) return fallback;
  return ['1', 'true', 'yes', 'on'].includes(raw.toLowerCase());
}

function int(name, fallback) {
  const raw = optional(name);
  if (!raw) return fallback;
  const parsed = Number.parseInt(raw, 10);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function list(name) {
  return optional(name)
    .split(',')
    .map((entry) => entry.trim())
    .filter(Boolean);
}

const nodeEnv = optional('NODE_ENV', 'development');

const config = {
  nodeEnv,
  isProduction: nodeEnv === 'production',
  port: int('PORT', 8080),
  databaseUrl: required('DATABASE_URL'),
  jwtSecret: required('JWT_SECRET', { minLength: 32 }),
  jwtIssuer: optional('JWT_ISSUER', 'credit-logger'),
  jwtAudience: optional('JWT_AUDIENCE', 'credit-logger-android'),
  accessTokenTtlSeconds: int('ACCESS_TOKEN_TTL_SECONDS', 900),
  refreshTokenTtlDays: int('REFRESH_TOKEN_TTL_DAYS', 30),
  googleClientIds: list('GOOGLE_CLIENT_IDS'),
  corsOrigins: list('CORS_ORIGINS'),
  trustProxy: bool('TRUST_PROXY', false),
  mail: {
    host: optional('SMTP_HOST'),
    port: int('SMTP_PORT', 587),
    secure: bool('SMTP_SECURE', false),
    user: optional('SMTP_USER'),
    pass: optional('SMTP_PASS'),
    from: optional('MAIL_FROM', 'Credit Logger <no-reply@example.com>'),
  },
  bcryptRounds: int('BCRYPT_ROUNDS', 12),
};

config.mail.enabled = Boolean(config.mail.host && config.mail.from);

module.exports = config;
