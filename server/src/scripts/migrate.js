'use strict';

const { runMigrations, closePool } = require('../db');

runMigrations()
  .then(async () => {
    console.info('[db] migrations complete');
    await closePool();
  })
  .catch(async (error) => {
    console.error('[db] migration failed', error);
    await closePool().catch(() => {});
    process.exit(1);
  });
