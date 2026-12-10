package app.sakin.launcher.voice

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Plays one Recording at a time (Inbox replay). */
object RecordingPlayer {
    private var player: MediaPlayer? = null

    /** The path currently playing, for the play/stop icon. */
    var playing by mutableStateOf<String?>(null)
        private set

    /** Toggles playback of [path]. Returns false if the file has already been cleaned up. */
    fun toggle(context: Context, path: String): Boolean {
        if (playing == path) { stop(); return true }
        stop()
        val file = Recorder.resolve(context, path) ?: return false
        return runCatching {
            val p = MediaPlayer()
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stop() }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepare(); p.start()
            player = p; playing = path
        }.isSuccess
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null; playing = null
    }
}
