#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';
import { createRequire } from 'node:module';

const repoRoot = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');
const sourceRoot = path.join(repoRoot, '..', 'ruoyi-kotlin');
const migratedReferenceRoots = ['member', 'mp', 'pay']
  .map(module => path.join(repoRoot, 'reference', `yudao-module-${module}`));
const uiRoot = path.join(repoRoot, 'backend', 'ui');
const newBackendRoot = path.join(repoRoot, 'backend');
const oldBackendRoot = path.join(sourceRoot, 'yudao-server');

const requireFromUi = createRequire(path.join(uiRoot, 'package.json'));
let yaml;
try {
  yaml = requireFromUi('js-yaml');
} catch (error) {
  try {
    yaml = requireFromUi(path.join(uiRoot, 'node_modules', '.pnpm', 'node_modules', 'js-yaml'));
  } catch (fallbackError) {
    console.error('Unable to load js-yaml. Run `mise exec -- pnpm install` in backend/ui first.');
    console.error(fallbackError.message);
    process.exit(2);
  }
}

const failures = [];
const warnings = [];
const activeUiApp = process.env.MIGRATION_UI_APP ?? 'web-antdv-next';
const backendDefaults = {
  'yudao.captcha.enable': true,
  'yudao.tenant.enable': true,
  'yudao.api-encrypt.enable': true,
  'yudao.api-encrypt.algorithm': 'AES',
  'yudao.api-encrypt.header': 'X-Api-Encrypt',
};

function readText(file) {
  return fs.readFileSync(file, 'utf8');
}

function exists(file) {
  return fs.existsSync(file);
}

function walk(dir, predicate = () => true) {
  if (!exists(dir)) return [];
  const result = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) result.push(...walk(file, predicate));
    else if (predicate(file)) result.push(file);
  }
  return result;
}

function parseYaml(file) {
  if (!exists(file)) return {};
  return yaml.load(readText(file)) ?? {};
}

function getPath(object, dotted) {
  return dotted.split('.').reduce((value, key) => value?.[key], object);
}

function flatten(object, prefix = '', result = {}) {
  if (object === null || typeof object !== 'object' || Array.isArray(object)) {
    result[prefix] = object;
    return result;
  }
  for (const [key, value] of Object.entries(object)) {
    const next = prefix ? `${prefix}.${key}` : key;
    if (value !== null && typeof value === 'object' && !Array.isArray(value)) flatten(value, next, result);
    else result[next] = value;
  }
  return result;
}

function parseEnv(file) {
  const values = {};
  if (!exists(file)) return values;
  for (const line of readText(file).split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$/);
    if (!match || match[1].startsWith('#')) continue;
    values[match[1]] = match[2].replace(/^['"]|['"]$/g, '');
  }
  return values;
}

function scalar(value) {
  if (value === undefined) return '<missing>';
  if (value === null) return 'null';
  if (typeof value === 'object') return JSON.stringify(value);
  return String(value);
}

function normalizeBool(value) {
  if (value === undefined) return undefined;
  if (typeof value === 'boolean') return value;
  const text = String(value).trim();
  const placeholder = text.match(/^\$\{[^:}]+:([^}]+)\}$/);
  if (placeholder) return normalizeBool(placeholder[1]);
  if (text.toLowerCase() === 'true') return true;
  if (text.toLowerCase() === 'false') return false;
  return undefined;
}

function placeholderDefault(value) {
  if (typeof value !== 'string') return value;
  const match = value.trim().match(/^\$\{[^:}]+:([^}]+)\}$/);
  return match ? match[1] : value;
}

function safeConfigValue(key, value) {
  return /(password|secret|request-key|response-key)/i.test(key) && value !== undefined ? '<redacted>' : scalar(value);
}

function section(title) {
  console.log(`\n## ${title}`);
}

