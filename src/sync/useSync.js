import { useCallback, useEffect, useRef, useState } from 'react'
import * as db from '../db.js'
import { getAccount, onAuthChange, signIn as authSignIn, signOut as authSignOut } from './auth.js'
import { graph } from './remote.js'
import { wifiOnly, onCellular } from './files.js'
import { syncOnce, resetSyncState, hasLocalChanges } from './engine.js'

// Each sync wakes the phone's radio, so they are kept few.
const INTERVAL = 5 * 60_000 // asking for news while the app is in view
const SOON = 2000 // after a finished change
export const TYPING = 15_000 // after the last change to a note that is still open

// Runs sync on open and on return to the app, every 5 minutes while in view, after local changes, and when the network returns.
// The status shows "syncing" only when the person asked for it or there is something to send.
export function useSync({ lang, onChanged }) {
  const [state, setState] = useState({ status: 'loading', account: null, lastSync: null, error: null, upload: null, waiting: 0, fresh: false }) // `fresh` once a sync has succeeded since the app started
  const account = useRef(null)
  const running = useRef(null) // a promise while a sync is under way
  const again = useRef(false)
  const debounce = useRef(null) // the timer of a sync that is due
  const changedRef = useRef(onChanged)
  changedRef.current = onChanged
  const langRef = useRef(lang)
  langRef.current = lang

  const run = useCallback(async ({ manual = false } = {}) => {
    clearTimeout(debounce.current)
    debounce.current = null
    if (!account.current) return
    if (running.current) {
      again.current = true
      if (manual) setState((s) => ({ ...s, status: 'syncing' }))
      return
    }
    if (!navigator.onLine) { setState((s) => ({ ...s, status: 'offline' })); return }
    let finished
    running.current = new Promise((resolve) => { finished = resolve })
    try {
      if (manual || await hasLocalChanges()) setState((s) => ({ ...s, status: 'syncing' }))
      const changed = await syncOnce(graph, {
        lang: langRef.current,
        allowLarge: !(wifiOnly() && onCellular()),
        onProgress: (upload) => setState((s) => ({ ...s, upload })),
        onPulled: (pulled) => changedRef.current(pulled),
      })
      const { waiting, ...rest } = changed
      setState((s) => ({ ...s, status: 'idle', error: null, upload: null, waiting, fresh: true, lastSync: new Date().toISOString() }))
      if (Object.values(rest).some(Boolean)) await changedRef.current(rest)
    } catch (e) {
      console.error('sync failed', e)
      if (e.message === 'signed-out') {
        // The saved sign-in is no longer valid: ask for a new one instead of failing on every sync.
        await resetSyncState()
        account.current = null
        setState({ status: 'off', account: null, lastSync: null, error: null })
      } else setState((s) => ({ ...s, status: 'error', upload: null, error: e.message }))
    } finally {
      running.current = null
      finished()
      if (again.current) { again.current = false; setTimeout(run, 300) }
    }
  }, [])

  // Sign-in state (also completes a sign-in redirect).
  useEffect(() => {
    const load = async () => {
      try {
        const acc = await getAccount()
        account.current = acc
        setState((s) => ({ ...s, account: acc, status: acc ? 'idle' : 'off', lastSync: null }))
        if (acc) {
          setState((s) => ({ ...s, lastSync: null }))
          db.getMeta('lastSync').then((t) => setState((s) => ({ ...s, lastSync: s.lastSync || t })))
          run()
        }
      } catch (e) {
        console.error('sign-in failed', e)
        setState((s) => ({ ...s, status: 'off', account: null, error: e.message }))
      }
    }
    load()
    // The Android app finishes signing in later, when the browser returns to it.
    return onAuthChange((error) => (error ? setState((s) => ({ ...s, error: error.message })) : load()))
  }, [run])

  useEffect(() => {
    const tick = setInterval(() => { if (document.visibilityState === 'visible') run() }, INTERVAL)
    // On leaving, a sync that is due does not wait for its timer. If the system stops it, the next opening sends the changes.
    const onVisible = () => { if (document.visibilityState === 'visible' || debounce.current) run() }
    const onOnline = () => run()
    addEventListener('online', onOnline)
    const onOffline = () => setState((s) => (s.account ? { ...s, status: 'offline' } : s))
    addEventListener('offline', onOffline)
    document.addEventListener('visibilitychange', onVisible)
    return () => { clearInterval(tick); removeEventListener('online', onOnline); removeEventListener('offline', onOffline); document.removeEventListener('visibilitychange', onVisible) }
  }, [run])

  // Called after every local save.
  const requestSync = useCallback((delay = SOON) => {
    clearTimeout(debounce.current)
    debounce.current = setTimeout(run, document.visibilityState === 'hidden' ? 0 : delay)
  }, [run])

  // The note was closed: send what was saved while typing without waiting longer.
  const flushSync = useCallback(() => { if (debounce.current) requestSync() }, [requestSync])
  const syncNow = useCallback(() => run({ manual: true }), [run])

  const signIn = useCallback(async () => {
    try { await authSignIn() } catch (e) { setState((s) => ({ ...s, error: e.message })) }
  }, [])
  const signOut = useCallback(async () => {
    account.current = null // no new sync starts
    await authSignOut()
    await running.current?.catch(() => {}) // one under way would write that account's markers again
    await resetSyncState()
    setState({ status: 'off', account: null, lastSync: null, error: null })
  }, [])

  return { ...state, syncNow, requestSync, flushSync, signIn, signOut }
}
