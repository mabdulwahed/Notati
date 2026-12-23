import { Extension } from '@tiptap/core'
import { Plugin, PluginKey } from '@tiptap/pm/state'
import { Decoration, DecorationSet } from '@tiptap/pm/view'

// A # at the start of a word, with what is typed after it, just before the cursor.
const TYPED = /(?:^|[\s\ufffc])#([^\s#\ufffc]{0,40})$/
export const typedLabel = (before) => {
  const m = before.match(TYPED)
  return m && { query: m[1], start: before.length - m[1].length - 1 }
}

// Names of labels written in the text, such as #travel, get a colour. The longest name that fits wins.
function written(doc, names) {
  const found = []
  const sorted = [...names].sort((a, b) => b.length - a.length)
  doc.descendants((node, pos) => {
    if (!node.isTextblock || node.type.spec.code) return
    const text = node.textBetween(0, node.content.size, null, '\ufffc') // as long as the node
    for (const { index } of text.matchAll(/(?<![^\s\ufffc])#/g)) {
      const rest = text.slice(index + 1)
      const name = sorted.find((n) => rest.toLowerCase().startsWith(n.toLowerCase()) && !/^[\p{L}\p{M}\p{N}_]/u.test(rest.slice(n.length)))
      if (name) found.push(Decoration.inline(pos + 1 + index, pos + 2 + index + name.length, { class: 'written-label' }))
    }
  })
  return DecorationSet.create(doc, found)
}

// Tells `onTyped` while a label is being typed: { query, box, apply }, then null. `names` gives the names of all labels.
export const LabelTyping = Extension.create({
  name: 'labelTyping',
  addOptions: () => ({ onTyped: () => {}, names: () => [] }),
  addProseMirrorPlugins() {
    const { onTyped, names } = this.options
    const key = new PluginKey('labelTyping')
    let open = false
    const tell = (typed) => { if (typed || open) { open = !!typed; onTyped(typed) } }
    return [new Plugin({
      key,
      state: {
        init: (_, { doc }) => written(doc, names()),
        apply: (tr, old) => (tr.docChanged ? written(tr.doc, names()) : old),
      },
      props: {
        decorations: (state) => key.getState(state),
        handleDOMEvents: { blur: () => { tell(null); return false } },
      },
      view: () => ({
        update: (view, before) => {
          const { selection: { empty, $from }, doc } = view.state
          const changed = !before.doc.eq(doc)
          if (!changed && (!open || before.selection.eq(view.state.selection))) return
          const typed = empty && view.hasFocus() && !$from.parent.type.spec.code && typedLabel($from.parent.textBetween(0, $from.parentOffset, null, '\ufffc'))
          if (!typed) return tell(null)
          const from = $from.start() + typed.start
          tell({
            query: typed.query,
            box: () => view.coordsAtPos(Math.min(from, view.state.doc.content.size)),
            apply: (name) => view.dispatch(view.state.tr.insertText(`#${name} `, from, view.state.selection.from).scrollIntoView()),
          })
        },
        destroy: () => tell(null),
      }),
    })]
  },
})