function configCheck() {
  section('Configuration parity');
  const oldResourceRoot = path.join(oldBackendRoot, 'resources');
  const newResourceRoot = path.join(newBackendRoot, 'app', 'resources');
  const oldYamlFiles = walk(oldResourceRoot, file => /^application.*\.ya?ml$/.test(path.basename(file))).sort();
  const newYamlFiles = walk(newResourceRoot, file => /^application.*\.ya?ml$/.test(path.basename(file))).sort();
  console.log(`application yaml: old=${oldYamlFiles.map(file => path.basename(file)).join(',') || '<none>'} current=${newYamlFiles.map(file => path.basename(file)).join(',') || '<none>'}`);
  if (!oldYamlFiles.length || !newYamlFiles.length) failures.push('application*.yaml files are missing from the old or current backend.');
  const oldBase = parseYaml(path.join(oldResourceRoot, 'application.yaml'));
  const oldLocal = parseYaml(path.join(oldResourceRoot, 'application-local.yaml'));
  const newBase = parseYaml(path.join(newResourceRoot, 'application.yaml'));
  const newLocal = parseYaml(path.join(newResourceRoot, 'application-local.yaml'));
  const old = { ...flatten(oldBase), ...flatten(oldLocal) };
  const current = { ...flatten(newBase), ...flatten(newLocal) };

  const important = [
    'yudao.captcha.enable',
    'yudao.tenant.enable',
    'yudao.api-encrypt.enable',
    'yudao.api-encrypt.header',
    'yudao.api-encrypt.algorithm',
    'yudao.api-encrypt.request-key',
    'yudao.api-encrypt.response-key',
    'yudao.pay.order-no-prefix',
    'yudao.pay.refund-no-prefix',
    'yudao.pay.transfer-no-prefix',
    'yudao.pay.wallet-pay-app-key',
    'yudao.pay.order-notify-url',
    'yudao.pay.refund-notify-url',
    'yudao.pay.transfer-notify-url',
    'spring.data.redis.host',
    'spring.data.redis.port',
    'spring.data.redis.database',
    'spring.data.redis.password',
    'spring.datasource.url',
    'spring.datasource.username',
    'spring.datasource.password',
    'spring.rabbitmq.host',
    'spring.rabbitmq.port',
    'spring.rabbitmq.username',
    'spring.rabbitmq.password',
  ];
  for (const key of important) {
    const oldValue = safeConfigValue(key, old[key]);
    const newValue = safeConfigValue(key, current[key]);
    console.log(`${key}: old=${oldValue} current=${newValue}`);
    if (oldValue === '<missing>' && newValue !== '<missing>') warnings.push(`New config adds ${key}`);
    if (oldValue !== '<missing>' && newValue === '<missing>') warnings.push(`Config key changed/removed after migration: ${key}`);
  }

  const payCallbacks = [
    ['yudao.pay.order-notify-url', '/admin-api/pay/notify/order'],
    ['yudao.pay.refund-notify-url', '/admin-api/pay/notify/refund'],
    ['yudao.pay.transfer-notify-url', '/admin-api/pay/notify/transfer'],
  ];
  for (const [key, expectedPath] of payCallbacks) {
    const value = placeholderDefault(current[key]);
    if (value === undefined) {
      failures.push(`Required payment callback config is missing: ${key}`);
      continue;
    }
    try {
      const callback = new URL(String(value));
      if (!['http:', 'https:'].includes(callback.protocol)) {
        failures.push(`Payment callback must use HTTP(S): ${key}=${value}`);
      }
      if (callback.pathname !== expectedPath) {
        failures.push(`Payment callback path mismatch: ${key}=${callback.pathname}, expected ${expectedPath}`);
      }
    } catch {
      failures.push(`Payment callback must be an absolute URL: ${key}=${value}`);
    }
  }

  const frontendRoot = path.join(uiRoot, 'apps', activeUiApp);
  const frontendFiles = walk(frontendRoot, file => /^\.env(?:\.[^.]+)?$/.test(path.basename(file))).sort();
  const baseEnv = parseEnv(path.join(frontendRoot, '.env'));
  for (const file of frontendFiles) {
    const filename = path.basename(file);
    const profileEnv = filename === '.env' ? {} : parseEnv(file);
    const env = { ...baseEnv, ...profileEnv };
    const rel = path.relative(repoRoot, file);
    const profile = filename === '.env.production' ? 'production' : 'local';
    const backendProfile = profile === 'production'
      ? flatten(newBase)
      : { ...flatten(newBase), ...flatten(newLocal) };
    const pairs = [
      ['VITE_APP_CAPTCHA_ENABLE', 'yudao.captcha.enable'],
      ['VITE_APP_TENANT_ENABLE', 'yudao.tenant.enable'],
      ['VITE_APP_API_ENCRYPT_ENABLE', 'yudao.api-encrypt.enable'],
    ];
    for (const [frontendKey, backendKey] of pairs) {
      if (env[frontendKey] === undefined) continue;
      const frontendValue = normalizeBool(env[frontendKey]);
      const backendValue = normalizeBool(backendProfile[backendKey] ?? backendDefaults[backendKey]);
      console.log(`${rel}: ${frontendKey}=${frontendValue}; backend ${backendKey}=${backendValue}`);
      if (backendValue !== undefined && frontendValue !== backendValue) {
        failures.push(`Frontend/backend switch mismatch in ${rel}: ${frontendKey} vs ${backendKey}`);
      }
      if (frontendValue === false && backendValue === true) {
        failures.push(`Frontend disables ${frontendKey} while backend defaults/enables ${backendKey} in ${rel}`);
      }
    }

    if (normalizeBool(env.VITE_APP_API_ENCRYPT_ENABLE) === true) {
      const encryptionPairs = [
        ['VITE_APP_API_ENCRYPT_HEADER', 'yudao.api-encrypt.header'],
        ['VITE_APP_API_ENCRYPT_ALGORITHM', 'yudao.api-encrypt.algorithm'],
        ['VITE_APP_API_ENCRYPT_REQUEST_KEY', 'yudao.api-encrypt.request-key'],
        ['VITE_APP_API_ENCRYPT_RESPONSE_KEY', 'yudao.api-encrypt.response-key'],
      ];
      for (const [frontendKey, backendKey] of encryptionPairs) {
        const frontendValue = placeholderDefault(env[frontendKey]);
        const backendValue = placeholderDefault(backendProfile[backendKey] ?? backendDefaults[backendKey]);
        if (frontendValue !== undefined && backendValue !== undefined && String(frontendValue) !== String(backendValue)) {
          failures.push(`Frontend/backend encryption mismatch in ${rel}: ${frontendKey} vs ${backendKey}`);
        }
      }
    }

    const apiPrefix = env.VITE_GLOB_API_URL;
    if (apiPrefix && !apiPrefix.replace(/\/$/, '').endsWith('/admin-api')) {
      failures.push(`Frontend API prefix is not /admin-api in ${rel}: ${apiPrefix}`);
    }
  }
}

function parseKotlinRequiredFields(file, includeInherited = []) {
  if (!exists(file)) return [];
  const fields = new Set(includeInherited);
  const text = readText(file);
  let required = false;
  for (const line of text.split(/\r?\n/)) {
    if (/@field:(NotEmpty|NotBlank|NotNull)\b/.test(line)) required = true;
    const match = line.match(/\bvar\s+([A-Za-z][A-Za-z0-9_]*)\s*:/);
    if (match && required) fields.add(match[1]);
    if (match) required = false;
  }
  return [...fields];
}

function normalizeModelType(type) {
  if (!type) return '<unknown>';
  let value = type
    .replace(/\?\s+extends\s+/g, '')
    .replace(/\?\s+super\s+/g, '')
    .replace(/java\.(?:lang|util|time)\./g, '')
    .replace(/kotlin\./g, '')
    .replace(/Mutable(List|Set|Map|Collection)/g, '$1')
    .replace(/\bInteger\b/g, 'Int')
    .replace(/\bObject\b/g, 'Any')
    .replace(/\bint\b/g, 'Int')
    .replace(/\blong\b/g, 'Long')
    .replace(/\bboolean\b/g, 'Boolean')
    .replace(/\bdouble\b/g, 'Double')
    .replace(/\bfloat\b/g, 'Float')
    .replace(/\bshort\b/g, 'Short')
    .replace(/\bbyte\b/g, 'Byte')
    .replace(/\bchar\b/g, 'Char')
    .replace(/\s+/g, '')
    .replace(/\?+$/g, '');
  value = value.replace(/([A-Za-z_$][A-Za-z0-9_.$<>?,]*)\[\]/g, 'Array<$1>');
  return value.replace(/\$/g, '.');
}

