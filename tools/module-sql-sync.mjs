#!/usr/bin/env node

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';
import { fileURLToPath } from 'node:url';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const MODULES = {
  sync: {
    source: 'backend/database/sync-2026-07-26.sql',
    schema: 'backend/database/postgresql/sync/sync.sql',
    data: 'backend/database/postgresql/sync/data.sql',
  },
  member: {
    source: 'backend/database/member-2026-07-26.sql',
    schema: 'backend/database/postgresql/member/member.sql',
    data: 'backend/database/postgresql/member/data.sql',
  },
  mp: {
    source: 'backend/database/mp-2026-06-26.sql',
    schema: 'backend/database/postgresql/mp/mp.sql',
    data: 'backend/database/postgresql/mp/data.sql',
  },
  pay: {
    source: 'backend/database/pay-2026-07-26.sql',
    schema: 'backend/database/postgresql/pay/pay.sql',
    data: 'backend/database/postgresql/pay/data.sql',
  },
};

function absolute(relativePath) {
  return path.join(repoRoot, relativePath);
}

function sha256(text) {
  return crypto.createHash('sha256').update(text).digest('hex');
}

function invariant(condition, message) {
  if (!condition) throw new Error(message);
}

function splitSqlStatements(sql) {
  const statements = [];
  let start = 0;
  let state = 'plain';

  for (let index = 0; index < sql.length; index += 1) {
    const char = sql[index];
    const next = sql[index + 1];

    if (state === 'single') {
      if (char === '\\') {
        index += 1;
      } else if (char === "'" && next === "'") {
        index += 1;
      } else if (char === "'") {
        state = 'plain';
      }
      continue;
    }
    if (state === 'double') {
      if (char === '\\') {
        index += 1;
      } else if (char === '"' && next === '"') {
        index += 1;
      } else if (char === '"') {
        state = 'plain';
      }
      continue;
    }
    if (state === 'backtick') {
      if (char === '`' && next === '`') index += 1;
      else if (char === '`') state = 'plain';
      continue;
    }
    if (state === 'line-comment') {
      if (char === '\n') state = 'plain';
      continue;
    }
    if (state === 'block-comment') {
      if (char === '*' && next === '/') {
        state = 'plain';
        index += 1;
      }
      continue;
    }

    if (char === "'") state = 'single';
    else if (char === '"') state = 'double';
    else if (char === '`') state = 'backtick';
    else if (char === '#') state = 'line-comment';
    else if (char === '-' && next === '-' && /\s/.test(sql[index + 2] ?? '')) {
      state = 'line-comment';
      index += 1;
    } else if (char === '/' && next === '*') {
      state = 'block-comment';
      index += 1;
    } else if (char === ';') {
      const statement = sql.slice(start, index + 1).trim();
      if (statement) statements.push(statement);
      start = index + 1;
    }
  }

  const trailing = sql.slice(start).trim();
  if (trailing) statements.push(trailing);
  invariant(state === 'plain' || state === 'line-comment', `Unterminated SQL token: ${state}`);
  return statements;
}

function findMatchingParen(text, openIndex) {
  invariant(text[openIndex] === '(', `Expected opening parenthesis at ${openIndex}`);
  let depth = 0;
  let state = 'plain';
  for (let index = openIndex; index < text.length; index += 1) {
    const char = text[index];
    const next = text[index + 1];
    if (state === 'single') {
      if (char === '\\') index += 1;
      else if (char === "'" && next === "'") index += 1;
      else if (char === "'") state = 'plain';
      continue;
    }
    if (state === 'backtick') {
      if (char === '`' && next === '`') index += 1;
      else if (char === '`') state = 'plain';
      continue;
    }
    if (char === "'") state = 'single';
    else if (char === '`') state = 'backtick';
    else if (char === '(') depth += 1;
    else if (char === ')') {
      depth -= 1;
      if (depth === 0) return index;
    }
  }
  throw new Error(`Unterminated parenthesized block near: ${text.slice(openIndex, openIndex + 80)}`);
}

