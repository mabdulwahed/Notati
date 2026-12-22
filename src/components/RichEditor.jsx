import { useEditor, EditorContent, useEditorState } from '@tiptap/react'
import StarterKit from '@tiptap/starter-kit'
import { TaskList, TaskItem } from '@tiptap/extension-list'
import TextAlign from '@tiptap/extension-text-align'
import Highlight from '@tiptap/extension-highlight'
import { Placeholder } from '@tiptap/extensions'
import Icon from './Icon.jsx'
import { LinkTaps } from './LinkTaps.js'
import { DoneLast } from './DoneLast.js'
import { toUrl } from '../links.js'
import { AttachmentNode } from './InlineAttachment.jsx'

const extensions = (placeholder, canPaste) => [
  StarterKit.configure({ link: { openOnClick: false, autolink: true, defaultProtocol: 'https' } }),
  TaskList,
  TaskItem.configure({ nested: true }),
  TextAlign.configure({ types: ['heading', 'paragraph'], alignments: ['left', 'center', 'right'] }),
  Highlight,
  Placeholder.configure({ placeholder }),
  AttachmentNode.configure({ canPaste }),
  LinkTaps,
  DoneLast,
]

export { EditorContent }

export function useNoteEditor({ value, onChange, placeholder, readOnly, onFiles, onFocus, hasAttachment }) {
  return useEditor({
    extensions: extensions(placeholder, hasAttachment),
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

export function Toolbar({ editor, t }) {
  const s = useEditorState({
    editor,
    selector: ({ editor: e }) => ({
      bold: e.isActive('bold'), italic: e.isActive('italic'), underline: e.isActive('underline'),
      strike: e.isActive('strike'), highlight: e.isActive('highlight'), code: e.isActive('code'),
      h1: e.isActive('heading', { level: 1 }), h2: e.isActive('heading', { level: 2 }),
      bullet: e.isActive('bulletList'), ordered: e.isActive('orderedList'), task: e.isActive('taskList'),
      quote: e.isActive('blockquote'), codeBlock: e.isActive('codeBlock'), link: e.isActive('link'),
      left: e.isActive({ textAlign: 'left' }), center: e.isActive({ textAlign: 'center' }), right: e.isActive({ textAlign: 'right' }),
      canUndo: e.can().undo(), canRedo: e.can().redo(),
    }),
  })
  const c = () => editor.chain().focus()
  const f = t.format

  const setLink = () => {
    const prev = editor.getAttributes('link').href || ''
    const url = prompt(f.linkPrompt, prev)
    if (url === null) return
    if (!url.trim()) c().extendMarkRange('link').unsetLink().run()
    else c().extendMarkRange('link').setLink({ href: toUrl(url) }).run()
  }

  const B = ({ on, label, onClick, children, disabled }) => (
    <button type="button" className={`fmt-btn ${on ? 'on' : ''}`} title={label} aria-label={label} aria-pressed={!!on}
      disabled={disabled} onMouseDown={(e) => e.preventDefault()} onClick={onClick}>{children}</button>
  )

  return (
    <div className="format-bar" role="toolbar" aria-label={f.toolbar} onClick={(e) => e.stopPropagation()}>
      <B label={f.undo} disabled={!s.canUndo} onClick={() => c().undo().run()}><Icon name="undo" size={18} /></B>
      <B label={f.redo} disabled={!s.canRedo} onClick={() => c().redo().run()}><Icon name="redo" size={18} /></B>
      <span className="fmt-sep" />
      <B label={f.h1} on={s.h1} onClick={() => c().toggleHeading({ level: 1 }).run()}><b>H1</b></B>
      <B label={f.h2} on={s.h2} onClick={() => c().toggleHeading({ level: 2 }).run()}><b>H2</b></B>
      <span className="fmt-sep" />
      <B label={f.bold} on={s.bold} onClick={() => c().toggleBold().run()}><Icon name="bold" size={18} /></B>
      <B label={f.italic} on={s.italic} onClick={() => c().toggleItalic().run()}><Icon name="italic" size={18} /></B>
      <B label={f.underline} on={s.underline} onClick={() => c().toggleUnderline().run()}><Icon name="underline" size={18} /></B>
      <B label={f.strike} on={s.strike} onClick={() => c().toggleStrike().run()}><Icon name="strike" size={18} /></B>
      <B label={f.highlight} on={s.highlight} onClick={() => c().toggleHighlight().run()}><Icon name="highlight" size={18} /></B>
      <B label={f.link} on={s.link} onClick={setLink}><Icon name="link" size={18} /></B>
      <span className="fmt-sep" />
      <B label={f.bullet} on={s.bullet} onClick={() => c().toggleBulletList().run()}><Icon name="bulletList" size={18} /></B>
      <B label={f.ordered} on={s.ordered} onClick={() => c().toggleOrderedList().run()}><Icon name="orderedList" size={18} /></B>
      <B label={f.task} on={s.task} onClick={() => c().toggleTaskList().run()}><Icon name="taskList" size={18} /></B>
      <B label={f.quote} on={s.quote} onClick={() => c().toggleBlockquote().run()}><Icon name="quote" size={18} /></B>
      <B label={f.code} on={s.codeBlock} onClick={() => c().toggleCodeBlock().run()}><Icon name="code" size={18} /></B>
      <span className="fmt-sep" />
      <B label={f.alignRight} on={s.right} onClick={() => (s.right ? c().unsetTextAlign() : c().setTextAlign('right')).run()}><Icon name="alignRight" size={18} /></B>
      <B label={f.alignCenter} on={s.center} onClick={() => (s.center ? c().unsetTextAlign() : c().setTextAlign('center')).run()}><Icon name="alignCenter" size={18} /></B>
      <B label={f.alignLeft} on={s.left} onClick={() => (s.left ? c().unsetTextAlign() : c().setTextAlign('left')).run()}><Icon name="alignLeft" size={18} /></B>
      <B label={f.clear} onClick={() => c().unsetAllMarks().clearNodes().run()}><Icon name="clearFormat" size={18} /></B>
    </div>
  )
}