function parseModelFile(file) {
  const text = readText(file);
  const kotlin = file.endsWith('.kt');
  const declaration = kotlin
    ? text.match(/\b(?:data\s+)?(?:open\s+)?class\s+([A-Za-z_][A-Za-z0-9_]*)(?:[^\n{]*:\s*([A-Za-z_][A-Za-z0-9_]*))?/)
    : text.match(/\bclass\s+([A-Za-z_][A-Za-z0-9_]*)(?:\s+extends\s+([A-Za-z_][A-Za-z0-9_]*))?/);
  if (!declaration) return null;
  const fields = new Map();
  if (kotlin) {
    for (const line of text.split(/\r?\n/)) {
      const match = line.match(/\bvar\s+([A-Za-z_][A-Za-z0-9_]*)\s*:\s*(.+?)(?:\s*=\s*.+)?$/);
      if (match) fields.set(match[1], normalizeModelType(match[2]));
    }
  } else {
    for (const line of text.split(/\r?\n/)) {
      const match = line.match(/^\s*(?:private|protected|public)\s+(?!static\b)(?:final\s+)?(.+?)\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?:=.+)?;\s*$/);
      if (match) fields.set(match[2], normalizeModelType(match[1]));
    }
  }
  return { name: declaration[1], parent: declaration[2] ?? null, fields, file };
}

function modelMap(root, extension) {
  const models = new Map();
  for (const file of walk(root, candidate => candidate.endsWith(extension) && /(VO|DTO|BO)\.(?:java|kt)$/.test(candidate))) {
    const model = parseModelFile(file);
    if (model) models.set(model.name, model);
  }
  return models;
}

function inheritedModelFields(name, models, visiting = new Set()) {
  const model = models.get(name);
  if (!model || visiting.has(name)) return new Map();
  const fields = model.parent
    ? inheritedModelFields(model.parent, models, new Set([...visiting, name]))
    : new Map();
  for (const [field, type] of model.fields) fields.set(field, type);
  return fields;
}

function migratedModelContractCheck() {
  section('Migrated model field/type parity');
  let checked = 0;
  for (const module of ['member', 'mp', 'pay']) {
    const referenceRoot = path.join(repoRoot, 'reference', `yudao-module-${module}`, 'src', 'main', 'java');
    const currentRoot = path.join(newBackendRoot, 'features', module, 'src');
    const referenceModels = modelMap(referenceRoot, '.java');
    const currentModels = modelMap(currentRoot, '.kt');
    for (const [name, reference] of referenceModels) {
      const current = currentModels.get(name);
      if (!current) {
        failures.push(`Migrated model is missing: ${module}.${name} (${path.relative(repoRoot, reference.file)})`);
        continue;
      }
      checked += 1;
      const expectedFields = inheritedModelFields(name, referenceModels);
      const currentFields = inheritedModelFields(name, currentModels);
      for (const [field, expectedType] of expectedFields) {
        const currentType = currentFields.get(field);
        if (!currentType) {
          failures.push(`Migrated model field is missing: ${module}.${name}.${field}`);
        } else if (currentType !== expectedType) {
          failures.push(`Migrated model type changed: ${module}.${name}.${field}: ${expectedType} -> ${currentType}`);
        }
      }
      for (const field of currentFields.keys()) {
        if (!expectedFields.has(field)) warnings.push(`Migrated model adds field: ${module}.${name}.${field}`);
      }
    }
  }
  console.log(`migrated models checked=${checked}`);
  if (checked > 0) console.log('PASS migrated model field/type parity');
}

