package io.github.mabdulwahed.notati.text

/** What the toolbar shows about the place of the cursor. */
data class EditorState(
    val styles: Set<Style> = emptySet(),
    val list: ListKind? = null,
    val heading: Int = 0,
    val quote: Boolean = false,
    val code: Boolean = false,
    val section: Boolean = false,
    val align: String? = null,
    val link: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)
