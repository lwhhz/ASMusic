'use strict';

const http = require('http');
const https = require('https');
const dns = require('dns');
const net = require('net');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const crypto = require('crypto');
const { Worker, isMainThread, parentPort, workerData } = require('worker_threads');

const port = Number(process.argv[2] || 32123);
const sourcesDir = process.argv[3] || path.join(__dirname, 'sources');
const AUTH_TOKEN = typeof process.env.ASMUSIC_TOKEN === 'string' ? process.env.ASMUSIC_TOKEN : '';
const TOKEN_HEADER = 'x-asmusic-token';
const MAX_BODY_BYTES = 1024 * 1024;
const DEFAULT_RESOLVE_TIMEOUT_MS = 20000;
const RESOLVE_TIMEOUT_MS = (() => {
  const raw = Number(process.env.ASMUSIC_RESOLVE_TIMEOUT_MS);
  return Number.isFinite(raw) && raw > 0 ? Math.min(raw, 120000) : DEFAULT_RESOLVE_TIMEOUT_MS;
})();
const WORKER_TIMEOUT_GRACE_MS = 250;
const WORKER_RESOURCE_LIMITS = Object.freeze({
  maxOldGenerationSizeMb: 64,
  maxYoungGenerationSizeMb: 16,
  stackSizeMb: 4
});
const KG_PUBLIC_PORT = 32125;
const KG_INTERNAL_PORT = 32126;
const SOURCE_FETCH_TIMEOUT_MS = 20000;
const SOURCE_MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
const SOURCE_MAX_REDIRECTS = 5;
const QUALITY = {
  standard: '128k',
  higher: '320k',
  exhigh: '320k',
  lossless: 'flac',
  hires: 'flac24bit',
  jyeffect: 'atmos',
  sky: 'atmos',
  jymaster: 'master'
};

const cache = new Map();
const queues = new Map();

function log() {
  try { console.log.apply(console, arguments); } catch (_) {}
}

function runWithTimeout(factory, timeoutMs, message) {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => {
      const err = new Error(message);
      err.code = 'SCRIPT_TIMEOUT';
      reject(err);
    }, Math.max(1, timeoutMs));
  });
  return Promise.race([Promise.resolve().then(factory), timeout]).finally(() => clearTimeout(timer));
}

function tokenMatches(supplied) {
  if (!AUTH_TOKEN || typeof supplied !== 'string') return false;
  const a = Buffer.from(supplied);
  const b = Buffer.from(AUTH_TOKEN);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function requestAuthorized(req) {
  return tokenMatches(req.headers ? req.headers[TOKEN_HEADER] : undefined);
}

function abortError() {
  const err = new Error('The operation was aborted');
  err.name = 'AbortError';
  return err;
}

function isPrivateIPv4(ip) {
  const parts = String(ip).split('.').map(Number);
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) return true;
  const [a, b, c] = parts;
  return a === 0 || a === 10 || a === 127 ||
    (a === 100 && b >= 64 && b <= 127) ||
    (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 0 && c === 0) ||
    (a === 192 && b === 168) ||
    (a === 198 && (b === 18 || b === 19)) ||
    a >= 224;
}

function isPrivateIPv6(ip) {
  let value = String(ip).toLowerCase();
  const zone = value.indexOf('%');
  if (zone >= 0) value = value.slice(0, zone);
  if (value.startsWith('::')) {
    if (value === '::' || value === '::1') return true;
    if (value.startsWith('::ffff:')) {
      const tail = value.slice(7);
      if (net.isIP(tail) === 4) return isPrivateIPv4(tail);
      const m = /^([0-9a-f]{1,4}):([0-9a-f]{1,4})$/.exec(tail);
      if (!m) return true;
      const hi = parseInt(m[1], 16);
      const lo = parseInt(m[2], 16);
      return isPrivateIPv4([hi >> 8, hi & 255, lo >> 8, lo & 255].join('.'));
    }
    return true;
  }
  if (value.startsWith('fe8') || value.startsWith('fe9') || value.startsWith('fea') || value.startsWith('feb')) return true;
  if (value.startsWith('fc') || value.startsWith('fd')) return true;
  if (value.startsWith('ff')) return true;
  return false;
}

