import { useState } from 'react'
import Icon from './Icon.jsx'
import { ChoiceSheet } from './Sheet.jsx'
import { folderOptions } from './FolderPicker.jsx'
import { labelColor } from '../meta.js'

const TYPE_ICONS = { image: 'image', video: 'play', file: 'file' }

// Under the search box: one button each for a notebook, a label and a kind of attachment. A chosen one shows its name, and a tap clears it.
export default function SearchPanel({ t, filters, setFilters, labels, folders, count }) {
  const [open, setOpen] = useState(null)
  const lists = {
    folderId: { name: t.folder, title: t.folders, options: folderOptions(folders, t, 'inbox') },
    ...(labels.length ? { labelId: { name: t.label, title: t.labels,
      options: labels.map((l) => ({ key: l.id, name: l.name, mark: <span className="dot" style={{ background: labelColor(l) }} /> })) } } : {}),
    attType: { name: t.attachments, title: t.attachments, options: Object.keys(TYPE_ICONS).map((k) => ({ key: k, name: t.attTypes[k], icon: TYPE_ICONS[k] })) },
  }
  const set = (key, value) => setFilters((f) => ({ ...f, [key]: value }))
  return (
    <section className="search-panel" aria-label={t.search}>
      <div className="filter-row">
        {Object.entries(lists).map(([key, { name, options }]) => {
          const chosen = options.find((o) => o.key === filters[key])
          return (
            <button key={key} className={`filter-chip ${chosen ? 'on' : ''}`} aria-haspopup={chosen ? undefined : 'dialog'} aria-label={chosen ? `${t.remove}: ${chosen.name}` : name}
              onClick={() => (chosen ? set(key, undefined) : (document.activeElement?.blur(), setOpen(key)))}>
              <bdi>{chosen ? chosen.name : name}</bdi> <Icon name={chosen ? 'close' : 'chevronDown'} size={14} />
            </button>
          )
        })}
      </div>
      {count !== null && <p className="search-count" role="status">{t.results(count)}</p>}
      {open && <ChoiceSheet title={lists[open].title} options={lists[open].options} onChange={(v) => set(open, v)} onClose={() => setOpen(null)} />}
    </section>
  )
}
