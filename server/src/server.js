'use strict';

const config = require('./config');
const { createApp } = require('./app');
const { runMigrations, closePool } = require('./db');

async function main() {
  await runMigrations();
  const app = createApp();
  const server = app.listen(config.port, () => {
    console.info(`[api] Credit Logger API listening on :${config.port} (${config.nodeEnv})`);
  });

  const shutdown = async (signal) => {
    console.info(`[api] received ${signal}, shutting down`);
    server.close(async () => {
      await closePool().catch(() => {});
      process.exit(0);
    });
    setTimeout(() => process.exit(1), 10_000).unref();
  };
  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('SIGINT', () => shutdown('SIGINT'));
}

main().catch((error) => {
  console.error('[api] fatal startup error', error.message);
  process.exit(1);
});