function splitTopLevel(text, delimiter = ',') {
  const parts = [];
  let start = 0;
  let depth = 0;
  let state = 'plain';
  for (let index = 0; index < text.length; index += 1) {
    const char = text[index];
    const next = text[index + 1];
    if (state === 'single') {
      if (char === '\\') index += 1;
      else if (char === "'" && next === "'") index += 1;
      else if (char === "'") state = 'plain';
      continue;
    }
    if (state === 'backtick') {
      if (char === '`' && next === '`') index += 1;
      else if (char === '`') state = 'plain';
      continue;
    }
    if (char === "'") state = 'single';
    else if (char === '`') state = 'backtick';
    else if (char === '(') depth += 1;
    else if (char === ')') depth -= 1;
    else if (char === delimiter && depth === 0) {
      parts.push(text.slice(start, index).trim());
      start = index + 1;
    }
  }
  parts.push(text.slice(start).trim());
  return parts.filter(Boolean);
}

function decodeMysqlStringLiteral(literal) {
  invariant(literal.startsWith("'") && literal.endsWith("'"), `Invalid MySQL string literal: ${literal.slice(0, 80)}`);
  let value = '';
  for (let index = 1; index < literal.length - 1; index += 1) {
    const char = literal[index];
    const next = literal[index + 1];
    if (char === "'" && next === "'") {
      value += "'";
      index += 1;
      continue;
    }
    if (char !== '\\') {
      value += char;
      continue;
    }
    invariant(index + 1 < literal.length - 1, 'Dangling backslash in MySQL string literal');
    index += 1;
    const escaped = literal[index];
    const replacements = {
      0: '\0',
      b: '\b',
      n: '\n',
      r: '\r',
      t: '\t',
      Z: '\x1a',
      "'": "'",
      '"': '"',
      '\\': '\\',
    };
    value += Object.hasOwn(replacements, escaped) ? replacements[escaped] : escaped;
  }
  invariant(!value.includes('\0'), 'PostgreSQL text cannot store a NUL byte');
  return value;
}

function readMysqlString(text, startIndex) {
  invariant(text[startIndex] === "'", `Expected string at ${startIndex}: ${text.slice(startIndex, startIndex + 40)}`);
  for (let index = startIndex + 1; index < text.length; index += 1) {
    const char = text[index];
    const next = text[index + 1];
    if (char === '\\') index += 1;
    else if (char === "'" && next === "'") index += 1;
    else if (char === "'") {
      const literal = text.slice(startIndex, index + 1);
      return { literal, value: decodeMysqlStringLiteral(literal), end: index + 1 };
    }
  }
  throw new Error(`Unterminated MySQL string near: ${text.slice(startIndex, startIndex + 80)}`);
}

function valueAfterKeyword(text, keyword) {
  const match = new RegExp(`\\b${keyword}\\b\\s*`, 'i').exec(text);
  if (!match) return null;
  let index = match.index + match[0].length;
  if (text[index] === '=') {
    index += 1;
    while (/\s/.test(text[index] ?? '')) index += 1;
  }
  if (text[index] === "'") return { kind: 'string', value: readMysqlString(text, index).value };
  if ((text[index] === 'b' || text[index] === 'B') && text[index + 1] === "'") {
    const parsed = readMysqlString(text, index + 1);
    return { kind: 'bit', value: parsed.value };
  }
  const atom = /^[^\s,]+/.exec(text.slice(index))?.[0];
  invariant(atom, `Missing value after ${keyword}: ${text}`);
  return { kind: 'atom', value: atom };
}

