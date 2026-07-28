import net from 'node:net';
import { createCipheriv } from 'node:crypto';
import { rm } from 'node:fs/promises';

const baseUrl = (process.env.MIGRATION_BASE_URL ?? 'http://127.0.0.1:48080').replace(/\/$/, '');
const username = process.env.MIGRATION_USERNAME ?? 'admin';
const password = process.env.MIGRATION_PASSWORD ?? 'admin123';
const tenantId = process.env.MIGRATION_TENANT_ID ?? '1';
const website = process.env.MIGRATION_TENANT_WEBSITE ?? 'localhost';
const failures = [];
const warnings = [];
let accessToken;
let refreshToken;

function reportFailure(message) {
  failures.push(message);
  console.log(`FAIL ${message}`);
}

function reportWarning(message) {
  warnings.push(message);
  console.log(`WARN ${message}`);
}

async function request(method, route, body, headers = {}) {
  const url = `${baseUrl}${route}`;
  let response;
  const isFormData = typeof FormData !== 'undefined' && body instanceof FormData;
  try {
    response = await fetch(url, {
      method,
      headers: {
        Accept: 'application/json',
        ...(body === undefined || isFormData ? {} : { 'Content-Type': 'application/json' }),
        ...headers,
      },
      body: body === undefined ? undefined : isFormData ? body : JSON.stringify(body),
    });
  } catch (error) {
    reportFailure(`${method} ${route}: cannot connect to ${baseUrl}: ${error.message}`);
    return null;
  }
  const text = await response.text();
  let json;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    reportFailure(`${method} ${route}: HTTP ${response.status}, response is not JSON`);
    return { response, json: null };
  }
  return { response, json };
}

function expectSuccess(label, result, { dataType } = {}) {
  if (!result) return null;
  const { response, json } = result;
  if (!response.ok) {
    reportFailure(`${label}: HTTP ${response.status}, code=${json?.code ?? '<missing>'}, msg=${json?.msg ?? '<missing>'}`);
    return null;
  }
  if (json?.code !== 0) {
    reportFailure(`${label}: code=${json?.code ?? '<missing>'}, msg=${json?.msg ?? '<missing>'}`);
    return null;
  }
  if (dataType && !dataType(json?.data)) {
    reportFailure(`${label}: response data has an unexpected shape`);
    return null;
  }
  console.log(`PASS ${label}`);
  return json.data;
}

function expectValidationFailure(label, result) {
  if (!result) return;
  const { response, json } = result;
  if ((response.ok || response.status === 400) && json?.code === 400) {
    console.log(`PASS ${label}: validation rejected as expected (HTTP ${response.status}, code=400)`);
    return;
  }
  reportFailure(`${label}: expected code 400, got HTTP ${response.status}, code=${json?.code ?? '<missing>'}`);
}

function isObject(value) {
  return value !== null && typeof value === 'object';
}

function hasCreateTime(value) {
  return isObject(value) && value.createTime !== null && value.createTime !== undefined && value.createTime !== '';
}

async function requestBinary(route, headers = {}) {
  try {
    const response = await fetch(route.startsWith('http') ? route : `${baseUrl}${route}`, { headers });
    return { response, bytes: Buffer.from(await response.arrayBuffer()) };
  } catch (error) {
    reportFailure(`download ${route}: ${error.message}`);
    return null;
  }
}

function shortString(value) {
  const bytes = Buffer.from(value, 'utf8');
  if (bytes.length > 255) throw new Error('AMQP short string exceeds 255 bytes');
  return Buffer.concat([Buffer.from([bytes.length]), bytes]);
}

function longString(value) {
  const bytes = Buffer.from(value, 'utf8');
  const length = Buffer.alloc(4);
  length.writeUInt32BE(bytes.length);
  return Buffer.concat([length, bytes]);
}

