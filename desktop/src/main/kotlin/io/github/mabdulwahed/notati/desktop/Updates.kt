package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.Loaded
import io.github.mabdulwahed.notati.data.download
import io.github.mabdulwahed.notati.data.string
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.awt.Desktop
import java.net.URI
import java.util.logging.Level
import java.util.logging.Logger

/** A version that can be had: where its installer is, and the page that says what is new. */
data class Release(val version: String, val file: String, val page: String)

private const val HOME = "https://github.com/mabdulwahed/Notati/"
private const val RELEASES = "https://api.github.com/repos/mabdulwahed/Notati/releases?per_page=30"
private val INSTALLER = Regex("""Notati-(\d+(?:\.\d+)+)\.exe""")

/** 0.10 is newer than 0.9. */
fun isNewer(one: String, than: String): Boolean {
    val (a, b) = listOf(one, than).map { v -> v.split('.').map { it.toIntOrNull() ?: 0 } }
    for (i in 0 until maxOf(a.size, b.size)) { val by = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }; if (by != 0) return by > 0 }
    return false
}

/** The newest for Windows. The phone's versions are on the same page, with numbers of their own, so only a file for Windows counts. */
fun newestIn(releases: String): Release? {
    var newest: Release? = null
    for (release in Json.parseToJsonElement(releases).jsonArray.map { it.jsonObject }) {
        if (release["draft"]?.toString() == "true" || release["prerelease"]?.toString() == "true") continue
        for (file in release["assets"]?.jsonArray.orEmpty().map { it.jsonObject }) {
            val version = INSTALLER.matchEntire(file.string("name").orEmpty())?.groupValues?.get(1) ?: continue
            val (at, page) = (file.string("browser_download_url") ?: continue) to (release.string("html_url") ?: continue)
            if (at.startsWith(HOME) && page.startsWith(HOME) && (newest == null || isNewer(version, newest.version))) newest = Release(version, at, page)
        }
    }
    return newest
}

/** Looks on GitHub for a newer version, once a day. It only tells: nothing is downloaded or installed by itself. */
@Stable
class Updates(private val prefs: Prefs, private val io: CoroutineDispatcher, val version: String = System.getProperty("jpackage.app-version") ?: "0", private val load: (String, Int) -> Loaded = { url, limit -> download(url, limit, "Notati") }) {
    enum class State { UNKNOWN, LOOKING, NEWEST, FAILED }
    var state by mutableStateOf(State.UNKNOWN)
        private set
    var newer by mutableStateOf<Release?>(null)
        private set
    /** What is told beside the folders: not a version that was put off. */
    val told get() = newer?.takeIf { prefs.tellVersions && it.version != prefs.versionLater }

    suspend fun look() {
        if (state == State.LOOKING) return
        state = State.LOOKING
        state = try {
            newer = withContext(io) { newestIn(load(RELEASES, 4_000_000).bytes.decodeToString()) }?.takeIf { isNewer(it.version, version) }
            State.NEWEST
        } catch (e: java.io.IOException) { Logger.getLogger("Updates").log(Level.INFO, "versions were not read: $e"); State.FAILED }
        catch (e: IllegalArgumentException) { Logger.getLogger("Updates").log(Level.WARNING, "versions were not understood", e); State.FAILED }
        finally { if (state == State.LOOKING) state = State.UNKNOWN }
    }

    /** Not while it runs from its source, which has no version. */
    suspend fun watch() { if (version == "0") return; delay(8_000); while (true) { if (prefs.tellVersions) look(); delay(if (state == State.FAILED) 3_600_000 else 86_400_000) } }
}

private fun Desk.browse(address: String) { runCatching { Desktop.getDesktop().browse(URI(address)) }.onFailure { say(words.say("no_browser")) } }

fun Desk.askUpdate(release: Release) = ask(Sheet(words.say("version_new", release.version)) {
    val c = LocalColors.current
    Words(t("version_new_what", updates.version), color = c.muted, lines = 6)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Button(t("version_get"), Modifier.weight(1f), "download") { closeSheet(); browse(release.file) }
        Button(t("version_later"), Modifier.weight(1f), back = c.field, front = c.text) { prefs.versionLater = release.version; closeSheet() }
    }
    Rows { PickRow("globe", t("version_page"), false) { browse(release.page) } }
})

@Composable
fun UpdateRows(desk: Desk) {
    val updates = desk.updates
    val c = LocalColors.current
    val newer = updates.newer
    if (newer != null) PickRow("download", t("version_new", newer.version), false) { desk.askUpdate(newer) }
    else PickRow("refresh_cw", t("version_look"), false, enabled = updates.state != Updates.State.LOOKING, hint = when (updates.state) {
        Updates.State.UNKNOWN -> null; Updates.State.LOOKING -> t("version_looking"); Updates.State.NEWEST -> t("version_newest"); Updates.State.FAILED -> t("version_failed")
    }) { desk.work { updates.look() } }
    Between()
    SwitchRow("bell", t("version_tell"), t("version_tell_what"), desk.prefs.tellVersions) { desk.prefs.tellVersions = it }
}
