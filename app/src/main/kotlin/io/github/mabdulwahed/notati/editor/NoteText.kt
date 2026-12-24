package io.github.mabdulwahed.notati.editor

import android.text.SpanWatcher
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher

/**
 * The shown text. After a letter is typed, Android tells the layout about every span behind it, since each moved by one, and the layout
 * measures the line of each again. In a long note that takes longer than typing. A span that only moved along changes no line,
 * so the layout is not told. (androidx.emoji2 wraps the same watcher, for its own spans.)
 */
class NoteText(text: CharSequence, private val onReplaced: (NoteText) -> Unit) : SpannableStringBuilder(text) {
    private var replacing = false
    private val wrappers: MutableList<Wrapper> get() = kept ?: ArrayList<Wrapper>().also { kept = it }
    private var kept: MutableList<Wrapper>? = null

    private inner class Wrapper(val inner: Any) : TextWatcher by (inner as TextWatcher), SpanWatcher {
        private val spans = inner as SpanWatcher
        override fun onSpanAdded(text: Spannable, what: Any, start: Int, end: Int) = spans.onSpanAdded(text, what, start, end)
        override fun onSpanRemoved(text: Spannable, what: Any, start: Int, end: Int) = spans.onSpanRemoved(text, what, start, end)
        override fun onSpanChanged(text: Spannable, what: Any, oldStart: Int, oldEnd: Int, start: Int, end: Int) {
            if (replacing && start - oldStart == end - oldEnd) return
            spans.onSpanChanged(text, what, oldStart, oldEnd, start, end)
        }
    }

    private fun wrapped(what: Any?) = if (what != null && isLayout(what)) wrappers.find { it.inner === what } ?: what else what
    private fun isLayout(what: Any) = what.javaClass.name == "android.text.DynamicLayout\$ChangeWatcher"

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
        val span = wrapped(what)
        // A span may be set by a listener of the change in `replace`. That one is told as always.
        val was = replacing
        replacing = false
        if (span != null && span === what && isLayout(what!!)) super.setSpan(Wrapper(what).also { wrappers += it }, start, end, flags)
        else super.setSpan(span, start, end, flags)
        replacing = was
    }

    override fun removeSpan(what: Any?) {
        val span = wrapped(what)
        super.removeSpan(span)
        if (span is Wrapper) wrappers -= span
    }

    override fun getSpanStart(what: Any?) = super.getSpanStart(wrapped(what))
    override fun getSpanEnd(what: Any?) = super.getSpanEnd(wrapped(what))
    override fun getSpanFlags(what: Any?) = super.getSpanFlags(wrapped(what))

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any?> getSpans(start: Int, end: Int, kind: Class<T>?): Array<T> {
        // The layout looks for watchers of its own kind, to take away the ones of a layout before it.
        if (kind == null || kind.name != "android.text.DynamicLayout\$ChangeWatcher") return super.getSpans(start, end, kind)
        val found = super.getSpans(start, end, Wrapper::class.java)
        return (java.lang.reflect.Array.newInstance(kind, found.size) as Array<T>).also { for (i in found.indices) it[i] = found[i].inner as T }
    }

    override fun replace(start: Int, end: Int, text: CharSequence?, from: Int, to: Int): SpannableStringBuilder {
        val was = replacing
        replacing = true
        try { super.replace(start, end, text, from, to) } finally { replacing = was }
        if (!was) onReplaced(this)
        return this
    }
}