function fieldContractCheck() {
  section('Request field contracts');
  const authLoginDto = path.join(
    newBackendRoot,
    'features/system/src/im/hikaru/ruoyi/module/system/controller/admin/auth/vo/AuthLoginReqVO.kt',
  );
  const captchaDto = path.join(
    newBackendRoot,
    'features/system/src/im/hikaru/ruoyi/module/system/controller/admin/auth/vo/CaptchaVerificationReqVO.kt',
  );
  const loginSource = readText(authLoginDto);
  const captchaSource = readText(captchaDto);
  const requiredAlways = parseKotlinRequiredFields(authLoginDto);
  const captchaIsGroupValidated = /@field:NotEmpty\s*\(\s*groups\s*=\s*\[CodeEnableGroup::class\]/.test(captchaSource);
  const currentConfig = {
    ...flatten(parseYaml(path.join(newBackendRoot, 'app/resources/application.yaml'))),
    ...flatten(parseYaml(path.join(newBackendRoot, 'app/resources/application-local.yaml'))),
  };
  const currentCaptcha = normalizeBool(currentConfig['yudao.captcha.enable']);
  const backendRequired = new Set(requiredAlways);
  if (captchaIsGroupValidated && currentCaptcha === true) backendRequired.add('captchaVerification');
  console.log(`POST /admin-api/system/auth/login required fields: ${[...backendRequired].join(', ')}`);

  const authApi = path.join(uiRoot, 'apps', activeUiApp, 'src/api/core/auth.ts');
  const loginView = path.join(uiRoot, 'apps', activeUiApp, 'src/views/_core/authentication/login.vue');
  const authText = exists(authApi) ? readText(authApi) : '';
  const viewText = exists(loginView) ? readText(loginView) : '';
  const interfaceBlock = authText.match(/export interface LoginParams\s*\{([\s\S]*?)\n\s*\}/)?.[1] ?? '';
  const frontendFields = new Set([...interfaceBlock.matchAll(/^\s*([A-Za-z][A-Za-z0-9_]*)\??\s*:/gm)].map(match => match[1]));
  const optionalFrontendFields = new Set([...interfaceBlock.matchAll(/^\s*([A-Za-z][A-Za-z0-9_]*)\?\s*:/gm)].map(match => match[1]));
  for (const field of backendRequired) {
    if (!frontendFields.has(field)) {
      failures.push(`Login request type omits backend field ${field}: ${path.relative(repoRoot, authApi)}`);
    }
    if (optionalFrontendFields.has(field)) {
      failures.push(`Login request type marks backend-required field optional: ${field}: ${path.relative(repoRoot, authApi)}`);
    }
  }
  if (!/authStore\.authLogin\(\s*['"]username['"]\s*,\s*values\s*\)/.test(viewText) &&
      !/authStore\.authLogin\(\s*['"]username['"]\s*,/.test(viewText)) {
    failures.push(`Login view does not pass the form values to authLogin: ${path.relative(repoRoot, loginView)}`);
  }
  if (currentCaptcha === true && !/captchaVerification/.test(viewText)) {
    failures.push(`Captcha is enabled but login view never supplies captchaVerification: ${path.relative(repoRoot, loginView)}`);
  }
  const authApiSource = exists(authApi) ? authText : '';
  if (/function\s+getTenantSimpleList[\s\S]{0,300}?(?<![A-Za-z])requestClient\./.test(authApiSource) ||
      /function\s+getTenantByWebsite[\s\S]{0,300}?(?<![A-Za-z])requestClient\./.test(authApiSource)) {
    failures.push(`Public tenant discovery must avoid requestClient token refresh: ${path.relative(repoRoot, authApi)}`);
  }
  if (currentCaptcha === false && captchaIsGroupValidated) {
    console.log('captchaVerification is conditional on CodeEnableGroup; local captcha is disabled, so it is not required for local login.');
  }
  if (loginSource.includes('@AssertTrue') && !authText.includes('socialCode')) {
    warnings.push('Login DTO has social authorization cross-field validation not represented in the frontend login type.');
  }
  migratedModelContractCheck();
}

function quotedValues(text) {
  return [...text.matchAll(/['"]([^'"]+)['"]/g)].map(match => match[1]);
}

function controllerRoutes(root, includeReference = false) {
  const files = walk(root, file => /\.(kt|java)$/.test(file) && /controller/.test(file) &&
    (includeReference || !file.includes(`${path.sep}reference${path.sep}`)));
  const routes = new Map();
  for (const file of files) {
    const text = readText(file);
    const packageMatch = text.match(/^\s*package\s+([^\s;]+)/m);
    const packageName = packageMatch?.[1] ?? '';
    const prefix = packageName.includes('.controller.admin.') ? '/admin-api' : packageName.includes('.controller.app.') ? '/app-api' : '';
    if (!prefix) continue;
    const classMapping = text.match(/@RequestMapping\s*\(([^)]*)\)/);
    const classPaths = classMapping ? quotedValues(classMapping[1]) : [''];
    const mappingRegex = /@(Get|Post|Put|Delete|Patch|Request)Mapping\s*(?:\(([^)]*)\))?/g;
    let match;
    while ((match = mappingRegex.exec(text))) {
      if (classMapping && match.index === classMapping.index) continue;
      const annotation = match[1].toUpperCase();
      const args = match[2] ?? '';
      const methods = annotation === 'REQUEST' ? ['ANY'] : [annotation];
      const methodPaths = quotedValues(args);
      if (!methodPaths.length) methodPaths.push('');
      for (const base of classPaths) {
        for (const methodPath of methodPaths) {
          const routePath = `${prefix}/${base}/${methodPath}`.replace(/\/+/g, '/').replace(/\/$/, '') || '/';
          for (const method of methods) {
            const key = `${method} ${routePath}`;
            if (!routes.has(key)) routes.set(key, path.relative(root, file));
          }
        }
      }
    }
  }
  return routes;
}

function controllerContracts(root, includeReference = false) {
  const files = walk(root, file => /\.(kt|java)$/.test(file) && /controller/.test(file) &&
    (includeReference || !file.includes(`${path.sep}reference${path.sep}`)));
  const contracts = new Map();
  for (const file of files) {
    const text = readText(file);
    const packageMatch = text.match(/^\s*package\s+([^\s;]+)/m);
    const packageName = packageMatch?.[1] ?? '';
    const prefix = packageName.includes('.controller.admin.') ? '/admin-api' : packageName.includes('.controller.app.') ? '/app-api' : '';
    if (!prefix) continue;
    const classMapping = text.match(/@RequestMapping\s*\(([^)]*)\)/);
    const classPaths = classMapping ? quotedValues(classMapping[1]) : [''];
    const classDeclaration = text.match(/\b(?:open\s+)?class\s+[A-Za-z_][A-Za-z0-9_]*/);
    const classHead = classDeclaration
      ? text.slice(0, classDeclaration.index)
      : '';
    const hasAnnotation = (source, annotation) => new RegExp(
      `@(?:[A-Za-z_][A-Za-z0-9_]*\\.)*${annotation}\\b`,
    ).test(source);
    const annotationArg = (source, annotation) => source
      .match(new RegExp(`@(?:[A-Za-z_][A-Za-z0-9_]*\\.)*${annotation}\\s*\\(\\s*("(?:\\\\.|[^"])*"|'(?:\\\\.|[^'])*')\\s*\\)`))?.[1] ?? '';
    const classSecurity = hasAnnotation(classHead, 'PermitAll')
      ? 'permit-all'
      : annotationArg(classHead, 'PreAuthorize') || 'authenticated';
    const classTenantIgnored = hasAnnotation(classHead, 'TenantIgnore');
    const mappingRegex = /@(Get|Post|Put|Delete|Patch|Request)Mapping\s*(?:\(([^)]*)\))?/g;
    const mappings = [...text.matchAll(mappingRegex)];
    for (let index = 0; index < mappings.length; index += 1) {
      const match = mappings[index];
      if (classMapping && match.index === classMapping.index) continue;
      const annotation = match[1].toUpperCase();
      const args = match[2] ?? '';
      const methods = annotation === 'REQUEST' ? ['ANY'] : [annotation];
      const methodPaths = quotedValues(args);
      if (!methodPaths.length) methodPaths.push('');
      const nextMapping = mappings[index + 1]?.index ?? text.length;
      const methodText = text.slice(match.index, nextMapping);
      const functionOffsets = [
        methodText.search(/\bfun\s+[A-Za-z_]/),
        methodText.search(/\b(?:public|protected|private)\s+(?:(?:static|final|synchronized)\s+)*[A-Za-z_$][A-Za-z0-9_.$<>, ?\[\]]*\s+[A-Za-z_$][A-Za-z0-9_$]*\s*\(/),
      ].filter(offset => offset >= 0);
      const functionOffset = functionOffsets.length ? Math.min(...functionOffsets) : -1;
      const beforeMapping = text.slice(0, match.index);
      const blankLines = [...beforeMapping.matchAll(/\r?\n[ \t]*\r?\n/g)];
      const annotationStart = blankLines.at(-1)?.index + blankLines.at(-1)?.[0].length || match.index;
      const methodHead = text.slice(annotationStart, functionOffset < 0 ? match.index : match.index + functionOffset);
      const security = hasAnnotation(methodHead, 'PermitAll')
        ? 'permit-all'
        : annotationArg(methodHead, 'PreAuthorize') || classSecurity;
      const tenantIgnored = hasAnnotation(methodHead, 'TenantIgnore') || classTenantIgnored;
      const kotlinBodyType = methodText
        .match(/@RequestBody(?:\([^)]*\))?[\s\S]{0,80}?\b[A-Za-z_][A-Za-z0-9_]*\s*:\s*([A-Za-z][A-Za-z0-9_.?]*(?:<[^>\r\n]+>)?)/)?.[1];
      const javaBodyType = methodText
        .match(/@RequestBody(?:\([^)]*\))?\s+(?:@[A-Za-z_][A-Za-z0-9_]*(?:\([^)]*\))?\s+)*([A-Za-z_$][A-Za-z0-9_.$]*(?:<[^>]+>)?(?:\[\])?)\s+[A-Za-z_$][A-Za-z0-9_$]*/)?.[1];
      const normalizeType = type => type?.trim().replace(/[,?]+$/, '').replace(/\s+/g, ' ') ?? null;
      const bodyType = normalizeType(kotlinBodyType ?? javaBodyType);
      const kotlinParams = [...methodText.matchAll(/@RequestParam(?:\(([^)]*)\))?\s*(?:@[A-Za-z_][A-Za-z0-9_]*(?:\([^)]*\))?\s*)*(?:\w+\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*:\s*([A-Za-z][A-Za-z0-9_.<>?]*)/g)].map(param => {
        const raw = param[1] ?? '';
        const named = raw.match(/(?:value|name)\s*=\s*["']([^"']+)["']/)?.[1] ?? raw.match(/["']([^"']+)["']/)?.[1];
        const required = !/required\s*=\s*false/.test(raw) && !/defaultValue\s*=/.test(raw) && !/\?\s*$/.test(param[3]);
        return { name: named ?? param[2], required };
      });
      const javaParams = [...methodText.matchAll(/@RequestParam(?:\(([^)]*)\))?\s+(?:@[A-Za-z_][A-Za-z0-9_]*(?:\([^)]*\))?\s+)*([A-Za-z_$][A-Za-z0-9_.$]*(?:<[^>]+>)?(?:\[\])?)\s+([A-Za-z_$][A-Za-z0-9_$]*)/g)].map(param => {
        const raw = param[1] ?? '';
        const named = raw.match(/(?:value|name)\s*=\s*["']([^"']+)["']/)?.[1] ?? raw.match(/["']([^"']+)["']/)?.[1] ?? param[3];
        const required = !/required\s*=\s*false/.test(raw) && !/defaultValue\s*=/.test(raw);
        return { name: named, required };
      });
      const params = [...kotlinParams, ...javaParams];
      for (const base of classPaths) {
        for (const methodPath of methodPaths) {
          const routePath = `${prefix}/${base}/${methodPath}`.replace(/\/+/g, '/').replace(/\/$/, '') || '/';
          for (const method of methods) {
            contracts.set(`${method} ${routePath}`, {
              file: path.relative(root, file),
              security,
              tenantIgnored,
              bodyType,
              params,
            });
          }
        }
      }
    }
  }
  return contracts;
}

