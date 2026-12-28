// Pages static assets can answer a byte-range request with the entire MP4.
// Stream only the requested bytes of the film without
// keeping a copy of the whole film in the worker's memory.
export default {
  async fetch(request, env) {
    const pathname = new URL(request.url).pathname
    // Web player & media relay routes are disabled on the public download site.
    if (pathname === '/play' || pathname.startsWith('/play/')) {
      if (pathname.startsWith('/play/api/')) {
        return Response.json({ error: 'Not Found' }, { status: 404, headers: { 'Cache-Control': 'no-store' } })
      }
      return Response.redirect(new URL('/', request.url), 302)
    }
    const url = new URL('/assets/mov-overview.mp4', request.url)
    const asset = await env.ASSETS.fetch(url, { method: request.method })
    const range = request.headers.get('Range')?.match(/^bytes=(\d*)-(\d*)$/i)
    // Pages may omit Content-Length inside the asset binding.
    const size = Number(asset.headers.get('Content-Length')) || 26163076
    if (request.method !== 'GET' || asset.status !== 200 || !asset.body ||
        !size || !range || (!range[1] && !range[2])) {
      const result = new Response(asset.body, asset)
      result.headers.set('Accept-Ranges', 'bytes')
      return result
    }
    const validator = request.headers.get('If-Range')
    if (validator && validator !== asset.headers.get('ETag')) return asset
    const start = range[1] ? Number(range[1]) : Math.max(0, size - Number(range[2]))
    const end = range[1] && range[2] ? Math.min(size - 1, Number(range[2])) : size - 1
    if (start > end) {
      await asset.body.cancel()
      return new Response(null, { status: 416, headers: { 'Content-Range': 'bytes */' + size } })
    }
    const headers = new Headers(asset.headers)
    headers.set('Content-Range', `bytes ${start}-${end}/${size}`)
    headers.set('Accept-Ranges', 'bytes')
    headers.delete('Content-Length')
    const { readable, writable } = new FixedLengthStream(end - start + 1)
    copyRange(asset.body, writable, start, end + 1)
    return new Response(readable, { status: 206, headers })
  }
}

async function copyRange(body, writable, start, stop) {
  const reader = body.getReader()
  const writer = writable.getWriter()
  let offset = 0
  try {
    while (offset < stop) {
      const { value, done } = await reader.read()
      if (done) break
      if (offset + value.length > start) {
        await writer.write(value.subarray(Math.max(start - offset, 0), stop - offset))
      }
      offset += value.length
    }
    await writer.close()
  } catch (error) {
    await writer.abort(error).catch(() => {})
  } finally {
    await reader.cancel().catch(() => {})
  }
}
