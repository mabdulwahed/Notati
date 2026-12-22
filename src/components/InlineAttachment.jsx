import { Node, mergeAttributes } from '@tiptap/core'
import { Fragment, Slice } from '@tiptap/pm/model'
import { Plugin, TextSelection } from '@tiptap/pm/state'
import { NodeViewWrapper, ReactNodeViewRenderer } from '@tiptap/react'
import { InlineAttachment } from './Attachments.jsx'

// An attachment placed between the lines of a note, saved as <div data-attachment="id"></div>.
// The note's `attachments` list stays the record of what is attached: one whose marker is deleted from the text,
// or dropped by an older version of the app, is shown under the note instead.
export const AttachmentNode = Node.create({
  name: 'attachment',
  group: 'block',
  atom: true,
  addOptions: () => ({ canPaste: () => true }),
  addAttributes: () => ({
    id: { default: null, parseHTML: (el) => el.dataset.attachment, renderHTML: ({ id }) => ({ 'data-attachment': id }) },
  }),
  parseHTML: () => [{ tag: 'div[data-attachment]' }],
  renderHTML: ({ HTMLAttributes }) => ['div', mergeAttributes(HTMLAttributes)],
  renderText: () => '',
  // The editor leaves taps on it alone, so opening one does not bring up the keyboard.
  addNodeView: () => ReactNodeViewRenderer(View, { stopEvent: () => true }),
  // Text copied from another note must not point at that note's files, and a file has one place in a note.
  addProseMirrorPlugins() {
    const { canPaste } = this.options
    return [new Plugin({
      props: {
        transformPasted: (slice, view) => {
          const seen = placedIds(view.state.doc)
          const keep = (fragment) => {
            const nodes = []
            fragment.forEach((n) => {
              if (n.type.name !== 'attachment') return nodes.push(n.isText ? n : n.copy(keep(n.content)))
              if (!canPaste(n.attrs.id) || seen.has(n.attrs.id)) return
              seen.add(n.attrs.id)
              nodes.push(n)
            })
            return Fragment.fromArray(nodes)
          }
          return new Slice(keep(slice.content), slice.openStart, slice.openEnd)
        },
      },
    })]
  },
})

function View({ node, selected }) {
  return <NodeViewWrapper dir={document.documentElement.dir} className={`inline-attachment ${selected ? 'selected' : ''}`}><InlineAttachment id={node.attrs.id} /></NodeViewWrapper>
}

const placedIds = (doc) => {
  const ids = new Set()
  doc.descendants((n) => { if (n.type.name === 'attachment') ids.add(n.attrs.id) })
  return ids
}

// The same ids from saved HTML, for use outside the editor.
export const placedInHtml = (html) => new Set([...html.matchAll(/data-attachment="([^"]+)"/g)].map((m) => m[1]))

// A text from the history without the places of files the note no longer has.
export function withoutMissing(html, attachments) {
  const page = new DOMParser().parseFromString(html, 'text/html')
  for (const el of page.querySelectorAll('[data-attachment]')) if (!attachments.some((a) => a.id === el.dataset.attachment)) el.remove()
  return page.body.innerHTML
}

const locate = (doc, id) => {
  let at = null
  doc.descendants((n, pos) => { if (at === null && n.type.name === 'attachment' && n.attrs.id === id) at = pos })
  return at
}

// Puts attachments after the block that holds the cursor (or takes its place when it is empty), with a line to go on writing.
// With `atCursor` false they go at the end.
export function insertAttachments(editor, ids, atCursor) {
  const { state, view } = editor
  const { doc, schema, selection: { $from, to } } = state
  let start = doc.content.size
  let end = start
  if (atCursor) start = end = $from.depth ? $from.after(1) : to
  const before = doc.resolve(start).nodeBefore
  if (before?.type.name === 'paragraph' && !before.content.size) start -= before.nodeSize
  const nodes = ids.map((id) => schema.nodes.attachment.create({ id }))
  const after = doc.resolve(end).nodeAfter
  if (after?.type.name !== 'paragraph') nodes.push(schema.nodes.paragraph.create())
  const tr = state.tr.replaceWith(start, end, nodes)
  const cursor = start + ids.length // each marker is one position long
  view.dispatch(tr.setSelection(TextSelection.near(tr.doc.resolve(cursor))).scrollIntoView())
}

export function removeAttachment(editor, id) {
  const tr = editor.state.tr
  for (let at = locate(tr.doc, id); at !== null; at = locate(tr.doc, id)) tr.delete(at, at + 1)
  if (tr.docChanged) editor.view.dispatch(tr)
}

// The blocks it can trade places with: { up, down }.
export function canMove(editor, id) {
  const at = locate(editor.state.doc, id)
  if (at === null) return { up: false, down: false }
  const $at = editor.state.doc.resolve(at)
  const next = $at.parent.maybeChild($at.index() + 1)
  const onlyLastLine = $at.index() === $at.parent.childCount - 2 && next.type.name === 'paragraph' && !next.content.size
  return { up: !!$at.nodeBefore, down: !!next && !onlyLastLine } // the editor always keeps an empty last line
}

export function moveAttachment(editor, id, step) {
  const { doc, tr } = editor.state
  const at = locate(doc, id)
  const node = doc.nodeAt(at)
  const target = step < 0 ? at - doc.resolve(at).nodeBefore.nodeSize : at + doc.resolve(at + 1).nodeAfter.nodeSize
  editor.view.dispatch(tr.delete(at, at + 1).insert(target, node))
  editor.view.nodeDOM(target)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
}
