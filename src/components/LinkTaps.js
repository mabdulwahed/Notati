import { Extension } from '@tiptap/core'
import { Plugin } from '@tiptap/pm/state'
import { Decoration, DecorationSet } from '@tiptap/pm/view'
import { findLinks, openLink } from '../links.js'

// Addresses that were typed but are not links yet look and act like links, without changing the note.
function plainLinks(doc) {
  const found = []
  doc.descendants((node, pos) => {
    if (node.type.name === 'codeBlock') return false
    if (!node.isText || node.marks.some((m) => m.type.name === 'link' || m.type.name === 'code')) return
    for (const { start, end, url } of findLinks(node.text)) {
      found.push(Decoration.inline(pos + start, pos + end, { class: 'plain-link', 'data-url': url }))
    }
  })
  return DecorationSet.create(doc, found)
}

const urlAt = (target) => {
  const el = target instanceof Element && target.closest('a[href], .plain-link')
  return el ? el.dataset.url || el.getAttribute('href') : null
}

// A tap or click on a link opens it. To edit a link's text, tap beside it, or press and hold to select it.
export const LinkTaps = Extension.create({
  name: 'linkTaps',
  addProseMirrorPlugins() {
    let touch = false
    return [new Plugin({
      state: {
        init: (_, { doc }) => plainLinks(doc),
        apply: (tr, old) => (tr.docChanged ? plainLinks(tr.doc) : old),
      },
      props: {
        decorations(state) { return this.getState(state) },
        handleDOMEvents: {
          pointerdown: (_, e) => { touch = e.pointerType === 'touch'; return false },
          // Keeps the keyboard down when a link is tapped. With a mouse, text can still be selected starting on a link.
          mousedown: (_, e) => {
            if (!touch || !urlAt(e.target)) return false
            e.preventDefault()
            return true
          },
          click: (view, e) => {
            const url = urlAt(e.target)
            if (!url || e.button !== 0) return false
            e.preventDefault()
            if (!touch && !view.state.selection.empty) return false // the end of selecting with the mouse
            openLink(url)
            return true
          },
        },
      },
    })]
  },
})
