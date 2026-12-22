// Connects the OAuth client to Android: Chrome opens the sign-in page, and the redirect comes back as a deep link.
import { CapacitorHttp } from '@capacitor/core'
import { App } from '@capacitor/app'
import { Browser } from '@capacitor/browser'
import { createOAuth } from './oauth.js'
import { CLIENT_ID, SCOPES } from './config.js'

const listeners = new Set()
const notify = (error) => listeners.forEach((fn) => fn(error))

const oauth = createOAuth({
  clientId: CLIENT_ID,
  scopes: SCOPES,
  // Must match the redirect URI in Entra ("Mobile and desktop applications") and the scheme in AndroidManifest.xml.
  redirectUri: `msal${CLIENT_ID}://auth`,
  storage: localStorage,
  openUrl: (url) => Browser.open({ url }),
  // Sent natively: Microsoft refuses to redeem a mobile app's code in a request that carries a web page's Origin header.
  post: async (url, form) => {
    const res = await CapacitorHttp.post({
      url,
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      data: form,
    })
    return { status: res.status, data: typeof res.data === 'string' ? JSON.parse(res.data) : res.data }
  },
})

// Capacitor keeps the link until this listener exists, so a sign-in also completes if Android restarted the app meanwhile.
App.addListener('appUrlOpen', async ({ url }) => {
  try {
    if (await oauth.handleRedirect(url)) notify()
  } catch (e) {
    console.error('sign-in failed', e)
    notify(e)
  }
})

export const { getAccount, signIn, signOut, getToken } = oauth

export function onAuthChange(fn) {
  listeners.add(fn)
  return () => listeners.delete(fn)
}