function isBlockedAddress(ip) {
  const family = net.isIP(String(ip));
  if (family === 4) return isPrivateIPv4(ip);
  if (family === 6) return isPrivateIPv6(ip);
  return true;
}

function normalizeHostname(hostname) {
  let host = String(hostname || '').trim().toLowerCase();
  if (host.startsWith('[') && host.endsWith(']')) host = host.slice(1, -1);
  while (host.endsWith('.')) host = host.slice(0, -1);
  return host;
}

function isBlockedHostname(host) {
  return !host || host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    host.endsWith('.home.arpa');
}

async function resolveAllowedTarget(rawUrl) {
  let url;
  try {
    url = new URL(String(rawUrl));
  } catch (_) {
    throw new Error('invalid URL in source sandbox');
  }
  if (url.protocol !== 'https:') throw new Error('only https URLs are allowed in source sandbox');
  const host = normalizeHostname(url.hostname);
  if (isBlockedHostname(host)) throw new Error('blocked private host in source sandbox: ' + host);
  const literalFamily = net.isIP(host);
  if (literalFamily) {
    if (isBlockedAddress(host)) throw new Error('blocked private address in source sandbox: ' + host);
    const literal = [{ address: host, family: literalFamily }];
    return { url, host, address: host, family: literalFamily, addresses: literal };
  }
  const resolved = await dns.promises.lookup(host, { all: true, verbatim: true });
  if (!resolved || resolved.length === 0) throw new Error('DNS lookup failed in source sandbox: ' + host);
  for (const item of resolved) {
    if (isBlockedAddress(item.address)) {
      throw new Error('blocked private address in source sandbox: ' + host);
    }
  }
  return {
    url,
    host,
    address: resolved[0].address,
    family: resolved[0].family,
    addresses: resolved
  };
}

function normalizeRequestBody(body, headers) {
  if (body == null) return null;
  if (typeof body === 'string') return Buffer.from(body, 'utf8');
  if (Buffer.isBuffer(body)) return body;
  if (body instanceof Uint8Array) return Buffer.from(body.buffer, body.byteOffset, body.byteLength);
  if (body instanceof ArrayBuffer) return Buffer.from(body);
  if (body instanceof URLSearchParams) {
    if (!headers.has('content-type')) headers.set('content-type', 'application/x-www-form-urlencoded;charset=UTF-8');
    return Buffer.from(body.toString(), 'utf8');
  }
  throw new Error('unsupported request body in source sandbox');
}