function parseIndexColumns(text) {
  return splitTopLevel(text).map((part) => {
    const match = /^`([^`]+)`(?:\((\d+)\))?(?:\s+(ASC|DESC))?$/i.exec(part.trim());
    invariant(match, `Unsupported index column: ${part}`);
    return {
      name: match[1],
      prefixLength: match[2] ? Number(match[2]) : null,
      order: (match[3] ?? 'ASC').toUpperCase(),
    };
  });
}

function parseTableItem(item, tableName) {
  if (item.startsWith('`')) {
    const match = /^`([^`]+)`\s+([A-Za-z]+)(?:\(([^)]*)\))?(?:\s+(UNSIGNED))?\s*([\s\S]*)$/i.exec(item);
    invariant(match, `Unsupported column definition in ${tableName}: ${item}`);
    const [, name, rawType, size, unsigned, modifiers] = match;
    const defaultValue = valueAfterKeyword(modifiers, 'DEFAULT');
    const commentValue = valueAfterKeyword(modifiers, 'COMMENT');
    const charset = /\bCHARACTER\s+SET\s+([A-Za-z0-9_]+)/i.exec(modifiers)?.[1] ?? null;
    const collation = /\bCOLLATE\s+([A-Za-z0-9_]+)/i.exec(modifiers)?.[1] ?? null;
    return {
      kind: 'column',
      name,
      mysqlType: rawType.toLowerCase(),
      size: size?.trim() ?? null,
      unsigned: Boolean(unsigned),
      nullable: !/\bNOT\s+NULL\b/i.test(modifiers),
      defaultValue,
      autoIncrement: /\bAUTO_INCREMENT\b/i.test(modifiers),
      onUpdateCurrentTimestamp: /\bON\s+UPDATE\s+CURRENT_TIMESTAMP(?:\(\))?/i.test(modifiers),
      comment: commentValue?.kind === 'string' ? commentValue.value : null,
      charset,
      collation,
    };
  }

  if (/^PRIMARY\s+KEY\b/i.test(item)) {
    const open = item.indexOf('(');
    const close = findMatchingParen(item, open);
    return { kind: 'primary-key', columns: parseIndexColumns(item.slice(open + 1, close)) };
  }

  if (/^(?:UNIQUE\s+)?(?:INDEX|KEY)\b/i.test(item)) {
    const prefix = /^(UNIQUE\s+)?(?:INDEX|KEY)\s+`([^`]+)`\s*/i.exec(item);
    invariant(prefix, `Unsupported index definition in ${tableName}: ${item}`);
    const open = item.indexOf('(', prefix[0].length - 1);
    const close = findMatchingParen(item, open);
    const tail = item.slice(close + 1);
    const commentValue = valueAfterKeyword(tail, 'COMMENT');
    return {
      kind: 'index',
      name: prefix[2],
      unique: Boolean(prefix[1]),
      columns: parseIndexColumns(item.slice(open + 1, close)),
      method: /\bUSING\s+([A-Za-z0-9_]+)/i.exec(tail)?.[1]?.toUpperCase() ?? 'BTREE',
      comment: commentValue?.kind === 'string' ? commentValue.value : null,
    };
  }

  throw new Error(`Unsupported CREATE TABLE item in ${tableName}: ${item}`);
}

