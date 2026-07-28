# Migration Gate

This project uses seven independent migration gates. Run the narrow gate while
developing, then run the full orchestrator before merging or deploying.

## Run

Start PostgreSQL and Redis, start the backend, then run from the repository
root:

```bash
MIGRATION_BASE_URL=http://127.0.0.1:48080 \
MIGRATION_OPENAPI_URL=http://127.0.0.1:48080/v3/api-docs \
MIGRATION_OLD_OPENAPI_URL=http://127.0.0.1:48083/v3/api-docs \
MIGRATION_PASSWORD=admin123 \
./scripts/full-migration-gate.sh
```

The individual gates are:

```bash
./scripts/config-parity.sh
./scripts/api-contract-diff.sh
./scripts/frontend-api-check.sh
./scripts/backend-unit-test.sh
./scripts/backend-smoke-test.sh
./scripts/database-schema-check.sh
./scripts/kmp-target-build.sh
```

The API smoke test sends JSON to the login endpoint:

```json
{"username":"admin","password":"admin123"}
```

Opening the login URL in a browser sends a `GET` with no JSON and is not a valid
login test. An empty body or a body missing `username` or `password` correctly
returns business code `400`; the common response wrapper currently keeps HTTP
status 200. Captcha is only added when `yudao.captcha.enable` is true and a
verification value is provided.

## Checks

- `config-parity.sh` checks backend profiles, frontend environment switches,
  API prefixes, login DTO required fields, encryption settings, and prevents
  public tenant discovery from participating in token refresh.
- `api-contract-diff.sh` checks route, method, required parameter, request body,
  response schema, permission annotation, and tenant-ignore parity. It requires
  `MIGRATION_OLD_OPENAPI_URL` and compares two running OpenAPI documents. Set
  `MIGRATION_REQUIRE_RUNTIME_OPENAPI=false` only for an explicitly static-only
  local check.
- `frontend-api-check.sh` scans normal, upload, download, and streaming calls,
  reports unresolved dynamic URLs, compares active calls with OpenAPI, and runs
  the selected web application's typecheck.
- `backend-unit-test.sh` runs JVM, Android, contract serialization, framework,
  and backend tests configured in the Kotlin project.
- `database-schema-check.sh` verifies that the current core SQL baseline matches
  the reference hash, checks that the generated member/mp/pay scripts are current,
  loads the three module schemas and optional data into an isolated PostgreSQL
  database, and compares tables, columns, types, defaults, nullability, primary
  keys, indexes, unique constraints, sequences, and required admin/tenant/role/menu
  seeds with the live database. The authoritative MySQL exports contain 33 tables,
  570 columns, and 1925 module data rows; the current combined catalog contains 82
  tables, 1282 columns, 154 indexes, 82 unique indexes, and 81 sequences.
- `kmp-target-build.sh` builds every backend JVM module, shared/contracts JVM
  and Android targets, Android/JVM apps, and all three iOS source targets. iOS
  linking runs on macOS; Linux performs source compilation only.
- `backend-smoke-test.sh` checks health, OpenAPI, public tenant discovery,
  negative and positive login cases, permissions, Redis, contact CRUD with
  cleanup, multipart file upload/download/delete, refresh token, logout, and
  RabbitMQ AMQP authentication and virtual-host access.

RabbitMQ connection, protocol, credential, or virtual-host failures are
reported as warnings locally. To make them blocking in CI, run with
`MIGRATION_REQUIRE_RABBITMQ=true`.

File storage is blocking by default. The smoke test creates a disposable local
storage config, makes it master, uploads/downloads/deletes a real file, restores
the original master, and removes the temporary config and directory. Set
`MIGRATION_TEMP_FILE_STORAGE=false` to test the configured deployment storage;
combine it with `MIGRATION_REQUIRE_FILE_STORAGE=true` to make that external
storage mandatory. Use `MIGRATION_SKIP_FILE_SMOKE=true` only when intentionally
excluding the flow.

Module SQL is generated and checked with:

```bash
node tools/module-sql-sync.mjs --write
node tools/module-sql-sync.mjs --check
node tools/module-database-verify.mjs
```

The module `<module>.sql` files contain structure and `data.sql` files contain
optional rows from the MySQL exports. They are baseline scripts that may drop and
recreate module tables; existing environments must use a separately reviewed,
versioned incremental migration. PostgreSQL uses its native collation at runtime;
the source MySQL charset/collation metadata is retained in generated SQL comments.

For a captcha-enabled environment, set `MIGRATION_CAPTCHA_REQUIRED=true`.
The smoke test requests a real block-puzzle challenge, reads its one-time point
from the configured Redis database, reproduces the frontend AES-ECB payload,
checks it, and then logs in. `MIGRATION_CAPTCHA_VERIFICATION` remains available
as an override for a non-standard captcha provider.

## Login Triage

Run these first when login returns `code=400` or the browser logs
`Refresh token is null`:

```bash
./scripts/config-parity.sh
MIGRATION_BACKEND_URL=http://127.0.0.1:48080 \
MIGRATION_PROXY_URL=http://127.0.0.1:5999 \
./scripts/login-triage.sh
MIGRATION_BASE_URL=http://127.0.0.1:48080 ./scripts/backend-smoke-test.sh
./scripts/frontend-api-check.sh
```

`login-triage.sh` posts three bodies to both the backend and the frontend proxy:
an empty object, a request missing `password`, and a complete
`username`/`password` request. The first two must produce business code `400`;
the complete request must reach authentication successfully (or reach captcha
validation when captcha is enabled). A backend/proxy mismatch points to proxy
configuration, while matching results with an empty browser Network payload
point to the form submission path.

Inspect the browser Network request, not only the Console. The request must be
`POST /admin-api/system/auth/login`, use `Content-Type: application/json`, and
contain non-empty `username` and `password`. Public tenant discovery uses a
client without token-refresh behavior, so stale browser tokens cannot prevent
the login page from loading tenant data.

After changing backend code or local configuration, restart the backend before
running the API smoke test. A stale process can keep an old Redis password or
old serializer configuration and produce 500 responses even when the source
tree is fixed.
