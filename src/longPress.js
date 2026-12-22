import { useRef } from 'react'

const HOLD = 500
const SLOP = 10 // finger movement that means scrolling rather than holding

// Handlers for an element with a tap action and a second action on long press, or right click with a mouse.
export function useLongPress(onTap, onHold) {
  const press = useRef({})
  const cancel = () => clearTimeout(press.current.timer)
  const hold = () => {
    cancel()
    if (press.current.held) return
    press.current.held = true
    onHold()
  }
  if (!onHold) return { onClick: onTap }
  return {
    onPointerDown: (e) => {
      cancel()
      press.current = { x: e.clientX, y: e.clientY }
      if (e.pointerType !== 'mouse') press.current.timer = setTimeout(hold, HOLD)
    },
    onPointerMove: (e) => { if (Math.hypot(e.clientX - press.current.x, e.clientY - press.current.y) > SLOP) cancel() },
    onPointerUp: cancel,
    onPointerCancel: cancel,
    onContextMenu: (e) => { e.preventDefault(); hold() }, // Android sends this for a long press too
    onClick: () => { if (press.current.held) press.current = {}; else onTap() },
  }
}
