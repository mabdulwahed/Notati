import FolderPicker from './FolderPicker.jsx'
import { useBack } from '../back.js'

// Asks where to keep something shared from another app. Leaving the list keeps it in the inbox.
export default function ShareFolderDialog({ folders, t, onChoose }) {
  const keep = () => onChoose(null)
  useBack(true, keep)
  return (
    <div className="modal-backdrop sheet" onClick={(e) => e.target === e.currentTarget && keep()}>
      <div className="dialog" role="dialog" aria-modal="true" aria-label={t.saveTo}>
        <FolderPicker folders={folders} value={null} t={t} title={t.saveTo} onChange={onChoose} />
      </div>
    </div>
  )
}
