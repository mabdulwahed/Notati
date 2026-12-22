import { useRef } from 'react'
import { vibrateLongPress } from './native.js'

const HOLD = 750 // longer than Android's own long press, which is easy to do by accident
const SLOP = 10 // finger movement that means scrolling rather than holding

// Android's own long press comes before this one. It would select text or drag a picture, which ends the touch.
const NATIVE = ['selectstart', 'dragstart', 'contextmenu']
function blockUntilLifted(types) {
  const stop = (e) => { e.preventDefault(); e.stopPropagation() }
  const end = () => setTimeout(() => {
    for (const type of types) removeEventListener(type, stop, true)
    removeEventListener('pointerup', end, true)
    removeEventListener('pointercancel', end, true)
  }, 50)
  for (const type of types) addEventListener(type, stop, true)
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
    if (press.current.down) {
      blockUntilLifted(['click', ...NATIVE]) // what opens under the finger is not pressed on lifting it
      vibrateLongPress()
    }
    onHold()
  }
  if (!onHold) return { onClick: onTap }
  return {
    onPointerDown: (e) => {
      cancel()
      press.current = { x: e.clientX, y: e.clientY, down: e.pointerType !== 'mouse' }
      if (e.pointerType === 'mouse') return
      blockUntilLifted(NATIVE)
      press.current.timer = setTimeout(hold, HOLD)
    },
    onPointerMove: (e) => { if (Math.hypot(e.clientX - press.current.x, e.clientY - press.current.y) > SLOP) cancel() },
    onPointerUp: () => { cancel(); press.current.down = false },
    onPointerCancel: cancel, // the finger may still be down
    onContextMenu: (e) => { e.preventDefault(); hold() }, // a mouse or the keyboard: those of a touch are blocked above
    onClick: onTap,
  }
}
