// On a phone an open note is a page that slides over the list, and slides away when it closes. Only positions change, which the
// browser moves without waiting for the app, so it stays smooth while the note is being built or saved.
const OPEN = { duration: 340, easing: 'cubic-bezier(.2, .8, .2, 1)' }
const CLOSE = { duration: 280, easing: 'cubic-bezier(.3, .6, .2, 1)' }
const LEAVE = { duration: 180, easing: 'ease-in', fill: 'forwards' }

const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches
const isPage = () => matchMedia('(max-width: 640px)').matches // the note covers the screen (styles.css)
const at = (percent) => ({ transform: `translateX(${document.documentElement.dir === 'rtl' ? -percent : percent}%)` })
const listMoves = (frames, timing) => document.querySelectorAll('.list-pane, .bottom-bar').forEach((el) => el.animate(frames, timing))

let leaving = null // the picture of a note on its way out

// Call when the editor has been placed on the page.
export function editorShown(editor) {
  leaving?.remove()
  if (still() || !isPage()) return
  editor.animate([at(100), at(0)], OPEN)
  listMoves([at(0), at(-25)], OPEN)
}

// Call just before the editor is taken away. A picture of it moves out while the list below is already in use.
export function editorLeaving() {
  leaving?.remove()
  const editor = document.querySelector('.modal-backdrop > .editor')
  if (!editor || still()) return
  const backdrop = editor.parentElement.cloneNode(false)
  const copy = editor.cloneNode(true)
  const typed = editor.querySelectorAll('textarea')
  copy.querySelectorAll('textarea').forEach((t, i) => { t.value = typed[i].value; t.autofocus = false })
  backdrop.classList.add('leaving')
  backdrop.inert = true
  backdrop.append(copy)
  editor.parentElement.after(backdrop)
  copy.querySelector('.editor-scroll').scrollTop = editor.querySelector('.editor-scroll').scrollTop
  leaving = backdrop
  const page = isPage()
  if (page) listMoves([at(-25), at(0)], CLOSE)
  const out = page ? copy.animate([at(0), at(100)], { ...CLOSE, fill: 'forwards' }) : backdrop.animate([{ opacity: 1 }, { opacity: 0 }], LEAVE)
  const done = () => { backdrop.remove(); if (leaving === backdrop) leaving = null }
  out.finished.then(done, done)
}
