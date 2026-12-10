package app.sakin.launcher.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Plays one Recording at a time (Inbox replay). */
object RecordingPlayer {
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var audio: AudioManager? = null

    /** The path currently playing, for the play/stop icon. */
    var playing by mutableStateOf<String?>(null)
        private set

    /** Toggles playback of [path]. Returns false if the file has already been cleaned up or can't be played. */
    fun toggle(context: Context, path: String): Boolean {
        if (playing == path) { stop(); return true }
        stop()
        val file = Recorder.resolve(context, path) ?: return false
        val p = MediaPlayer()
        return try {
            val am = context.applicationContext.getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { change -> if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }
                .build()
            p.setAudioAttributes(attrs)
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stop() }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepare()
            if (am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { p.release(); return false }
            audio = am; focus = req
            p.start()
            player = p; playing = path
            true
        } catch (_: Throwable) {
            runCatching { p.release() }
            false
        }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        focus?.let { f -> audio?.abandonAudioFocusRequest(f) }
        player = null; playing = null; focus = null
    }
}
