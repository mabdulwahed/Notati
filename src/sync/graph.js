// Minimal Microsoft Graph client for the app folder (Apps/Notati in the user's OneDrive).
const GRAPH = 'https://graph.microsoft.com/v1.0'

export class GraphError extends Error {
  constructor(status, body) {
    super(`Graph ${status}: ${body?.error?.message || ''}`)
    this.status = status
    this.code = body?.error?.code
  }
}

export function createGraph(getToken, fetchImpl = (...a) => fetch(...a)) {
  async function call(method, url, { body, headers = {}, raw } = {}) {
    for (let attempt = 0; ; attempt++) {
      const token = await getToken()
      const res = await fetchImpl(url.startsWith('http') ? url : GRAPH + url, {
        method,
        headers: { Authorization: `Bearer ${token}`, ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...headers },
        body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body),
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
    me: () => call('GET', '/me?$select=displayName,userPrincipalName,mail'),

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

    async remove(itemId) {
      try { await call('DELETE', `/me/drive/items/${itemId}`) } catch (e) { if (e.status !== 404) throw e }
    },
  }
}
