// Minimal Microsoft Graph client for the app folder (Apps/Notati in the user's OneDrive).
const GRAPH = 'https://graph.microsoft.com/v1.0'

class GraphError extends Error {
  constructor(status, body) {
    super(`Graph ${status}: ${body?.error?.message || ''}`)
    this.status = status
    this.code = body?.error?.code
  }
}

export function createGraph(getToken, fetchImpl = (...a) => fetch(...a)) {
  async function call(method, url, { body, headers = {}, raw, blob, noAuth } = {}) {
    for (let attempt = 0; ; attempt++) {
      // Upload-session URLs are pre-authenticated and reject an Authorization header.
      const auth = noAuth ? {} : { Authorization: `Bearer ${await getToken()}` }
      const res = await fetchImpl(url.startsWith('http') ? url : GRAPH + url, {
        method,
        headers: { ...auth, ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...headers },
        body: blob ?? (body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body)),
      })
      // Throttled or busy: wait as asked, then retry a few times.
      if ((res.status === 429 || res.status === 503) && attempt < 3) {
        const wait = Number(res.headers.get('Retry-After')) || 2 ** attempt
        await new Promise((r) => setTimeout(r, wait * 1000))
        continue
      }
      if (!res.ok) throw new GraphError(res.status, await res.json().catch(() => null))
      if (raw) return res
      return res.status === 204 ? null : res.json()
    }
  }

  const path = (p) => `/me/drive/special/approot:/${p.split('/').map(encodeURIComponent).join('/')}`

  return {
    // Changes in the app folder since the last sync. Returns { items, deltaLink }.
    async delta(deltaLink) {
      let url = deltaLink || '/me/drive/special/approot/delta'
      const items = []
      for (;;) {
        const page = await call('GET', url)
        items.push(...page.value)
        if (page['@odata.nextLink']) url = page['@odata.nextLink']
        else return { items, deltaLink: page['@odata.deltaLink'] }
      }
    },

    // JSON content of a file item (delta items usually carry a pre-authenticated download URL).
    async readJson(item) {
      let url = item['@microsoft.graph.downloadUrl']
      if (!url) url = (await call('GET', `/me/drive/items/${item.id}`))['@microsoft.graph.downloadUrl']
      const res = await fetchImpl(url)
      if (!res.ok) throw new GraphError(res.status)
      return res.json()
    },

    async readJsonAt(p) {
      try {
        const item = await call('GET', path(p))
        return { item, data: await this.readJson(item) }
      } catch (e) {
        if (e.status === 404) return null
        throw e
      }
    },

    // Create or replace a JSON file. With eTag, fails with 412 if someone else changed it first.
    writeJson: (p, data, eTag) =>
      call('PUT', `${path(p)}:/content`, { body: JSON.stringify(data), headers: eTag ? { 'If-Match': eTag } : {} }),

    // ---- Attachments ----

    // Files up to 4 MB go in one request. Uploading to the same path again replaces the file (no copies).
    uploadSmall: (p, blob) =>
      call('PUT', `${path(p)}:/content?@microsoft.graph.conflictBehavior=replace`, { blob, headers: { 'Content-Type': blob.type || 'application/octet-stream' } }),

    createUploadSession: (p) =>
      call('POST', `${path(p)}:/createUploadSession`, { body: { item: { '@microsoft.graph.conflictBehavior': 'replace' } } }),

    // Where an interrupted upload should continue, or null if the session has expired.
    async uploadSessionOffset(uploadUrl) {
      try {
        const s = await call('GET', uploadUrl, { noAuth: true })
        return Number(String(s.nextExpectedRanges?.[0] || '0').split('-')[0])
      } catch (e) {
        if (e.status === 404 || e.status === 410) return null
        throw e
      }
    },

    // One piece of a large upload. Returns the finished item after the last piece, otherwise null.
    async uploadChunk(uploadUrl, blob, start, end) {
      const res = await call('PUT', uploadUrl, {
        noAuth: true, raw: true, blob: blob.slice(start, end),
        headers: { 'Content-Range': `bytes ${start}-${end - 1}/${blob.size}` },
      })
      return res.status === 202 ? null : res.json()
    },

    // OneDrive makes thumbnails for photos and videos; other files have none (null).
    // `sharp` asks for one that fills a phone's screen, and takes the standard large one where there is no such size.
    async thumbnail(itemId, sharp = false) {
      const sizes = sharp ? ['c1600x1600', 'large'] : ['medium']
      const r = await call('GET', `/me/drive/items/${itemId}/thumbnails?select=${sizes}`)
      const url = sizes.map((size) => r.value?.[0]?.[size]?.url).find(Boolean)
      if (!url) return null
      const res = await fetchImpl(url)
      return res.ok ? res.blob() : null
    },

    // { size, '@microsoft.graph.downloadUrl' }: the address works for about an hour, without signing in.
    item: (itemId) => call('GET', `/me/drive/items/${itemId}`),

    async download(itemId) {
      const item = await this.item(itemId)
      const res = await fetchImpl(item['@microsoft.graph.downloadUrl'])
      if (!res.ok) throw new GraphError(res.status)
      return res.blob()
    },

    async remove(itemId) {
      try { await call('DELETE', `/me/drive/items/${itemId}`) } catch (e) { if (e.status !== 404) throw e }
    },
  }
}
