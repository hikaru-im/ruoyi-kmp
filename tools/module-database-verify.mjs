#!/usr/bin/env node

import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';
import { fileURLToPath } from 'node:url';

import {
  MODULES,
  loadModule,
  postgresType,
  quoteIdentifier,
  sequenceName,
  verifyCoreBaseline,
} from './module-sql-sync.mjs';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const mysqlContainer = process.env.MIGRATION_MYSQL_CONTAINER ?? 'mysql';
const postgresContainer = process.env.MIGRATION_POSTGRES_CONTAINER ?? 'postgres';
const mysqlUser = process.env.MIGRATION_MYSQL_USERNAME ?? 'root';
const mysqlPassword = process.env.MIGRATION_MYSQL_PASSWORD ?? '123456';
const postgresUser = process.env.MIGRATION_DB_USERNAME ?? 'postgres';
const suffix = `${process.pid}_${Date.now().toString(36)}`;
const mysqlDatabase = `ruoyi_kmp_mysql_${suffix}`;
const postgresDatabase = `ruoyi_kmp_pg_${suffix}`;

function invariant(condition, message) {
  if (!condition) throw new Error(message);
}

function run(command, args, { input = undefined, maxBuffer = 64 * 1024 * 1024 } = {}) {
  const result = spawnSync(command, args, {
    input,
    encoding: 'utf8',
    maxBuffer,
    env: process.env,
  });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error((result.stderr || result.stdout || `${command} exited ${result.status}`).trim());
  return result.stdout;
}

function docker(container, args, options) {
  return run('docker', ['exec', '-i', container, ...args], options);
}

function mysql(args, input) {
  return run('docker', [
    'exec', '-i', '-e', `MYSQL_PWD=${mysqlPassword}`, mysqlContainer,
    'mysql', '-u', mysqlUser, '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names',
    ...args,
  ], { input });
}

function postgres(args, input) {
  return docker(postgresContainer, ['psql', '-U', postgresUser, '-v', 'ON_ERROR_STOP=1', ...args], { input });
}

function jsonLines(output) {
  return output.split(/\r?\n/).filter(Boolean).map((line) => JSON.parse(line));
}

function mysqlColumnType(column) {
  return `${column.mysqlType}${column.size ? `(${column.size})` : ''}${column.unsigned ? ' unsigned' : ''}`;
}

function expectedMysqlDefault(column) {
  const value = column.defaultValue;
  if (!value || /^NULL$/i.test(value.value)) return null;
  if (value.kind === 'string') return value.value;
  if (value.kind === 'bit') return `b'${value.value}'`;
  if (/^CURRENT_TIMESTAMP(?:\(\))?$/i.test(value.value)) return 'CURRENT_TIMESTAMP';
  return value.value;
}

function normalizeMysqlDefault(actual, column) {
  if (actual === null) return null;
  if (column.mysqlType === 'bit') {
    const bit = /[01]/.exec(String(actual))?.[0];
    return bit === undefined ? actual : `b'${bit}'`;
  }
  if (column.mysqlType === 'datetime' && /^current_timestamp(?:\(\))?$/i.test(String(actual))) return 'CURRENT_TIMESTAMP';
  return String(actual);
}

function expectedPgType(column) {
  const type = postgresType(column);
  if (type.startsWith('varchar(')) return ['character varying', 'varchar', Number(column.size), null, null];
  if (type === 'bigint') return ['bigint', 'int8', null, 64, 0];
  if (type === 'numeric(20, 0)') return ['numeric', 'numeric', null, 20, 0];
  if (type === 'integer') return ['integer', 'int4', null, 32, 0];
  if (type === 'smallint') return ['smallint', 'int2', null, 16, 0];
  if (type === 'timestamp without time zone') return ['timestamp without time zone', 'timestamp', null, null, null];
  if (type === 'double precision') return ['double precision', 'float8', null, 53, null];
  throw new Error(`No PostgreSQL catalog mapping for ${type}`);
}

