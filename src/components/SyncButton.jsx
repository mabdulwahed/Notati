import Icon from './Icon.jsx'

export function lastSyncText(iso, t, lang) {
  if (!iso) return t.sync.never
  const mins = Math.round((Date.now() - Date.parse(iso)) / 60000)
  if (mins < 1) return t.sync.justNow
  return new Date(iso).toLocaleString(lang, { hour: 'numeric', minute: '2-digit', day: 'numeric', month: 'short' })
}

// Cloud status in the top bar. Signed out: opens settings to sign in. Signed in: syncs now.
export default function SyncButton({ sync, t, lang, onOpenSettings }) {
  if (sync.status === 'loading') return null
  const icon = { off: 'cloudOff', offline: 'cloudOff', error: 'cloudAlert', syncing: 'refresh', idle: 'cloudCheck' }[sync.status]
  const base = sync.status === 'off' ? t.sync.signInHint
    : sync.status === 'idle' ? `${t.sync.synced} · ${lastSyncText(sync.lastSync, t, lang)}`
    : sync.upload ? `${t.sync.uploading} ${sync.upload.name} · ${sync.upload.pct}%`
    : [t.sync.states[sync.status], sync.status === 'error' && sync.error].filter(Boolean).join(' · ')
  const label = sync.waiting && sync.status === 'idle' ? `${base} · ${t.sync.waiting(sync.waiting)}` : base
  return (
    <button className={`icon-btn sync-btn ${sync.status}`} title={label} aria-label={label}
      onClick={sync.account ? sync.syncNow : onOpenSettings} disabled={sync.status === 'syncing'}>
      <Icon name={icon} />
    </button>
  )
}