function requestOnce(target, method, headers, body, deadline, signal) {
  return new Promise((resolve, reject) => {
    const remaining = deadline - Date.now();
    if (remaining <= 0) return reject(new Error('request timeout in source sandbox'));
    if (signal && signal.aborted) return reject(abortError());
    let settled = false;
    let req = null;
    let timer = null;
    const onAbort = () => {
      if (req) req.destroy();
      finish(abortError());
    };
    const finish = (err, value) => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onAbort);
      if (err) reject(err); else resolve(value);
    };
    if (signal) signal.addEventListener('abort', onAbort, { once: true });
    timer = setTimeout(() => {
      if (req) req.destroy();
      finish(new Error('request timeout in source sandbox'));
    }, remaining);
    const requestHeaders = {};
    headers.forEach((value, key) => { requestHeaders[key] = value; });
    if (body) {
      if (!requestHeaders['content-length']) requestHeaders['content-length'] = String(body.length);
    }
    const lookup = (hostname, options, callback) => {
      if (typeof options === 'function') { callback = options; options = {}; }
      if (options && options.all) callback(null, target.addresses || [{ address: target.address, family: target.family }]);
      else callback(null, target.address, target.family);
    };
    const options = {
      protocol: 'https:',
      hostname: target.host,
      port: target.url.port || 443,
      path: target.url.pathname + target.url.search,
      method,
      headers: requestHeaders,
      lookup,
      servername: net.isIP(target.host) === 0 ? target.host : undefined,
      rejectUnauthorized: true
    };
    req = https.request(options, (res) => {
      const status = res.statusCode || 200;
      const chunks = [];
      let size = 0;
      res.on('data', (chunk) => {
        size += chunk.length;
        if (size > SOURCE_MAX_RESPONSE_BYTES) {
          res.destroy();
          req.destroy();
          finish(new Error('response too large in source sandbox'));
          return;
        }
        chunks.push(chunk);
      });
      res.on('error', (err) => finish(err));
      res.on('end', () => {
        if (settled) return;
        try {
          const responseHeaders = new Headers();
          for (const [key, value] of Object.entries(res.headers)) {
            if (Array.isArray(value)) value.forEach((v) => responseHeaders.append(key, v));
            else if (value !== undefined) responseHeaders.set(key, String(value));
          }
          const noBody = status === 204 || status === 205 || status === 304 || method === 'HEAD';
          const response = new Response(noBody ? null : Buffer.concat(chunks), {
            status,
            statusText: res.statusMessage || '',
            headers: responseHeaders
          });
          try { Object.defineProperty(response, 'url', { value: target.url.toString() }); } catch (_) {}
          finish(null, response);
        } catch (err) {
          finish(err);
        }
      });
    });
    req.on('error', (err) => finish(err));
    if (body) req.write(body);
    req.end();
  });
}

async function sourceFetch(input, init) {
  const options = init || {};
  const signal = options.signal || null;
  if (signal && signal.aborted) throw abortError();
  let currentUrl;
  if (typeof input === 'string') currentUrl = input;
  else if (input instanceof URL) currentUrl = input.toString();
  else if (input && typeof input.url === 'string') currentUrl = input.url;
  else currentUrl = String(input);
  let method = String(options.method || 'GET').toUpperCase();
  const headers = new Headers(options.headers || {});
  let body = normalizeRequestBody(options.body, headers);
  const redirectMode = options.redirect || 'follow';
  const deadline = Date.now() + SOURCE_FETCH_TIMEOUT_MS;
  for (let hop = 0; hop <= SOURCE_MAX_REDIRECTS; hop++) {
    const target = await resolveAllowedTarget(currentUrl);
    const response = await requestOnce(target, method, headers, body, deadline, signal);
    const location = response.headers.get('location');
    if (response.status >= 300 && response.status < 400 && location) {
      if (redirectMode === 'error') throw new Error('redirect blocked in source sandbox');
      if (redirectMode === 'follow') {
        if (hop === SOURCE_MAX_REDIRECTS) throw new Error('too many redirects in source sandbox');
        let next;
        try { next = new URL(location, target.url); } catch (_) { throw new Error('invalid redirect in source sandbox'); }
        if (next.origin !== target.url.origin) {
          headers.delete('authorization');
          headers.delete('cookie');
        }
        headers.delete('host');
        if (response.status === 303 || ((response.status === 301 || response.status === 302) && method === 'POST')) {
          method = 'GET';
          body = null;
        }
        currentUrl = next.toString();
        continue;
      }
    }
    return response;
  }
  throw new Error('too many redirects in source sandbox');
}

function sendUnauthorized(res) {
  res.statusCode = 401;
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.end(JSON.stringify({ ok: false, error: 'unauthorized' }));
}

