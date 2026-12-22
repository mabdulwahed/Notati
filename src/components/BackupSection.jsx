import { useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { createBackup, restoreBackup, NotABackup } from '../backup.js'
import { ZipTooLarge } from '../zip.js'
import { saveFile } from '../native.js'
import { graph } from '../sync/remote.js'

const LAST = 'notati.lastBackup'

export default function BackupSection({ t, lang, onRestored }) {
  const [state, setState] = useState(null) // { busy, text }
  const [last, setLast] = useState(() => localStorage.getItem(LAST))
  const input = useRef()
  const busy = !!state?.busy
  const progress = (text) => (done, total) => setState({ busy: true, text: `${text} ${done}/${total}` })
  const failed = (e) => {
    console.error('backup failed', e)
    setState({ error: true, text: e instanceof NotABackup ? t.backup.notABackup : e instanceof ZipTooLarge ? t.backup.tooLarge : t.backup.failed })
  }

  const save = async () => {
    setState({ busy: true, text: t.backup.saving })
    try {
      const made = await createBackup({ download: (a) => (a.uploaded && a.driveItemId ? graph.download(a.driveItemId) : null), onProgress: progress(t.backup.saving) })
      const now = new Date()
      const day = [now.getFullYear(), now.getMonth() + 1, now.getDate()].map((n) => String(n).padStart(2, '0')).join('-')
      if (!await saveFile(made.blob, `notati-${day}.zip`)) return setState(null) // cancelled
      localStorage.setItem(LAST, now.toISOString())
      setLast(now.toISOString())
      setState({ text: [t.backup.saved(made.notes, made.files), made.missing > 0 && t.backup.missing(made.missing)].filter(Boolean).join(' ') })
    } catch (e) { failed(e) }
  }

  const restore = async (file) => {
    if (!file) return
    setState({ busy: true, text: t.backup.restoring })
    try {
      const r = await restoreBackup(file, { onProgress: progress(t.backup.restoring) })
      await onRestored()
      setState({ text: [t.backup.restored(r.added), r.inHistory > 0 && t.backup.inHistory(r.inHistory), r.missing > 0 && t.backup.missing(r.missing)].filter(Boolean).join(' ') })
    } catch (e) { failed(e) }
  }

  return (
    <>
      <h3>{t.backup.title}</h3>
      <div className="account-box">
        <p className="account-note">{t.backup.intro}</p>
        <div className="option-row">
          <button className="option" onClick={save} disabled={busy}><Icon name="download" size={18} /> {t.backup.save}</button>
          <button className="option" onClick={() => input.current.click()} disabled={busy}><Icon name="restore" size={18} /> {t.backup.restore}</button>
        </div>
        <p className={`account-note ${state?.error ? 'error' : ''}`} role="status">
          {state?.text || `${t.backup.last}: ${last ? new Date(last).toLocaleDateString(lang, { dateStyle: 'medium' }) : t.backup.never}`}
        </p>
        <input ref={input} type="file" accept=".zip,application/zip,application/x-zip-compressed,application/octet-stream" hidden
          onChange={(e) => { const file = e.target.files[0]; e.target.value = ''; restore(file) }} />
      </div>
    </>
  )
}
