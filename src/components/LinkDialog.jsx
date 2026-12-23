import { useId, useState } from 'react'
import Sheet from './Sheet.jsx'

// In-app dialog for adding, editing, or removing a hyperlink in the rich text editor.
export default function LinkDialog({ initialUrl = '', t, onSave, onRemove, onClose }) {
  const [url, setUrl] = useState(initialUrl)
  const id = useId()
  const trimmed = url.trim()
  const submit = (e) => {
    e.preventDefault()
    if (!trimmed) onRemove()
    else onSave(trimmed)
    onClose()
  }
  return (
    <Sheet title={t.format.link} onClose={onClose}>
      <form className="create-form" onSubmit={submit}>
        <div className="name-field">
          <label htmlFor={id}>{t.format.linkLabel}</label>
          <input id={id} className="name-input" type="text" inputMode="url" dir="ltr" autoFocus autoComplete="off"
            value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://example.com" />
        </div>
        <div className="dialog-foot">
          {initialUrl && (
            <button type="button" className="text-btn danger" onClick={() => { onRemove(); onClose() }}>{t.remove}</button>
          )}
          <button type="button" className="text-btn" onClick={onClose}>{t.cancel}</button>
          <button type="submit" className="text-btn">{trimmed ? t.save : t.remove}</button>
        </div>
      </form>
    </Sheet>
  )
}