function createLx() {
  let handler = null;
  let waiter = null;
  let sentUrl = null;
  let sentError = null;

  function notify() {
    if (waiter) {
      const w = waiter;
      waiter = null;
      w(sentUrl);
    }
  }

  function parseData(data) {
    if (typeof data === 'string') {
      try { return JSON.parse(data); } catch (_) { return null; }
    }
    return data;
  }

  const lx = {
    EVENT_NAMES: {
      request: 'request', inited: 'inited', updateAlert: 'updateAlert',
      error: 'error', download: 'download', log: 'log', progress: 'progress'
    },
    on(name, fn) {
      if (String(name) === 'request') handler = fn;
    },
    send(name, data) {
      if (String(name) !== 'request') return;
      const d = parseData(data);
      if (!d || d.action !== 'musicUrl') return;
      const p = d.data;
      const url = typeof p === 'string' ? p : (p && (p.url || p.musicUrl));
      if (url) sentUrl = url;
      notify();
    },
    request(url, options, callback) {
      const opts = options || {};
      const target = String(url || '');
      const headers = opts.headers || {};
      const method = opts.method || 'GET';
      let body = opts.body;
      if (body && typeof body !== 'string' && !(body instanceof Uint8Array)) {
        body = JSON.stringify(body);
        headers['Content-Type'] = headers['Content-Type'] || 'application/json';
      }
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 20000);
      const promise = sourceFetch(target, { method, headers, body, signal: controller.signal })
        .then(async (resp) => {
          const text = await resp.text();
          return {
            statusCode: resp.status,
            statusMessage: resp.statusText,
            headers: Object.fromEntries(resp.headers.entries()),
            body: text
          };
        })
        .finally(() => clearTimeout(timer));
      if (typeof callback === 'function') {
        promise.then((resp) => callback(null, resp)).catch((err) => callback({ message: err.message }, null));
        return;
      }
      return promise;
    },
    utils: {},
    env: { os: 'android', appVersion: '2.9.0', version: '2.9.0', isMobile: true },
    version: '2.9.0',
    currentScriptInfo: {},
    handler: null,
    reset() {
      sentUrl = null;
      sentError = null;
      waiter = null;
    },
    nextSend() {
      if (sentUrl) return Promise.resolve(sentUrl);
      return new Promise((resolve) => { waiter = resolve; });
    }
  };
  Object.defineProperty(lx, 'handler', { get: () => handler });
  return lx;
}

// Only pure, side-effect-free helpers are reachable from source scripts. Native
// module access (fs/child_process/http/...) stays in the host process.
const SAFE_REQUIRE_MODULES = Object.freeze({
  crypto: Object.freeze({
    createHash: crypto.createHash,
    createHmac: crypto.createHmac,
    randomBytes: crypto.randomBytes,
    randomUUID: crypto.randomUUID,
    timingSafeEqual: crypto.timingSafeEqual,
    webcrypto: crypto.webcrypto
  }),
  buffer: Object.freeze({ Buffer }),
  url: Object.freeze({ URL, URLSearchParams })
});

function safeRequire(name) {
  const id = String(name).replace(/^node:/, '');
  const mod = SAFE_REQUIRE_MODULES[id];
  if (!mod) throw new Error('module not allowed in source sandbox: ' + name);
  return mod;
}

function createSandboxProcess() {
  return Object.freeze({
    env: Object.freeze({}),
    argv: Object.freeze([]),
    platform: process.platform,
    arch: process.arch,
    version: process.version,
    versions: Object.freeze({ node: process.versions.node }),
    cwd: () => '/',
    nextTick: (fn, ...args) => queueMicrotask(() => fn(...args)),
    exit: () => { throw new Error('process.exit blocked in source'); },
    abort: () => { throw new Error('process.abort blocked in source'); }
  });
}

function safeConsoleArg(value) {
  if (typeof value === 'string') return value;
  try {
    if (typeof value === 'object' && value !== null) return JSON.stringify(value);
    return String(value);
  } catch (_) {
    return '[unprintable]';
  }
}

