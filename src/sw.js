// Lets the website open without a connection. The build fills in VERSION and FILES (vite.config.js).
/* global VERSION, FILES */
const CACHE = `notati-${VERSION}`
const FONTS = 'notati-fonts'
const FONT_HOSTS = ['fonts.googleapis.com', 'fonts.gstatic.com']

addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(FILES.map((f) => new Request(f, { cache: 'reload' })))))
})

addEventListener('activate', (e) => {
  e.waitUntil((async () => {
    for (const key of await caches.keys()) if (key.startsWith('notati-') && key !== CACHE && key !== FONTS) await caches.delete(key)
    await clients.claim()
  })())
})

// The page itself comes from the network when there is one, so a new version shows at once.
async function page(request) {
  const cache = await caches.open(CACHE)
  try {
    const res = await fetch(request, { signal: AbortSignal.timeout(5000) })
    if (res.ok && !res.redirected) await cache.put('./', res.clone())
    return res
  } catch (e) {
    const saved = await cache.match('./')
    if (saved) return saved
    throw e
  }
}

// Built files have their content in their name, so a saved one is always right.
async function file(request) {
  const cache = await caches.open(CACHE)
  const saved = await cache.match(request, { ignoreSearch: true })
  if (saved) return saved
  const res = await fetch(request)
  if (res.ok) await cache.put(request, res.clone())
  return res
}

// The style sheet lists which font files to use and can change: use the saved one now and refresh it for next time.
async function font(request, event) {
  const cache = await caches.open(FONTS)
  const saved = await cache.match(request)
  if (saved && new URL(request.url).hostname === 'fonts.gstatic.com') return saved
  const fresh = fetch(request).then(async (res) => { if (res.ok || res.type === 'opaque') await cache.put(request, res.clone()); return res })
  if (!saved) return fresh
  event.waitUntil(fresh.catch(() => {}))
  return saved
}

addEventListener('fetch', (e) => {
  const { request } = e
  if (request.method !== 'GET') return
  const url = new URL(request.url)
  if (FONT_HOSTS.includes(url.hostname)) return e.respondWith(font(request, e))
  if (!url.href.startsWith(registration.scope)) return // Microsoft sign-in and OneDrive go straight to the network
  if (request.mode !== 'navigate') return e.respondWith(file(request))
  if (url.pathname === new URL(registration.scope).pathname) e.respondWith(page(request)) // another page here must not be saved as the app
})
