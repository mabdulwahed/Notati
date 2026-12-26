package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.roundToInt

/** The parts of the settings, in place of the list of notes. */
@Composable
fun SettingsList(desk: Desk, width: Dp) {
    val c = LocalColors.current
    Column(Modifier.width(width).fillMaxHeight().background(c.page).padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        Words(t("settings"), Modifier.padding(bottom = 10.dp), size = 23, weight = FontWeight.Bold)
        for (s in Part.entries) {
            val on = s == desk.section
            Row(Modifier.fillMaxWidth().hovered(RoundedCornerShape(10.dp), if (on) c.soft else Color.Transparent).mouse(t(s.title), on = on) { _, _ -> desk.section = s }.heightIn(min = 44.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Glyph(s.icon, c.accent)
                Words(t(s.title), weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun SettingsPage(desk: Desk, modifier: Modifier, folder: File?, onOpenFolder: () -> Unit) {
    val c = LocalColors.current
    val prefs = desk.prefs
    Column(modifier.fillMaxHeight().background(c.page).verticalScroll(rememberScrollState()).padding(24.dp, 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
            when (desk.section) {
                Part.ACCOUNT -> desk.sync?.let { AccountPart(desk, it) }
                Part.STORAGE -> StoragePart(desk, folder)
                Part.LOCK -> LockPart(desk)
                Part.BACKUP -> BackupPart(desk)
                Part.LOOK -> {
                    Group(t("appearance")) {
                        PickRow("monitor", t("as_phone"), prefs.dark == null) { prefs.dark = null }; Between()
                        PickRow("sun", t("light"), prefs.dark == false) { prefs.dark = false }; Between()
                        PickRow("moon", t("dark"), prefs.dark == true) { prefs.dark = true }
                    }
                    Group(t("language")) {
                        PickRow(null, t("in_arabic"), !prefs.english) { prefs.english = false }; Between()
                        PickRow(null, t("in_english"), prefs.english) { prefs.english = true }
                    }
                }
                Part.FONT -> {
                    val look = prefs.text
                    Group(t("font")) { for (paired in listOf(false, true)) {
                        if (paired) Between()
                        val letters = LocalLetters.current
                        CompositionLocalProvider(LocalLetters provides letters.copy(look = look.copy(paired = paired))) {
                            PickRow(null, t(if (paired) "paired_font" else "phone_font"), look.paired == paired, hint = t("font_sample")) { prefs.text = look.copy(paired = paired) }
                        }
                    } }
                    Group(t("text_size")) {
                        SizeRow(t("arabic_size"), t("arabic_sample"), look.arabic) { prefs.text = look.copy(arabic = it) }; Between()
                        SizeRow(t("english_size"), t("english_sample"), look.english) { prefs.text = look.copy(english = it) }
                    }
                }
                Part.START -> {
                    Group(t("start_with")) { Start.entries.forEachIndexed { i, s -> if (i > 0) Between(); PickRow(s.icon, t(s.label), prefs.start == s) { prefs.start = s } } }
                    val now = desk.store.folders.find { it.id == prefs.newFolder }
                    Group(t("new_notes_in")) {
                        PickRow(now?.let { folderIcon(it.icon) } ?: desk.inboxIcon, now?.name ?: desk.inboxName, false, end = { Glyph(if (LocalTongue.current.rtl) "chevron_left" else "chevron_right", c.muted, 17.dp) }) {
                            desk.ask(Sheet(desk.words.say("new_notes_in")) { FolderRows(desk, setOf(now?.id)) { prefs.newFolder = it; desk.closeSheet() } })
                        }
                    }
                }
                Part.ABOUT -> {
                    Group(t("about")) {
                        InfoRow("notebook_text", t("version"), desk.updates.version); Between()
                        UpdateRows(desk); Between()
                        PickRow("hard_drive", t("data_folder"), false, hint = folder?.path, onClick = onOpenFolder)
                    }
                    Group("") { PickRow("keyboard", t("keys"), false, hint = Act.KEYS.keys) { desk.askKeys() } }
                    var licences by remember { mutableStateOf(false) }
                    Group("") { PickRow("type", t("font_licences"), false) { licences = !licences } }
                    if (licences) Words(remember { Desk::class.java.getResourceAsStream("/font_licences.txt")!!.use { it.readBytes().decodeToString() } }, Modifier.fillMaxWidth().padding(10.dp), c.muted, 13, lines = Int.MAX_VALUE)
                }
                null -> Unit
            }
        }
    }
}

@Composable
fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (title.isEmpty()) Spacer(Modifier.height(12.dp)) else GroupTitle(title, modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 14.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LocalColors.current.card).padding(8.dp), content = content)
}
@Composable
fun Between() = Divider(Modifier.padding(horizontal = 10.dp, vertical = 2.dp))

@Composable
fun InfoRow(icon: String, name: String, value: String) = Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Glyph(icon, LocalColors.current.accent)
    Words(name, Modifier.weight(1f))
    Words(value, color = LocalColors.current.muted)
}

/** The size changes when the mouse is let go, or this row would move from under it. */
@Composable
private fun SizeRow(name: String, sample: String, size: Int, onChange: (Int) -> Unit) = Column(Modifier.padding(10.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
    val c = LocalColors.current
    var now by remember(size) { mutableIntStateOf(size) }
    val change by rememberUpdatedState(onChange)
    val rtl = LocalTongue.current.rtl
    Row(verticalAlignment = Alignment.CenterVertically) {
        Words(name, Modifier.weight(1f))
        if (now != 100) Words(t("usual_size"), Modifier.hovered(RoundedCornerShape(8.dp)).press(t("usual_size") + " " + name) { change(100) }.padding(8.dp, 4.dp), c.accent, 14)
        Words("\u2066$now%\u2069", color = c.muted)
    }
    val sizes = TextLook.SIZES
    Canvas(Modifier.fillMaxWidth().height(28.dp).semantics {
        contentDescription = name; progressBarRangeInfo = ProgressBarRangeInfo(now.toFloat(), sizes.first.toFloat()..sizes.last.toFloat()); setProgress { change(it.roundToInt().coerceIn(sizes)); true }
    }.pointerInput(rtl) {
        fun at(x: Float) { val part = (x / this.size.width).coerceIn(0f, 1f).let { if (rtl) 1 - it else it }; now = ((sizes.first + part * (sizes.last - sizes.first)) / 5).roundToInt() * 5 }
        awaitPointerEventScope { while (true) {
            val e = awaitPointerEvent().changes.first()
            if (e.pressed) { at(e.position.x); e.consume() } else if (e.previousPressed) change(now)
        } }
    }) {
        val part = (now - sizes.first).toFloat() / (sizes.last - sizes.first)
        val (high, x) = 9.dp.toPx() to this.size.width * if (rtl) 1 - part else part
        val top = (this.size.height - high) / 2
        val round = CornerRadius(high / 2)
        drawRoundRect(c.field, Offset(0f, top), Size(this.size.width, high), round)
        if (rtl) drawRoundRect(c.fill, Offset(x, top), Size(this.size.width - x, high), round) else drawRoundRect(c.fill, Offset(0f, top), Size(x, high), round)
        drawRoundRect(c.card, Offset(x - 7.dp.toPx(), 0f), Size(14.dp.toPx(), this.size.height))
        drawRoundRect(c.fill, Offset(x - 2.dp.toPx(), 2.dp.toPx()), Size(4.dp.toPx(), this.size.height - 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    }
    val letters = LocalLetters.current
    Words(sample, Modifier.fillMaxWidth(), size = (17f * now / letters.look.size(letters.rtl)).roundToInt(), lines = 2)
}
