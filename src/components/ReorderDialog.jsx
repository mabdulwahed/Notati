import { useLayoutEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import Sheet from './Sheet.jsx'
import { Cover, folderCover } from '../covers.jsx'
import { childrenMap } from '../folders.js'

const EDGE = 48 // from the edge of the list, where dragging scrolls it

// The notebooks with a handle each. A notebook moves among those beside it and takes the ones inside it along.
export default function ReorderDialog({ folders, onReorder, onClose, t }) {
  const kids = childrenMap(folders)
  const level = (parent, depth) => kids.has(parent) && <Level folders={kids.get(parent)} depth={depth} inside={level} onReorder={onReorder} t={t} />
  return (
    <Sheet title={t.reorderFolders} note={t.reorderHint} onClose={onClose}>
      {level(null, 0)}
      <div className="dialog-foot"><button type="button" className="text-btn" onClick={onClose}>{t.done}</button></div>
    </Sheet>
  )
}

function Level({ folders, depth, inside, onReorder, t }) {
  const [moved, setMoved] = useState(null) // the ids in their new order, during a drag
  const ids = moved || folders.map((f) => f.id)
  const byId = Object.fromEntries(folders.map((f) => [f.id, f]))
  const list = useRef()
  const drag = useRef(null)
  const tops = useRef(new Map())
  const item = (id) => list.current.querySelector(`:scope > [data-id="${id}"]`)

  // Puts the dragged one under the finger, and changes places with a neighbour once it is half over it.
  const follow = () => {
    const d = drag.current
    if (!d) return
    const el = item(d.id)
    const top = d.y - d.grab - list.current.getBoundingClientRect().top
    el.style.transform = `translateY(${top - el.offsetTop}px)`
    const [before, after] = [el.previousElementSibling, el.nextElementSibling]
    const i = d.ids.indexOf(d.id)
    const j = before && top < before.offsetTop + before.offsetHeight / 2 ? i - 1
      : after && top + el.offsetHeight > after.offsetTop + after.offsetHeight / 2 ? i + 1 : i
    if (j !== i) {
      d.ids = d.ids.toSpliced(i, 1).toSpliced(j, 0, d.id)
      setMoved(d.ids)
    }
  }
  const tick = () => {
    const d = drag.current
    if (!d) return
    const box = list.current.closest('.dialog')
    const { top, bottom } = box.getBoundingClientRect()
    if (d.y < top + EDGE) box.scrollTop -= 8
    else if (d.y > bottom - EDGE) box.scrollTop += 8
    follow()
    d.frame = requestAnimationFrame(tick)
  }

  // The others glide to their new places.
  useLayoutEffect(() => {
    for (const el of list.current.children) {
      const before = tops.current.get(el.dataset.id)
      if (before !== undefined && before !== el.offsetTop && el.dataset.id !== drag.current?.id) {
        el.animate([{ transform: `translateY(${before - el.offsetTop}px)` }, { transform: 'none' }], { duration: 180, easing: 'ease-out' })
      }
      tops.current.set(el.dataset.id, el.offsetTop)
    }
    follow()
  })

  const start = (id) => (e) => {
    if (e.button || drag.current) return
    e.preventDefault()
    e.currentTarget.setPointerCapture(e.pointerId)
    drag.current = { id, ids, y: e.clientY, grab: e.clientY - item(id).getBoundingClientRect().top }
    item(id).classList.add('dragged')
    tick()
  }
  const drop = (e) => {
    const d = drag.current
    if (!d) return
    drag.current = null
    cancelAnimationFrame(d.frame)
    const el = item(d.id)
    el.classList.remove('dragged')
    el.animate([{ transform: el.style.transform || 'none' }, { transform: 'none' }], { duration: 150, easing: 'ease-out' })
    el.style.transform = ''
    if (moved && e.type !== 'pointercancel') onReorder(d.ids)
    setMoved(null)
  }
  const byKey = (id) => (e) => {
    const step = { ArrowUp: -1, ArrowDown: 1 }[e.key]
    const i = ids.indexOf(id)
    if (!step || i + step < 0 || i + step >= ids.length) return
    e.preventDefault()
    onReorder(ids.toSpliced(i, 1).toSpliced(i + step, 0, id))
  }

  return (
    <ul className="reorder" ref={list}>
      {ids.filter((id) => byId[id]).map((id) => (
        <li key={id} data-id={id}>
          <div className="reorder-row" style={{ '--depth': depth }}>
            <Cover name={folderCover(byId[id])} width={24} />
            <span className="picker-name"><bdi>{byId[id].name}</bdi></span>
            {ids.length > 1 && (
              <button type="button" className="icon-btn drag-handle" aria-label={t.dragHandle(byId[id].name)} onPointerDown={start(id)}
                onPointerMove={(e) => { if (drag.current) drag.current.y = e.clientY }} onPointerUp={drop} onPointerCancel={drop} onKeyDown={byKey(id)}><Icon name="drag" /></button>
            )}
          </div>
          {inside(id, depth + 1)}
        </li>
      ))}
    </ul>
  )
}
