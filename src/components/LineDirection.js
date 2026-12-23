import { Extension } from '@tiptap/core'
import { Plugin, PluginKey } from '@tiptap/pm/state'
import { Decoration, DecorationSet } from '@tiptap/pm/view'
import { directionOf } from '../direction.js'

const key = new PluginKey('lineDirection')

// dir="auto" takes a line with no letters (an empty one, or only numbers) as English. Such a line gets the class ctx-rtl or
// ctx-ltr instead, after the text before it, so the cursor waits on the side where writing goes on. `start` is for the first lines.
function marks(doc, start) {
  const found = []
  let now = start
  doc.descendants((node, pos) => {
    if (!node.isTextblock) return
    const own = directionOf(node.textContent)
    if (own) now = own
    else found.push(Decoration.node(pos, pos + node.nodeSize, { class: `ctx-${now}` }))
  })
  return DecorationSet.create(doc, found)
}

export const LineDirection = Extension.create({
  name: 'lineDirection',
  addOptions: () => ({ start: 'rtl' }),
  addProseMirrorPlugins() {
    const { start } = this.options
    return [new Plugin({
      key,
      state: {
        init: (_, { doc }) => ({ start, set: marks(doc, start) }),
        apply: (tr, old) => {
          const next = tr.getMeta(key) ?? old.start
          return tr.docChanged || next !== old.start ? { start: next, set: marks(tr.doc, next) } : old
        },
      },
      props: { decorations: (state) => key.getState(state).set },
    })]
  },
})

export const setStartDirection = (editor, start) => editor.view.dispatch(editor.state.tr.setMeta(key, start))
