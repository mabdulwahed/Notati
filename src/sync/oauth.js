// OAuth 2.0 authorization code flow with PKCE for personal Microsoft accounts, without a browser-page dependency.
const AUTHORITY = 'https://login.microsoftonline.com/consumers/oauth2/v2.0'
const SESSION = 'notati.auth'
const PENDING = 'notati.authPending'
const EXPIRY_MARGIN = 5 * 60_000

const base64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
const random = () => base64url(crypto.getRandomValues(new Uint8Array(32)))
const sha256 = async (text) => new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)))

function readIdToken(token) {
  const bytes = Uint8Array.from(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0))
  const claims = JSON.parse(new TextDecoder().decode(bytes))
  return { name: claims.name || claims.preferred_username || '', username: claims.preferred_username || claims.email || '' }
}

export function createOAuth({ clientId, scopes, redirectUri, storage, openUrl, post, now = Date.now }) {
  const scope = [...new Set(['openid', 'profile', ...scopes])].join(' ')
  const load = (key) => JSON.parse(storage.getItem(key) || 'null')
  const save = (key, value) => storage.setItem(key, JSON.stringify(value))
  let refreshing = null

  async function requestToken(params) {
    const { status, data } = await post(`${AUTHORITY}/token`, { client_id: clientId, scope, ...params })
    if (status >= 200 && status < 300) return data
    throw Object.assign(new Error(data?.error_description?.split(/\r?\n/)[0] || `Token request failed (${status})`), { code: data?.error })
  }

  const store = (data, previous) => {
    const session = {
      account: data.id_token ? readIdToken(data.id_token) : previous.account,
      accessToken: data.access_token,
      expiresAt: now() + data.expires_in * 1000,
      refreshToken: data.refresh_token || previous.refreshToken,
    }
    save(SESSION, session)
    return session
  }

  async function refresh(session) {
    try {
      const data = await requestToken({ grant_type: 'refresh_token', refresh_token: session.refreshToken })
      if (load(SESSION)?.refreshToken !== session.refreshToken) throw new Error('signed-out') // signed out meanwhile
      return store(data, session).accessToken
    } catch (e) {
      if (e.code !== 'invalid_grant' && e.code !== 'interaction_required') throw e // offline or busy: keep the session
      storage.removeItem(SESSION)
      throw new Error('signed-out')
    }
  }

  return {
    async getAccount() { return load(SESSION)?.account ?? null },

    async signIn() {
      const state = random()
      const verifier = random()
      save(PENDING, { state, verifier })
      await openUrl(`${AUTHORITY}/authorize?` + new URLSearchParams({
        client_id: clientId, response_type: 'code', response_mode: 'query', redirect_uri: redirectUri, scope, state,
        code_challenge: base64url(await sha256(verifier)), code_challenge_method: 'S256', prompt: 'select_account',
      }))
    },

    // Finish a sign-in from the redirect link. Returns true if it signed someone in, false if the link isn't ours to handle.
    async handleRedirect(url) {
      if (!url.startsWith(redirectUri)) return false
      const params = new URLSearchParams(url.split('#')[0].split('?')[1] || '')
      const pending = load(PENDING)
      if (!pending || params.get('state') !== pending.state) return false // old link, or not started here
      storage.removeItem(PENDING)
      if (params.get('error') === 'access_denied') return false // cancelled by the user
      if (!params.get('code')) throw new Error(params.get('error_description') || params.get('error') || 'No code returned')
      store(await requestToken({
        grant_type: 'authorization_code', code: params.get('code'), redirect_uri: redirectUri, code_verifier: pending.verifier,
      }), {})
      return true
    },

    async getToken() {
      const session = load(SESSION)
      if (!session) throw new Error('signed-out')
      if (session.expiresAt - EXPIRY_MARGIN > now()) return session.accessToken
      refreshing ||= refresh(session).finally(() => { refreshing = null })
      return refreshing
    },

    async signOut() {
      storage.removeItem(SESSION)
    },
  }
}