function checkMysqlCatalog(dumps) {
  const output = mysql(['-D', mysqlDatabase, '-e', `
    SELECT JSON_ARRAY(TABLE_NAME, COLUMN_NAME, ORDINAL_POSITION, DATA_TYPE, COLUMN_TYPE,
                      IS_NULLABLE, COLUMN_DEFAULT, EXTRA, COLUMN_COMMENT,
                      CHARACTER_SET_NAME, COLLATION_NAME)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
    ORDER BY TABLE_NAME, ORDINAL_POSITION;
  `]);
  const actual = jsonLines(output);
  const expectedColumns = dumps.flatMap(({ tables }) => tables.flatMap((table) => table.columns.map((column, index) => ({ table, column, index }))));
  invariant(actual.length === expectedColumns.length, `MySQL column count differs: ${actual.length} != ${expectedColumns.length}`);
  actual.forEach((row, index) => {
    const { table, column, index: ordinal } = expectedColumns[index];
    const [tableName, columnName, position, dataType, columnType, nullable, defaultValue, extra, comment, charset, collation] = row;
    const label = `${table.name}.${column.name}`;
    invariant(tableName === table.name && columnName === column.name && position === ordinal + 1, `MySQL column order differs at ${label}`);
    invariant(dataType.toLowerCase() === column.mysqlType, `MySQL data type differs at ${label}: ${dataType}`);
    invariant(columnType.toLowerCase() === mysqlColumnType(column), `MySQL column type differs at ${label}: ${columnType}`);
    invariant(nullable === (column.nullable ? 'YES' : 'NO'), `MySQL nullability differs at ${label}: ${nullable}`);
    invariant(normalizeMysqlDefault(defaultValue, column) === expectedMysqlDefault(column), `MySQL default differs at ${label}: ${defaultValue}`);
    invariant(Boolean(/auto_increment/i.test(extra)) === column.autoIncrement, `MySQL AUTO_INCREMENT differs at ${label}: ${extra}`);
    invariant(Boolean(/on update current_timestamp/i.test(extra)) === column.onUpdateCurrentTimestamp, `MySQL ON UPDATE differs at ${label}: ${extra}`);
    invariant(comment === (column.comment ?? ''), `MySQL comment differs at ${label}`);
    invariant(charset === column.charset, `MySQL charset differs at ${label}: ${charset}`);
    invariant(collation === column.collation, `MySQL collation differs at ${label}: ${collation}`);
  });
  console.log(`PASS MySQL columns: ${actual.length}`);

  const indexRows = jsonLines(mysql(['-D', mysqlDatabase, '-e', `
    SELECT JSON_ARRAY(TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME,
                      SUB_PART, COLLATION, INDEX_COMMENT)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
    ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
  `]));
  const actualIndexes = indexRows.map(([table, name, nonUnique, sequence, column, prefixLength, collation, comment]) => ({
    table, name, unique: nonUnique === 0, sequence, column, prefixLength,
    order: collation === 'D' ? 'DESC' : 'ASC', comment: comment || null,
  }));
  const expectedIndexes = dumps.flatMap(({ tables }) => tables.flatMap((table) => {
    const primary = table.primaryKey ? table.primaryKey.columns.map((column, index) => ({
      table: table.name, name: 'PRIMARY', unique: true, sequence: index + 1,
      column: column.name, prefixLength: column.prefixLength, order: column.order, comment: null,
    })) : [];
    return primary.concat(table.indexes.flatMap((indexDefinition) => indexDefinition.columns.map((column, index) => ({
      table: table.name, name: indexDefinition.name, unique: indexDefinition.unique, sequence: index + 1,
      column: column.name, prefixLength: column.prefixLength, order: column.order, comment: indexDefinition.comment,
    }))));
  })).sort((left, right) => left.table.localeCompare(right.table) || left.name.localeCompare(right.name) || left.sequence - right.sequence);
  invariant(JSON.stringify(actualIndexes) === JSON.stringify(expectedIndexes), 'MySQL index catalog differs from parsed source SQL');
  console.log(`PASS MySQL index columns: ${actualIndexes.length}`);
}

