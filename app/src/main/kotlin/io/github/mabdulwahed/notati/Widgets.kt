package io.github.mabdulwahed.notati

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.contentsOf
import io.github.mabdulwahed.notati.ui.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the app is to do as soon as it is open. The names are those of the intents. */
enum class Wish(val icon: Int, val label: Int) {
    WRITE(R.drawable.ic_square_pen, R.string.new_note), DRAW(R.drawable.ic_signature, R.string.draw), RECORD(R.drawable.ic_mic, R.string.attach_record), SCAN(R.drawable.ic_scan_line, R.string.attach_scan);

    companion object {
        private const val PREFIX = "io.github.mabdulwahed.notati."
        const val NOTE = "note"
        fun of(intent: Intent?) = entries.find { PREFIX + it.name == intent?.action }
        fun intent(context: Context, wish: Wish?) = Intent(context, NotatiActivity::class.java).setAction(PREFIX + (wish?.name ?: "OPEN")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Four buttons on the home screen. */
class ButtonsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, buttons(context.applicationContext as App))
}

/** The notes that were edited last. */
class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as App
        val pending = goAsync()
        MainScope().launch {
            // The app may have been started just for this.
            withTimeoutOrNull(8000) { while (!app.store.loaded) delay(50) }
            if (app.store.loaded) manager.updateAppWidget(ids, notes(app))
            pending?.finish()
        }
    }
}

/** Shows on the widgets what changed. They are seen only when the app is not. */
fun App.refreshWidgets() {
    if (!store.loaded) return
    val manager = AppWidgetManager.getInstance(this) ?: return
    fun ids(of: Class<*>) = manager.getAppWidgetIds(ComponentName(this, of))
    ids(ButtonsWidget::class.java).let { if (it.isNotEmpty()) manager.updateAppWidget(it, buttons(this)) }
    ids(NotesWidget::class.java).let { if (it.isNotEmpty()) manager.updateAppWidget(it, notes(this)) }
}

private const val MOST = 20

/** In the language and the colours of the app. Without a choice of light or dark, the home screen's. */
private class Dress(app: App) {
    val words = app.inAppLanguage(app.prefs.english)
    val side = if (app.prefs.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
    private val day = if (app.prefs.dark == true) Dark else Light
    private val night = if (app.prefs.dark == false) Light else Dark
    fun RemoteViews.text(id: Int, color: (Colors) -> androidx.compose.ui.graphics.Color) = setColorInt(id, "setTextColor", color(day).toArgb(), color(night).toArgb())
    fun RemoteViews.icon(id: Int, color: (Colors) -> androidx.compose.ui.graphics.Color) = setColorInt(id, "setColorFilter", color(day).toArgb(), color(night).toArgb())
    fun RemoteViews.back(id: Int, color: (Colors) -> androidx.compose.ui.graphics.Color) = setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color(day).toArgb()), ColorStateList.valueOf(color(night).toArgb()))
}

private fun press(app: App, wish: Wish?) = PendingIntent.getActivity(app, 0, Wish.intent(app, wish), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal fun buttons(app: App) = RemoteViews(app.packageName, R.layout.widget_buttons).apply {
    with(Dress(app)) {
        setInt(R.id.widget, "setLayoutDirection", side)
        back(R.id.widget) { it.page }
        for ((wish, id) in Wish.entries.zip(listOf(R.id.write, R.id.draw, R.id.record, R.id.scan))) {
            val first = wish == Wish.WRITE
            back(id) { if (first) it.fill else it.card }
            icon(id) { if (first) it.onFill else it.accent }
            setContentDescription(id, words.getString(wish.label))
            setOnClickPendingIntent(id, press(app, wish))
        }
    }
}

/** The last notes, but not those of locked folders. None while the whole app has a lock. */
internal fun widgetNotes(app: App): List<Note> {
    if (app.prefs.lockApp) return emptyList()
    val locked = app.lock.locked(app.store.folders)
    return app.store.notes.filter { !it.trashed && !it.archived && it.folderId !in locked }.sortedByDescending { it.updatedAt }.take(MOST)
}

internal fun notes(app: App) = RemoteViews(app.packageName, R.layout.widget_notes).apply {
    with(Dress(app)) {
        setInt(R.id.widget, "setLayoutDirection", side)
        back(R.id.widget) { it.card }
        text(R.id.title) { it.accent }; icon(R.id.write) { it.accent }; text(R.id.empty) { it.muted }
        setTextViewText(R.id.title, words.getString(R.string.widget_notes))
        setTextViewText(R.id.empty, words.getString(if (app.prefs.lockApp) R.string.app_locked else R.string.empty_all))
        setContentDescription(R.id.write, words.getString(R.string.new_note))
        setOnClickPendingIntent(R.id.write, press(app, Wish.WRITE))
        for (id in listOf(R.id.title, R.id.empty)) setOnClickPendingIntent(id, press(app, null))
        val folders = app.store.folders.associateBy { it.id }
        val rows = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
        for ((i, note) in widgetNotes(app).withIndex()) rows.addItem(i.toLong(), RemoteViews(app.packageName, R.layout.widget_note).apply {
            val contents = contentsOf(words.named(app.store, note, app.lock.locked(app.store.folders)))
            setInt(R.id.row, "setLayoutDirection", side)
            setTextViewText(R.id.name, contents.title.ifEmpty { contents.text.take(80) }.ifEmpty { note.attachments.firstOrNull()?.name ?: words.getString(R.string.untitled) })
            setTextViewText(R.id.about, listOfNotNull(dateText(words, note.updatedAt, true), folders[note.folderId]?.name).joinToString(" · "))
            text(R.id.name) { it.text }; text(R.id.about) { it.muted }; back(R.id.line) { it.line }
            setViewVisibility(R.id.line, if (i == 0) View.INVISIBLE else View.VISIBLE)
            setOnClickFillInIntent(R.id.row, Intent().putExtra(Wish.NOTE, note.id))
        })
        setRemoteAdapter(R.id.list, rows.build())
        setEmptyView(R.id.list, R.id.empty)
        // Each row fills in which note it is, so this one is open to change. It names the app's own page.
        setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(app, 1, Wish.intent(app, null), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
}
