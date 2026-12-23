import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { Cover, folderCover } from '../covers.jsx'
import { flattenTree, folderPath } from '../folders.js'

const SCOPES = ['all', 'text', 'label', 'folder', 'attachment']
const TYPE_ICONS = { image: 'image', video: 'play', file: 'file' }

// Shown under the search box: where to match the typed text, plus filters by type, label and folder.
export default function SearchPanel({ t, scope, setScope, filters, setFilters, labels, folders, query, count }) {
  const toggle = (key, value) => setFilters((f) => ({ ...f, [key]: f[key] === value ? undefined : value }))
  const any = Object.values(filters).some(Boolean)
  const byId = Object.fromEntries(folders.map((f) => [f.id, f]))
  const folderOptions = [{ id: 'inbox', name: t.inbox, icon: 'inbox' },
    ...flattenTree(folders).map(({ folder: f }) => ({ id: f.id, cover: folderCover(f), name: folderPath(f, byId) }))]

  return (
    <section className="search-panel" aria-label={t.search}>
      <div className="filter-row">
        <span className="filter-title">{t.searchIn}</span>
        {SCOPES.map((s) => (
          <button key={s} className={`filter-chip ${scope === s ? 'on' : ''}`} aria-pressed={scope === s} onClick={() => setScope(s)}>
            {t.scopes[s]}
          </button>
        ))}
      </div>

      <div className="filter-row">
        <span className="filter-title">{t.types}</span>
        {Object.keys(TYPE_ICONS).map((k) => (
          <button key={k} className={`filter-chip ${filters.attType === k ? 'on' : ''}`} aria-pressed={filters.attType === k}
            onClick={() => toggle('attType', k)}>
            <Icon name={TYPE_ICONS[k]} size={16} /> {t.attTypes[k]}
          </button>
        ))}
      </div>

      {labels.length > 0 && (
        <div className="filter-row">
          <span className="filter-title">{t.labels}</span>
          {labels.map((l) => (
            <button key={l.id} className={`filter-chip ${filters.labelId === l.id ? 'on' : ''}`} aria-pressed={filters.labelId === l.id}
              onClick={() => toggle('labelId', l.id)} dir="auto">
              <span className="dot" style={{ background: labelColor(l) }} /> {l.name}
            </button>
          ))}
        </div>
      )}

      <div className="filter-row">
        <span className="filter-title">{t.folders}</span>
        {folderOptions.map((f) => (
          <button key={f.id} className={`filter-chip ${filters.folderId === f.id ? 'on' : ''}`} aria-pressed={filters.folderId === f.id}
            onClick={() => toggle('folderId', f.id)} dir="auto">
            {f.cover ? <Cover name={f.cover} width={16} /> : <Icon name={f.icon} size={16} />} {f.name}
          </button>
        ))}
      </div>

      {(count !== null || any) && (
        <div className="search-summary">
          {count !== null && <span>{t.results(count)}</span>}
          {any && <button className="text-btn" onClick={() => setFilters({})}>{t.clearFilters}</button>}
        </div>
      )}
      {!query && !any && <div className="search-hint"><Icon name="search" size={20} /></div>}
    </section>
  )
}
