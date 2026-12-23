import { PublicClientApplication, InteractionRequiredAuthError } from '@azure/msal-browser'
import { CLIENT_ID, SCOPES } from './config.js'
import { UNDER_SITE, isUnderSite } from '../space.js'

let msalPromise

function redirectUri() {
  // Same page the app is served from: https://mabdulwahed.github.io/Notati/ or http://localhost:5173/
  // Under /notebooks/ it is the page above, which Entra knows. The sign-in library there comes back to the page that asked.
  const page = location.origin + location.pathname
  return isUnderSite ? page.slice(0, page.lastIndexOf(UNDER_SITE) + 1) : page
}

function getMsal() {
  if (!msalPromise) {
    const msal = new PublicClientApplication({
      auth: {
        clientId: CLIENT_ID,
        authority: 'https://login.microsoftonline.com/consumers', // personal Microsoft accounts
        redirectUri: redirectUri(),
        postLogoutRedirectUri: redirectUri(),
      },
      cache: { cacheLocation: 'localStorage' },
    })
    msalPromise = msal.initialize().then(async () => {
      const result = await msal.handleRedirectPromise()
      if (result?.account) msal.setActiveAccount(result.account)
      else if (!msal.getActiveAccount() && msal.getAllAccounts().length) msal.setActiveAccount(msal.getAllAccounts()[0])
      return msal
    })
    msalPromise.catch(() => { msalPromise = undefined }) // allow a retry after a failed start
  }
  return msalPromise
}

export async function getAccount() {
  const msal = await getMsal()
  return msal.getActiveAccount()
}

export async function signIn() {
  const msal = await getMsal()
  await msal.loginRedirect({ scopes: SCOPES, prompt: 'select_account' })
}

export async function signOut() {
  const msal = await getMsal()
  const account = msal.getActiveAccount()
  // Clear this device's tokens without signing the user out of Microsoft everywhere.
  await msal.clearCache({ account })
  msal.setActiveAccount(null)
}

export async function getToken() {
  const msal = await getMsal()
  const account = msal.getActiveAccount()
  if (!account) throw new Error('signed-out')
  try {
    const r = await msal.acquireTokenSilent({ scopes: SCOPES, account })
    return r.accessToken
  } catch (e) {
    if (e instanceof InteractionRequiredAuthError) {
      await msal.acquireTokenRedirect({ scopes: SCOPES, account })
    }
    throw e
  }
}
