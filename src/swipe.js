import { useRef } from 'react'

const START = 14 // sideways movement that means a swipe rather than a tap or scrolling
const ENOUGH = 0.35 // of the row's width
const EASE = 'cubic-bezier(.2, .8, .2, 1)'

// Handlers that let a finger push a row to either side. `row` moves over its parent, which shows what will happen.
// `leaves` says that the row goes away afterwards, so its place closes first.
export function useSwipe(row, onSwipe, leaves) {
  const touch = useRef(null)
  if (!onSwipe) return {}
  const place = (dx) => {
    const el = row.current
    el.style.transform = dx ? `translateX(${dx}px)` : ''
    el.parentElement.dataset.swipe = !dx ? '' : dx > 0 ? 'right' : 'left'
    el.parentElement.toggleAttribute('data-enough', Math.abs(dx) > el.offsetWidth * ENOUGH)
  }
  const slide = (from, to) => row.current.animate([{ transform: `translateX(${from}px)` }, { transform: `translateX(${to}px)` }], { duration: 200, easing: EASE }).finished
  const settle = async (dx) => {
    await slide(dx, 0)
    if (row.current && !touch.current?.moving) place(0)
  }
  const end = async (e) => {
    const t = touch.current
    if (!t || t.id !== e.pointerId) return
    touch.current = null
    if (!t.moving) return
    const el = row.current
    if (e.type === 'pointercancel' || Math.abs(t.dx) <= el.offsetWidth * ENOUGH) return settle(t.dx)
    const out = Math.sign(t.dx) * el.offsetWidth
    await slide(t.dx, out)
    if (!row.current) return
    place(out)
    const box = el.parentElement
    if (leaves) await box.animate([{ height: `${box.offsetHeight}px` }, { height: 0 }], { duration: 160, easing: 'ease-out' }).finished
    onSwipe()
    if (!leaves) settle(out)
  }
  return {
    onPointerDown: (e) => { touch.current = e.pointerType === 'touch' && e.isPrimary ? { id: e.pointerId, x: e.clientX, y: e.clientY, dx: 0 } : null },
    onPointerMove: (e) => {
      const t = touch.current
      if (!t || t.id !== e.pointerId) return
      const dx = e.clientX - t.x
      if (!t.moving) {
        if (Math.abs(dx) < START || Math.abs(dx) < 1.5 * Math.abs(e.clientY - t.y)) return
        t.moving = true
        t.x += Math.sign(dx) * START // starts from under the finger
        row.current.setPointerCapture(e.pointerId)
      }
      t.dx = e.clientX - t.x
      place(t.dx)
    },
    onPointerUp: end,
    onPointerCancel: end,
  }
}

// Runs the handlers of both for the same event.
export function together(a, b) {
  const out = { ...a, ...b }
  for (const k of Object.keys(a)) if (b[k]) out[k] = (e) => { a[k](e); b[k](e) }
  return out
}