// Each script worker gets its own bounded console: 20 lines/s, 200 lines and
// 64 KB total per resolve, and 512 chars per line. The host still drains and
// rate-limits the stdout stream so a hostile script cannot flood logcat.
function createSandboxConsole(sourceId) {
  const MAX_PER_WINDOW = 20;
  const WINDOW_MS = 1000;
  const MAX_TOTAL_LINES = 200;
  const MAX_TOTAL_CHARS = 64 * 1024;
  const MAX_LINE_CHARS = 512;
  const safeId = String(sourceId || 'source').replace(/[^A-Za-z0-9_-]/g, '_').slice(0, 40);
  let windowStart = Date.now();
  let windowLines = 0;
  let totalLines = 0;
  let totalChars = 0;
  function emit(level, args) {
    const now = Date.now();
    if (now - windowStart >= WINDOW_MS) {
      windowStart = now;
      windowLines = 0;
    }
    if (windowLines >= MAX_PER_WINDOW || totalLines >= MAX_TOTAL_LINES || totalChars >= MAX_TOTAL_CHARS) return;
    let text = '';
    for (let i = 0; i < args.length; i++) {
      if (i) text += ' ';
      text += safeConsoleArg(args[i]);
      if (text.length > MAX_LINE_CHARS) break;
    }
    if (text.length > MAX_LINE_CHARS) {
      text = text.slice(0, MAX_LINE_CHARS - 12) + '…[truncated]';
    }
    windowLines++;
    totalLines++;
    totalChars += text.length;
    try { console.log('[src:' + safeId + '][' + level + '] ' + text); } catch (_) {}
  }
  const log = (...args) => emit('log', args);
  return Object.freeze({
    log,
    info: log,
    warn: log,
    error: log,
    debug: log,
    dir: log,
    trace: log,
    table: log,
    assert: (condition, ...args) => { if (!condition) log(...args); },
    time: () => {},
    timeEnd: () => {},
    group: () => {},
    groupEnd: () => {},
    count: () => {}
  });
}

function loadSource(entry) {
  const file = entry.path;
  if (!file || !fs.existsSync(file)) throw new Error('source file missing: ' + file);
  const stat = fs.statSync(file);
  const key = entry.id + ':' + file;
  const cached = cache.get(key);
  if (cached && cached.mtime === stat.mtimeMs && cached.size === stat.size) return cached.loaded;

  const source = fs.readFileSync(file, 'utf8');
  const lx = createLx();
  const sandbox = {
    console: createSandboxConsole(entry.id),
    process: createSandboxProcess(),
    Buffer,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval,
    setImmediate,
    URL,
    URLSearchParams,
    TextEncoder,
    TextDecoder,
    AbortController,
    AbortSignal,
    fetch: sourceFetch,
    Headers,
    Request,
    Response,
    crypto: crypto.webcrypto,
    require: safeRequire,
    lx
  };
  sandbox.global = sandbox;
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  vm.runInContext(source, sandbox, { filename: file, timeout: 15000 });
  const loaded = {
    key,
    lx,
    sandbox,
    handler: lx.handler,
    simple: (typeof sandbox.sourceInfo === 'function' && typeof sandbox.resolve === 'function' && !lx.handler) ? sandbox.resolve : null,
    queue: Promise.resolve()
  };
  cache.set(key, { mtime: stat.mtimeMs, size: stat.size, loaded });
  log('loaded source', entry.id, entry.path, 'handler=' + !!loaded.handler, 'simple=' + !!loaded.simple);
  return loaded;
}

function musicInfo(song, quality) {
  const sid = String(song.sourceId || song.songmid || song.hash || song.id);
  return {
    // 平台内真实 ID：非网易云歌曲由 Kotlin 侧传 sourceId（QQ songmid / 酷狗 hash），
    // 网易云回退到数值 id。LX 协议用这些字段做检索键。
    songmid: sid,
    songId: sid,
    musicId: sid,
    rid: sid,
    id: song.id,
    name: song.name || '',
    singer: song.artist || '',
    albumName: song.album || '',
    albumId: '',
    interval: String(Math.floor((song.duration || 0) / 1000)),
    img: song.cover || '',
    hash: sid,
    copyrightId: '',
    source: song.source || 'wy',
    type: song.source || 'wy',
    types: [{ type: song.source || 'wy', quality: QUALITY[quality] || 'flac' }]
  };
}

