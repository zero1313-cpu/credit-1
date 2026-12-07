# Credit Logger

A premium, offline-first credit ledger for Android. Credit Logger tracks people,
credits, interest, payments, adjustments, reminders and receipts with exact
decimal arithmetic, and adds optional account-based synchronization through a
small HTTPS service backed by Neon PostgreSQL.

The Android app **never** connects to PostgreSQL. It talks only to the account
API over HTTPS, and all database credentials stay in the server environment.
Every account's rows are isolated by a server-derived `owner_id`; the client
cannot choose or override an owner.

---

## Highlights

- **Local-first ledger** — Room stores everything on the device. Every feature
  works with no connection and no account.
- **Account sync** — email/password or Google Sign-In, access + rotating refresh
  tokens, server-side authorization, last-write-wins sync with deletion
  tombstones.
- **Per-account databases** — each signed-in account gets its own Room database
  file. The existing local ledger remains available as a guest database and can
  be linked to an account once, with the guest copy retained as a backup.
- **Financial accuracy** — integer paise and `BigDecimal` arithmetic; monthly,
  yearly, simple and compound interest; anniversary calculations; leap years;
  interest-first payments; adjustments; receipts; reports.
- **Material 3 UI** — dark navy / violet / gold theme, responsive rail layout,
  loading, empty and error states, accessible controls, and a deliberately small
  Settings screen: Account, Appearance, Language, Notifications, Security, About.
- **No secrets in the APK** — only a public API base URL and a public Google web
  client ID are compiled in. Tokens are sealed with an Android Keystore AES/GCM
  key; passwords and PINs use PBKDF2-SHA256.

---

## Repository layout

```
app/                         Android client (Kotlin, Compose, Room)
  src/main/java/com/example/
    data/local/              Room entities, DAOs, migration, sync tombstones
    data/repository/         Ledger business/data layer
    data/remote/             HTTPS API client
    data/sync/               Sync engine + WorkManager worker
    data/export/             JSON backup/import and PDF/share helpers
    domain/engine/           Interest and statement engine
    domain/account/          Account/session models
    security/                PIN, biometrics, encrypted auth store
    ui/                      Compose screens, navigation, theme, ViewModel
server/                      Node.js account/sync API (Express + pg)
  migrations/                SQL schema migrations
  src/                       Config, auth, routes, sync, mail, migrations
  test/                      Unit tests
  test-integration/          PostgreSQL integration tests
.github/workflows/           CI: Android APK + backend tests
```

---

## Android app

### Requirements

- JDK 21
- Android SDK platform 36 and build-tools 36
- Gradle 9.3.1 (the wrapper is included)

### Build

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
```

Debug builds are signed with `debug.keystore` in the repository root. It is
git-ignored, so create it once on a fresh clone (CI does this automatically):

```bash
keytool -genkeypair -v -keystore debug.keystore -storepass android \
  -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

To enable account features, supply the public API URL and Google web client ID
at build time. They become `BuildConfig` constants; no secret is involved.

```bash
./gradlew :app:assembleDebug \
  -PCREDIT_LOGGER_API_URL="https://your-service.example.com" \
  -PGOOGLE_WEB_CLIENT_ID="1234567890-abc.apps.googleusercontent.com"
```

You can also set `CREDIT_LOGGER_API_URL` / `GOOGLE_WEB_CLIENT_ID` as environment
variables. When the API URL is blank, the app builds in local-only mode and the
account screen explains that sync is not configured.

For release builds, configure signing through environment variables used by
`app/build.gradle.kts`:

| Variable | Purpose |
| --- | --- |
| `KEYSTORE_PATH` | Path to the upload keystore (default `my-upload-key.jks`) |
| `STORE_PASSWORD` | Keystore password |
| `KEY_PASSWORD` | Key password (alias is `upload`) |

Never commit a keystore or its passwords.

### Startup flow

1. Open the active account database (guest by default).
2. Load settings/security and show the onboarding screen on first run.
3. If an account session exists, validate/refresh it and show the app.
4. If configured and signed out, show the account gate with **Continue without
   an account**.
5. When online, refresh the profile and sync pending local changes, then fetch
   the server snapshot. Status is shown under Settings → Account.
6. If offline, all edits are written locally and synchronized later by
   WorkManager.

### Account isolation and local data

- Database files are named from a sanitized, stable form of the account id, for
  example `credit_logger_ledger_u<id>.db`. The legacy `credit_logger_ledger.db`
  is the guest database.
- Signing out switches the UI back to the guest database; the account database
  stays on disk for the next sign-in.
- The first time an account signs in, the user can choose **Link this device's
  local ledger**. The guest database is checkpointed and copied into the new
  account database. The guest copy is never modified, so nothing is lost.
- Deleting the account removes the server rows and the local account database,
  then returns to guest/local-only mode.

### Sync protocol

`POST /v1/sync` accepts:

```json
{
  "records": {
    "persons": [], "credits": [], "events": [],
    "payments": [], "adjustments": [], "reminders": []
  },
  "tombstones": [
    { "entityType": "persons", "entityId": "...", "deletedAt": 1730000000000 }
  ]
}
```

and returns the full server snapshot for the authenticated owner plus that
owner's tombstones. Conflicts are resolved by millisecond `updatedAt` /
`deletedAt` (last write wins). The server ignores any `ownerId`/`userId` field
inside a record; ownership always comes from the verified JWT. Local Room delete
triggers record tombstones automatically.

### Useful commands

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

