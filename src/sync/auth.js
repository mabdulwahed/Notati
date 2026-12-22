import { PublicClientApplication, InteractionRequiredAuthError } from '@azure/msal-browser'

// Entra app "Notati" (Default Directory). The client ID is public by design.
export const CLIENT_ID = '21cf10f9-cacd-4c41-aad1-da6b54245403'
export const SCOPES = ['Files.ReadWrite.AppFolder', 'User.Read', 'offline_access']

let msalPromise

function redirectUri() {
  // Same page the app is served from: https://mabdulwahed.github.io/Notati/ or http://localhost:5173/
  return location.origin + location.pathname
}

export function getMsal() {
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