async function resolveSourceLocal(entry, song, quality) {
  const started = Date.now();
  const deadline = started + RESOLVE_TIMEOUT_MS;
  let loaded = null;
  const withinBudget = (factory, message) =>
    runWithTimeout(factory, deadline - Date.now(), message);
  try {
    loaded = loadSource(entry);
    const lxQuality = QUALITY[quality] || 'flac';
    if (loaded.simple) {
      const result = await withinBudget(
        () => loaded.simple(JSON.stringify(song)),
        'simple resolve timeout'
      );
      const url = typeof result === 'string' ? result : (result && (result.url || result.musicUrl));
      if (url) return { id: entry.id, url, latencyMs: Date.now() - started };
      return { id: entry.id, error: 'simple resolve returned empty', latencyMs: Date.now() - started };
    }
    if (!loaded.handler) {
      return { id: entry.id, error: 'no request handler', latencyMs: Date.now() - started };
    }
    loaded.lx.reset();
    const info = musicInfo(song, quality);
    const wait = loaded.lx.nextSend();
    const requestInfo = {
      source: song.source || 'wy',
      action: 'musicUrl',
      info: {
        // LX protocol: info.type is the requested quality (128k/320k/flac...).
        type: lxQuality,
        quality: lxQuality,
        musicInfo: info
      }
    };
    const direct = await withinBudget(() => loaded.handler(requestInfo), 'handler timeout');
    const directUrl = typeof direct === 'string' ? direct : (direct && (direct.url || direct.musicUrl));
    if (directUrl) return { id: entry.id, url: directUrl, latencyMs: Date.now() - started };
    const sent = await withinBudget(() => wait, 'timeout waiting for lx.send');
    if (sent) return { id: entry.id, url: sent, latencyMs: Date.now() - started };
    return { id: entry.id, error: 'timeout waiting for lx.send', latencyMs: Date.now() - started };
  } catch (err) {
    if (err && err.code === 'SCRIPT_TIMEOUT' && loaded && loaded.key) {
      // Drop the timed-out sandbox so late async callbacks cannot affect the next request.
      cache.delete(loaded.key);
    }
    return { id: entry.id, error: String(err && err.message ? err.message : err), latencyMs: Date.now() - started };
  }
}

function normalizeWorkerResult(entry, result, started) {
  const r = result && typeof result === 'object' ? result : {};
  const url = typeof r.url === 'string' && r.url ? r.url : undefined;
  const error = typeof r.error === 'string' && r.error
    ? r.error
    : (url ? undefined : 'empty resolve result');
  const latencyMs = Number.isFinite(r.latencyMs) ? r.latencyMs : Date.now() - started;
  return { id: entry.id, url, error, latencyMs };
}

function resolveInWorker(entry, song, quality, signal) {
  const started = Date.now();
  const timeoutMs = RESOLVE_TIMEOUT_MS;
  return new Promise((resolve) => {
    let settled = false;
    let worker = null;
    let timer = null;
    const onAbort = () => {
      finish({ id: entry.id, error: 'cancelled', latencyMs: Date.now() - started });
    };
    const finish = (result) => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onAbort);
      if (worker) {
        worker.removeAllListeners();
        runCatchingTerminate(worker);
      }
      const normalized = normalizeWorkerResult(entry, result, started);
      resolve({ id: normalized.id, url: normalized.url, error: normalized.error, latencyMs: normalized.latencyMs });
    };
    if (signal) {
      if (signal.aborted) {
        finish({ id: entry.id, error: 'cancelled', latencyMs: 0 });
        return;
      }
      signal.addEventListener('abort', onAbort, { once: true });
    }
    timer = setTimeout(() => {
      finish({ id: entry.id, error: 'script timeout in worker', latencyMs: Date.now() - started });
    }, Math.max(1, timeoutMs + WORKER_TIMEOUT_GRACE_MS));
    try {
      worker = new Worker(__filename, {
        workerData: { mode: 'source-resolve', entry, song, quality },
        resourceLimits: WORKER_RESOURCE_LIMITS
      });
    } catch (err) {
      finish({
        id: entry.id,
        error: 'failed to start script worker: ' + String(err && err.message ? err.message : err),
        latencyMs: Date.now() - started
      });
      return;
    }
    worker.on('message', (msg) => {
      if (!msg || msg.__sourceWorker !== true) return;
      finish(msg.result);
    });
    worker.on('error', (err) => {
      finish({
        id: entry.id,
        error: 'script worker error: ' + String(err && err.message ? err.message : err),
        latencyMs: Date.now() - started
      });
    });
    worker.on('exit', (code) => {
      if (settled) return;
      finish({
        id: entry.id,
        error: 'script worker exited without result: ' + code,
        latencyMs: Date.now() - started
      });
    });
  });
}

