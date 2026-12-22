// Material's touch feedback: a circle that grows from the finger over whatever is pressed, and stays until it is lifted.
const TARGETS = 'button:not(:disabled), .note-card, .check-row'
const DELAY = 70 // a touch that turns into scrolling shows nothing
const GROW = 300
const FADE = 200

export function initRipple() {
  addEventListener('pointerdown', (e) => {
    const host = e.target.closest?.(TARGETS)
    if (!host || e.button) return
    let fade
    const start = () => { clearTimeout(timer); fade ??= draw(host, e.clientX, e.clientY) }
    const timer = setTimeout(start, e.pointerType === 'mouse' ? 0 : DELAY)
    const end = (up) => {
      if (up.pointerId !== e.pointerId) return
      clearTimeout(timer)
      removeEventListener('pointerup', end, true)
      removeEventListener('pointercancel', end, true)
      if (up.type === 'pointerup') start() // a tap quicker than the delay
      fade?.()
    }
    addEventListener('pointerup', end, true)
    addEventListener('pointercancel', end, true)
  }, { passive: true })
}

// Returns what makes it fade away, once it has grown.
function draw(host, x, y) {
  if (!host.isConnected) return () => {}
  const box = host.getBoundingClientRect()
  const [dx, dy] = [x - box.left, y - box.top]
  const radius = Math.hypot(Math.max(dx, box.width - dx), Math.max(dy, box.height - dy))
  const layer = document.createElement('span')
  layer.className = 'ripple'
  layer.ariaHidden = 'true'
  const circle = document.createElement('i')
  Object.assign(circle.style, { left: `${dx - radius}px`, top: `${dy - radius}px`, width: `${radius * 2}px`, height: `${radius * 2}px` })
  layer.append(circle)
  host.prepend(layer) // first, so rules about an element's last child still match
  const still = matchMedia('(prefers-reduced-motion: reduce)').matches
  const grown = circle.animate([{ transform: `scale(${still ? 1 : 0.2})` }, { transform: 'scale(1)' }], { duration: still ? 0 : GROW, easing: 'ease-out' }).finished
  return () => grown.then(() => circle.animate([{ opacity: 1 }, { opacity: 0 }], { duration: FADE, fill: 'forwards' }).finished).finally(() => layer.remove())
}
