import { ChoiceSheet } from './Sheet.jsx'
import { Cover, folderCover } from '../covers.jsx'
import { flattenTree } from '../folders.js'

export const folderOptions = (folders, t, inbox = null) => [{ key: inbox, name: t.inbox, icon: 'inbox' },
  ...flattenTree(folders).map(({ folder: f, depth }) => ({ key: f.id, name: f.name, mark: <Cover name={folderCover(f)} width={24} />, depth }))]

// Asks for a notebook. `onChange` gets its id, or null for the inbox.
export default function FolderPicker({ folders, value, onChange, onClose, t, title = t.moveTo }) {
  return <ChoiceSheet title={title} options={folderOptions(folders, t)} value={value} onChange={onChange} onClose={onClose} />
}
