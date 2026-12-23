import { useState } from 'react'
import { useEditor, EditorContent, useEditorState } from '@tiptap/react'
import StarterKit from '@tiptap/starter-kit'
import { TaskList, TaskItem } from '@tiptap/extension-list'
import TextAlign from '@tiptap/extension-text-align'
import Highlight from '@tiptap/extension-highlight'
import { Details, DetailsContent, DetailsSummary } from '@tiptap/extension-details'
import { TextSelection } from '@tiptap/pm/state'
import { Placeholder } from '@tiptap/extensions'
import Icon from './Icon.jsx'
import LinkDialog from './LinkDialog.jsx'
import { LinkTaps } from './LinkTaps.js'
import { DoneLast } from './DoneLast.js'
import { LabelTyping } from './LabelTyping.js'
import { LineDirection } from './LineDirection.js'
import { FoundWords } from './FoundWords.js'
import { toUrl } from '../links.js'
import { AttachmentNode } from './InlineAttachment.jsx'

// Enter in a section's title goes to its first line when that is still empty, instead of adding another one.
const SectionTitle = DetailsSummary.extend({
  priority: 1100,
  addKeyboardShortcuts: () => ({
    Enter: ({ editor }) => {
      const { state, view } = editor
      const { $head, empty } = state.selection
      if (!empty || $head.parent.type.name !== 'detailsSummary' || !$head.node(-1).attrs.open) return false
      const first = state.doc.nodeAt($head.after() + 1)
      if (first?.type.name !== 'paragraph' || first.content.size) return false
      view.dispatch(state.tr.setSelection(TextSelection.create(state.doc, $head.after() + 2)).scrollIntoView())
      return true
    },
  }),
})

const extensions = ({ placeholder, hasAttachment, t, words, onLabelTyped, labelNames, startDirection }) => [
  StarterKit.configure({ link: { openOnClick: false, autolink: true, defaultProtocol: 'https' } }),
  TaskList,
  TaskItem.configure({ nested: true }),
  TextAlign.configure({ types: ['heading', 'paragraph'], alignments: ['left', 'center', 'right'] }),
  Highlight,
  // Whether a section is open is kept with the note, as <details open>. Versions without sections show its text.
  Details.configure({ persist: true, openWithoutDelay: true, renderToggleButton: ({ element, isOpen }) => {
    element.setAttribute('aria-label', isOpen ? t.foldSection : t.openSection)
    element.setAttribute('aria-expanded', isOpen)
  } }),
  SectionTitle,
  DetailsContent,
  Placeholder.configure({ includeChildren: true, showOnlyCurrent: false,
    placeholder: ({ node }) => (node.type.name === 'detailsSummary' ? t.sectionTitle : placeholder) }),
  AttachmentNode.configure({ canPaste: hasAttachment }),
  LinkTaps,
  DoneLast,
  LineDirection.configure({ start: startDirection }),
  FoundWords.configure({ words }),
  LabelTyping.configure({ onTyped: onLabelTyped, names: labelNames }),
]

export { EditorContent }

export function useNoteEditor({ value, onChange, readOnly, onFiles, onFocus, ...options }) {
  return useEditor({
    extensions: extensions(options),
    content: value,
    editable: !readOnly,
    textDirection: 'auto', // each paragraph follows its own language (Arabic RTL, English LTR)
    onUpdate: ({ editor }) => onChange(editor.getHTML(), editor.getText({ blockSeparator: '\n' })),
    onFocus,
    editorProps: {
      attributes: { class: 'rich-content' },
      // Pasted or dropped files become attachments rather than inline content.
      handlePaste: (_view, e) => {
        const files = [...(e.clipboardData?.files || [])]
        if (!files.length || !onFiles) return false
        onFiles(files)
        return true
      },
      // Dropped files are attached by the editor dialog's own drop handler; just keep them out of the text.
      handleDrop: (_view, e) => (e.dataTransfer?.files?.length ? true : false),
    },
  })
}

// Puts the current lines in a new open section, or takes the section around the cursor away and leaves its text.
function toggleSection(editor, chain = editor.chain().focus()) {
  if (editor.isActive('details')) return chain.unsetDetails().run()
  return chain.setDetails().updateAttributes('details', { open: true }).run()
}

// The buttons of the short bar. `chain` starts the change where the cursor is.
export function QuickTools({ editor, t, chain }) {
  const on = useEditorState({ editor, selector: ({ editor: e }) => ({
    bold: e.isActive('bold'), highlight: e.isActive('highlight'), task: e.isActive('taskList'), bullet: e.isActive('bulletList'), section: e.isActive('details'),
  }) })
  const tools = [
    ['bold', t.format.bold, 'bold', () => chain().toggleBold().run()],
    ['highlight', t.format.highlight, 'highlight', () => chain().toggleHighlight().run()],
    ['task', t.format.task, 'taskList', () => chain().toggleTaskList().run()],
    ['bullet', t.format.bullet, 'bulletList', () => chain().toggleBulletList().run()],
    ['section', t.section, 'section', () => toggleSection(editor, chain())],
  ]
  return tools.map(([key, label, icon, onClick]) => (
    <button key={key} type="button" className={`icon-btn ${on[key] ? 'on' : ''}`} title={label} aria-label={label} aria-pressed={on[key]}
      onMouseDown={(e) => e.preventDefault()} onClick={onClick}><Icon name={icon} /></button>
  ))
}