function runCatchingTerminate(worker) {
  try {
    const pending = worker.terminate();
    if (pending && typeof pending.catch === 'function') pending.catch(() => {});
  } catch (_) {}
}

function resolveOne(entry, song, quality, signal) {
  const run = () => {
    if (signal && signal.aborted) {
      return Promise.resolve({ id: entry.id, error: 'cancelled', latencyMs: 0 });
    }
    return resolveInWorker(entry, song, quality, signal);
  };
  const previous = queues.get(entry.id) || Promise.resolve();
  const current = previous.then(run, run);
  queues.set(entry.id, current.catch(() => {}));
  return current;
}

async function runScriptWorker() {
  const data = workerData || {};
  const entry = data.entry || {};
  try {
    const result = await resolveSourceLocal(entry, data.song || {}, data.quality || 'lossless');
    parentPort.postMessage({ __sourceWorker: true, result });
  } catch (err) {
    parentPort.postMessage({
      __sourceWorker: true,
      result: { id: entry.id, error: String(err && err.message ? err.message : err), latencyMs: 0 }
    });
  }
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    let done = false;
    const chunks = [];
    req.on('data', (chunk) => {
      if (done) return;
      const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
      size += buf.length;
      if (size > MAX_BODY_BYTES) {
        done = true;
        chunks.length = 0;
        const err = new Error('payload too large');
        err.code = 'PAYLOAD_TOO_LARGE';
        reject(err);
        return;
      }
      chunks.push(buf);
    });
    req.on('end', () => {
      if (done) return;
      done = true;
      resolve(Buffer.concat(chunks).toString('utf8'));
    });
    req.on('error', (err) => {
      if (done) return;
      done = true;
      reject(err);
    });
  });
}

function authenticatedProxy(listenPort, targetPort) {
  return new Promise((resolve, reject) => {
    const proxy = http.createServer((req, res) => {
      if (!requestAuthorized(req)) {
        sendUnauthorized(res);
        return;
      }
      const headers = Object.assign({}, req.headers);
      delete headers[TOKEN_HEADER];
      const upstreamReq = http.request({
        hostname: '127.0.0.1',
        port: targetPort,
        path: req.url,
        method: req.method,
        headers: headers
      }, (upstreamRes) => {
        res.writeHead(upstreamRes.statusCode || 502, upstreamRes.headers);
        upstreamRes.pipe(res);
      });
      upstreamReq.on('error', () => {
        if (!res.headersSent) {
          res.statusCode = 502;
          res.setHeader('Content-Type', 'application/json; charset=utf-8');
          res.end(JSON.stringify({ ok: false, error: 'upstream unavailable' }));
        } else {
          res.destroy();
        }
      });
      req.on('aborted', () => upstreamReq.destroy());
      req.pipe(upstreamReq);
    });
    proxy.on('error', reject);
    proxy.listen(listenPort, '127.0.0.1', () => resolve(proxy));
  });
}

