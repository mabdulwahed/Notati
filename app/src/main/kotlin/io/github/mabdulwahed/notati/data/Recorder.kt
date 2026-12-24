package io.github.mabdulwahed.notati.data

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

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
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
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
    private val file get() = File(folder, "recording.m4a")

    /** Takes the recording if its note is open. The open page would write over a note that is changed behind it. */
    var intoOpenNote: ((String, Attachment) -> Boolean)? = null

    fun elapsed() = before + if (noteId == null || paused) 0 else SystemClock.elapsedRealtime() - since
    fun loudness() = if (paused) 0f else tape.loudness()

    /** Returns whether it started. `name` is what the recording is called in the note. */
    fun start(note: String, name: String): Boolean {
        if (noteId != null) return false
        folder.mkdirs(); file.delete()
        if (runCatching { tape.start(file) { finish() } }.isFailure) return false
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
        val att = store.adopt(file, name, "audio/mp4", mapOf("duration" to JsonPrimitive(length)))
        if (intoOpenNote?.invoke(note, att) == true) return true
        val at = store.note(note)
        if (at == null) store.deleteFiles(listOf(att)) else store.save(at.copy(attachments = at.attachments + att))
        return at != null
    }

    fun cancel() { if (noteId != null) { end(); file.delete() } }

    private fun end(): Boolean {
        noteId = null; paused = false
        return runCatching { tape.stop() }.isSuccess.also { onChange(false) }
    }
}
