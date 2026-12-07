'use strict';

const express = require('express');
const helmet = require('helmet');
const cors = require('cors');
const rateLimit = require('express-rate-limit');
const config = require('./config');
const { healthCheck } = require('./db');
const { notFound, errorHandler, asyncHandler } = require('./lib/errors');
const authRoutes = require('./routes/auth');
const accountRoutes = require('./routes/account');
const syncRoutes = require('./routes/sync');

function createApp() {
  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', config.trustProxy ? 1 : false);

  app.use(
    helmet({
      contentSecurityPolicy: false,
      crossOriginResourcePolicy: { policy: 'same-site' },
    })
  );

  if (config.corsOrigins.length > 0) {
    app.use(
      cors({
        origin: config.corsOrigins,
        methods: ['GET', 'POST', 'PATCH', 'DELETE', 'OPTIONS'],
        allowedHeaders: ['Authorization', 'Content-Type'],
        maxAge: 600,
      })
    );
  }

  app.use(express.json({ limit: '12mb' }));

  app.use(
    rateLimit({
      windowMs: 15 * 60 * 1000,
      limit: 600,
      standardHeaders: 'draft-7',
      legacyHeaders: false,
      skip: (req) => req.path === '/health' || req.path === '/v1/health',
      message: { error: { code: 'RATE_LIMITED', message: 'Too many requests. Slow down.' } },
    })
  );

  const health = asyncHandler(async (_req, res) => {
    const ok = await healthCheck();
    res.status(ok ? 200 : 503).json({
      status: ok ? 'ok' : 'degraded',
      service: 'credit-logger-api',
      version: '2.0.0',
      time: new Date().toISOString(),
    });
  });
  app.get('/health', health);
  app.get('/v1/health', health);

  app.use('/v1/auth', authRoutes);
  app.use('/v1/me', accountRoutes);
  app.use('/v1/sync', syncRoutes);

  app.use(notFound);
  app.use(errorHandler);
  return app;
}

module.exports = { createApp };
