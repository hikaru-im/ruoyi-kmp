# Migration Progress

## Source baseline

- Core source: sibling `ruoyi-kotlin` baseline.
- Feature sources: `references/ruoyi-vue-pro/yudao-module-member`,
  `references/ruoyi-vue-pro/yudao-module-mp`, and
  `references/ruoyi-vue-pro/yudao-module-pay`.
- Migration scheme: Kotlin + Spring Boot 4 + Exposed + PostgreSQL, with KMP wire
  contracts kept separate from backend business modules.
- `references/ruoyi-vue-pro/` remains read-only and is excluded from the target build.

## Target state

- 8 backend modules: `common`, `framework`, `features/infra`, `features/system`,
  `features/member`, `features/mp`, `features/pay`, and `server`.
- 1 KMP contracts module targeting JVM, Android, and iOS.
- 4 client modules: shared, Android, iOS, and Desktop/JVM.
- Former Spring Starter modules are consolidated in `backend/framework`.
- Member, MP, and Pay retain independent compilation and OpenAPI groups under
  `backend/features`.
- The PostgreSQL core baseline remains identical to reference. Member, MP, and Pay
  schemas and optional data loads live in their own
  `backend/database/postgresql/<module>` directories and are generated from the
  three authoritative MySQL exports. Existing databases require a separately
  reviewed, version-specific incremental migration.

## Migrated features

- Member: users, addresses, tags, groups, levels, experience, points, sign-in,
  configuration, admin endpoints, app endpoints, and member events.
- MP: accounts, users, tags, materials, menus, messages, auto replies, templates,
  statistics, and WeChat SDK integration.
- Pay: applications, channels, orders, refunds, transfers, notifications, wallets,
  recharge packages, demo flows, provider clients, and Quartz jobs.
- Pay order/refund/transfer callbacks use conditional status updates and tenant-aware
  transaction boundaries. Wallet mutations use a Redisson lock and write continuous
  post-update balances to transaction records.

## Verification

- Production Kotlin files: 1396 under backend modules; 1408 including contracts and apps.
- Kotlin test files: 65 under backend modules; 67 including contracts and apps.
- Migrated model parity: 196 reference/current VO, DTO, BO, and DO models checked.
- Static API parity: 514 reference routes, 517 current routes, 0 missing.
- Runtime OpenAPI: 525 paths and 606 operations; member, mp, and pay grouped documents
  all return non-empty JSON.
- Frontend API gate: 2081 calls, `migrationMissing=0`, `stale=0`, `unresolved=0`, and
  `bodyUnresolved=0`; `vue-tsc --noEmit --skipLibCheck` passes.
- Backend tests: `./kotlin test` passes. Two optional PostgreSQL integration tests are
  skipped when `POSTGRESQL_INTEGRATION_URL` is not configured.
- Migrated feature tests: 17 H2/Exposed and state-machine scenarios across member, mp,
  and pay.
- Database gate: the three authoritative MySQL exports cover 33 tables, 570 columns,
  and 1925 data rows; the reference DO minimum coverage is 33 tables and 568
  columns. The combined target catalog has 82 tables, 1282 columns, 154 indexes,
  82 unique indexes, and 81 sequences. No business unique index is added unless it
  exists in the MySQL source.
- KMP target build: JVM and Android targets pass. The Room 3 migration supports
  `iosArm64` and `iosSimulatorArm64`; `iosX64` is intentionally excluded because
  Room 3.0.0 does not publish that target.
- Runtime smoke: health, login, permissions, Redis, member tag CRUD, MP account CRUD,
  Pay app CRUD, `createTime`, refresh token, and logout pass.

## External checks

- Old/new runtime OpenAPI comparison still requires `MIGRATION_OLD_OPENAPI_URL`.
- Full file upload/download smoke requires a configured master file storage entry.
- RabbitMQ is optional locally; set `MIGRATION_REQUIRE_RABBITMQ=true` where AMQP is required.
- iOS framework linking, simulator execution, and XCTest require macOS/Xcode.