---

## Account API

### Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/v1/health` | Liveness + database check |
| `POST` | `/v1/auth/register` | Create an email/password account |
| `POST` | `/v1/auth/login` | Email/password sign-in |
| `POST` | `/v1/auth/google` | Exchange a Google ID token for an app session |
| `POST` | `/v1/auth/refresh` | Rotate refresh token, issue new access token |
| `POST` | `/v1/auth/logout` | Revoke a refresh token |
| `POST` | `/v1/auth/password/forgot` | Send a reset code (no account enumeration) |
| `POST` | `/v1/auth/password/reset` | Reset password with a one-time code |
| `GET` | `/v1/me` | Current account profile |
| `PATCH` | `/v1/me` | Update display name |
| `POST` | `/v1/me/password` | Change password |
| `DELETE` | `/v1/me` | Delete the account and its ledger |
| `POST` | `/v1/sync` | Bidirectional ledger sync |

### Security model

- Passwords: bcrypt (configurable cost), constant-time comparison paths.
- Access tokens: short-lived JWTs signed with `JWT_SECRET`, issuer/audience
  checked.
- Refresh tokens: random opaque values; only SHA-256 hashes are stored, rotated
  on every refresh, revoked on logout/password reset/account deletion.
- Password reset codes: hashed, single-use, expire after 15 minutes, limited
  attempts, uniform responses to prevent account enumeration.
- Authorization: every account/sync query is scoped by `req.user.id` from the
  verified JWT. Request bodies cannot select another owner.
- Rate limiting, Helmet security headers, JSON body limits, Zod validation,
  structured error responses.
- Database: pooled `pg` connections, migrations under an advisory lock, and
  transactional sync so partial writes cannot occur.

### Backend local setup

```bash
cd server
cp .env.example .env
# Fill DATABASE_URL and JWT_SECRET at minimum
npm ci
npm run migrate
npm start
```

Health check: `curl http://localhost:8080/v1/health`.

### Neon configuration

1. Create/choose a Neon project and branch (PostgreSQL 16+ recommended).
2. Copy the **pooled** connection string (contains `-pooler`) into the hosting
   provider's `DATABASE_URL`. Keep `sslmode=require`.
3. Set `JWT_SECRET` to at least 32 random characters, e.g.
   `openssl rand -base64 48`.
4. Run `npm run migrate` once from a trusted environment, or let the service run
   migrations at startup (the server applies pending migrations with an advisory
   lock).
5. Add `GOOGLE_CLIENT_IDS` (comma separated web client IDs) and SMTP settings if
   Google Sign-In and password reset email are required.

**Never put `DATABASE_URL`, `JWT_SECRET`, SMTP credentials, or OAuth client
secrets in the Android project, APK, committed files, or GitHub.** Only the
public HTTPS API URL and public Google web client ID are needed by the app.

### Google Sign-In

- Create an Android OAuth client for package
  `com.aistudio.creditlogger.kxmpzq` with the release SHA-1.
- Create a Web OAuth client and use its client ID as `GOOGLE_WEB_CLIENT_ID` in
  the Android build and in the server's `GOOGLE_CLIENT_IDS`.
- The Android Credential Manager returns an ID token; the backend verifies it
  with `google-auth-library` before issuing the app session.

### Deployment

`server/Dockerfile` runs the API with Node 20+. Any container host or Node host
with HTTPS works (Render, Fly.io, Railway, Cloud Run, a VM behind Caddy, etc.).
Set all environment variables in the host dashboard, never in the repo. The
Android app only needs the public base URL at build time.

### Backend tests

Unit tests need no database:

```bash
cd server
npm test
```

Integration tests need a PostgreSQL database and a test JWT secret:

```bash
DATABASE_URL='postgresql://postgres@127.0.0.1:5432/credit_logger_test?sslmode=disable' \
JWT_SECRET='integration-secret-integration-secret-123' \
NODE_ENV=test \
npm run test:integration
```

The integration suite covers health, registration, duplicate registration,
login, profile access, sync push/pull, cross-user isolation, tombstones,
conflict resolution, refresh rotation, password reset, and account deletion.

---

## Continuous integration

`.github/workflows/build-apk.yml`:

- runs backend unit and integration tests against a PostgreSQL service;
- runs Android unit tests and lint;
- builds a debug APK with debug signing;
- optionally builds a signed release APK when release signing secrets are set;
- uploads both APKs as artifacts.

Configure these repository **variables** (Settings → Secrets and variables →
Actions → Variables):

- `CREDIT_LOGGER_API_URL` — public HTTPS base URL of the account service.
- `GOOGLE_WEB_CLIENT_ID` — public web OAuth client ID.

Optional release **secrets**:

- `ANDROID_KEYSTORE_BASE64` — base64 of the upload keystore.
- `ANDROID_STORE_PASSWORD` — keystore password.
- `ANDROID_KEY_PASSWORD` — key password.

If release secrets are absent, CI still produces a debug APK.

---

## Data ownership and backup

- JSON export/import remains available in Settings → Account (all data or
  transactions only). Imports validate schema, size, references, and support
  safe merge or replace-all.
- Syncing never deletes a row merely because another device has not uploaded it
  yet; last-write-wins uses timestamps and tombstones.
- Signing out does not delete local data. Account deletion is explicit, requires
  the password when one is set, and shows a destructive confirmation.
- The guest database is retained after linking to an account, providing a
  recovery path if a user changes their mind.

---

## License

Private project. All rights reserved.
