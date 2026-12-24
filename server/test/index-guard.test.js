'use strict'

const test = require('node:test')
const assert = require('node:assert/strict')
const { spawnSync } = require('node:child_process')
const path = require('node:path')

const ENTRY = path.join(__dirname, '..', 'index.js')

function runWithEnv(env) {
  return spawnSync(process.execPath, [ENTRY], {
    env: { ...process.env, ...env },
    encoding: 'utf8',
    timeout: 5000
  })
}

test('server/index.js refuses non-loopback bind without a token', () => {
  const result = runWithEnv({ HOST: '0.0.0.0', PORT: '39123', ASMUSIC_TOKEN: '' })
  assert.equal(result.status, 1)
  assert.match(result.stderr, /Refusing to listen on non-loopback HOST without ASMUSIC_TOKEN/)
})

test('server/index.js rejects an invalid PORT before starting upstream', () => {
  const result = runWithEnv({ PORT: 'not-a-port' })
  assert.equal(result.status, 1)
  assert.match(result.stderr, /Invalid PORT/)
})