import { useState } from 'react'
import Icon from './Icon.jsx'
import { ChoiceSheet } from './Sheet.jsx'
import { SORTS } from '../meta.js'

// The button for the order of the notes.
export default function ViewMenu({ sort, setSort, t }) {
  const [open, setOpen] = useState(false)
  return (
    <>
      <button className="icon-btn" title={t.sortBy} aria-label={`${t.sortBy}: ${t.sorts[sort]}`} aria-haspopup="dialog" onClick={() => setOpen(true)}><Icon name="sort" size={24} /></button>
      {open && <ChoiceSheet title={t.sortBy} options={SORTS.map((key) => ({ key, name: t.sorts[key] }))} value={sort} onChange={setSort} onClose={() => setOpen(false)} />}
    </>
  )
}
