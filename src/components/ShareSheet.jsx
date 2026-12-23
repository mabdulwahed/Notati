import { useRef, useState } from 'react'
import Icon from './Icon.jsx'
import Sheet from './Sheet.jsx'
import { Thumb } from './Attachments.jsx'
import { NameForm } from './ItemDialog.jsx'
import { folderOptions } from './FolderPicker.jsx'
import { shownLinks } from '../previews.js'
import { useBack } from '../back.js'

// What another app shared, and the folder to keep it in. `note` is already saved in the inbox, and leaving the sheet keeps it there.
export default function ShareSheet({ note, previews, folders, t, onCreateFolder, onSave }) {
  const [folderId, setFolderId] = useState(null)
  const [naming, setNaming] = useState(false)
  const done = useRef(false)
  const save = (id) => { if (!done.current) { done.current = true; onSave(id) } }
  useBack(naming, () => setNaming(false))
  const create = async (name) => {
    const folder = await onCreateFolder(name)
    setFolderId(folder.id)
    setNaming(false)
  }
  const taken = (name) => folders.some((f) => !f.parentId && f.name.toLowerCase() === name.toLowerCase())

  return (
    <Sheet title={naming ? t.newFolder : t.saveTo} onClose={() => save(null)}>
      {naming ? (
        <NameForm t={t} placeholder={t.createFolder} action={t.create} taken={taken} onSubmit={create} onCancel={() => setNaming(false)} />
      ) : (
        <div className="share-sheet">
          {note && <Shared note={note} previews={previews} />}
          <div className="choice-list" role="radiogroup" aria-label={t.saveTo}>
            {folderOptions(folders, t).map((o) => (
              <button key={o.key ?? 'inbox'} type="button" role="radio" aria-checked={folderId === o.key} className={`picker-row ${folderId === o.key ? 'selected' : ''}`}
                style={{ '--depth': o.depth || 0 }} onClick={() => setFolderId(o.key)}>
                <span className="picker-mark">{o.mark || <Icon name={o.icon} />}</span>
                <span className="picker-name"><bdi>{o.name}</bdi></span>
                <span className="radio" />
              </button>
            ))}
          </div>
          <button type="button" className="picker-row new-folder" onClick={() => setNaming(true)}>
            <span className="picker-mark"><Icon name="folderPlus" /></span> {t.newFolder}
          </button>
          <button type="button" className="filled-btn" onClick={() => save(folderId)}>{t.save}</button>
        </div>
      )}
    </Sheet>
  )
}

// The title of a page arrives a little later, and its picture after that.
function Shared({ note, previews }) {
  const [link] = shownLinks(note)
  const image = link && previews.get(link.key)?.image
  const media = note.attachments.find((a) => a.type !== 'file')
  const names = note.attachments.map((a) => a.name).join('، ')
  const text = note.text.trim()
  const title = note.title || (link ? new URL(link.url).hostname : text || names)
  const under = link ? link.url.replace(/^https?:\/\//, '') : note.title ? text || names : text && names
  return (
    <div className="shared">
      <span className="shared-picture">
        {media ? <Thumb att={media} /> : image ? <img src={image} alt="" /> : <Icon name={link ? 'link' : note.attachments.length ? 'file' : 'note'} />}
      </span>
      <span className="shared-text"><b><bdi>{title}</bdi></b>{under && <small><bdi>{under}</bdi></small>}</span>
    </div>
  )
}
