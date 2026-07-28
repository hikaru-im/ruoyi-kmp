#!/usr/bin/env node

const backendUrl = (process.env.MIGRATION_BACKEND_URL ?? process.env.MIGRATION_BASE_URL ?? 'http://127.0.0.1:48080').replace(/\/$/, '');
const proxyUrl = (process.env.MIGRATION_PROXY_URL ?? 'http://127.0.0.1:5999').replace(/\/$/, '');
const route = '/admin-api/system/auth/login';
const username = process.env.MIGRATION_USERNAME ?? 'admin';
const password = process.env.MIGRATION_PASSWORD ?? 'admin123';
const tenantHeaders = {
  'tenant-id': process.env.MIGRATION_TENANT_ID ?? '1',
  'visit-tenant-id': process.env.MIGRATION_TENANT_ID ?? '1',
  'isEncrypt': 'false',
};

const failures = [];
const warnings = [];

function recordFailure(message) {
  failures.push(message);
  console.error(`FAIL ${message}`);
}

function recordWarning(message) {
  warnings.push(message);
  console.warn(`WARN ${message}`);
}

async function post(baseUrl, body) {
  const started = Date.now();
  try {
    const response = await fetch(`${baseUrl}${route}`, {
      method: 'POST',
      headers: { ...tenantHeaders, 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });
    const text = await response.text();
    let json = null;
    try { json = text ? JSON.parse(text) : null; } catch { /* report shape below */ }
    return {
      baseUrl,
      body,
      elapsedMs: Date.now() - started,
      status: response.status,
      contentType: response.headers.get('content-type') ?? '',
      json,
      text,
    };
  } catch (error) {
    return { baseUrl, body, elapsedMs: Date.now() - started, error: error.message };
  }
}

function signature(result) {
  if (!result || result.error) return `unreachable:${result?.error ?? 'unknown'}`;
  return `${result.status}:${result.json?.code ?? '<missing>'}:${result.json?.msg ?? '<missing>'}`;
}

function isBusinessCode(result, code) {
  return result && !result.error && result.json?.code === code;
}

function logResult(label, result) {
  if (result.error) {
    recordFailure(`${label}: cannot connect to ${result.baseUrl}: ${result.error}`);
    return;
  }
  console.log(`${label}: HTTP ${result.status}, code=${result.json?.code ?? '<missing>'}, msg=${result.json?.msg ?? '<missing>'}, content-type=${result.contentType || '<missing>'}, ${result.elapsedMs}ms`);
  if (!result.json) recordFailure(`${label}: response is not JSON: ${result.text.slice(0, 160)}`);
}

function validateEmpty(label, result) {
  if (isBusinessCode(result, 400)) {
    console.log(`PASS ${label}: required-field validation is active`);
  } else {
    recordFailure(`${label}: expected business code 400, got ${signature(result)}`);
  }
}

function validateComplete(label, result) {
  if (isBusinessCode(result, 0)) {
    if (typeof result.json?.data?.accessToken === 'string' && typeof result.json?.data?.refreshToken === 'string') {
      console.log(`PASS ${label}: username/password reached successful authentication`);
    } else {
      recordFailure(`${label}: code=0 but accessToken/refreshToken are missing`);
    }
    return;
  }
  const message = String(result?.json?.msg ?? '');
  if (isBusinessCode(result, 400) && /captcha|验证码|滑块|校验/i.test(message)) {
    console.log(`PASS ${label}: credentials reached captcha validation (${message})`);
    return;
  }
  if (result?.json?.code === 401 || result?.json?.code === 1002000003) {
    recordFailure(`${label}: authentication reached the server but credentials were rejected (${message || result.json.code})`);
    return;
  }
  recordFailure(`${label}: complete JSON was rejected unexpectedly: ${signature(result)}`);
}

async function cleanupSession(label, result) {
  const accessToken = result?.json?.data?.accessToken;
  if (!isBusinessCode(result, 0) || typeof accessToken !== 'string') return;
  try {
    const response = await fetch(`${result.baseUrl}/admin-api/system/auth/logout`, {
      method: 'POST',
      headers: {
        ...tenantHeaders,
        Authorization: `Bearer ${accessToken}`,
        'content-type': 'application/json',
      },
      body: '{}',
    });
    const json = await response.json();
    if (response.ok && json?.code === 0) console.log(`PASS ${label}: diagnostic session cleaned up`);
    else recordWarning(`${label}: diagnostic session cleanup failed: HTTP ${response.status}, code=${json?.code ?? '<missing>'}, msg=${json?.msg ?? '<missing>'}`);
  } catch (error) {
    recordWarning(`${label}: diagnostic session cleanup failed: ${error.message}`);
  }
}

async function runTarget(label, baseUrl) {
  const empty = await post(baseUrl, {});
  logResult(`${label} empty`, empty);
  if (!empty.error) validateEmpty(`${label} empty`, empty);

  const missingPassword = await post(baseUrl, { username });
  logResult(`${label} missing password`, missingPassword);
  if (!missingPassword.error) validateEmpty(`${label} missing password`, missingPassword);

  const complete = await post(baseUrl, { username, password });
  logResult(`${label} complete`, complete);
  if (!complete.error) validateComplete(`${label} complete`, complete);
  await cleanupSession(label, complete);
  return { empty, missingPassword, complete };
}

const backend = await runTarget('backend', backendUrl);
const proxy = await runTarget('proxy', proxyUrl);
if (backend.complete?.error && proxy.complete?.error) {
  recordFailure('Neither backend nor proxy is reachable; start the application before diagnosing request data.');
}
if (!backend.complete?.error && !proxy.complete?.error) {
  const backendSuccess = isBusinessCode(backend.complete, 0);
  const proxySuccess = isBusinessCode(proxy.complete, 0);
  if (backendSuccess !== proxySuccess) {
    recordFailure(`Proxy/backend login result differs: backend=${signature(backend.complete)}, proxy=${signature(proxy.complete)}. Inspect Vite proxy and browser Network payload.`);
  } else if (signature(backend.complete) !== signature(proxy.complete) && !(backendSuccess && proxySuccess)) {
    recordWarning(`Proxy/backend returned different validation details: backend=${signature(backend.complete)}, proxy=${signature(proxy.complete)}`);
  } else {
    console.log('PASS proxy/backend login result is consistent');
  }
}

console.log(`Summary: failures=${failures.length} warnings=${warnings.length}`);
process.exitCode = failures.length ? 1 : 0;