function migratedSourceRoutes() {
  return new Map([
    ...controllerRoutes(sourceRoot),
    ...migratedReferenceRoots.flatMap(root => [...controllerRoutes(root, true)]),
  ]);
}

function migratedSourceContracts() {
  return new Map([
    ...controllerContracts(sourceRoot),
    ...migratedReferenceRoots.flatMap(root => [...controllerContracts(root, true)]),
  ]);
}

function staticSecurityContractCheck() {
  section('Security and request contract parity');
  const oldContracts = migratedSourceContracts();
  const newContracts = controllerContracts(newBackendRoot);
  let checked = 0;
  for (const [route, oldContract] of oldContracts) {
    const current = newContracts.get(route);
    if (!current) continue;
    checked += 1;
    if (oldContract.security !== current.security) {
      failures.push(`Security annotation changed: ${route}: ${oldContract.security} -> ${current.security}`);
    }
    if (oldContract.tenantIgnored !== current.tenantIgnored) {
      failures.push(`Tenant-ignore annotation changed: ${route}: ${oldContract.tenantIgnored} -> ${current.tenantIgnored}`);
    }
    if (oldContract.bodyType !== current.bodyType) {
      failures.push(`Request body type changed: ${route}: ${oldContract.bodyType ?? '<none>'} -> ${current.bodyType ?? '<none>'}`);
    }
    const oldParams = oldContract.params.filter(param => param.required).map(param => param.name).sort();
    const newParams = current.params.filter(param => param.required).map(param => param.name).sort();
    if (JSON.stringify(oldParams) !== JSON.stringify(newParams)) {
      failures.push(`Required query parameters changed: ${route}: ${oldParams.join(',') || '<none>'} -> ${newParams.join(',') || '<none>'}`);
    }
  }
  console.log(`static contracts checked=${checked} old=${oldContracts.size} current=${newContracts.size}`);
  if (checked > 0) console.log('PASS static security/request contract parity');
}

