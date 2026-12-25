package io.github.mabdulwahed.notati.data

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.RandomAccessFile

/** What writes the sound to a file. Tests put another in its place. */
interface Tape {
    fun start(to: File, onFailure: () -> Unit)
    fun pause()
    fun resume()
    /** Throws if nothing was recorded. */
    fun stop()
    /** How loud it is now, from 0 to 1. */
    fun loudness(): Float
}

class Microphone(private val context: Context) : Tape {
    private var recorder: MediaRecorder? = null
    override fun start(to: File, onFailure: () -> Unit) {
        recorder = MediaRecorder(context).apply {
            try {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS) // can be played as far as it came, if the app is closed meanwhile
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1); setAudioSamplingRate(44_100); setAudioEncodingBitRate(96_000) // about 0.7 MB a minute
                setOutputFile(to)
                setOnErrorListener { _, _, _ -> onFailure() }
                prepare(); start()
            } catch (e: Exception) { release(); throw e }
        }
    }
    override fun pause() { recorder?.pause() }
    override fun resume() { recorder?.resume() }
    override fun stop() { val r = recorder ?: return; recorder = null; try { r.stop() } finally { r.release() } }
    override fun loudness() = runCatching { (recorder?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f)
}

/** The one recording there can be. It belongs to a note, and goes on when the note's page is not shown. */
class Recorder(private val folder: File, private val store: Store, internal var tape: Tape, private val onChange: (Boolean) -> Unit) {
    /** The note that is recorded for, or null. */
    var noteId by mutableStateOf<String?>(null)
        private set
    var paused by mutableStateOf(false)
        private set
    private var before = 0L
    private var since = 0L
    private var name = ""
    private val file get() = File(folder, "recording.aac")
    /** What the recording is of, for the next start if the app is closed meanwhile. */
    private val about get() = File(folder, "recording.json")

    /** Takes the recording if its note is open. The open page would write over a note that is changed behind it. */
    var intoOpenNote: ((String, Attachment) -> Boolean)? = null

    fun elapsed() = before + if (noteId == null || paused) 0 else SystemClock.elapsedRealtime() - since
    fun loudness() = if (paused) 0f else tape.loudness()

    /** Returns whether it started. `name` is what the recording is called in the note. */
    fun start(note: String, name: String): Boolean {
        if (noteId != null) return false
        folder.mkdirs(); file.delete()
        if (runCatching { about.writeText(buildJsonObject { put("note", note); put("name", name) }.toString()); tape.start(file) { finish() } }.isFailure) { about.delete(); return false }
        this.name = name; before = 0; since = SystemClock.elapsedRealtime(); paused = false; noteId = note
        onChange(true)
        return true
    }

    fun togglePause() {
        if (noteId == null) return
        val now = elapsed()
        if (runCatching { if (paused) tape.resume() else tape.pause() }.isFailure) return
        before = now; since = SystemClock.elapsedRealtime(); paused = !paused
    }

    /** Ends it and puts it in its note. Returns false if there is nothing to keep. */
    fun finish(): Boolean {
        val note = noteId ?: return true
        val length = elapsed()
        val good = end()
        if (!good || !file.exists() || file.length() == 0L) { file.delete(); return false }
        return put(note, store.adopt(file, name, "audio/aac", mapOf("duration" to JsonPrimitive(length))))
    }

    private fun put(note: String, att: Attachment): Boolean {
        if (intoOpenNote?.invoke(note, att) == true) return true
        val at = store.note(note)
        if (at == null) store.deleteFiles(listOf(att)) else store.save(at.copy(attachments = at.attachments + att))
        return at != null
    }

    /** Puts a recording that was cut off, as when the phone closed the app, in its note. Returns whether there was one. */
    suspend fun recover(): Boolean {
        if (noteId != null || !about.exists()) return false
        val cut = File(folder, "cut-off.aac")
        val (note, name) = runCatching { Json.parseToJsonElement(about.readText()).jsonObject.let { it.string("note")!! to it.string("name")!! } }.getOrNull() ?: (newKey() to file.name)
        // Another recording may start while this one is looked through.
        val there = file.renameTo(cut)
        about.delete()
        if (!there) return false
        val length = withContext(Dispatchers.IO) { runCatching { wholeAac(cut) }.getOrDefault(0) }
        if (length == 0L) { cut.delete(); return false }
        val att = store.adopt(cut, name, "audio/aac", mapOf("duration" to JsonPrimitive(length)))
        if (store.note(note) != null) return put(note, att)
        store.save(Note(title = name.substringBeforeLast('.'), attachments = listOf(att)))
        return true
    }

    fun cancel() { if (noteId != null) { end(); file.delete() } }

    private fun end(): Boolean {
        noteId = null; paused = false
        about.delete()
        return runCatching { tape.stop() }.isSuccess.also { onChange(false) }
    }
}

private val RATES = listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)

/** Cuts what follows the last whole piece of an AAC file, and returns how many milliseconds are left. Each piece says how long it is. */
internal fun wholeAac(file: File): Long = RandomAccessFile(file, "rw").use { f ->
    val size = f.length()
    val head = ByteArray(7)
    var at = 0L
    var micros = 0L
    while (at + head.size <= size) {
        f.seek(at); f.readFully(head)
        fun byte(i: Int) = head[i].toInt() and 0xff
        val length = (byte(3) and 3 shl 11) or (byte(4) shl 3) or (byte(5) shr 5)
        val rate = RATES.getOrNull(byte(2) shr 2 and 15)
        if (byte(0) != 0xff || byte(1) and 0xf6 != 0xf0 || rate == null || length < head.size || at + length > size) break
        at += length
        micros += 1024 * 1_000_000L / rate
    }
    f.setLength(at)
    micros / 1000
}
