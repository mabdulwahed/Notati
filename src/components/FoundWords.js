import { Extension } from '@tiptap/core'
import { Plugin } from '@tiptap/pm/state'
import { Decoration, DecorationSet } from '@tiptap/pm/view'
import { findRanges } from '../search.js'

function mark(doc, words) {
  const marks = []
  doc.descendants((node, pos) => {
    if (!node.isTextblock) return
    const text = node.textBetween(0, node.content.size, null, '\ufffc') // as long as the node, whatever is between the words
    for (const [from, to] of findRanges(text, words)) marks.push(Decoration.inline(pos + 1 + from, pos + 1 + to, { class: 'found' }))
  })
  return DecorationSet.create(doc, marks)
}

// Shows the words a note was found by. They are only drawn over the text, never saved in it.
export const FoundWords = Extension.create({
  name: 'foundWords',
  addOptions: () => ({ words: [] }),
  addProseMirrorPlugins() {
    const { words } = this.options
    if (!words.length) return []
    const plugin = new Plugin({
      state: { init: (_, state) => mark(state.doc, words), apply: (tr, marks) => marks.map(tr.mapping, tr.doc) },
      props: { decorations: (state) => plugin.getState(state) },
    })
    return [plugin]
  },
})