function amqpMethodFrame(classId, methodId, fields = Buffer.alloc(0)) {
  const method = Buffer.alloc(4);
  method.writeUInt16BE(classId, 0);
  method.writeUInt16BE(methodId, 2);
  const payload = Buffer.concat([method, fields]);
  const header = Buffer.alloc(7);
  header.writeUInt8(1, 0);
  header.writeUInt16BE(0, 1);
  header.writeUInt32BE(payload.length, 3);
  return Buffer.concat([header, payload, Buffer.from([0xce])]);
}

function checkRabbitMq(host, port, username, password, virtualHost, required) {
  return new Promise(resolve => {
    const socket = net.createConnection({ host, port: Number(port) });
    let buffer = Buffer.alloc(0);
    let stage = 'start';
    let settled = false;
    const finish = (ok, message) => {
      if (settled) return;
      settled = true;
      socket.destroy();
      if (ok) console.log(`PASS RabbitMQ AMQP login: ${host}:${port}, vhost=${virtualHost}`);
      else if (required) reportFailure(message);
      else reportWarning(message);
      resolve(ok);
    };
    socket.setTimeout(3000, () => finish(false, `RabbitMQ AMQP handshake timed out at ${host}:${port}`));
    socket.once('error', error => finish(false, `RabbitMQ is not usable at ${host}:${port}: ${error.message}`));
    socket.once('connect', () => socket.write(Buffer.from('AMQP\x00\x00\x09\x01', 'binary')));
    socket.on('data', chunk => {
      buffer = Buffer.concat([buffer, chunk]);
      try {
        while (buffer.length >= 8) {
          const size = buffer.readUInt32BE(3);
          const frameLength = 8 + size;
          if (buffer.length < frameLength) return;
          if (buffer[frameLength - 1] !== 0xce) throw new Error('invalid AMQP frame terminator');
          const frameType = buffer.readUInt8(0);
          const channel = buffer.readUInt16BE(1);
          const payload = buffer.subarray(7, 7 + size);
          buffer = buffer.subarray(frameLength);
          if (frameType !== 1 || channel !== 0 || payload.length < 4) continue;

          const classId = payload.readUInt16BE(0);
          const methodId = payload.readUInt16BE(2);
          if (classId === 10 && methodId === 50) {
            const replyCode = payload.length >= 6 ? payload.readUInt16BE(4) : 0;
            const textLength = payload.length >= 7 ? payload.readUInt8(6) : 0;
            const replyText = payload.subarray(7, 7 + textLength).toString('utf8');
            finish(false, `RabbitMQ rejected AMQP login or vhost (code=${replyCode}, reason=${replyText || '<empty>'})`);
            return;
          }

          if (stage === 'start' && classId === 10 && methodId === 10) {
            const clientProperties = Buffer.alloc(4);
            const response = `\x00${username}\x00${password}`;
            socket.write(amqpMethodFrame(10, 11, Buffer.concat([
              clientProperties,
              shortString('PLAIN'),
              longString(response),
              shortString('en_US'),
            ])));
            stage = 'tune';
          } else if (stage === 'tune' && classId === 10 && methodId === 30) {
            if (payload.length < 12) throw new Error('incomplete connection.tune method');
            const tuneFields = Buffer.alloc(8);
            tuneFields.writeUInt16BE(payload.readUInt16BE(4), 0);
            tuneFields.writeUInt32BE(payload.readUInt32BE(6), 2);
            tuneFields.writeUInt16BE(payload.readUInt16BE(10), 6);
            socket.write(amqpMethodFrame(10, 31, tuneFields));
            socket.write(amqpMethodFrame(10, 40, Buffer.concat([
              shortString(virtualHost),
              shortString(''),
              Buffer.from([0]),
            ])));
            stage = 'open';
          } else if (stage === 'open' && classId === 10 && methodId === 41) {
            finish(true);
            return;
          }
        }
      } catch (error) {
        finish(false, `RabbitMQ returned an invalid AMQP handshake at ${host}:${port}: ${error.message}`);
      }
    });
  });
}

