import { useRef } from 'react'

const HOLD = 500
const SLOP = 10 // finger movement that means scrolling rather than holding

// What a long press opens can appear under the finger. Android's own long press comes a moment later and would select
// its text, and lifting the finger would press it.
const BLOCKED = ['click', 'selectstart', 'contextmenu']
function blockUntilLifted() {
  const stop = (e) => { e.preventDefault(); e.stopPropagation() }
  const end = () => setTimeout(() => {
    for (const type of BLOCKED) removeEventListener(type, stop, true)
    removeEventListener('pointerup', end, true)
    removeEventListener('pointercancel', end, true)
  }, 50)
  for (const type of BLOCKED) addEventListener(type, stop, true)
  addEventListener('pointerup', end, true)
  addEventListener('pointercancel', end, true)
}

// Handlers for an element with a tap action and a second action on long press, or right click with a mouse.
export function useLongPress(onTap, onHold) {
  const press = useRef({})
  const cancel = () => clearTimeout(press.current.timer)
  const hold = () => {
    cancel()
    if (press.current.held) return
    press.current.held = true
    if (press.current.down) blockUntilLifted()
    onHold()
  }
  if (!onHold) return { onClick: onTap }
  return {
    onPointerDown: (e) => {
      cancel()
      press.current = { x: e.clientX, y: e.clientY, down: e.pointerType !== 'mouse' }
      if (e.pointerType !== 'mouse') press.current.timer = setTimeout(hold, HOLD)
    },
    onPointerMove: (e) => { if (Math.hypot(e.clientX - press.current.x, e.clientY - press.current.y) > SLOP) cancel() },
    onPointerUp: () => { cancel(); press.current.down = false },
    onPointerCancel: cancel, // the finger may still be down
    onContextMenu: (e) => { e.preventDefault(); hold() }, // Android sends this for a long press too
    onClick: onTap,
  }
}
