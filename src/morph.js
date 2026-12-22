// A note grows out of its card when it opens and shrinks back into it when it closes, as in Google Keep.
const OPEN = 400
const CLOSE = 350
const SWAP = 60 // one content fades out, then the other fades in, so their texts never overlap
const EASE = 'cubic-bezier(.05, .7, .1, 1)'
const FALLBACK = 200 // for a note that has no card on screen

const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches
const cardOf = (id) => document.querySelector(`.note-card[data-note="${id}"]`)
const px = (n) => `${n}px`

let finish = null // ends the movement under way
let source = null // what the next editor grows from

const fade = (elements, from, to, delay) => [elements].flat()
  .map((el) => el.animate([{ opacity: from }, { opacity: to }], { duration: to ? SWAP * 1.5 : SWAP, delay, fill: 'both' }))

function run(animations, cleanUp) {
  const end = () => {
    if (finish !== end) return
    finish = null
    for (const a of animations) a.cancel()
    cleanUp()
  }
  finish = end
  Promise.all(animations.map((a) => a.finished)).then(end, () => {})
}

// The whole editor at the size and place of `box`: as wide as it, and cut off where it ends.
function shrunk(editor, box, radius) {
  const at = editor.getBoundingClientRect()
  const scale = box.width / at.width
  return {
    scale,
    frame: {
      transform: `translate(${px(box.left - at.left)}, ${px(box.top - at.top)}) scale(${scale})`,
      clipPath: `inset(0 0 ${px(Math.max(0, at.height - box.height / scale))} 0 round ${px(radius / scale)})`,
    },
    full: { transform: 'none', clipPath: `inset(0 round ${getComputedStyle(editor).borderRadius})` },
    // The card's picture when the editor is at its full size.
    grown: { transform: `translate(${px(at.left - box.left)}, ${px(at.top - box.top)}) scale(${1 / scale})` },
  }
}

// A picture of the card or button above everything, in the same list so that it looks the same.
function copyOver(element, box) {
  const copy = element.cloneNode(true)
  copy.querySelectorAll('.ripple').forEach((r) => r.remove())
  copy.inert = true
  copy.removeAttribute('data-note')
  Object.assign(copy.style, { position: 'fixed', inset: 'auto', left: px(box.left), top: px(box.top), width: px(box.width), height: px(box.height),
    margin: 0, zIndex: 41, transformOrigin: '0 0', pointerEvents: 'none', boxShadow: 'none', transition: 'none', overflow: 'hidden' })
  element.after(copy)
  return copy
}

// Call with the pressed card or button just before the editor is shown.
export function growFrom(element) {
  finish?.()
  source = still() ? null : element
}

// Call when the editor has been placed on the page.
export function editorShown(editor) {
  const from = source
  source = null
  if (!from?.isConnected) return
  const backdrop = editor.parentElement
  editor.style.animation = backdrop.style.animation = 'none'
  const box = from.getBoundingClientRect()
  const { frame, full, grown } = shrunk(editor, box, parseFloat(getComputedStyle(from).borderRadius))
  const copy = copyOver(from, box)
  editor.style.transformOrigin = '0 0'
  from.style.visibility = 'hidden'
  const timing = { duration: OPEN, easing: EASE, fill: 'both' }
  run([
    editor.animate([frame, full], timing),
    copy.animate([{ transform: 'none' }, grown], timing),
    ...fade(copy, 1, 0, 0),
    ...fade([...editor.children], 0, 1, SWAP),
    backdrop.animate([{ backgroundColor: 'transparent' }, {}], { duration: OPEN * 0.5 }),
  ], () => { copy.remove(); from.style.visibility = '' })
}

// Call just before the editor is taken away. Its picture stays until the function this returns is called with the note's id,
// once the list shows the note as it was saved.
export function editorLeaving() {
  finish?.()
  const editor = document.querySelector('.editor')
  if (!editor || still()) return () => {}
  const backdrop = editor.parentElement.cloneNode(false)
  const copy = editor.cloneNode(true)
  const typed = editor.querySelectorAll('textarea')
  copy.querySelectorAll('textarea').forEach((t, i) => { t.value = typed[i].value })
  copy.style.animation = backdrop.style.animation = 'none'
  copy.style.transformOrigin = '0 0'
  backdrop.style.pointerEvents = 'none'
  backdrop.inert = true
  backdrop.append(copy)
  editor.parentElement.after(backdrop)
  copy.querySelector('.editor-scroll').scrollTop = editor.querySelector('.editor-scroll').scrollTop
  finish = () => { finish = null; backdrop.remove() }
  const waiting = finish
  return (id) => requestAnimationFrame(() => requestAnimationFrame(() => {
    if (finish === waiting) shrinkInto(cardOf(id), backdrop, copy) // unless another note was opened already
  }))
}

function shrinkInto(card, backdrop, editor) {
  const box = card?.getBoundingClientRect()
  const dim = backdrop.animate([{}, { backgroundColor: 'transparent' }], { duration: FALLBACK, fill: 'both' })
  if (!box?.width || box.bottom < 0 || box.top > innerHeight) {
    run([dim, editor.animate([{}, { opacity: 0, transform: 'translateY(32px)' }], { duration: FALLBACK, easing: 'ease-in', fill: 'both' })], () => backdrop.remove())
    return
  }
  const { frame, full, grown } = shrunk(editor, box, parseFloat(getComputedStyle(card).borderRadius))
  const copy = copyOver(card, box)
  card.style.visibility = 'hidden'
  const timing = { duration: CLOSE, easing: EASE, fill: 'both' }
  run([
    dim,
    editor.animate([full, frame], timing),
    copy.animate([grown, { transform: 'none' }], timing),
    ...fade([...editor.children], 1, 0, 0),
    ...fade(copy, 0, 1, SWAP),
  ], () => { backdrop.remove(); copy.remove(); card.style.visibility = '' })
}