function parseCreateTable(statement) {
  const match = /CREATE\s+TABLE\s+`([^`]+)`\s*/i.exec(statement);
  invariant(match, `Invalid CREATE TABLE statement: ${statement.slice(0, 120)}`);
  const tableName = match[1];
  const open = statement.indexOf('(', match.index + match[0].length);
  const close = findMatchingParen(statement, open);
  const items = splitTopLevel(statement.slice(open + 1, close)).map((item) => parseTableItem(item, tableName));
  const columns = items.filter((item) => item.kind === 'column');
  const primaryKey = items.find((item) => item.kind === 'primary-key') ?? null;
  const indexes = items.filter((item) => item.kind === 'index');
  const options = statement.slice(close + 1).replace(/;\s*$/, '');
  const tableComment = valueAfterKeyword(options, 'COMMENT');
  const autoIncrement = /\bAUTO_INCREMENT\s*=\s*(\d+)/i.exec(options)?.[1];
  const charset = /\bCHARACTER\s+SET\s*=\s*([A-Za-z0-9_]+)/i.exec(options)?.[1] ?? null;
  const collation = /\bCOLLATE\s*=\s*([A-Za-z0-9_]+)/i.exec(options)?.[1] ?? null;
  const autoColumns = columns.filter((column) => column.autoIncrement);
  invariant(autoColumns.length <= 1, `Multiple AUTO_INCREMENT columns in ${tableName}`);
  if (autoColumns.length) invariant(primaryKey?.columns.some((column) => column.name === autoColumns[0].name), `AUTO_INCREMENT column is not a primary key in ${tableName}`);
  return {
    name: tableName,
    columns,
    primaryKey,
    indexes,
    autoIncrement: autoIncrement ? BigInt(autoIncrement) : (autoColumns.length ? 1n : null),
    charset,
    collation,
    comment: tableComment?.kind === 'string' ? tableComment.value : null,
    inserts: [],
  };
}

function parseMysqlValue(token) {
  const trimmed = token.trim();
  if (/^NULL$/i.test(trimmed)) return { kind: 'null', value: null };
  if (/^[bB]'[01]'$/.test(trimmed)) return { kind: 'bit', value: trimmed[2] };
  if (trimmed.startsWith("'")) return { kind: 'string', value: decodeMysqlStringLiteral(trimmed) };
  if (/^-?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?$/.test(trimmed)) return { kind: 'number', value: trimmed };
  throw new Error(`Unsupported INSERT value: ${trimmed.slice(0, 100)}`);
}

function parseInsert(statement) {
  const match = /^INSERT\s+INTO\s+`([^`]+)`\s*/i.exec(statement);
  invariant(match, `Invalid INSERT statement: ${statement.slice(0, 120)}`);
  const tableName = match[1];
  const columnsOpen = statement.indexOf('(', match[0].length - 1);
  const columnsClose = findMatchingParen(statement, columnsOpen);
  const columns = splitTopLevel(statement.slice(columnsOpen + 1, columnsClose)).map((column) => {
    const columnMatch = /^`([^`]+)`$/.exec(column.trim());
    invariant(columnMatch, `Unsupported INSERT column in ${tableName}: ${column}`);
    return columnMatch[1];
  });
  const valuesMatch = /\bVALUES\b/i.exec(statement.slice(columnsClose + 1));
  invariant(valuesMatch, `INSERT has no VALUES clause for ${tableName}`);
  let index = columnsClose + 1 + valuesMatch.index + valuesMatch[0].length;
  const rows = [];
  while (index < statement.length) {
    while (/\s|,/.test(statement[index] ?? '')) index += 1;
    if (statement[index] === ';' || index >= statement.length) break;
    invariant(statement[index] === '(', `Expected INSERT tuple in ${tableName}: ${statement.slice(index, index + 80)}`);
    const close = findMatchingParen(statement, index);
    const values = splitTopLevel(statement.slice(index + 1, close)).map(parseMysqlValue);
    invariant(values.length === columns.length, `INSERT column/value mismatch in ${tableName}: ${columns.length} != ${values.length}`);
    rows.push(values);
    index = close + 1;
  }
  return { tableName, columns, rows };
}

function parseDump(moduleName, sourcePath, sourceText) {
  const statements = splitSqlStatements(sourceText);
  const tables = [];
  const tableMap = new Map();
  for (const statement of statements) {
    if (/^CREATE\s+TABLE\b/i.test(statement.replace(/^(?:\/\*[\s\S]*?\*\/|--[^\n]*\n|\s)+/, ''))) {
      const createIndex = statement.search(/CREATE\s+TABLE\b/i);
      const table = parseCreateTable(statement.slice(createIndex));
      invariant(!tableMap.has(table.name), `Duplicate table ${table.name} in ${sourcePath}`);
      tableMap.set(table.name, table);
      tables.push(table);
    } else {
      const insertIndex = statement.search(/INSERT\s+INTO\b/i);
      if (insertIndex >= 0) {
        const insert = parseInsert(statement.slice(insertIndex));
        const table = tableMap.get(insert.tableName);
        invariant(table, `INSERT appears before CREATE TABLE for ${insert.tableName}`);
        for (const column of insert.columns) invariant(table.columns.some((candidate) => candidate.name === column), `Unknown INSERT column ${insert.tableName}.${column}`);
        table.inserts.push(insert);
      }
    }
  }
  invariant(tables.length > 0, `No tables found in ${sourcePath}`);
  return { moduleName, sourcePath, sourceHash: sha256(sourceText), tables };
}

function quoteIdentifier(identifier) {
  invariant(/^[a-z_][a-z0-9_]*$/i.test(identifier), `Unsafe SQL identifier: ${identifier}`);
  return identifier.toLowerCase();
}

function postgresString(value) {
  invariant(!value.includes('\0'), 'PostgreSQL text cannot contain NUL');
  let escaped = '';
  for (const char of value) {
    const code = char.codePointAt(0);
    if (char === '\\') escaped += '\\\\';
    else if (char === "'") escaped += "\\'";
    else if (char === '\b') escaped += '\\b';
    else if (char === '\f') escaped += '\\f';
    else if (char === '\n') escaped += '\\n';
    else if (char === '\r') escaped += '\\r';
    else if (char === '\t') escaped += '\\t';
    else if (code < 0x20 || code === 0x7f) escaped += `\\x${code.toString(16).padStart(2, '0')}`;
    else escaped += char;
  }
  return `E'${escaped}'`;
}

function postgresDefault(defaultValue) {
  if (!defaultValue) return null;
  if (defaultValue.kind === 'string') return postgresString(defaultValue.value);
  if (defaultValue.kind === 'bit') return defaultValue.value;
  if (/^NULL$/i.test(defaultValue.value)) return 'NULL';
  if (/^CURRENT_TIMESTAMP(?:\(\))?$/i.test(defaultValue.value)) return 'CURRENT_TIMESTAMP';
  invariant(/^-?\d+(?:\.\d+)?$/.test(defaultValue.value), `Unsupported default: ${defaultValue.value}`);
  return defaultValue.value;
}

function postgresType(column) {
  const size = column.size;
  switch (column.mysqlType) {
    case 'bigint':
      return column.unsigned ? 'numeric(20, 0)' : 'bigint';
    case 'int':
      return 'integer';
    case 'tinyint':
      return 'smallint';
    case 'bit':
      invariant(size === '1', `Only bit(1) is supported: ${column.name} bit(${size})`);
      return 'smallint';
    case 'datetime':
      return 'timestamp without time zone';
    case 'date':
      return 'date';
    case 'double':
      return 'double precision';
    case 'varchar':
      invariant(/^\d+$/.test(size ?? ''), `varchar length is missing for ${column.name}`);
      return `varchar(${size})`;
    case 'text':
      invariant(size === null, `text cannot declare a length for ${column.name}`);
      return 'text';
    default:
      throw new Error(`Unsupported MySQL type: ${column.mysqlType}`);
  }
}

function sequenceName(table) {
  return `${quoteIdentifier(table.name)}_seq`;
}

function postgresIndexName(tableName, mysqlName) {
  const raw = `${tableName}_${mysqlName}`.toLowerCase().replace(/[^a-z0-9_]+/g, '_');
  if (Buffer.byteLength(raw, 'utf8') <= 63) return raw;
  const suffix = sha256(raw).slice(0, 10);
  return `${raw.slice(0, 52)}_${suffix}`;
}

function renderColumn(table, column) {
  const parts = [quoteIdentifier(column.name), postgresType(column)];
  if (column.autoIncrement) parts.push(`DEFAULT nextval('${sequenceName(table)}'::regclass)`);
  else {
    const defaultValue = postgresDefault(column.defaultValue);
    if (defaultValue !== null) parts.push(`DEFAULT ${defaultValue}`);
  }
  parts.push(column.nullable ? 'NULL' : 'NOT NULL');
  if (column.mysqlType === 'bit') parts.push(`CHECK (${quoteIdentifier(column.name)} IN (0, 1))`);
  if (column.unsigned) parts.push(`CHECK (${quoteIdentifier(column.name)} BETWEEN 0 AND 18446744073709551615)`);
  return parts.join(' ');
}

function renderIndexColumns(columns) {
  return columns.map((column) => `${quoteIdentifier(column.name)}${column.order === 'DESC' ? ' DESC' : ''}`).join(', ');
}

function renderSchema(dump) {
  const lines = [
    `-- PostgreSQL schema for yudao-module-${dump.moduleName}.`,
    `-- Generated from ${dump.sourcePath}; source SHA-256: ${dump.sourceHash}.`,
    '-- Destructive: drops and recreates only this module\'s tables and sequences.',
    '-- Run tools/module-sql-sync.mjs --check to verify this file.',
    '',
    'BEGIN;',
    '',
  ];

  for (const table of [...dump.tables].reverse()) lines.push(`DROP TABLE IF EXISTS ${quoteIdentifier(table.name)};`);
  for (const table of [...dump.tables].reverse()) {
    if (table.columns.some((column) => column.autoIncrement)) lines.push(`DROP SEQUENCE IF EXISTS ${sequenceName(table)};`);
  }
  lines.push('');

  const hasOnUpdate = dump.tables.some((table) => table.columns.some((column) => column.onUpdateCurrentTimestamp));
  if (hasOnUpdate) {
    lines.push(
      'CREATE OR REPLACE FUNCTION mysql_on_update_current_timestamp()',
      'RETURNS trigger',
      'LANGUAGE plpgsql',
      'AS $function$',
      'BEGIN',
      "  IF (to_jsonb(NEW) - 'update_time') IS DISTINCT FROM (to_jsonb(OLD) - 'update_time') THEN",
      '    NEW.update_time = statement_timestamp();',
      '  END IF;',
      '  RETURN NEW;',
      'END;',
      '$function$;',
      '',
    );
  }

  for (const table of dump.tables) {
    const autoColumn = table.columns.find((column) => column.autoIncrement);
    lines.push('-- ----------------------------', `-- Table structure for ${table.name}`, '-- ----------------------------');
    if (autoColumn) {
      const start = table.autoIncrement ?? 1n;
      lines.push(`CREATE SEQUENCE ${sequenceName(table)} AS bigint START WITH ${start};`);
    }
    const definitions = table.columns.map((column) => `  ${renderColumn(table, column)}`);
    if (table.primaryKey) definitions.push(`  CONSTRAINT ${quoteIdentifier(`${table.name}_pkey`)} PRIMARY KEY (${renderIndexColumns(table.primaryKey.columns)})`);
    lines.push(`CREATE TABLE ${quoteIdentifier(table.name)} (`, definitions.join(',\n'), ');');
    if (autoColumn) lines.push(`ALTER SEQUENCE ${sequenceName(table)} OWNED BY ${quoteIdentifier(table.name)}.${quoteIdentifier(autoColumn.name)};`);

    for (const index of table.indexes) {
      invariant(index.method === 'BTREE', `Unsupported index method ${index.method} on ${table.name}.${index.name}`);
      invariant(index.columns.every((column) => column.prefixLength === null), `PostgreSQL cannot preserve prefix index ${table.name}.${index.name}`);
      const pgName = postgresIndexName(table.name, index.name);
      lines.push(`-- MySQL index name: ${index.name}`);
      lines.push(`CREATE ${index.unique ? 'UNIQUE ' : ''}INDEX ${pgName} ON ${quoteIdentifier(table.name)} (${renderIndexColumns(index.columns)});`);
      if (index.comment) lines.push(`COMMENT ON INDEX ${pgName} IS ${postgresString(index.comment)};`);
    }

    if (table.comment) lines.push(`COMMENT ON TABLE ${quoteIdentifier(table.name)} IS ${postgresString(table.comment)};`);
    if (table.charset || table.collation) lines.push(`-- MySQL table charset/collation: ${table.charset ?? 'inherited'} / ${table.collation ?? 'inherited'}`);
    for (const column of table.columns) {
      if (column.comment) lines.push(`COMMENT ON COLUMN ${quoteIdentifier(table.name)}.${quoteIdentifier(column.name)} IS ${postgresString(column.comment)};`);
      if (column.charset || column.collation) lines.push(`-- MySQL column charset/collation: ${table.name}.${column.name} = ${column.charset ?? table.charset ?? 'inherited'} / ${column.collation ?? table.collation ?? 'inherited'}`);
      if (column.onUpdateCurrentTimestamp) {
        invariant(column.name === 'update_time', `ON UPDATE conversion currently requires update_time, found ${table.name}.${column.name}`);
        lines.push(
          `CREATE TRIGGER trg_${quoteIdentifier(table.name)}_update_time`,
          `BEFORE UPDATE ON ${quoteIdentifier(table.name)}`,
          'FOR EACH ROW',
          'EXECUTE FUNCTION mysql_on_update_current_timestamp();',
        );
      }
    }
    lines.push('');
  }
  lines.push('COMMIT;', '');
  return lines.join('\n');
}

function renderValue(value) {
  if (value.kind === 'null') return 'NULL';
  if (value.kind === 'string') return postgresString(value.value);
  if (value.kind === 'bit') return value.value;
  if (value.kind === 'number') return value.value;
  throw new Error(`Unknown value kind: ${value.kind}`);
}

function renderData(dump) {
  const lines = [
    `-- Optional historical/demo data for yudao-module-${dump.moduleName}.`,
    `-- Generated from ${dump.sourcePath}; source SHA-256: ${dump.sourceHash}.`,
    '-- Load the matching module schema first. This file may contain credentials, keys, or certificates from the source export.',
    '-- Run tools/module-sql-sync.mjs --check to verify this file.',
    '',
    'BEGIN;',
    '',
  ];
  for (const table of dump.tables) {
    for (const insert of table.inserts) {
      lines.push(`INSERT INTO ${quoteIdentifier(table.name)} (${insert.columns.map(quoteIdentifier).join(', ')}) VALUES`);
      insert.rows.forEach((row, index) => {
        const suffix = index === insert.rows.length - 1 ? ';' : ',';
        lines.push(`  (${row.map(renderValue).join(', ')})${suffix}`);
      });
      lines.push('');
    }
    const autoColumn = table.columns.find((column) => column.autoIncrement);
    if (autoColumn) {
      const start = table.autoIncrement ?? 1n;
      lines.push(
        `SELECT setval('${sequenceName(table)}', GREATEST(${start}, COALESCE((SELECT MAX(${quoteIdentifier(autoColumn.name)}) + 1 FROM ${quoteIdentifier(table.name)}), ${start})), false);`,
        '',
      );
    }
  }
  lines.push('COMMIT;', '');
  return lines.join('\n');
}

function moduleReport(dump) {
  return {
    module: dump.moduleName,
    source: dump.sourcePath,
    sourceHash: dump.sourceHash,
    tables: dump.tables.length,
    columns: dump.tables.reduce((total, table) => total + table.columns.length, 0),
    indexes: dump.tables.reduce((total, table) => total + table.indexes.length, 0),
    uniqueIndexes: dump.tables.reduce((total, table) => total + table.indexes.filter((index) => index.unique).length, 0),
    rows: dump.tables.reduce((total, table) => total + table.inserts.reduce((subtotal, insert) => subtotal + insert.rows.length, 0), 0),
    tableDetails: dump.tables.map((table) => ({
      table: table.name,
      columns: table.columns.length,
      indexes: table.indexes.length,
      rows: table.inserts.reduce((total, insert) => total + insert.rows.length, 0),
      autoIncrement: table.autoIncrement?.toString() ?? null,
    })),
  };
}

function loadModule(moduleName) {
  const config = MODULES[moduleName];
  invariant(config, `Unknown module: ${moduleName}`);
  const sourceText = fs.readFileSync(absolute(config.source), 'utf8');
  return { config, dump: parseDump(moduleName, config.source, sourceText) };
}

function verifyCoreBaseline() {
  const currentPath = absolute('backend/database/postgresql/ruoyi-vue-pro.sql');
  const referencePath = absolute('references/ruoyi-vue-pro/sql/postgresql/ruoyi-vue-pro.sql');
  const current = fs.readFileSync(currentPath);
  const reference = fs.readFileSync(referencePath, 'utf8')
    .replaceAll('im.hikaru.ruoyi', 'im.hikaru.ruoyi');
  invariant(current.equals(Buffer.from(reference)), `Core PostgreSQL baseline differs from the namespace-migrated reference: ${currentPath}`);
  return sha256(current);
}

function parseArgs(argv) {
  const args = new Set(argv);
  const modeArgs = ['--write', '--check', '--report'].filter((arg) => args.has(arg));
  invariant(modeArgs.length === 1, 'Choose exactly one mode: --write, --check, or --report');
  const unknown = argv.filter((arg) => arg.startsWith('--') && !modeArgs.includes(arg));
  invariant(unknown.length === 0, `Unknown argument: ${unknown.join(', ')}`);
  const modules = argv.filter((arg) => !arg.startsWith('--'));
  for (const moduleName of modules) invariant(Object.hasOwn(MODULES, moduleName), `Unknown module: ${moduleName}`);
  return { mode: modeArgs[0], modules: modules.length ? modules : Object.keys(MODULES) };
}

function main() {
  const { mode, modules } = parseArgs(process.argv.slice(2));
  const baselineHash = verifyCoreBaseline();
  const loaded = modules.map(loadModule);
  const reports = loaded.map(({ dump }) => moduleReport(dump));

  if (mode === '--report') {
    console.log(JSON.stringify({ baselineHash, modules: reports }, null, 2));
    return;
  }

  let failures = 0;
  for (const { config, dump } of loaded) {
    const generated = [
      [config.schema, renderSchema(dump)],
      [config.data, renderData(dump)],
    ];
    for (const [relativePath, text] of generated) {
      const target = absolute(relativePath);
      if (mode === '--write') {
        fs.mkdirSync(path.dirname(target), { recursive: true });
        fs.writeFileSync(target, text, 'utf8');
        console.log(`WROTE ${relativePath}`);
      } else if (!fs.existsSync(target)) {
        failures += 1;
        console.error(`MISSING ${relativePath}`);
      } else if (fs.readFileSync(target, 'utf8') !== text) {
        failures += 1;
        console.error(`STALE ${relativePath}`);
      } else {
        console.log(`PASS ${relativePath}`);
      }
    }
  }
  for (const report of reports) {
    console.log(`SUMMARY ${report.module}: tables=${report.tables} columns=${report.columns} indexes=${report.indexes} unique=${report.uniqueIndexes} rows=${report.rows}`);
  }
  console.log(`PASS core baseline SHA-256 ${baselineHash}`);
  if (failures) {
    console.error(`Run node tools/module-sql-sync.mjs --write ${modules.join(' ')} to regenerate module SQL.`);
    process.exitCode = 1;
  }
}

const invokedDirectly = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (invokedDirectly) main();

export {
  MODULES,
  moduleReport,
  loadModule,
  parseDump,
  parseInsert,
  postgresType,
  quoteIdentifier,
  renderData,
  renderSchema,
  sequenceName,
  verifyCoreBaseline,
};