function checkPostgresCatalog(dumps) {
  const output = postgres(['-d', postgresDatabase, '-At', '-c', `
    SELECT json_build_array(c.table_name, c.column_name, c.ordinal_position, c.data_type,
                            c.udt_name, c.character_maximum_length, c.numeric_precision,
                            c.numeric_scale, c.is_nullable, c.column_default,
                            col_description(format('%I.%I', c.table_schema, c.table_name)::regclass::oid, c.ordinal_position))::text
    FROM information_schema.columns c
    WHERE c.table_schema = 'public'
    ORDER BY c.table_name, c.ordinal_position;
  `]);
  const actual = jsonLines(output);
  const expectedColumns = dumps.flatMap(({ tables }) => tables.flatMap((table) => table.columns.map((column, index) => ({ table, column, index }))));
  invariant(actual.length === expectedColumns.length, `PostgreSQL column count differs: ${actual.length} != ${expectedColumns.length}`);
  actual.forEach((row, index) => {
    const { table, column, index: ordinal } = expectedColumns[index];
    const [tableName, columnName, position, dataType, udtName, length, precision, scale, nullable, defaultValue, comment] = row;
    const label = `${table.name}.${column.name}`;
    invariant(tableName === table.name && columnName === column.name && position === ordinal + 1, `PostgreSQL column order differs at ${label}`);
    const expectedType = expectedPgType(column);
    invariant(JSON.stringify([dataType, udtName, length, precision, scale]) === JSON.stringify(expectedType), `PostgreSQL type differs at ${label}: ${dataType}/${udtName}/${length}/${precision}/${scale}`);
    invariant(nullable === (column.nullable ? 'YES' : 'NO'), `PostgreSQL nullability differs at ${label}: ${nullable}`);
    invariant(comment === column.comment, `PostgreSQL comment differs at ${label}`);
    if (column.autoIncrement) invariant(defaultValue === `nextval('${sequenceName(table)}'::regclass)`, `PostgreSQL sequence default differs at ${label}: ${defaultValue}`);
    else if (!column.defaultValue) invariant(defaultValue === null, `Unexpected PostgreSQL default at ${label}: ${defaultValue}`);
    else if (/^NULL$/i.test(column.defaultValue.value)) invariant(defaultValue === null || /^NULL(?:::.*)?$/i.test(defaultValue), `PostgreSQL DEFAULT NULL differs at ${label}: ${defaultValue}`);
    else if (/^CURRENT_TIMESTAMP(?:\(\))?$/i.test(column.defaultValue.value)) invariant(/CURRENT_TIMESTAMP|now\(\)/i.test(defaultValue ?? ''), `PostgreSQL timestamp default differs at ${label}: ${defaultValue}`);
    else if (column.defaultValue.kind === 'string') invariant((defaultValue ?? '').startsWith(`'${column.defaultValue.value.replaceAll("'", "''")}'`), `PostgreSQL string default differs at ${label}: ${defaultValue}`);
    else invariant((defaultValue ?? '').startsWith(column.defaultValue.value), `PostgreSQL default differs at ${label}: ${defaultValue}`);
  });
  console.log(`PASS PostgreSQL columns: ${actual.length}`);

  const indexRows = jsonLines(postgres(['-d', postgresDatabase, '-At', '-c', `
    SELECT json_build_array(t.relname, i.relname, x.indisprimary, x.indisunique,
      ARRAY(SELECT a.attname
            FROM unnest(x.indkey) WITH ORDINALITY AS key(attnum, ord)
            JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = key.attnum
            ORDER BY key.ord),
      ARRAY(SELECT CASE WHEN (option & 1) = 1 THEN 'DESC' ELSE 'ASC' END
            FROM unnest(x.indoption) WITH ORDINALITY AS opt(option, ord)
            ORDER BY opt.ord))::text
    FROM pg_index x
    JOIN pg_class t ON t.oid = x.indrelid
    JOIN pg_class i ON i.oid = x.indexrelid
    JOIN pg_namespace n ON n.oid = t.relnamespace
    WHERE n.nspname = 'public'
    ORDER BY t.relname, i.relname;
  `]));
  const actualSemantics = indexRows.map(([table, , primary, unique, columns, orders]) => ({ table, primary, unique, columns, orders }))
    .sort((left, right) => JSON.stringify(left).localeCompare(JSON.stringify(right)));
  const expectedSemantics = dumps.flatMap(({ tables }) => tables.flatMap((table) => {
    const primary = table.primaryKey ? [{
      table: table.name, primary: true, unique: true,
      columns: table.primaryKey.columns.map((column) => column.name),
      orders: table.primaryKey.columns.map((column) => column.order),
    }] : [];
    return primary.concat(table.indexes.map((index) => ({
      table: table.name, primary: false, unique: index.unique,
      columns: index.columns.map((column) => column.name),
      orders: index.columns.map((column) => column.order),
    })));
  })).sort((left, right) => JSON.stringify(left).localeCompare(JSON.stringify(right)));
  invariant(JSON.stringify(actualSemantics) === JSON.stringify(expectedSemantics), 'PostgreSQL index semantics differ from MySQL source');
  console.log(`PASS PostgreSQL indexes: ${actualSemantics.length}`);

  const expectedTriggers = dumps.reduce((total, dump) => total + dump.tables.reduce((subtotal, table) => subtotal + table.columns.filter((column) => column.onUpdateCurrentTimestamp).length, 0), 0);
  const triggerCount = Number(postgres(['-d', postgresDatabase, '-At', '-c', `SELECT count(*) FROM pg_trigger WHERE NOT tgisinternal;`]).trim());
  invariant(triggerCount === expectedTriggers, `PostgreSQL trigger count differs: ${triggerCount} != ${expectedTriggers}`);
  console.log(`PASS PostgreSQL ON UPDATE triggers: ${triggerCount}`);
}