function parseRedisResponse(buffer, offset = 0) {
  if (offset >= buffer.length) throw new Error('incomplete Redis response');
  const type = String.fromCharCode(buffer[offset]);
  const lineEnd = buffer.indexOf('\r\n', offset + 1);
  if (lineEnd < 0) throw new Error('incomplete Redis response');
  const line = buffer.toString('utf8', offset + 1, lineEnd);
  let next = lineEnd + 2;
  if (type === '+') return { value: line, next };
  if (type === '-') throw new Error(`Redis error: ${line}`);
  if (type === ':') return { value: Number(line), next };
  if (type === '$') {
    const length = Number(line);
    if (length === -1) return { value: null, next };
    if (buffer.length < next + length + 2) throw new Error('incomplete Redis response');
    const value = buffer.toString('utf8', next, next + length);
    return { value, next: next + length + 2 };
  }
  if (type === '*') {
    const length = Number(line);
    if (length === -1) return { value: null, next };
    const value = [];
    for (let index = 0; index < length; index += 1) {
      const item = parseRedisResponse(buffer, next);
      value.push(item.value);
      next = item.next;
    }
    return { value, next };
  }
  throw new Error(`Unsupported Redis response type: ${type}`);
}

function redisCommands(commands) {
  const host = process.env.MIGRATION_REDIS_HOST ?? process.env.REDIS_HOST ?? '127.0.0.1';
  const port = Number(process.env.MIGRATION_REDIS_PORT ?? process.env.REDIS_PORT ?? '6379');
  const payload = commands.map(parts => `*${parts.length}\r\n${parts.map(part => {
    const value = String(part);
    return `$${Buffer.byteLength(value)}\r\n${value}\r\n`;
  }).join('')}`).join('');
  return new Promise((resolve, reject) => {
    const socket = net.createConnection({ host, port });
    let response = Buffer.alloc(0);
    let offset = 0;
    const values = [];
    let settled = false;
    const finish = (callback, value) => {
      if (settled) return;
      settled = true;
      socket.destroy();
      callback(value);
    };
    socket.setTimeout(2000, () => finish(reject, new Error(`Redis timeout at ${host}:${port}`)));
    socket.once('error', error => finish(reject, error));
    socket.once('connect', () => socket.write(payload));
    socket.on('data', chunk => {
      response = Buffer.concat([response, chunk]);
      try {
        while (values.length < commands.length) {
          const parsed = parseRedisResponse(response, offset);
          values.push(parsed.value);
          offset = parsed.next;
        }
        finish(resolve, values);
      } catch (error) {
        if (!error.message.startsWith('incomplete Redis response')) finish(reject, error);
      }
    });
  });
}

async function configuredRedisCommand(parts) {
  const password = process.env.MIGRATION_REDIS_PASSWORD ?? process.env.REDIS_PASSWORD;
  const username = process.env.MIGRATION_REDIS_USERNAME ?? process.env.REDIS_USERNAME;
  const database = process.env.MIGRATION_REDIS_DATABASE ?? process.env.REDIS_DATABASE ?? '0';
  const commands = [];
  if (password) commands.push(username ? ['AUTH', username, password] : ['AUTH', password]);
  if (database !== '0') commands.push(['SELECT', database]);
  commands.push(parts);
  return (await redisCommands(commands)).at(-1);
}

function encryptCaptcha(value, key) {
  const keyBytes = Buffer.from(key, 'utf8');
  if (![16, 24, 32].includes(keyBytes.length)) throw new Error(`Unsupported captcha AES key length: ${keyBytes.length}`);
  const cipher = createCipheriv(`aes-${keyBytes.length * 8}-ecb`, keyBytes, null);
  return Buffer.concat([cipher.update(value, 'utf8'), cipher.final()]).toString('base64');
}