function apiContractCheck() {
  section('Controller route parity');
  const oldRoutes = migratedSourceRoutes();
  const newRoutes = controllerRoutes(newBackendRoot);
  const missing = [...oldRoutes.keys()].filter(route => !newRoutes.has(route));
  const added = [...newRoutes.keys()].filter(route => !oldRoutes.has(route));
  console.log(`old=${oldRoutes.size} current=${newRoutes.size} missing=${missing.length} added=${added.length}`);
  for (const route of missing.slice(0, 80)) failures.push(`Controller route missing after migration: ${route} (${oldRoutes.get(route)})`);
  for (const route of added.slice(0, 80)) warnings.push(`Controller route added/changed: ${route} (${newRoutes.get(route)})`);
  if (missing.length > 80) failures.push(`Additional missing controller routes not shown: ${missing.length - 80}`);
}

function compareSchemaValue(value, document, seen = new Set()) {
  if (!value) return null;
  if (value.$ref) {
    if (seen.has(value.$ref)) return 'recursive';
    const target = value.$ref.split('/').slice(1).reduce((node, key) => node?.[key], document);
    return target ? compareSchemaValue(target, document, new Set([...seen, value.$ref])) : 'unresolved-ref';
  }
  if (value.type === 'array') return `array<${compareSchemaValue(value.items, document, seen) ?? 'unknown'}>`;
  const properties = Object.entries(value.properties ?? {})
    .map(([name, schema]) => `${name}${(value.required ?? []).includes(name) ? '!' : '?'}:${compareSchemaValue(schema, document, seen) ?? ''}`)
    .sort();
  return [value.type ?? value.format ?? 'object', ...properties].join('|');
}

function operationResponseContract(operation, document) {
  return Object.entries(operation?.responses ?? {})
    .map(([status, response]) => `${status}:${Object.keys(response?.content ?? {}).sort().join('|')}:${compareSchemaValue(Object.values(response?.content ?? {})[0]?.schema, document) ?? ''}`)
    .sort();
}

function operationRequestContract(operation, document) {
  const parameters = (operation?.parameters ?? [])
    .map(parameter => `${parameter.in}:${parameter.name}:${Boolean(parameter.required)}:${compareSchemaValue(parameter.schema, document) ?? ''}`)
    .sort();
  const requestBody = Object.entries(operation?.requestBody?.content ?? {})
    .map(([contentType, content]) => `${contentType}:${Boolean(operation.requestBody.required)}:${compareSchemaValue(content.schema, document) ?? ''}`)
    .sort();
  return [...parameters, ...requestBody];
}

function normalizeRoute(route) {
  return route
    .replace(/\?.*$/, '')
    .replace(/\$\{[^}]+\}/g, '{param}')
    .replace(/\{[^}]+\}/g, '{param}')
    .replace(/\/+/g, '/')
    .replace(/\/$/, '') || '/';
}

function apiPathFromFrontend(rawPath) {
  const normalized = normalizeRoute(rawPath);
  if (normalized === '/admin-api' || normalized.startsWith('/admin-api/')) return normalized;
  if (normalized === '/app-api' || normalized.startsWith('/app-api/')) return normalized;
  return `/admin-api${normalized}`.replace(/\/+/g, '/');
}

function interfaceFields(text, typeName) {
  const shortName = typeName?.split('.').pop();
  if (!shortName) return null;
  const match = text.match(new RegExp(`(?:interface|type)\\s+${shortName}\\s*(?:=\\s*)?\\{([\\s\\S]*?)\\n\\s*\\}`, 'm'));
  if (!match) return null;
  return new Set([...match[1].matchAll(/^\s*([A-Za-z_$][A-Za-z0-9_$]*)\??\s*:/gm)].map(item => item[1]));
}

function enclosingFunction(text, offset) {
  const functions = [...text.slice(0, offset).matchAll(/(?:export\s+)?(?:async\s+)?function\s+[A-Za-z_$][A-Za-z0-9_$]*\s*\(([^)]*)\)/g)];
  const parameters = functions.at(-1)?.[1] ?? '';
  const typed = [...parameters.matchAll(/([A-Za-z_$][A-Za-z0-9_$]*)\s*:\s*([^,=]+)/g)];
  return new Map(typed.map(item => [item[1], item[2].trim()]));
}

