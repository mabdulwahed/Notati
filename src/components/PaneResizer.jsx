import { useEffect, useRef, useState } from 'react'

const MIN = 320
const NORMAL = 384
const STEP = 16
const KEY = 'notati.listWidth'
// What styles.css allows (--list-w), so that the open note keeps its room.
const most = () => Math.max(NORMAL, innerWidth - 288 - 480)
const within = (width) => Math.round(Math.min(most(), Math.max(MIN, width)))

// The edge between the list and the open note on a wide screen. Dragging it or the arrow keys change the list's width, and a
// double click brings the first width back.
export default function PaneResizer({ label }) {
  const [width, setWidth] = useState(() => Number(localStorage.getItem(KEY)) || NORMAL)
  const drag = useRef(null)
  useEffect(() => { document.documentElement.style.setProperty('--list-set', `${width}px`) }, [width])
  const outward = () => (document.documentElement.dir === 'rtl' ? -1 : 1)
  const keep = (w) => { setWidth(w); localStorage.setItem(KEY, w) }
  const end = () => { if (drag.current) { drag.current = null; localStorage.setItem(KEY, width) } }
  return (
    <div className="pane-resizer" role="separator" aria-orientation="vertical" aria-label={label} title={label} tabIndex={0}
      aria-valuemin={MIN} aria-valuemax={most()} aria-valuenow={within(width)}
      onPointerDown={(e) => { if (e.button) return; e.preventDefault(); e.currentTarget.setPointerCapture(e.pointerId); drag.current = { x: e.clientX, from: within(width) } }}
      onPointerMove={(e) => { if (drag.current) setWidth(within(drag.current.from + (e.clientX - drag.current.x) * outward())) }}
      onPointerUp={end} onPointerCancel={end} onDoubleClick={() => keep(NORMAL)}
      onKeyDown={(e) => {
        const way = { ArrowRight: 1, ArrowLeft: -1 }[e.key]
        if (way) { e.preventDefault(); keep(within(within(width) + way * outward() * STEP)) }
      }} />
  )
}
