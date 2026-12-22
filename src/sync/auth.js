// Microsoft sign-in: MSAL in the browser, the system browser plus a deep link in the Android app.
import { Capacitor } from '@capacitor/core'
import * as web from './auth-web.js'
import * as android from './auth-android.js'

const impl = Capacitor.isNativePlatform() ? android : web

export const { getAccount, signIn, signOut, getToken } = impl

// Calls back when a sign-in finishes outside the page, with an error if it failed. Returns an unsubscribe function.
export const onAuthChange = impl.onAuthChange || (() => () => {})
