import { Extension } from '@tiptap/core'
import { Plugin, TextSelection } from '@tiptap/pm/state'

// The one task whose box was ticked or cleared between two documents that are otherwise the same, or null.
function toggled(before, after) {
  if (before.content.size !== after.content.size) return null
  const found = []
  after.descendants((node, pos) => {
    if (node.type.name !== 'taskItem') return
    const old = before.nodeAt(pos)
    if (old?.type === node.type && old.attrs.checked !== node.attrs.checked) found.push({ node, pos })
  })
  return found.length === 1 ? found[0] : null
}

// A task that is ticked goes to the end of its list, and one that is cleared goes back above the done ones.
export const DoneLast = Extension.create({
  name: 'doneLast',
  addProseMirrorPlugins: () => [new Plugin({
    appendTransaction(transactions, before, { doc, tr, selection }) {
      if (!transactions.some((t) => t.docChanged) || transactions.some((t) => t.getMeta('history$'))) return null // undo puts it back itself
      const task = toggled(before.doc, doc)
      if (!task) return null
      const { node, pos } = task
      const $pos = doc.resolve(pos)
      const list = $pos.parent
      const others = []
      list.forEach((item, offset, index) => { if (index !== $pos.index()) others.push({ item, start: $pos.start() + offset }) })
      const next = node.attrs.checked ? null : others.find(({ item }) => item.attrs.checked)
      const target = next ? next.start : $pos.end()
      if (target === pos || target === pos + node.nodeSize) return null
      const to = target > pos ? target - node.nodeSize : target
      tr.delete(pos, pos + node.nodeSize).insert(to, node)
      const inside = selection.from > pos && selection.to < pos + node.nodeSize
      if (inside) tr.setSelection(TextSelection.create(tr.doc, selection.anchor - pos + to, selection.head - pos + to))
      return tr
    },
  })],
})