async function createCaptchaVerification() {
  const captchaType = process.env.MIGRATION_CAPTCHA_TYPE ?? 'blockPuzzle';
  const captcha = await request('POST', '/admin-api/system/captcha/get', { captchaType });
  const captchaData = captcha?.json?.repData;
  if (!captcha?.response.ok || captcha?.json?.repCode !== '0000' || !captchaData?.token) {
    reportFailure(`captcha get: HTTP ${captcha?.response.status ?? '<missing>'}, repCode=${captcha?.json?.repCode ?? '<missing>'}, repMsg=${captcha?.json?.repMsg ?? '<missing>'}`);
    return null;
  }
  console.log('PASS captcha get');

  let cachedPoint;
  try {
    const value = await configuredRedisCommand(['GET', `RUNNING:CAPTCHA:${captchaData.token}`]);
    cachedPoint = value ? JSON.parse(value) : null;
  } catch (error) {
    reportFailure(`captcha Redis coordinate lookup failed: ${error.message}`);
    return null;
  }
  if (!cachedPoint || !Number.isFinite(Number(cachedPoint.x))) {
    reportFailure('captcha Redis coordinate is missing; ensure the smoke test uses the same Redis database as the backend');
    return null;
  }

  const point = JSON.stringify({ x: Number(cachedPoint.x), y: Number(cachedPoint.y ?? 5) });
  const secretKey = captchaData.secretKey ?? cachedPoint.secretKey;
  let pointJson = point;
  let captchaVerification = `${captchaData.token}---${point}`;
  if (secretKey) {
    try {
      pointJson = encryptCaptcha(point, secretKey);
      captchaVerification = encryptCaptcha(captchaVerification, secretKey);
    } catch (error) {
      reportFailure(`captcha AES encryption failed: ${error.message}`);
      return null;
    }
  }
  const checked = await request('POST', '/admin-api/system/captcha/check', {
    captchaType,
    pointJson,
    token: captchaData.token,
  });
  if (!checked?.response.ok || checked?.json?.repCode !== '0000') {
    reportFailure(`captcha check: HTTP ${checked?.response.status ?? '<missing>'}, repCode=${checked?.json?.repCode ?? '<missing>'}, repMsg=${checked?.json?.repMsg ?? '<missing>'}`);
    return null;
  }
  console.log('PASS captcha check');
  return captchaVerification;
}

