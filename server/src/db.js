'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { Pool } = require('pg');
const config = require('./config');

/**
 * Single process-wide pool. Neon works best with a small pool per instance.
 * DATABASE_URL should point at the Neon "-pooler" endpoint on serverless hosts.
 */
const pool = new Pool({
  connectionString: config.databaseUrl,
  max: Number.parseInt(process.env.PGPOOL_MAX || '10', 10),
  idleTimeoutMillis: 30_000,
  connectionTimeoutMillis: 10_000,
  ssl: config.databaseUrl.includes('sslmode=disable') ? false : { rejectUnauthorized: true },
  application_name: 'credit-logger-api',
});

pool.on('error', (error) => {
  // Never crash the whole API because an idle client was reset by the network.
  console.error('[db] idle client error', error.message);
});

async function withTransaction(work) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await work(client);
    await client.query('COMMIT');
    return result;
  } catch (error) {
    try {
      await client.query('ROLLBACK');
    } catch (_) {
      // Ignore rollback failures, the original error is more useful.
    }
    throw error;
  } finally {
    client.release();
  }
}

async function runMigrations(logger = console) {
  const migrationsDir = path.resolve(__dirname, '..', 'migrations');
  const files = fs
    .readdirSync(migrationsDir)
    .filter((file) => file.endsWith('.sql'))
    .sort();

  const client = await pool.connect();
  try {
    await client.query('SELECT pg_advisory_lock(748291734)');
    await client.query(`
      CREATE TABLE IF NOT EXISTS schema_migrations (
        id text PRIMARY KEY,
        applied_at timestamptz NOT NULL DEFAULT now()
      )
    `);
    for (const file of files) {
      const already = await client.query('SELECT 1 FROM schema_migrations WHERE id = $1', [file]);
      if (already.rowCount > 0) continue;
      const sql = fs.readFileSync(path.join(migrationsDir, file), 'utf8');
      logger.info(`[db] applying migration ${file}`);
      await client.query('BEGIN');
      try {
        await client.query(sql);
        await client.query('INSERT INTO schema_migrations (id) VALUES ($1)', [file]);
        await client.query('COMMIT');
      } catch (error) {
        await client.query('ROLLBACK');
        throw error;
      }
    }
  } finally {
    await client.query('SELECT pg_advisory_unlock(748291734)').catch(() => {});
    client.release();
  }
}

async function healthCheck() {
  const result = await pool.query('SELECT 1 AS ok');
  return result.rows[0]?.ok === 1;
}

async function closePool() {
  await pool.end();
}

module.exports = { pool, withTransaction, runMigrations, healthCheck, closePool };
