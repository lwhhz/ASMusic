/**
 * Local Netease Cloud Music API proxy.
 *
 * Default: listens on 127.0.0.1 only, intended for
 *   adb reverse tcp:3000 tcp:3000   -> http://127.0.0.1:3000
 *
 * LAN / remote use must be explicit:
 *   HOST=0.0.0.0 ASMUSIC_TOKEN=<long-random-token> npm start
 * and the Android app must send the same token in `X-ASMusic-Token`.
 * The proxy refuses to bind a non-loopback address without a token.
 *
 * Cookies are NOT stored here: the client sends its own `Cookie` header on
 * every request after QR login, and the proxy forwards it upstream.
 */
const http = require('http')
const net = require('net')

const requestedPort = Number(process.env.PORT || 3000)
const bindHost = (process.env.HOST || '127.0.0.1').trim()
const token = (process.env.ASMUSIC_TOKEN || '').trim()
const isLoopback = bindHost === '127.0.0.1' || bindHost === 'localhost' || bindHost === '::1'

if (!Number.isInteger(requestedPort) || requestedPort <= 0 || requestedPort > 65535) {
  console.error('[ncm] Invalid PORT:', process.env.PORT)
  process.exit(1)
}
if (!isLoopback && !token) {
  console.error('[ncm] Refusing to listen on non-loopback HOST without ASMUSIC_TOKEN.')
  process.exit(1)
}

const ncm = require('NeteaseCloudMusicApi')

function freeLoopbackPort() {
  return new Promise((resolve, reject) => {
    const probe = net.createServer()
    probe.on('error', reject)
    probe.listen(0, '127.0.0.1', () => {
      const port = probe.address().port
      probe.close(() => resolve(port))
    })
  })
}

function jsonResponse(res, status, body) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' })
  res.end(JSON.stringify(body))
}

async function main() {
  if (typeof ncm.serveNcmApi !== 'function') {
    if (!isLoopback) {
      console.error('[ncm] This NeteaseCloudMusicApi build cannot add token auth; refusing non-loopback bind.')
      process.exit(1)
    }
    process.env.HOST = '127.0.0.1'
    process.env.PORT = String(requestedPort)
    require('NeteaseCloudMusicApi/app.js')
    console.log(`[ncm] API proxy listening on http://127.0.0.1:${requestedPort}`)
    return
  }

  // Upstream NeteaseCloudMusicApi always binds loopback on a private ephemeral port;
  // the public listener below is the only port exposed and enforces X-ASMusic-Token.
  const upstreamPort = await freeLoopbackPort()
  const upstreamApp = await ncm.serveNcmApi({ port: upstreamPort, host: '127.0.0.1' })

  const server = http.createServer((req, res) => {
    if ((token || !isLoopback) && req.headers['x-asmusic-token'] !== token) {
      jsonResponse(res, 401, { code: 401, msg: 'X-ASMusic-Token required' })
      return
    }
    const headers = { ...req.headers, host: `127.0.0.1:${upstreamPort}` }
    delete headers['x-asmusic-token']
    const upstreamReq = http.request(
      {
        hostname: '127.0.0.1',
        port: upstreamPort,
        method: req.method,
        path: req.url,
        headers
      },
      (upstreamRes) => {
        res.writeHead(upstreamRes.statusCode || 502, upstreamRes.headers)
        upstreamRes.pipe(res)
      }
    )
    upstreamReq.on('error', () => {
      if (!res.headersSent) jsonResponse(res, 502, { code: 502, msg: 'upstream unavailable' })
      else res.destroy()
    })
    req.pipe(upstreamReq)
  })

  server.on('error', (error) => {
    console.error('[ncm] listen failed:', error.message)
    process.exit(1)
  })
  server.listen(requestedPort, bindHost, () => {
    const auth = token ? 'token required' : 'loopback only'
    console.log(`[ncm] API proxy listening on http://${bindHost}:${requestedPort} (${auth})`)
  })

  const shutdown = () => {
    try { upstreamApp && upstreamApp.server && upstreamApp.server.close() } catch (_) {}
    server.close(() => process.exit(0))
    setTimeout(() => process.exit(0), 1500).unref()
  }
  process.on('SIGINT', shutdown)
  process.on('SIGTERM', shutdown)
}

main().catch((error) => {
  console.error('[ncm] failed to start:', error && error.message ? error.message : error)
  process.exit(1)
})