function mysqlCanonicalExpression(column) {
  const name = `\`${column.name}\``;
  let value;
  if (column.mysqlType === 'datetime') value = `DATE_FORMAT(${name}, '%Y-%m-%d %H:%i:%s')`;
  else if (column.mysqlType === 'bit') value = `CAST(${name} AS UNSIGNED)`;
  else if (column.mysqlType === 'varchar') value = name;
  else value = `CAST(${name} AS CHAR)`;
  return `CASE WHEN ${name} IS NULL THEN 'N' ELSE CONCAT('V', LOWER(HEX(CONVERT(${value} USING utf8mb4)))) END`;
}

function postgresCanonicalExpression(column) {
  const name = quoteIdentifier(column.name);
  let value;
  if (column.mysqlType === 'datetime') value = `to_char(${name}, 'YYYY-MM-DD HH24:MI:SS')`;
  else value = `${name}::text`;
  return `CASE WHEN ${name} IS NULL THEN 'N' ELSE 'V' || encode(convert_to(${value}, 'UTF8'), 'hex') END`;
}

function checkData(dumps) {
  let totalRows = 0;
  for (const dump of dumps) {
    for (const table of dump.tables) {
      const order = table.primaryKey?.columns.map((column) => `\`${column.name}\``).join(', ') ?? table.columns.map((column) => `\`${column.name}\``).join(', ');
      const mysqlRows = mysql(['-D', mysqlDatabase, '-e', `
        SELECT CONCAT_WS(':', ${table.columns.map(mysqlCanonicalExpression).join(', ')})
        FROM \`${table.name}\`
        ORDER BY ${order};
      `]).trimEnd().split(/\r?\n/).filter(Boolean);
      const pgOrder = table.primaryKey?.columns.map((column) => quoteIdentifier(column.name)).join(', ') ?? table.columns.map((column) => quoteIdentifier(column.name)).join(', ');
      const postgresRows = postgres(['-d', postgresDatabase, '-At', '-c', `
        SELECT concat_ws(':', ${table.columns.map(postgresCanonicalExpression).join(', ')})
        FROM ${quoteIdentifier(table.name)}
        ORDER BY ${pgOrder};
      `]).trimEnd().split(/\r?\n/).filter(Boolean);
      if (JSON.stringify(postgresRows) !== JSON.stringify(mysqlRows)) {
        const mismatch = Math.max(0, Math.min(mysqlRows.length, postgresRows.length) && mysqlRows.findIndex((row, index) => row !== postgresRows[index]));
        throw new Error(
          `Data differs for ${table.name} at row ${mismatch}: ` +
          `MySQL=${JSON.stringify(mysqlRows[mismatch])} PostgreSQL=${JSON.stringify(postgresRows[mismatch])}`,
        );
      }
      totalRows += mysqlRows.length;

      const autoColumn = table.columns.find((column) => column.autoIncrement);
      if (autoColumn) {
        const sourceRows = table.inserts.flatMap((insert) => insert.rows.map((row) => ({ insert, row })));
        const idIndexByInsert = new Map(table.inserts.map((insert) => [insert, insert.columns.indexOf(autoColumn.name)]));
        const maxId = sourceRows.reduce((max, { insert, row }) => {
          const value = row[idIndexByInsert.get(insert)];
          return value && value.kind !== 'null' && BigInt(value.value) > max ? BigInt(value.value) : max;
        }, 0n);
        const expectedNext = [table.autoIncrement ?? 1n, maxId + 1n].reduce((max, value) => value > max ? value : max, 1n);
        const actualNext = BigInt(postgres(['-d', postgresDatabase, '-At', '-c', `SELECT nextval('${sequenceName(table)}');`]).trim());
        invariant(actualNext === expectedNext, `Sequence differs for ${table.name}: ${actualNext} != ${expectedNext}`);
      }
      console.log(`PASS data ${table.name}: rows=${mysqlRows.length}`);
    }
  }
  console.log(`PASS cross-database data rows: ${totalRows}`);
}