async function runFileSmoke(authHeaders, gateSuffix) {
  const useTemporaryStorage = process.env.MIGRATION_TEMP_FILE_STORAGE !== 'false';
  const requireFileStorage = useTemporaryStorage || process.env.MIGRATION_REQUIRE_FILE_STORAGE === 'true';
  const ownsTemporaryBasePath = !process.env.MIGRATION_FILE_BASE_PATH;
  const temporaryBasePath = process.env.MIGRATION_FILE_BASE_PATH ?? `/tmp/ruoyi-kmp-migration-files-${gateSuffix}`;
  let originalMasterId = null;
  let temporaryConfigId = null;

  try {
    if (useTemporaryStorage) {
      const configs = expectSuccess(
        'file config page',
        await request('GET', '/admin-api/infra/file-config/page?pageNo=1&pageSize=100', undefined, authHeaders),
        { dataType: isObject },
      );
      originalMasterId = configs?.list?.find(config => config.master === true)?.id ?? null;
      if (!originalMasterId) {
        reportFailure('temporary file storage setup: current master file config was not found');
        return;
      }
      temporaryConfigId = expectSuccess(
        'temporary local file config create',
        await request('POST', '/admin-api/infra/file-config/create', {
          name: `migration-gate-local-${gateSuffix}`,
          storage: 10,
          config: {
            basePath: temporaryBasePath,
            domain: baseUrl,
          },
          remark: 'Disposable local storage for migration smoke',
        }, authHeaders),
        { dataType: value => Number.isInteger(value) || typeof value === 'number' },
      );
      if (!temporaryConfigId) return;
      const selected = expectSuccess(
        'temporary local file config select',
        await request('PUT', `/admin-api/infra/file-config/update-master?id=${temporaryConfigId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      if (selected !== true) return;
    }

    const filename = `migration-gate-${gateSuffix}.txt`;
    const expectedContent = 'ruoyi-kmp migration gate';
    const form = new FormData();
    form.append('file', new Blob([expectedContent], { type: 'text/plain' }), filename);
    const uploadResult = await request('POST', '/admin-api/infra/file/upload', form, authHeaders);
    let uploaded = null;
    if (uploadResult?.response.ok && uploadResult.json?.code === 0 && typeof uploadResult.json.data === 'string') {
      uploaded = uploadResult.json.data;
      console.log('PASS file upload');
    } else if (requireFileStorage) {
      reportFailure(`file upload: HTTP ${uploadResult?.response.status ?? '<missing>'}, code=${uploadResult?.json?.code ?? '<missing>'}, msg=${uploadResult?.json?.msg ?? '<missing>'}`);
    } else {
      reportWarning(`file storage unavailable; upload smoke is non-blocking (HTTP ${uploadResult?.response.status ?? '<missing>'}, code=${uploadResult?.json?.code ?? '<missing>'})`);
    }
    if (!uploaded) return;

    const downloaded = await requestBinary(uploaded, authHeaders);
    if (downloaded?.response.ok && downloaded.bytes.toString() === expectedContent) console.log('PASS file download/content');
    else reportFailure(`file download/content: HTTP ${downloaded?.response.status ?? '<missing>'}`);
    const files = expectSuccess(
      'file page',
      await request('GET', `/admin-api/infra/file/page?pageNo=1&pageSize=100&name=${encodeURIComponent(filename)}`, undefined, authHeaders),
      { dataType: isObject },
    );
    const fileId = files?.list?.find(file => file.name === filename || file.path?.includes(filename))?.id;
    if (fileId) {
      expectSuccess(
        'file delete',
        await request('DELETE', `/admin-api/infra/file/delete?id=${fileId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
    } else {
      reportFailure(`uploaded file ${filename} was not returned by file page; automatic cleanup was not possible`);
    }
  } finally {
    if (temporaryConfigId && originalMasterId) {
      expectSuccess(
        'original file config restore',
        await request('PUT', `/admin-api/infra/file-config/update-master?id=${originalMasterId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      expectSuccess(
        'temporary local file config delete',
        await request('DELETE', `/admin-api/infra/file-config/delete?id=${temporaryConfigId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      if (ownsTemporaryBasePath) {
        try {
          await rm(temporaryBasePath, { recursive: true, force: true });
          console.log('PASS temporary local file directory cleanup');
        } catch (error) {
          reportFailure(`temporary local file directory cleanup: ${error.message}`);
        }
      }
    }
  }
}

async function runMigratedModuleCrudSmoke(authHeaders, gateSuffix) {
  let memberTagId = null;
  let mpAccountId = null;
  let payAppId = null;
  const memberTagName = `migration-tag-${gateSuffix}`;
  const mpAppId = `wx-migration-${gateSuffix}`;
  const payAppKey = `migration-pay-${gateSuffix}`;

  try {
    memberTagId = expectSuccess(
      'member tag create',
      await request('POST', '/admin-api/member/tag/create', { name: memberTagName }, authHeaders),
      { dataType: value => Number.isInteger(value) || typeof value === 'number' },
    );
    if (memberTagId !== null) {
      expectSuccess(
        'member tag get/createTime',
        await request('GET', `/admin-api/member/tag/get?id=${memberTagId}`, undefined, authHeaders),
        { dataType: hasCreateTime },
      );
      expectSuccess(
        'member tag update',
        await request('PUT', '/admin-api/member/tag/update', {
          id: memberTagId,
          name: `${memberTagName}-updated`,
        }, authHeaders),
        { dataType: value => value === true },
      );
      expectSuccess(
        'member tag page/createTime',
        await request('GET', `/admin-api/member/tag/page?pageNo=1&pageSize=10&name=${encodeURIComponent(memberTagName)}`, undefined, authHeaders),
        {
          dataType: value => isObject(value) && Array.isArray(value.list)
            && value.list.some(item => String(item.id) === String(memberTagId) && hasCreateTime(item)),
        },
      );
      const deleted = expectSuccess(
        'member tag delete',
        await request('DELETE', `/admin-api/member/tag/delete?id=${memberTagId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      if (deleted === true) memberTagId = null;
    }

    mpAccountId = expectSuccess(
      'mp account create',
      await request('POST', '/admin-api/mp/account/create', {
        name: `Migration account ${gateSuffix}`,
        account: `migration_${gateSuffix}`,
        appId: mpAppId,
        appSecret: `secret-${gateSuffix}`,
        token: `token-${gateSuffix}`,
        aesKey: `aes-${gateSuffix}`,
        remark: 'migration smoke',
      }, authHeaders),
      { dataType: value => Number.isInteger(value) || typeof value === 'number' },
    );
    if (mpAccountId !== null) {
      expectSuccess(
        'mp account get/createTime',
        await request('GET', `/admin-api/mp/account/get?id=${mpAccountId}`, undefined, authHeaders),
        { dataType: hasCreateTime },
      );
      expectSuccess(
        'mp account update',
        await request('PUT', '/admin-api/mp/account/update', {
          id: mpAccountId,
          name: `Migration account updated ${gateSuffix}`,
          account: `migration_${gateSuffix}`,
          appId: mpAppId,
          appSecret: `secret-${gateSuffix}`,
          token: `token-${gateSuffix}`,
          aesKey: `aes-${gateSuffix}`,
          remark: 'migration smoke updated',
        }, authHeaders),
        { dataType: value => value === true },
      );
      expectSuccess(
        'mp account page/createTime',
        await request('GET', `/admin-api/mp/account/page?pageNo=1&pageSize=10&appId=${encodeURIComponent(mpAppId)}`, undefined, authHeaders),
        {
          dataType: value => isObject(value) && Array.isArray(value.list)
            && value.list.some(item => String(item.id) === String(mpAccountId) && hasCreateTime(item)),
        },
      );
      const deleted = expectSuccess(
        'mp account delete',
        await request('DELETE', `/admin-api/mp/account/delete?id=${mpAccountId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      if (deleted === true) mpAccountId = null;
    }

    payAppId = expectSuccess(
      'pay app create',
      await request('POST', '/admin-api/pay/app/create', {
        appKey: payAppKey,
        name: `Migration pay app ${gateSuffix}`,
        status: 0,
        remark: 'migration smoke',
        orderNotifyUrl: `${baseUrl}/migration-smoke/order/${gateSuffix}`,
        refundNotifyUrl: `${baseUrl}/migration-smoke/refund/${gateSuffix}`,
        transferNotifyUrl: `${baseUrl}/migration-smoke/transfer/${gateSuffix}`,
      }, authHeaders),
      { dataType: value => Number.isInteger(value) || typeof value === 'number' },
    );
    if (payAppId !== null) {
      expectSuccess(
        'pay app get/createTime',
        await request('GET', `/admin-api/pay/app/get?id=${payAppId}`, undefined, authHeaders),
        { dataType: hasCreateTime },
      );
      expectSuccess(
        'pay app update',
        await request('PUT', '/admin-api/pay/app/update', {
          id: payAppId,
          appKey: payAppKey,
          name: `Migration pay app updated ${gateSuffix}`,
          status: 0,
          remark: 'migration smoke updated',
          orderNotifyUrl: `${baseUrl}/migration-smoke/order/${gateSuffix}`,
          refundNotifyUrl: `${baseUrl}/migration-smoke/refund/${gateSuffix}`,
          transferNotifyUrl: `${baseUrl}/migration-smoke/transfer/${gateSuffix}`,
        }, authHeaders),
        { dataType: value => value === true },
      );
      expectSuccess(
        'pay app page/createTime',
        await request('GET', `/admin-api/pay/app/page?pageNo=1&pageSize=10&appKey=${encodeURIComponent(payAppKey)}`, undefined, authHeaders),
        {
          dataType: value => isObject(value) && Array.isArray(value.list)
            && value.list.some(item => String(item.id) === String(payAppId) && hasCreateTime(item)),
        },
      );
      const deleted = expectSuccess(
        'pay app delete',
        await request('DELETE', `/admin-api/pay/app/delete?id=${payAppId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
      if (deleted === true) payAppId = null;
    }
  } finally {
    if (memberTagId !== null) {
      expectSuccess(
        'member tag cleanup',
        await request('DELETE', `/admin-api/member/tag/delete?id=${memberTagId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
    }
    if (mpAccountId !== null) {
      expectSuccess(
        'mp account cleanup',
        await request('DELETE', `/admin-api/mp/account/delete?id=${mpAccountId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
    }
    if (payAppId !== null) {
      expectSuccess(
        'pay app cleanup',
        await request('DELETE', `/admin-api/pay/app/delete?id=${payAppId}`, undefined, authHeaders),
        { dataType: value => value === true },
      );
    }
  }
}

async function main() {
  console.log(`API smoke: ${baseUrl}`);

  const health = await request('GET', '/actuator/health');
  if (health?.response.ok && health.json?.status === 'UP') console.log('PASS startup/health');
  else if (health) reportFailure(`startup/health: expected status UP, got HTTP ${health.response.status}, status=${health.json?.status ?? '<missing>'}`);

  const openapi = await request('GET', '/v3/api-docs');
  if (openapi?.response.ok && isObject(openapi.json?.paths) && Object.keys(openapi.json.paths).length > 0) {
    console.log(`PASS OpenAPI: ${Object.keys(openapi.json.paths).length} paths`);
  } else if (openapi) {
    reportFailure(`OpenAPI: expected a non-empty paths object, got HTTP ${openapi.response.status}`);
  }

  const tenantHeaders = { 'tenant-id': tenantId, 'visit-tenant-id': tenantId };
  expectValidationFailure(
    'login empty body',
    await request('POST', '/admin-api/system/auth/login', {}, { ...tenantHeaders, isEncrypt: 'false' }),
  );
  expectValidationFailure(
    'login missing password',
    await request('POST', '/admin-api/system/auth/login', { username }, {
      ...tenantHeaders,
      isEncrypt: 'false',
    }),
  );
  const tenants = expectSuccess(
    'tenant simple-list',
    await request('GET', '/admin-api/system/tenant/simple-list', undefined, tenantHeaders),
    { dataType: value => Array.isArray(value) },
  );
  expectSuccess(
    'tenant get-by-website',
    await request('GET', `/admin-api/system/tenant/get-by-website?website=${encodeURIComponent(website)}`, undefined, tenantHeaders),
    { dataType: value => value === null || isObject(value) },
  );
  if (Array.isArray(tenants) && tenants.length === 0) reportWarning('tenant simple-list returned no enabled tenants; login cannot select a tenant');
  const alternateTenant = Array.isArray(tenants)
    ? tenants.find(tenant => String(tenant.id) !== String(tenantId))
    : null;
  if (process.env.MIGRATION_SKIP_TENANT_SWITCH === 'true') {
    reportWarning('tenant switch smoke skipped (MIGRATION_SKIP_TENANT_SWITCH=true)');
  } else if (alternateTenant) {
    const alternateHeaders = { 'tenant-id': String(alternateTenant.id), 'visit-tenant-id': String(alternateTenant.id) };
    const alternateTenants = expectSuccess(
      'tenant switch discovery',
      await request('GET', '/admin-api/system/tenant/simple-list', undefined, alternateHeaders),
      { dataType: value => Array.isArray(value) },
    );
    if (Array.isArray(alternateTenants) && !alternateTenants.some(tenant => String(tenant.id) === String(alternateTenant.id))) {
      reportFailure(`tenant switch discovery did not return selected tenant ${alternateTenant.id}`);
    }
  } else {
    reportWarning('tenant switch smoke skipped: no second enabled tenant in seed data');
  }

  const loginBody = { username, password };
  if (process.env.MIGRATION_CAPTCHA_REQUIRED === 'true') {
    expectValidationFailure(
      'login missing captcha when captcha is enabled',
      await request('POST', '/admin-api/system/auth/login', loginBody, {
        ...tenantHeaders,
        isEncrypt: 'false',
      }),
    );
  }
  if (process.env.MIGRATION_CAPTCHA_REQUIRED === 'true') {
    loginBody.captchaVerification = process.env.MIGRATION_CAPTCHA_VERIFICATION ?? await createCaptchaVerification();
  } else if (process.env.MIGRATION_CAPTCHA_VERIFICATION) {
    loginBody.captchaVerification = process.env.MIGRATION_CAPTCHA_VERIFICATION;
  }
  const loginData = expectSuccess(
    'login (username/password)',
    await request('POST', '/admin-api/system/auth/login', loginBody, {
      ...tenantHeaders,
      isEncrypt: 'false',
    }),
    { dataType: value => isObject(value) && typeof value.accessToken === 'string' && typeof value.refreshToken === 'string' },
  );
  if (loginData) {
    accessToken = loginData.accessToken;
    refreshToken = loginData.refreshToken;
  }

  if (accessToken) {
    const authHeaders = { ...tenantHeaders, Authorization: `Bearer ${accessToken}` };
    expectSuccess('permission info', await request('GET', '/admin-api/system/auth/get-permission-info', undefined, authHeaders), { dataType: value => value === null || isObject(value) });
    expectSuccess('redis monitor', await request('GET', '/admin-api/infra/redis/get-monitor-info', undefined, authHeaders), { dataType: isObject });

    const gateSuffix = `${Date.now()}-${process.pid}`;
    const contact = expectSuccess(
      'demo contact create',
      await request('POST', '/admin-api/infra/demo01-contact/create', {
        name: `migration-gate-${gateSuffix}`,
        sex: 1,
        birthday: Date.now(),
        description: 'migration gate smoke record',
      }, authHeaders),
      { dataType: value => Number.isInteger(value) || typeof value === 'number' },
    );
    if (contact) {
      expectSuccess('demo contact get', await request('GET', `/admin-api/infra/demo01-contact/get?id=${contact}`, undefined, authHeaders), { dataType: isObject });
      expectSuccess('demo contact update', await request('PUT', '/admin-api/infra/demo01-contact/update', {
        id: contact,
        name: `migration-gate-updated-${gateSuffix}`,
        sex: 2,
        birthday: Date.now(),
        description: 'migration gate updated record',
      }, authHeaders), { dataType: value => value === true });
      expectSuccess('demo contact page', await request('GET', '/admin-api/infra/demo01-contact/page?pageNo=1&pageSize=10', undefined, authHeaders), { dataType: isObject });
      expectSuccess('demo contact delete', await request('DELETE', `/admin-api/infra/demo01-contact/delete?id=${contact}`, undefined, authHeaders), { dataType: value => value === true });
    }

    await runMigratedModuleCrudSmoke(authHeaders, gateSuffix);

    if (process.env.MIGRATION_SKIP_FILE_SMOKE === 'true') {
      reportWarning('file upload/download smoke skipped (MIGRATION_SKIP_FILE_SMOKE=true)');
    } else {
      await runFileSmoke(authHeaders, gateSuffix);
    }

    const refreshed = expectSuccess(
      'refresh token',
      await request('POST', `/admin-api/system/auth/refresh-token?refreshToken=${encodeURIComponent(refreshToken)}`, undefined, tenantHeaders),
      { dataType: value => isObject(value) && typeof value.accessToken === 'string' && typeof value.refreshToken === 'string' },
    );
    if (refreshed?.accessToken) accessToken = refreshed.accessToken;
    expectSuccess('logout', await request('POST', '/admin-api/system/auth/logout', {}, { ...tenantHeaders, Authorization: `Bearer ${accessToken}` }), { dataType: value => value === true });
  }

  await checkRabbitMq(
    process.env.RABBITMQ_HOST ?? '127.0.0.1',
    process.env.RABBITMQ_PORT ?? '5672',
    process.env.RABBITMQ_USERNAME ?? 'rabbit',
    process.env.RABBITMQ_PASSWORD ?? 'rabbit',
    process.env.RABBITMQ_VIRTUAL_HOST ?? '/',
    process.env.MIGRATION_REQUIRE_RABBITMQ === 'true',
  );

  console.log(`Summary: failures=${failures.length} warnings=${warnings.length}`);
  process.exitCode = failures.length ? 1 : 0;
}

await main();