function frontendCalls() {
  const files = walk(path.join(uiRoot, 'apps', activeUiApp, 'src'), file => file.endsWith('.ts') || file.endsWith('.vue'));
  const calls = [];
  const anyCallRegex = /(requestClient|baseRequestClient|publicRequestClient)\.(get|post|put|delete|patch|download|upload)\s*(?:<[^\r\n]*?>)?\s*\(/g;
  for (const file of files) {
    const text = readText(file);
    const literalOffsets = new Set();
    for (const match of text.matchAll(anyCallRegex)) {
      const argumentStart = match.index + match[0].length;
      const literal = readJsStringArgument(text, argumentStart);
      if (!literal) continue;
      literalOffsets.add(match.index);
      const basePath = apiPathFromFrontend(literal.value);
      const method = match[2].toLowerCase() === 'download' ? 'GET' : match[2].toLowerCase() === 'upload' ? 'POST' : match[2].toUpperCase();
      const afterPath = text.slice(literal.end, literal.end + 240);
      const bodyArgument = afterPath.match(/^\s*,\s*(?:\{[^}]*\}|([A-Za-z_$][A-Za-z0-9_$]*))/);
      const bodyTypes = enclosingFunction(text, match.index);
      const bodyType = bodyArgument?.[1] ? bodyTypes.get(bodyArgument[1]) ?? null : null;
      const inlineBody = bodyArgument?.[0]?.startsWith(', {') ? bodyArgument[0] : '';
      const inlineBodyFields = inlineBody
        ? new Set([
          ...inlineBody.matchAll(/\b([A-Za-z_$][A-Za-z0-9_$]*)\s*(?::|(?=[,}]))/g),
        ].map(item => item[1]).filter(field => field !== 'data'))
        : null;
      const nestedDataFields = inlineBody.includes('data') && bodyTypes.has('data')
        ? interfaceFields(text, bodyTypes.get('data'))
        : null;
      calls.push({
        method,
        path: basePath,
        file: path.relative(repoRoot, file),
        rawPath: literal.value,
        bodyFields: nestedDataFields ?? inlineBodyFields ?? (bodyType ? interfaceFields(text, bodyType) : null),
        bodyType,
      });
    }
    for (const match of text.matchAll(anyCallRegex)) {
      if (!literalOffsets.has(match.index)) calls.push({ method: match[2].toUpperCase(), path: '<dynamic>', file: path.relative(repoRoot, file) });
    }
    const streamRegex = /fetchEventSource\s*\(\s*`\$\{apiURL\}([^`]*)`\s*,\s*\{[\s\S]{0,300}?method\s*:\s*['"]([A-Za-z]+)['"]/g;
    for (const match of text.matchAll(streamRegex)) {
      calls.push({ method: match[2].toUpperCase(), path: apiPathFromFrontend(match[1]), file: path.relative(repoRoot, file) });
    }
  }
  return calls;
}

// Read the first string argument without rejecting quotes inside a template
// interpolation, such as `${ids.join(',')}`. Returning the source text is
// enough because normalizeRoute removes query expressions and canonicalizes
// the remaining path.
function readJsStringArgument(text, start) {
  let index = start;
  while (/\s/.test(text[index] ?? '')) index += 1;
  const quote = text[index];
  if (!['"', "'", '`'].includes(quote)) return null;
  const valueStart = index + 1;
  index += 1;
  let interpolationDepth = 0;
  let escaped = false;
  let expressionQuote = null;
  while (index < text.length) {
    const character = text[index];
    if (escaped) {
      escaped = false;
      index += 1;
      continue;
    }
    if (character === '\\') {
      escaped = true;
      index += 1;
      continue;
    }
    if (quote === '`' && interpolationDepth > 0) {
      if (expressionQuote) {
        if (character === expressionQuote) expressionQuote = null;
        index += 1;
        continue;
      }
      if (character === '"' || character === "'") {
        expressionQuote = character;
        index += 1;
        continue;
      }
      if (character === '{') interpolationDepth += 1;
      else if (character === '}' && --interpolationDepth === 0) { index += 1; continue; }
      index += 1;
      continue;
    }
    if (quote === '`' && character === '$' && text[index + 1] === '{') {
      interpolationDepth = 1;
      index += 2;
      continue;
    }
    if (character === quote) {
      return { value: text.slice(valueStart, index), end: index + 1 };
    }
    index += 1;
  }
  return null;
}

function openApiOperations(document) {
  const operations = new Map();
  for (const [route, item] of Object.entries(document?.paths ?? {})) {
    for (const [method, operation] of Object.entries(item)) {
      if (method === 'parameters') continue;
      operations.set(`${method.toUpperCase()} ${normalizeRoute(route)}`, operation);
    }
  }
  return operations;
}

function openApiRequiredParameters(operation) {
  return (operation?.parameters ?? []).filter(parameter => parameter.required).map(parameter => parameter.name).sort();
}

function resolveOpenApiSchema(schema, document, seen = new Set()) {
  if (!schema) return null;
  if (!schema.$ref) return schema;
  if (seen.has(schema.$ref)) return null;
  return resolveOpenApiSchema(
    schema.$ref.split('/').slice(1).reduce((node, key) => node?.[key], document),
    document,
    new Set([...seen, schema.$ref]),
  );
}

function openApiRequiredBodyFields(operation, document) {
  const fields = new Set();
  for (const content of Object.values(operation?.requestBody?.content ?? {})) {
    const schema = resolveOpenApiSchema(content?.schema, document);
    for (const field of schema?.required ?? []) fields.add(field);
  }
  return [...fields].sort();
}

async function openApiContractCheck() {
  section('OpenAPI contract diff');
  const currentUrl = process.env.MIGRATION_OPENAPI_URL ?? 'http://127.0.0.1:48080/v3/api-docs';
  const oldUrl = process.env.MIGRATION_OLD_OPENAPI_URL;
  const requireRuntimeOpenApi = process.env.MIGRATION_REQUIRE_RUNTIME_OPENAPI !== 'false';
  if (!oldUrl) {
    const message = 'MIGRATION_OLD_OPENAPI_URL is not set; runtime old/new OpenAPI parity was not checked.';
    if (requireRuntimeOpenApi) failures.push(`${message} Set MIGRATION_OLD_OPENAPI_URL or explicitly use MIGRATION_REQUIRE_RUNTIME_OPENAPI=false for a static-only check.`);
    else warnings.push(`${message} static controller contract is used as an explicit fallback.`);
    console.log(`${requireRuntimeOpenApi ? 'FAIL' : 'WARN'} old runtime OpenAPI URL not set; ${requireRuntimeOpenApi ? 'runtime comparison is required' : 'using explicit static fallback'}`);
    return;
  }
  try {
    const [currentResponse, oldResponse] = await Promise.all([fetch(currentUrl), fetch(oldUrl)]);
    if (!currentResponse.ok || !oldResponse.ok) throw new Error(`current=${currentResponse.status} old=${oldResponse.status}`);
    const currentDocument = await currentResponse.json();
    const oldDocument = await oldResponse.json();
    const currentOperations = openApiOperations(currentDocument);
    const oldOperations = openApiOperations(oldDocument);
    let missing = 0;
    let changed = 0;
    for (const [key, oldOperation] of oldOperations) {
      const currentOperation = currentOperations.get(key);
      if (!currentOperation) {
        missing += 1;
        failures.push(`OpenAPI operation missing after migration: ${key}`);
        continue;
      }
      const oldParams = openApiRequiredParameters(oldOperation);
      const currentParams = openApiRequiredParameters(currentOperation);
      if (JSON.stringify(oldParams) !== JSON.stringify(currentParams)) {
        changed += 1;
        failures.push(`OpenAPI required parameters changed: ${key}: ${oldParams.join(',') || '<none>'} -> ${currentParams.join(',') || '<none>'}`);
      }
      const oldRequest = operationRequestContract(oldOperation, oldDocument);
      const currentRequest = operationRequestContract(currentOperation, currentDocument);
      if (JSON.stringify(oldRequest) !== JSON.stringify(currentRequest)) {
        changed += 1;
        failures.push(`OpenAPI request contract changed: ${key}`);
      }
      const oldResponseContract = operationResponseContract(oldOperation, oldDocument);
      const currentResponseContract = operationResponseContract(currentOperation, currentDocument);
      if (JSON.stringify(oldResponseContract) !== JSON.stringify(currentResponseContract)) {
        changed += 1;
        failures.push(`OpenAPI response contract changed: ${key}: old=${JSON.stringify(oldResponseContract)} current=${JSON.stringify(currentResponseContract)}`);
      }
    }
    console.log(`old operations=${oldOperations.size} current operations=${currentOperations.size} missing=${missing} changed=${changed}`);
    if (!missing && !changed) console.log('PASS runtime OpenAPI contract parity');
  } catch (error) {
    failures.push(`Unable to compare old/current OpenAPI: ${error.message}`);
  }
}