if (isMainThread) {
process.on('uncaughtException', (err) => {
  log('uncaughtException: ' + String(err && err.stack ? err.stack : err));
});
process.on('unhandledRejection', (err) => {
  log('unhandledRejection: ' + String(err && err.stack ? err.stack : err));
});

// ---------------------------------------------------------------------------
// 内置多平台服务（D1=B）：QQ 音乐 / 酷狗音乐
// ---------------------------------------------------------------------------
// 上游实现由 Kotlin 侧从 assets 解压到 filesDir/music-api/<ver>/，这里只负责启动与
// 健康状态汇总。全程 127.0.0.1，不对外监听；任何失败只影响对应平台。
const upstream = { tx: 'off', kg: 'off' };

function startUpstream() {
  const root = process.argv[4];
  if (!root) {
    log('music-api root not provided, upstream disabled');
    return;
  }
  const txHost = path.join(root, 'qq', 'asmusic-host.js');
  const kgServer = path.join(root, 'kg', 'server.js');

  if (fs.existsSync(txHost)) {
    Promise.resolve()
      .then(() => require(txHost).start(32124, '127.0.0.1'))
      .then(() => { upstream.tx = 'ready'; log('tx ready on 32124'); })
      .catch((err) => { upstream.tx = 'down'; log('tx start failed: ' + String(err && err.message ? err.message : err)); });
  } else {
    upstream.tx = 'missing';
    log('tx bundle missing: ' + txHost);
  }

  if (fs.existsSync(kgServer)) {
    const prevPort = process.env.PORT;
    const prevHost = process.env.HOST;
    process.env.PORT = String(KG_INTERNAL_PORT);
    process.env.HOST = '127.0.0.1';
    Promise.resolve()
      .then(() => require(kgServer).startService())
      .then(() => authenticatedProxy(KG_PUBLIC_PORT, KG_INTERNAL_PORT))
      .then(() => { upstream.kg = 'ready'; log('kg ready on ' + KG_PUBLIC_PORT + ' (internal ' + KG_INTERNAL_PORT + ')'); })
      .catch((err) => { upstream.kg = 'down'; log('kg start failed: ' + String(err && err.message ? err.message : err)); })
      .finally(() => {
        if (prevPort === undefined) delete process.env.PORT; else process.env.PORT = prevPort;
        if (prevHost === undefined) delete process.env.HOST; else process.env.HOST = prevHost;
      });
  } else {
    upstream.kg = 'missing';
    log('kg bundle missing: ' + kgServer);
  }
}

const server = http.createServer(async (req, res) => {
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  if (!requestAuthorized(req)) {
    sendUnauthorized(res);
    return;
  }
  if (req.method === 'GET' && req.url === '/health') {
    res.end(JSON.stringify({ ok: true, tx: upstream.tx, kg: upstream.kg }));
    return;
  }
  if (req.method !== 'POST' || req.url !== '/resolve') {
    res.statusCode = 404;
    res.end(JSON.stringify({ error: 'not found' }));
    return;
  }
  const controller = new AbortController();
  const abortOnDisconnect = () => {
    if (!res.writableEnded) controller.abort();
  };
  req.on('aborted', abortOnDisconnect);
  res.on('close', abortOnDisconnect);
  try {
    const body = JSON.parse(await readBody(req));
    const song = body.song || {};
    const quality = body.quality || 'lossless';
    const entries = Array.isArray(body.sources) ? body.sources : [];
    const started = Date.now();
    const results = await Promise.all(entries.map((entry) => resolveOne(entry, song, quality, controller.signal)));
    log('resolve', song.id, quality, 'sources=' + entries.length, 'cancelled=' + controller.signal.aborted, 'ms=' + (Date.now() - started));
    if (!res.destroyed && !res.writableEnded) {
      res.end(JSON.stringify({ results }));
    }
  } catch (err) {
    if (res.destroyed || res.writableEnded) return;
    if (err && err.code === 'PAYLOAD_TOO_LARGE') {
      res.statusCode = 413;
      res.setHeader('Connection', 'close');
      res.end(JSON.stringify({ error: 'payload too large' }));
      req.resume();
      return;
    }
    res.statusCode = 500;
    res.end(JSON.stringify({ error: String(err && err.message ? err.message : err) }));
  }
});

server.on('error', (err) => {
  log('server error: ' + String(err && err.stack ? err.stack : err));
});
server.listen(port, '127.0.0.1', () => {
  log('node-source-server ready on ' + port + ' dir=' + sourcesDir);
  startUpstream();
});
} else {
  runScriptWorker();
}
