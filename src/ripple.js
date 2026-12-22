// Material's touch feedback: a circle that grows from the finger over whatever is pressed.
const TARGETS = 'button:not(:disabled), .note-card, .check-row'
const DELAY = 70 // a touch that turns into scrolling shows nothing

export function initRipple() {
  addEventListener('pointerdown', (e) => {
    const host = e.target.closest?.(TARGETS)
    if (!host || e.button) return
    const start = () => { stopWaiting(); draw(host, e.clientX, e.clientY) }
    const timer = setTimeout(start, e.pointerType === 'mouse' ? 0 : DELAY)
    const stopWaiting = () => {
      clearTimeout(timer)
      removeEventListener('pointerup', start)
      removeEventListener('pointercancel', stopWaiting)
    }
    addEventListener('pointerup', start) // a tap quicker than the delay
    addEventListener('pointercancel', stopWaiting)
  }, { passive: true })
}

function draw(host, x, y) {
  if (!host.isConnected) return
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
  circle.animate(still ? [{ opacity: 1 }, { opacity: 0 }]
    : [{ transform: 'scale(.2)', opacity: 1 }, { transform: 'scale(1)', opacity: 1, offset: .6 }, { transform: 'scale(1)', opacity: 0 }],
  { duration: 450, easing: 'ease-out' }).finished.finally(() => layer.remove())
}
