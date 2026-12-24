package io.github.mabdulwahed.notati.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Plays one sound file at a time. */
class Player(private val context: Context) {
    /** The file that is played or was paused, or null. */
    var id by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** In milliseconds. */
    var position by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(0)
        private set
    private var player: MediaPlayer? = null

    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val manager = context.getSystemService(AudioManager::class.java)
    /** Another app plays, or a call comes in. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(sound).setOnAudioFocusChangeListener { if (it < 0) pause() }.build()
    /** The headphones were taken out: nobody wants the rest on the loudspeaker. */
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = pause() }
    private var listening = false

    /** Returns false if the phone can't play the file. */
    fun toggle(id: String, file: File): Boolean {
        if (this.id == id) { if (playing) pause() else play(); return true }
        stop()
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(sound)
            next.setDataSource(file.path)
            next.prepare()
        } catch (_: Exception) { next.release(); return false }
        next.setOnCompletionListener { pause(); next.seekTo(0); position = 0 }
        next.setOnErrorListener { _, _, _ -> stop(); true }
        player = next; this.id = id; length = next.duration; position = 0
        play()
        return true
    }

    private fun play() {
        val p = player ?: return
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        p.start(); playing = true
        if (!listening) { context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_NOT_EXPORTED); listening = true }
    }

    fun pause() {
        if (!playing) return
        player?.let { if (it.isPlaying) it.pause(); position = it.currentPosition }
        playing = false
        manager.abandonAudioFocusRequest(focus)
        if (listening) { context.unregisterReceiver(unplugged); listening = false }
    }

    fun stop() {
        pause()
        player?.release(); player = null; id = null
    }

    fun seek(to: Int) { player?.seekTo(to); position = to }
    /** Reads how far it is, which the player does not tell by itself. */
    fun follow() { if (playing) player?.let { position = it.currentPosition } }
}