const disabledModulePrefixes = new Set([
  'ai', 'bpm', 'mall', 'product', 'promotion', 'statistics', 'trade',
  'erp', 'wms', 'crm', 'mes', 'iot', 'im', 'report',
]);

function isDisabledModuleRoute(route) {
  const module = route.replace(/^\/admin-api\//, '').split('/')[0];
  return disabledModulePrefixes.has(module);
}

async function frontendApiCheck() {
  section('Frontend API coverage');
  const url = process.env.MIGRATION_OPENAPI_URL ?? 'http://127.0.0.1:48080/v3/api-docs';
  let document;
  try {
    document = await fetch(url).then(response => {
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      return response.json();
    });
  } catch (error) {
    failures.push(`Unable to fetch OpenAPI from ${url}: ${error.message}`);
    return;
  }
  const operations = new Set(openApiOperations(document).keys());
  const operationMap = openApiOperations(document);
  const calls = frontendCalls();
  const uniqueCalls = [...new Map(calls.map(call => [`${call.method} ${call.path}`, call])).values()];
  const unresolved = calls.filter(call => call.path.includes('<dynamic>'));
  const missing = uniqueCalls.filter(call => call.path !== '<dynamic>' && !operations.has(`${call.method} ${call.path}`));
  const disabled = missing.filter(call => isDisabledModuleRoute(call.path));
  const oldOperations = new Set();
  for (const route of migratedSourceRoutes().keys()) {
    const [method, rawPath] = route.split(' ');
    oldOperations.add(`${method} ${normalizeRoute(rawPath)}`);
  }
  const activeMissing = missing.filter(call => !isDisabledModuleRoute(call.path));
  const migrationMissing = activeMissing.filter(call => oldOperations.has(`${call.method} ${call.path}`));
  const stale = activeMissing.filter(call => !oldOperations.has(`${call.method} ${call.path}`));
  let bodyChecks = 0;
  let bodyUnresolved = 0;
  for (const call of uniqueCalls) {
    if (call.path === '<dynamic>') continue;
    const operation = operationMap.get(`${call.method} ${call.path}`);
    const requiredFields = openApiRequiredBodyFields(operation, document);
    if (!requiredFields.length) continue;
    bodyChecks += 1;
    if (!call.bodyFields) {
      bodyUnresolved += 1;
      warnings.push(`Frontend request body fields unresolved for ${call.method} ${call.path} (${call.file})`);
      continue;
    }
    const missingFields = requiredFields.filter(field => !call.bodyFields.has(field));
    if (missingFields.length) failures.push(`Frontend request omits required body fields ${missingFields.join(',')}: ${call.method} ${call.path} (${call.file})`);
  }
  console.log(`calls=${calls.length} unique=${uniqueCalls.length} operations=${operations.size} missing=${missing.length} migrationMissing=${migrationMissing.length} stale=${stale.length} disabled=${disabled.length} unresolved=${unresolved.length} bodyChecks=${bodyChecks} bodyUnresolved=${bodyUnresolved}`);
  for (const call of unresolved.slice(0, 30)) warnings.push(`Frontend request path is dynamic and requires manual review: ${call.method} (${call.file})`);
  if (unresolved.length > 30) warnings.push(`Additional dynamic frontend calls not shown: ${unresolved.length - 30}`);
  for (const call of disabled.slice(0, 30)) warnings.push(`Frontend call targets disabled backend module: ${call.method} ${call.path} (${call.file})`);
  if (disabled.length > 30) warnings.push(`Additional disabled-module frontend calls not shown: ${disabled.length - 30}`);
  for (const call of migrationMissing.slice(0, 100)) failures.push(`Frontend call lost a previously available operation: ${call.method} ${call.path} (${call.file})`);
  if (migrationMissing.length > 100) failures.push(`Additional migrated operations missing from frontend contract: ${migrationMissing.length - 100}`);
  for (const call of stale.slice(0, 30)) warnings.push(`Frontend call has no backend operation in either source or current OpenAPI: ${call.method} ${call.path} (${call.file})`);
  if (stale.length > 30) warnings.push(`Additional stale frontend operations not shown: ${stale.length - 30}`);
}

async function main() {
  console.log(`Migration gate: ${repoRoot}`);
  const requested = new Set(process.argv.slice(2).filter(arg => arg.startsWith('--only=')).map(arg => arg.slice('--only='.length)));
  const selected = name => requested.size === 0 || requested.has(name);
  if (selected('config')) configCheck();
  if (selected('fields')) fieldContractCheck();
  if (selected('api')) {
    apiContractCheck();
    staticSecurityContractCheck();
    await openApiContractCheck();
  }
  if (selected('frontend')) await frontendApiCheck();
  section('Summary');
  console.log(`failures=${failures.length} warnings=${warnings.length}`);
  for (const message of warnings) console.log(`WARN ${message}`);
  for (const message of failures) console.log(`FAIL ${message}`);
  process.exitCode = failures.length ? 1 : 0;
}

await main();
