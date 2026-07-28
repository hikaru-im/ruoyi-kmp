# Room 3 Migration

## Dependency baseline

- `androidx.room3:room3-runtime:3.0.0`
- `androidx.room3:room3-compiler:3.0.0` through KSP
- `androidx.sqlite:sqlite-bundled:2.7.0`
- `androidx.sqlite:sqlite-async:2.7.0`

Room 3 moves the Room package from `androidx.room` to `androidx.room3`.
The database schema remains at version 8. Existing migrations are retained;
this migration does not reset local data or use destructive migration.

## Code changes

- Database migrations are suspend functions over `SQLiteConnection` and use
  `executeSQL`.
- Local business mutation plus outbox insertion uses `withWriteTransaction`.
- The common database factory receives its `SQLiteDriver` and query coroutine
  context from each platform, so common code has no JVM-only driver or
  dispatcher dependency.
- Android, JVM, `iosArm64`, and `iosSimulatorArm64` platform modules provide
  `BundledSQLiteDriver` and `Dispatchers.IO`. Room 3.0.0 does not publish an
  `iosX64` artifact, so that target is not part of this project.
- `sqlite-bundled` is declared only for Android, JVM, and supported iOS targets.
  It is not a Wasm dependency; Wasm keeps the cross-platform `sqlite-async` API
  and must provide its web driver and worker at application runtime.
- The Wasm source set now has its `Platform` actual declaration. A future Wasm
  application must still provide its web SQLite driver and worker at runtime;
  this repository currently has no Wasm application entry point.

## Verification

The following checks passed after the migration:

```text
./kotlin test --include-module=shared --platform=jvm
./kotlin build --module=shared --platform=jvm
./kotlin build --module=shared --platform=android
./kotlin build --module=shared --platform=wasmJs
./kotlin build --module=jvm-app --platform=jvm
./kotlin build --module=android-app --platform=android
```

The JVM shared test suite contains 11 passing tests, including the database
migration chain and the local outbox transaction behavior.

The `ios-app` Simulator target now resolves dependencies without the former
`iosX64 is not supported` error. Its build stops at `manageXCodeProject` on
Linux, as expected; packaging and running an iOS application requires macOS.

## iOS compatibility status

`iosArm64` cannot currently be compiled with Room 3 in this workspace. During
KSP processing, `room3-compiler` fails while resolving `kotlin.UByte`:

```text
IllegalStateException: cannot find required type XTypeName[kotlin.UByte / kotlin.UByte]
```

The project Kotlin toolchain is 2.3.21, while the newest available KSP line is
2.3.10. This occurs inside the Room 3 processing stack before application code
is generated. Do not treat iOS as release-verified until the Room/KSP/Kotlin
compatibility issue is resolved. Downgrading the workspace Kotlin toolchain is
a separate, repository-wide compatibility decision and is intentionally not
part of this migration.