function parseArgs(argv) {
  const keep = argv.includes('--keep');
  const unknownFlags = argv.filter((arg) => arg.startsWith('--') && arg !== '--keep');
  invariant(unknownFlags.length === 0, `Unknown argument: ${unknownFlags.join(', ')}`);
  const modules = argv.filter((arg) => !arg.startsWith('--'));
  for (const moduleName of modules) invariant(Object.hasOwn(MODULES, moduleName), `Unknown module: ${moduleName}`);
  return { keep, modules: modules.length ? modules : Object.keys(MODULES) };
}

function cleanup() {
  try { mysql(['-e', `DROP DATABASE IF EXISTS \`${mysqlDatabase}\`;`]); } catch (error) { console.warn(`WARN MySQL cleanup failed: ${error.message}`); }
  try { docker(postgresContainer, ['dropdb', '-U', postgresUser, '--if-exists', postgresDatabase]); } catch (error) { console.warn(`WARN PostgreSQL cleanup failed: ${error.message}`); }
}

function main() {
  const { keep, modules } = parseArgs(process.argv.slice(2));
  const loaded = modules.map(loadModule);
  const dumps = loaded.map(({ dump }) => dump);
  console.log(`Verifying modules: ${modules.join(', ')}`);
  console.log(`PASS core baseline SHA-256 ${verifyCoreBaseline()}`);
  try {
    mysql(['-e', `DROP DATABASE IF EXISTS \`${mysqlDatabase}\`; CREATE DATABASE \`${mysqlDatabase}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`]);
    docker(postgresContainer, ['dropdb', '-U', postgresUser, '--if-exists', postgresDatabase]);
    docker(postgresContainer, ['createdb', '-U', postgresUser, postgresDatabase]);

    for (const { config } of loaded) mysql(['-D', mysqlDatabase], fs.readFileSync(path.join(repoRoot, config.source), 'utf8'));
    for (const { config } of loaded) postgres(['-d', postgresDatabase, '-q'], fs.readFileSync(path.join(repoRoot, config.schema), 'utf8'));
    for (const { config } of loaded) postgres(['-d', postgresDatabase, '-q'], fs.readFileSync(path.join(repoRoot, config.data), 'utf8'));
    console.log('PASS source and target scripts load in isolated databases');

    checkMysqlCatalog(dumps);
    checkPostgresCatalog(dumps);
    checkData(dumps);
    console.log('PASS member/mp/pay PostgreSQL migration is semantically aligned with the MySQL exports');
  } finally {
    if (keep) console.log(`KEEP MySQL=${mysqlDatabase} PostgreSQL=${postgresDatabase}`);
    else cleanup();
  }
}

main();
