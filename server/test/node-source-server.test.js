'use strict'

const test = require('node:test')
const assert = require('node:assert/strict')
const { spawn } = require('node:child_process')
const fs = require('node:fs')
const net = require('node:net')
const os = require('node:os')
const path = require('node:path')

const SERVER_SCRIPT = path.resolve(__dirname, '../../androidApp/src/main/assets/node_source_server.js')
const TOKEN = 'test-secret-token'

function freePort() {
  return new Promise((resolve, reject) => {
    const probe = net.createServer()
    probe.once('error', reject)
    probe.listen(0, '127.0.0.1', () => {
      const port = probe.address().port
      probe.close(() => resolve(port))
    })
  })
}

function requestJson(url, options = {}) {
  return fetch(url, options).then(async (res) => ({
    status: res.status,
    body: await res.json()
  }))
}

test('node source server: token auth, health, payload limit and resolve timeout', async (t) => {
  const port = await freePort()
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'asmusic-node-source-'))
  const okSource = path.join(tmpDir, 'ok.js')
  const slowSource = path.join(tmpDir, 'slow.js')
  fs.writeFileSync(
    okSource,
    'function sourceInfo(){ return { name: "ok" } }\n' +
      'function resolve(songJson){ var s = JSON.parse(songJson); return "https://example.test/" + s.id + ".mp3" }\n'
  )
  fs.writeFileSync(
    slowSource,
    'function sourceInfo(){ return { name: "slow" } }\n' +
      'function resolve(){ return new Promise(function () {}) }\n'
  )

  const child = spawn(process.execPath, [SERVER_SCRIPT, String(port), tmpDir], {
    env: {
      ...process.env,
      ASMUSIC_TOKEN: TOKEN,
      ASMUSIC_RESOLVE_TIMEOUT_MS: '300'
    },
    stdio: ['ignore', 'pipe', 'pipe']
  })
  t.after(() => {
    child.kill()
    fs.rmSync(tmpDir, { recursive: true, force: true })
  })

  const base = `http://127.0.0.1:${port}`
  const deadline = Date.now() + 8000
  for (;;) {
    const res = await requestJson(`${base}/health`, { headers: { 'X-ASMusic-Token': TOKEN } }).catch(() => null)
    if (res && res.status === 200) break
    if (Date.now() > deadline) assert.fail('node source server did not become ready')
    await new Promise((resolve) => setTimeout(resolve, 100))
  }

  await t.test('rejects missing token with 401', async () => {
    const res = await requestJson(`${base}/health`)
    assert.equal(res.status, 401)
    assert.deepEqual(res.body, { ok: false, error: 'unauthorized' })
  })

  await t.test('rejects wrong or differently sized token with 401', async () => {
    const wrong = await requestJson(`${base}/health`, { headers: { 'X-ASMusic-Token': 'wrong-token' } })
    const shorter = await requestJson(`${base}/health`, { headers: { 'X-ASMusic-Token': TOKEN.slice(0, 4) } })
    assert.equal(wrong.status, 401)
    assert.equal(shorter.status, 401)
  })

  await t.test('accepts matching token on /health', async () => {
    const res = await requestJson(`${base}/health`, { headers: { 'X-ASMusic-Token': TOKEN } })
    assert.equal(res.status, 200)
    assert.equal(res.body.ok, true)
  })

  await t.test('returns 404 for unknown route and 413 for oversized body', async () => {
    const notFound = await requestJson(`${base}/missing`, { headers: { 'X-ASMusic-Token': TOKEN } })
    assert.equal(notFound.status, 404)
    const oversized = await requestJson(`${base}/resolve`, {
      method: 'POST',
      headers: { 'X-ASMusic-Token': TOKEN, 'Content-Type': 'application/json' },
      body: 'x'.repeat(1024 * 1024 + 16)
    })
    assert.equal(oversized.status, 413)
    assert.deepEqual(oversized.body, { error: 'payload too large' })
  })

  await t.test('resolves a healthy source through the sandbox', async () => {
    const res = await requestJson(`${base}/resolve`, {
      method: 'POST',
      headers: { 'X-ASMusic-Token': TOKEN, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        song: { id: 42, name: 'Song', artist: 'Artist', duration: 180000 },
        quality: 'standard',
        sources: [{ id: 'ok', path: okSource }]
      })
    })
    assert.equal(res.status, 200)
    assert.equal(res.body.results.length, 1)
    assert.equal(res.body.results[0].id, 'ok')
    assert.equal(res.body.results[0].url, 'https://example.test/42.mp3')
    assert.equal(res.body.results[0].error, undefined)
  })

  await t.test('stops a hanging source within the resolve timeout budget', async () => {
    const started = Date.now()
    const res = await requestJson(`${base}/resolve`, {
      method: 'POST',
      headers: { 'X-ASMusic-Token': TOKEN, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        song: { id: 7, name: 'Slow', artist: 'Artist', duration: 180000 },
        quality: 'standard',
        sources: [{ id: 'slow', path: slowSource }]
      })
    })
    const elapsed = Date.now() - started
    assert.equal(res.status, 200)
    assert.equal(res.body.results.length, 1)
    assert.equal(res.body.results[0].id, 'slow')
    assert.match(res.body.results[0].error, /timeout/i)
    assert.ok(elapsed < 3000, `resolve took too long: ${elapsed}ms`)
  })
})