const ALIGN = { left: 'alignLeft', center: 'alignCenter', right: 'alignRight' }

export function Toolbar({ editor, t }) {
  const s = useEditorState({
    editor,
    selector: ({ editor: e }) => ({
      bold: e.isActive('bold'), italic: e.isActive('italic'), underline: e.isActive('underline'),
      strike: e.isActive('strike'), highlight: e.isActive('highlight'), code: e.isActive('code'),
      h1: e.isActive('heading', { level: 1 }), h2: e.isActive('heading', { level: 2 }),
      bullet: e.isActive('bulletList'), ordered: e.isActive('orderedList'), task: e.isActive('taskList'),
      quote: e.isActive('blockquote'), section: e.isActive('details'), codeBlock: e.isActive('codeBlock'), link: e.isActive('link'),
      left: e.isActive({ textAlign: 'left' }), center: e.isActive({ textAlign: 'center' }), right: e.isActive({ textAlign: 'right' }),
      canUndo: e.can().undo(), canRedo: e.can().redo(),
    }),
  })
  const c = () => editor.chain().focus()
  const f = t.format
  // They start with the side where the interface's language starts.
  const alignments = document.documentElement.dir === 'rtl' ? ['right', 'center', 'left'] : ['left', 'center', 'right']

  const [linkDialog, setLinkDialog] = useState(null)

  const setLink = () => {
    const prev = editor.getAttributes('link').href || ''
    setLinkDialog({ initialUrl: prev })
  }

  const B = ({ on, label, onClick, children, disabled }) => (
    <button type="button" className={`fmt-btn ${on ? 'on' : ''}`} title={label} aria-label={label} aria-pressed={!!on}
      disabled={disabled} onMouseDown={(e) => e.preventDefault()} onClick={onClick}>{children}</button>
  )

  return (
    <div className="format-bar" role="toolbar" aria-label={f.toolbar} onClick={(e) => e.stopPropagation()}>
      <B label={f.undo} disabled={!s.canUndo} onClick={() => c().undo().run()}><Icon name="undo" /></B>
      <B label={f.redo} disabled={!s.canRedo} onClick={() => c().redo().run()}><Icon name="redo" /></B>
      <span className="fmt-sep" />
      <B label={f.h1} on={s.h1} onClick={() => c().toggleHeading({ level: 1 }).run()}><b>H1</b></B>
      <B label={f.h2} on={s.h2} onClick={() => c().toggleHeading({ level: 2 }).run()}><b>H2</b></B>
      <span className="fmt-sep" />
      <B label={f.bold} on={s.bold} onClick={() => c().toggleBold().run()}><Icon name="bold" /></B>
      <B label={f.italic} on={s.italic} onClick={() => c().toggleItalic().run()}><Icon name="italic" /></B>
      <B label={f.underline} on={s.underline} onClick={() => c().toggleUnderline().run()}><Icon name="underline" /></B>
      <B label={f.strike} on={s.strike} onClick={() => c().toggleStrike().run()}><Icon name="strike" /></B>
      <B label={f.highlight} on={s.highlight} onClick={() => c().toggleHighlight().run()}><Icon name="highlight" /></B>
      <B label={f.link} on={s.link} onClick={setLink}><Icon name="link" /></B>
      <span className="fmt-sep" />
      <B label={f.bullet} on={s.bullet} onClick={() => c().toggleBulletList().run()}><Icon name="bulletList" /></B>
      <B label={f.ordered} on={s.ordered} onClick={() => c().toggleOrderedList().run()}><Icon name="orderedList" /></B>
      <B label={f.task} on={s.task} onClick={() => c().toggleTaskList().run()}><Icon name="taskList" /></B>
      <B label={t.section} on={s.section} onClick={() => toggleSection(editor)}><Icon name="section" /></B>
      <B label={f.quote} on={s.quote} onClick={() => c().toggleBlockquote().run()}><Icon name="quote" /></B>
      <B label={f.code} on={s.codeBlock} onClick={() => c().toggleCodeBlock().run()}><Icon name="code" /></B>
      <span className="fmt-sep" />
      {alignments.map((side) => (
        <B key={side} label={f[ALIGN[side]]} on={s[side]} onClick={() => (s[side] ? c().unsetTextAlign() : c().setTextAlign(side)).run()}><Icon name={ALIGN[side]} /></B>
      ))}
      <B label={f.clear} onClick={() => c().unsetAllMarks().clearNodes().run()}><Icon name="clearFormat" /></B>
      {linkDialog && (
        <LinkDialog initialUrl={linkDialog.initialUrl} t={t} onClose={() => setLinkDialog(null)}
          onSave={(url) => c().extendMarkRange('link').setLink({ href: toUrl(url) }).run()}
          onRemove={() => c().extendMarkRange('link').unsetLink().run()} />
      )}
    </div>
  )
}
