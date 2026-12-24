package io.github.mabdulwahed.notati.ui

import android.app.Activity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(app: AppState, onSaveBackup: () -> Unit, onOpenBackup: () -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    val prefs = app.prefs
    val look = prefs.text
    var licences by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(stringResource(R.string.app_title)) { app.back(Screen.Settings) }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 18.dp).navigationBarsPadding().padding(bottom = 24.dp)) {
            Text(stringResource(R.string.settings), Modifier.padding(vertical = 4.dp).semantics { heading() }, c.text, fontSize = 32.sp, fontWeight = FontWeight.Bold)

            GroupTitle(stringResource(R.string.appearance))
            CardColumn {
                PickRow(R.drawable.ic_smartphone, stringResource(R.string.as_phone), prefs.dark == null) { prefs.chooseDark(null) }
                Line()
                PickRow(R.drawable.ic_sun, stringResource(R.string.light), prefs.dark == false) { prefs.chooseDark(false) }
                Line()
                PickRow(R.drawable.ic_moon, stringResource(R.string.dark), prefs.dark == true) { prefs.chooseDark(true) }
            }

            GroupTitle(stringResource(R.string.language))
            CardColumn {
                // The page is made again in the other language, with everything where it was.
                fun speak(english: Boolean) { if (prefs.english != english) { prefs.chooseEnglish(english); (context as Activity).recreate() } }
                PickRow(null, stringResource(R.string.in_arabic), !prefs.english) { speak(false) }
                Line(16)
                PickRow(null, stringResource(R.string.in_english), prefs.english) { speak(true) }
            }

            GroupTitle(stringResource(R.string.font))
            CardColumn {
                FontRow(stringResource(R.string.phone_font), FontFamily.Default, !look.paired) { prefs.chooseText(look.copy(paired = false)) }
                Line(16)
                FontRow(stringResource(R.string.paired_font), PairedFonts, look.paired) { prefs.chooseText(look.copy(paired = true)) }
            }

            GroupTitle(stringResource(R.string.text_size))
            CardColumn {
                SizeRow(stringResource(R.string.arabic_size), stringResource(R.string.arabic_sample), look.arabic, TextDirection.Rtl) { prefs.chooseText(prefs.text.copy(arabic = it)) }
                Line(16)
                SizeRow(stringResource(R.string.english_size), stringResource(R.string.english_sample), look.english, TextDirection.Ltr) { prefs.chooseText(prefs.text.copy(english = it)) }
            }

            GroupTitle(stringResource(R.string.backup))
            CardColumn {
                MenuRow(R.drawable.ic_save, stringResource(R.string.backup_save), onClick = onSaveBackup)
                Line()
                MenuRow(R.drawable.ic_folder_open, stringResource(R.string.backup_open), onClick = onOpenBackup)
            }

            GroupTitle(stringResource(R.string.storage))
            val bytes = remember(app.store.notes) { app.store.notes.flatMap { it.attachments }.distinctBy { it.id }.sumOf { it.size } }
            var previews by remember { mutableLongStateOf(app.previews.size()) }
            CardColumn {
                if (bytes == 0L) InfoRow(R.drawable.ic_paperclip, stringResource(R.string.attachments_size), stringResource(R.string.no_attachments))
                else MenuRow(R.drawable.ic_paperclip, stringResource(R.string.attachments_size), value = sizeText(context, bytes), leads = true) { app.open(Screen.Files) }
                if (previews > 0) {
                    Line()
                    // They are read again from the pages when they are needed.
                    MenuRow(R.drawable.ic_globe, stringResource(R.string.clear_previews), value = sizeText(context, previews)) { app.previews.clear(); previews = 0 }
                }
            }

            GroupTitle(stringResource(R.string.about))
            CardColumn {
                InfoRow(R.drawable.ic_notebook_text, stringResource(R.string.version), remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() })
                Line()
                MenuRow(R.drawable.ic_type, stringResource(R.string.font_licences)) { licences = true }
            }
        }
    }
    if (licences) Sheet(stringResource(R.string.font_licences), { licences = false }) {
        val text = remember { context.resources.openRawResource(R.raw.font_licences).bufferedReader().use { it.readText() } }
        Text(text, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), c.muted, fontSize = 13.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
    }
}

@Composable
private fun Line(start: Int = 52) = HorizontalDivider(Modifier.padding(start = start.dp), color = LocalColors.current.line)

/** Something to know, not to press. */
@Composable
private fun InfoRow(icon: Int, text: String, value: String) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, c.accent, 22.dp)
        Text(text, Modifier.weight(1f), c.text, fontSize = 17.sp)
        Text(value, color = c.muted, fontSize = 16.sp)
    }
}

/** A font, shown in itself. */
@Composable
private fun FontRow(name: String, family: FontFamily, on: Boolean, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 64.dp).padding(16.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, color = c.text, fontSize = 17.sp, fontWeight = if (on) FontWeight.SemiBold else null, fontFamily = family)
            Text(stringResource(R.string.font_sample), color = c.muted, fontSize = 15.sp, fontFamily = family)
        }
        if (on) Glyph(R.drawable.ic_check, null, c.accent, 22.dp)
    }
}

/** The sample follows the finger. The page changes when it is let go, as a page that grows would move the slider away from under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SizeRow(name: String, sample: String, size: Int, direction: TextDirection, onChange: (Int) -> Unit) {
    val c = LocalColors.current
    var now by remember(size) { mutableFloatStateOf(size.toFloat()) }
    val percent = "${now.roundToInt()}%"
    val usual = LocalTextLook.current.size(LocalLayoutDirection.current == LayoutDirection.Rtl)
    Column(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 14.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), c.text, fontSize = 17.sp)
            if (size != 100) TextButton({ onChange(100) }) { Text(stringResource(R.string.usual_size), color = c.accent, fontSize = 15.sp) }
            Text(percent, color = c.muted, fontSize = 16.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
        }
        Slider(
            now, { now = it }, Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = percent }, onValueChangeFinished = { onChange(now.roundToInt()) },
            valueRange = TextLook.SIZES.first.toFloat()..TextLook.SIZES.last.toFloat(), steps = (TextLook.SIZES.last - TextLook.SIZES.first) / 5 - 1,
            colors = SliderDefaults.colors(thumbColor = c.fill, activeTrackColor = c.fill, inactiveTrackColor = c.line, activeTickColor = c.fill, inactiveTickColor = c.line),
        )
        // As large as in a note, whatever size this page has now.
        Text(sample, Modifier.fillMaxWidth(), c.text, fontSize = (17 * now / usual).sp, lineHeight = (26 * now / usual).sp, style = LocalTextStyle.current.copy(textDirection = direction, textAlign = if (direction == TextDirection.Ltr) TextAlign.Left else TextAlign.Right))
    }
}
