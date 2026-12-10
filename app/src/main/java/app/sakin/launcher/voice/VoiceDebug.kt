package app.sakin.launcher.voice

import android.content.Context
import android.util.Log
import app.sakin.launcher.expenses.GemmaEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** Debug hook (see MainActivity `bench_voice`): runs test WAVs through [VoiceToItems] and logs items + latency. */
object VoiceDebug {
    private const val TAG = "SakinVoice"

    fun run(context: Context, wavArg: String?) {
        val app = context.applicationContext
        // Belt and braces: the caller already checks this, but a release build must never run the hook.
        if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        CoroutineScope(Dispatchers.Default).launch {
            val dir = File(app.getExternalFilesDir(null), "voice_test")
            val files = if (wavArg != null) listOf(File(wavArg).let { if (it.isAbsolute) it else File(dir, wavArg) })
            else dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
            val gemma = GemmaEngine(app)
            for (f in files) {
                val t0 = System.currentTimeMillis()
                try {
                    var ready = 0L
                    val items = VoiceToItems.convert(gemma, f, null, onModelReady = { ready = System.currentTimeMillis() - t0 })
                    Log.i(TAG, "${f.name}: load $ready ms, total ${System.currentTimeMillis() - t0} ms, ${items.size} item(s)")
                    items.forEach { Log.i(TAG, "  ${f.name} -> ${it.item.kind} due=${it.item.dueAt} phrase=${it.timePhrase} | ${it.item.text}") }
                } catch (t: Throwable) {
                    Log.e(TAG, "${f.name} FAILED after ${System.currentTimeMillis() - t0} ms", t)
                }
            }
            Log.i(TAG, "bench_voice done")
        }
    }
}
