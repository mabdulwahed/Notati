import { useRef } from 'react'
import FolderPicker from './FolderPicker.jsx'

// Asks where to keep something shared from another app. Leaving the list keeps it in the inbox.
export default function ShareFolderDialog({ folders, t, onChoose }) {
  const chosen = useRef(false)
  const choose = (id) => { if (!chosen.current) { chosen.current = true; onChoose(id) } }
  // The list closes itself just before it reports the choice.
  return <FolderPicker folders={folders} value={null} t={t} title={t.saveTo} onChange={choose} onClose={() => queueMicrotask(() => choose(null))} />
}
