#!/usr/bin/env node

import { execFileSync, spawnSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const repoRoot = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');
const currentSql = path.join(repoRoot, 'backend/database/postgresql/ruoyi-vue-pro.sql');
const sourceSql = path.join(repoRoot, 'reference/sql/postgresql/ruoyi-vue-pro.sql');
const moduleSyncTool = path.join(repoRoot, 'tools/module-sql-sync.mjs');
const migratedModules = ['member', 'mp', 'pay'];
const migratedModuleSqlFiles = migratedModules.map(module => path.join(
  repoRoot,
  'backend',
  'database',
  'postgresql',
  module,
  `${module}.sql`,
));
const migratedModuleDataFiles = migratedModules.map(module => path.join(
  repoRoot,
  'backend',
  'database',
  'postgresql',
  module,
  'data.sql',
));
const database = process.env.MIGRATION_DB_NAME ?? 'ruoyi-kmp';
const username = process.env.MIGRATION_DB_USERNAME ?? 'postgres';
const password = process.env.MIGRATION_DB_PASSWORD ?? '123456';
const host = process.env.MIGRATION_DB_HOST ?? '127.0.0.1';
const port = process.env.MIGRATION_DB_PORT ?? '5432';
const container = process.env.MIGRATION_POSTGRES_CONTAINER ?? 'postgres';
const suffix = `${process.pid}_${crypto.randomBytes(4).toString('hex')}`;
const tempDatabase = `ruoyi_kmp_gate_${suffix}`;
const oldTempDatabase = `ruoyi_kotlin_gate_${suffix}`;
const oldDatabase = process.env.MIGRATION_OLD_DB_NAME;
const failures = [];
let client;

const migratedReferenceRoots = migratedModules.map(module => path.join(
  repoRoot,
  'reference',
  `yudao-module-${module}`,
  'src',
  'main',
  'java',
));

function fail(message) {
  failures.push(message);
  console.log(`FAIL ${message}`);
}

function pass(message) {
  console.log(`PASS ${message}`);
}

function sha256Text(text) {
  return crypto.createHash('sha256').update(text).digest('hex');
}

function appendSqlScripts(baseline, scripts) {
  return `${[baseline, ...scripts].map(text => text.trimEnd()).join('\n\n')}\n`;
}

function walkFiles(root, predicate) {
  const files = [];
  if (!fs.existsSync(root)) return files;
  for (const entry of fs.readdirSync(root, { withFileTypes: true })) {
    const absolute = path.join(root, entry.name);
    if (entry.isDirectory()) files.push(...walkFiles(absolute, predicate));
    else if (predicate(absolute)) files.push(absolute);
  }
  return files;
}

function camelToSnake(value) {
  return value
    .replace(/([A-Z]+)([A-Z][a-z])/g, '$1_$2')
    .replace(/([a-z0-9])([A-Z])/g, '$1_$2')
    .toLowerCase();
}

function declaredReferenceFields(text) {
  const code = text
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\/\/.*$/gm, '');
  const classMatch = code.match(/public\s+class\s+\w+DO\b[^\{]*\{/);
  if (!classMatch || classMatch.index === undefined) return [];
  const lines = code.slice(classMatch.index).split(/\r?\n/);
  const fields = [];
  let depth = 0;
  for (const line of lines) {
    if (depth === 1) {
      const field = line.match(/^\s*private\s+(?!static\b)(?:final\s+)?[\w.$<>, ?\[\]]+\s+([A-Za-z_]\w*)\s*;/)?.[1];
      if (field) fields.push(field);
    }
    depth += (line.match(/\{/g) ?? []).length;
    depth -= (line.match(/\}/g) ?? []).length;
    if (depth === 0 && fields.length > 0) break;
  }
  return fields;
}

function referenceModuleSchemas() {
  const schemas = new Map();
  for (const root of migratedReferenceRoots) {
    for (const file of walkFiles(root, candidate => candidate.endsWith('.java') && candidate.includes(`${path.sep}dal${path.sep}dataobject${path.sep}`))) {
      const text = fs.readFileSync(file, 'utf8');
      const tableName = text.match(/@TableName\s*\(\s*(?:value\s*=\s*)?["']([^"']+)["']/)?.[1];
      if (!tableName) continue;
      const columns = new Set(['creator', 'create_time', 'updater', 'update_time', 'deleted', 'tenant_id']);
      for (const field of declaredReferenceFields(text)) columns.add(camelToSnake(field));
      const sequence = text.match(/@KeySequence\s*\(\s*["']([^"']+)["']\s*\)/)?.[1] ?? null;
      schemas.set(tableName, { columns, sequence, file });
    }
  }
  return schemas;
}

function migratedSqlSchemas(sqlBlock) {
  const schemas = new Map();
  for (const match of sqlBlock.matchAll(/CREATE\s+TABLE\s+"?([a-z0-9_]+)"?\s*\(([\s\S]*?)\);/gi)) {
    const columns = new Set();
    for (const line of match[2].split(/\r?\n/)) {
      const column = line.match(/^\s*"?([a-z][a-z0-9_]*)"?\s+/i)?.[1]?.toLowerCase();
      if (column && !['constraint', 'primary', 'unique', 'foreign', 'check'].includes(column)) columns.add(column);
    }
    schemas.set(match[1].toLowerCase(), { columns });
  }
  return schemas;
}

function checkMigratedReferenceSchema(migratedSqlText) {
  const before = failures.length;
  const expected = referenceModuleSchemas();
  const actual = migratedSqlSchemas(migratedSqlText);
  const sequences = new Set([...migratedSqlText.matchAll(/CREATE\s+SEQUENCE\s+"?([a-z0-9_]+)"?/gi)].map(match => match[1].toLowerCase()));

  for (const tableName of expected.keys()) {
    if (!actual.has(tableName)) fail(`Migrated SQL table is missing for reference DO: ${tableName}`);
  }
  for (const tableName of actual.keys()) {
    if (!expected.has(tableName)) fail(`Migrated SQL has no reference DO: ${tableName}`);
  }
  for (const [tableName, reference] of expected) {
    const table = actual.get(tableName);
    if (!table) continue;
    const missing = [...reference.columns].filter(column => !table.columns.has(column)).sort();
    if (missing.length) fail(`Migrated SQL ${tableName} misses reference columns: ${missing.join(', ')}`);
    if (reference.sequence && !sequences.has(reference.sequence.toLowerCase())) {
      fail(`Migrated SQL sequence is missing for ${tableName}: ${reference.sequence}`);
    }
  }
  if (failures.length === before) {
    pass(`reference DO schema parity: tables=${expected.size}, columns=${[...expected.values()].reduce((sum, item) => sum + item.columns.size, 0)}`);
  }
}

function commandExists(command) {
  try {
    execFileSync('sh', ['-lc', `command -v ${command}`], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
}

function run(args, input) {
  const result = spawnSync(client.command, [...client.prefix, ...args], {
    input,
    encoding: 'utf8',
    env: client.env,
    maxBuffer: 32 * 1024 * 1024,
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    throw new Error((result.stderr || result.stdout || `exit ${result.status}`).trim());
  }
  return result.stdout.trim();
}

function useClient() {
  if (commandExists('psql')) {
    client = {
      command: 'psql',
      prefix: [],
      env: { ...process.env, PGHOST: host, PGPORT: port, PGPASSWORD: password },
    };
    return;
  }
  if (commandExists('docker')) {
    client = { command: 'docker', prefix: ['exec', '-i', container, 'psql'], env: process.env };
    return;
  }
  throw new Error('Neither psql nor docker is available; cannot inspect PostgreSQL catalog.');
}

function runUtility(name, args, input) {
  const command = client.command === 'docker' ? 'docker' : name;
  const utilityArgs = client.command === 'docker'
    ? ['exec', '-i', container, name, '-U', username, ...args]
    : ['-U', username, ...args];
  const result = spawnSync(command, utilityArgs, {
    input,
    encoding: 'utf8',
    env: client.env,
    maxBuffer: 32 * 1024 * 1024,
  });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error((result.stderr || result.stdout || `exit ${result.status}`).trim());
  return result.stdout;
}

function catalogQuery() {
  return `
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.table_name), '[]'::json)
    FROM (
      SELECT table_name
      FROM information_schema.tables
      WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.table_name, x.ordinal_position), '[]'::json)
    FROM (
      SELECT table_name, ordinal_position, column_name, data_type, udt_name,
             is_nullable, COALESCE(column_default, '') AS column_default
      FROM information_schema.columns
      WHERE table_schema = 'public'
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.table_name, x.constraint_name), '[]'::json)
    FROM (
      SELECT tc.table_name, tc.constraint_name,
             COALESCE(string_agg(kcu.column_name, ',' ORDER BY kcu.ordinal_position), '') AS columns
      FROM information_schema.table_constraints tc
      JOIN information_schema.key_column_usage kcu
        ON kcu.constraint_schema = tc.constraint_schema
       AND kcu.constraint_name = tc.constraint_name
       AND kcu.table_name = tc.table_name
      WHERE tc.constraint_schema = 'public' AND tc.constraint_type = 'PRIMARY KEY'
      GROUP BY tc.table_name, tc.constraint_name
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.tablename, x.indexname), '[]'::json)
    FROM (
      SELECT tablename, indexname, indexdef
      FROM pg_indexes
      WHERE schemaname = 'public'
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.table_name, x.constraint_name), '[]'::json)
    FROM (
      SELECT tc.table_name, tc.constraint_name,
             COALESCE(string_agg(kcu.column_name, ',' ORDER BY kcu.ordinal_position), '') AS columns
      FROM information_schema.table_constraints tc
      JOIN information_schema.key_column_usage kcu
        ON kcu.constraint_schema = tc.constraint_schema
       AND kcu.constraint_name = tc.constraint_name
       AND kcu.table_name = tc.table_name
      WHERE tc.constraint_schema = 'public' AND tc.constraint_type = 'UNIQUE'
      GROUP BY tc.table_name, tc.constraint_name
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.tablename, x.indexname), '[]'::json)
    FROM (
      SELECT tablename, indexname, indexdef
      FROM pg_indexes
      WHERE schemaname = 'public' AND indexdef LIKE 'CREATE UNIQUE INDEX%'
    ) x;
    SELECT COALESCE(json_agg(row_to_json(x) ORDER BY x.sequence_name), '[]'::json)
    FROM (
      SELECT sequence_name
      FROM information_schema.sequences
      WHERE sequence_schema = 'public'
    ) x;
  `.trim().split(';').map(statement => `${statement};`).join('\n');
}

function readCatalog(databaseName) {
  const output = run(['-U', username, '-d', databaseName, '-At', '-q', '-c', catalogQuery()]);
  const rows = output.split(/\r?\n/).filter(Boolean);
  if (rows.length !== 7) throw new Error(`Expected 7 catalog result sets, received ${rows.length}`);
  return rows.map(row => JSON.parse(row));
}

function compareCatalog(expected, actual) {
  const labels = ['tables', 'columns', 'primary keys', 'indexes', 'unique constraints', 'unique indexes', 'sequences'];
  let equal = true;
  for (let index = 0; index < labels.length; index += 1) {
    const expectedJson = JSON.stringify(expected[index]);
    const actualJson = JSON.stringify(actual[index]);
    if (expectedJson === actualJson) {
      pass(`PostgreSQL ${labels[index]}: ${actual[index].length}`);
      continue;
    }
    equal = false;
    const expectedSet = new Set(expected[index].map(item => JSON.stringify(item)));
    const actualSet = new Set(actual[index].map(item => JSON.stringify(item)));
    const missing = [...expectedSet].filter(item => !actualSet.has(item)).slice(0, 20).map(item => JSON.parse(item));
    const extra = [...actualSet].filter(item => !expectedSet.has(item)).slice(0, 20).map(item => JSON.parse(item));
    fail(`PostgreSQL ${labels[index]} differ: expected=${expected[index].length} actual=${actual[index].length}`);
    if (missing.length) console.log(`  missing: ${JSON.stringify(missing)}`);
    if (extra.length) console.log(`  extra: ${JSON.stringify(extra)}`);
  }
  return equal;
}

function checkSeeds(databaseName) {
  const checks = [
    ['admin user in tenant 1', "SELECT EXISTS (SELECT 1 FROM system_users WHERE username = 'admin' AND tenant_id = 1 AND deleted = 0);"],
    ['enabled tenant 1', 'SELECT EXISTS (SELECT 1 FROM system_tenant WHERE id = 1 AND status = 0 AND deleted = 0);'],
    ['super-admin role', "SELECT EXISTS (SELECT 1 FROM system_role WHERE code = 'super_admin' AND tenant_id = 1 AND deleted = 0);"],
    ['admin super-admin assignment', "SELECT EXISTS (SELECT 1 FROM system_user_role ur JOIN system_users u ON u.id = ur.user_id JOIN system_role r ON r.id = ur.role_id WHERE u.username = 'admin' AND u.tenant_id = 1 AND r.code = 'super_admin' AND ur.deleted = 0);"],
    ['menu seed data', 'SELECT EXISTS (SELECT 1 FROM system_menu WHERE deleted = 0);'],
    ['role-menu seed data', 'SELECT EXISTS (SELECT 1 FROM system_role_menu WHERE deleted = 0);'],
  ];
  for (const [label, query] of checks) {
    const value = run(['-U', username, '-d', databaseName, '-At', '-q', '-c', query]);
    if (value === 't') pass(`seed: ${label}`); else fail(`seed is missing or invalid: ${label}`);
  }
}

function checkCoreFlow(databaseName, label) {
  const sql = `
    BEGIN;
    DO $gate$
    DECLARE gate_id bigint;
    BEGIN
      gate_id := nextval('yudao_demo01_contact_seq');
      INSERT INTO yudao_demo01_contact
        (id, name, sex, birthday, description, creator, updater, tenant_id)
      VALUES
        (gate_id, 'migration-gate', 1, CURRENT_TIMESTAMP, 'create', 'gate', 'gate', 1);
      UPDATE yudao_demo01_contact SET name = 'migration-gate-updated', description = 'update'
      WHERE id = gate_id AND tenant_id = 1;
      IF NOT FOUND THEN RAISE EXCEPTION 'core flow update failed'; END IF;
      DELETE FROM yudao_demo01_contact WHERE id = gate_id AND tenant_id = 1;
      IF NOT FOUND THEN RAISE EXCEPTION 'core flow delete failed'; END IF;
    END $gate$;
    ROLLBACK;
  `;
  run(['-U', username, '-d', databaseName, '-v', 'ON_ERROR_STOP=1', '-q', '-c', sql]);
  pass(`${label} database core create/update/delete flow`);
}

async function main() {
  console.log(`Database gate: ${database} (${host}:${port})`);
  const sync = spawnSync(process.execPath, [moduleSyncTool, '--check'], {
    encoding: 'utf8',
    env: process.env,
    maxBuffer: 32 * 1024 * 1024,
  });
  if (sync.stdout) process.stdout.write(sync.stdout);
  if (sync.stderr) process.stderr.write(sync.stderr);
  if (sync.status !== 0) fail('member/mp/pay generated SQL differs from the MySQL exports');

  const missingSqlFiles = [currentSql, sourceSql, ...migratedModuleSqlFiles, ...migratedModuleDataFiles].filter(file => !fs.existsSync(file));
  if (missingSqlFiles.length) {
    fail(`SQL file missing: ${missingSqlFiles.join(', ')}`);
    process.exitCode = 1;
    return;
  }
  let currentSqlText;
  let sourceSqlText;
  let migratedSqlTexts;
  let completeCurrentSqlText;
  let completeSourceSqlText;
  try {
    currentSqlText = fs.readFileSync(currentSql, 'utf8');
    sourceSqlText = fs.readFileSync(sourceSql, 'utf8');
    migratedSqlTexts = migratedModuleSqlFiles.map(file => fs.readFileSync(file, 'utf8'));
    const migratedDataTexts = migratedModuleDataFiles.map(file => fs.readFileSync(file, 'utf8'));
    completeCurrentSqlText = appendSqlScripts(currentSqlText, [...migratedSqlTexts, ...migratedDataTexts]);
    completeSourceSqlText = appendSqlScripts(sourceSqlText, [...migratedSqlTexts, ...migratedDataTexts]);
  } catch (error) {
    fail(`Unable to prepare migrated SQL baselines: ${error.message}`);
    process.exitCode = 1;
    return;
  }
  checkMigratedReferenceSchema(migratedSqlTexts.join('\n\n'));
  const currentHash = sha256Text(currentSqlText);
  const sourceHash = sha256Text(sourceSqlText);
  if (currentHash === sourceHash) pass(`migration SQL baseline hash: ${currentHash}`);
  else fail(`migration SQL baseline differs from ruoyi-kotlin reference: ${currentHash} != ${sourceHash}`);

  try {
    useClient();
    runUtility('dropdb', ['--if-exists', tempDatabase]);
    runUtility('dropdb', ['--if-exists', oldTempDatabase]);
    runUtility('createdb', [tempDatabase]);
    runUtility('createdb', [oldTempDatabase]);
    console.log(`Loading baseline plus module schemas into isolated database ${tempDatabase}...`);
    run(['-U', username, '-d', tempDatabase, '-v', 'ON_ERROR_STOP=1', '-q'], completeCurrentSqlText);
    console.log(`Loading reference baseline plus module schemas into isolated database ${oldTempDatabase}...`);
    run(['-U', username, '-d', oldTempDatabase, '-v', 'ON_ERROR_STOP=1', '-q'], completeSourceSqlText);
    const expected = readCatalog(tempDatabase);
    const sourceCatalog = readCatalog(oldTempDatabase);
    const actual = readCatalog(database);
    compareCatalog(sourceCatalog, expected);
    compareCatalog(expected, actual);
    checkSeeds(database);
    checkCoreFlow(oldTempDatabase, 'migration source');
    checkCoreFlow(tempDatabase, 'migration target baseline');
    checkCoreFlow(database, 'live target');
    if (oldDatabase) {
      compareCatalog(sourceCatalog, readCatalog(oldDatabase));
      checkSeeds(oldDatabase);
      checkCoreFlow(oldDatabase, 'live source');
    } else if (process.env.MIGRATION_REQUIRE_OLD_DATABASE === 'true') {
      fail('MIGRATION_REQUIRE_OLD_DATABASE=true but MIGRATION_OLD_DB_NAME is empty');
    } else {
      console.log('WARN MIGRATION_OLD_DB_NAME is not set; isolated source SQL is used as the old database.');
    }
  } catch (error) {
    fail(`PostgreSQL catalog check unavailable: ${error.message}`);
  } finally {
    if (client) {
      try { runUtility('dropdb', ['--if-exists', tempDatabase]); } catch (error) { console.log(`WARN unable to remove ${tempDatabase}: ${error.message}`); }
      try { runUtility('dropdb', ['--if-exists', oldTempDatabase]); } catch (error) { console.log(`WARN unable to remove ${oldTempDatabase}: ${error.message}`); }
    }
  }

  console.log(`Summary: failures=${failures.length}`);
  process.exitCode = failures.length ? 1 : 0;
}

await main();
