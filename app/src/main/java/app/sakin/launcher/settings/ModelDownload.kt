package app.sakin.launcher.settings

import java.io.InputStream
import java.security.MessageDigest

/** The one model Sakin offers to download, and what it must look like when it has arrived. */
object ModelSpec {
    /** Pinned to one commit of the repo, so the bytes (and the SHA-256 below) can't change under a half-finished download. */
    const val COMMIT = "0cf3bf1bda4b23e529296ca85ea8ba97807e027c"
    const val URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$COMMIT/gemma-4-E2B-it.litertlm"
    const val FILE_NAME = "gemma-4-E2B-it.litertlm"
    /** Not `.litertlm`, so the engine never mistakes a half-downloaded file for a model. */
    const val PART_NAME = "$FILE_NAME.part"
    const val SIZE = 2_588_147_712L
    const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
    const val TITLE = "Gemma 4 E2B"

    /** A resume throws away this much of the end of the `.part` file: a guard against a tail that never reached the disk. */
    const val RESUME_TRIM = 4L * 1024 * 1024

    /** Attempts in a row that made no progress before the download gives up. */
    const val MAX_STALLS = 10

    /** Room to keep free on top of the bytes still to come (the rename needs none, but the phone needs air). */
    const val FREE_MARGIN = 100L * 1024 * 1024

    /** Free space needed to finish the download when [partBytes] are already on disk. */
    fun requiredFreeBytes(partBytes: Long): Long = (SIZE - partBytes.coerceIn(0, SIZE)) + FREE_MARGIN
}

/** Where the model is. The Settings card renders each one. */
sealed interface ModelState {
    data object NotInstalled : ModelState
    /** The disk has not been read yet (the first moments after the app starts). */
    data object Checking : ModelState
    /** [waiting] = no network right now; [retrying] = online but the last attempt failed and another is scheduled. Bytes are kept. */
    data class Downloading(val bytes: Long, val total: Long, val waiting: Boolean = false, val retrying: Boolean = false) : ModelState
    data class Paused(val bytes: Long, val total: Long) : ModelState
    /** All bytes are here; the checksum is being checked. */
    data object Verifying : ModelState
    data class Installed(val name: String, val size: Long) : ModelState
    /** [needBytes] > 0: failed for lack of space; the message stays until space has grown to that much, or it is dismissed. */
    data class Failed(val message: String, val needBytes: Long = 0) : ModelState
}

/** What happens to the model: pressed by the owner, or reported by the download worker or the disk scan. */
sealed interface ModelEvent {
    /** The owner pressed Download or Resume. */
    data class Start(val bytes: Long) : ModelEvent
    /** The worker began (or began again, after a restart or a network wait). */
    data class WorkerRunning(val bytes: Long) : ModelEvent
    data class Progress(val bytes: Long) : ModelEvent
    /** No network, or a retry is scheduled. */
    data class Waiting(val online: Boolean = false) : ModelEvent
    data object Pause : ModelEvent
    data object Cancel : ModelEvent
    /** Every byte has arrived. */
    data object Downloaded : ModelEvent
    data class Verified(val name: String, val size: Long) : ModelEvent
    data class Error(val message: String, val needBytes: Long = 0) : ModelEvent
    data object Deleted : ModelEvent
}

enum class WorkPhase { NONE, QUEUED, RUNNING }

object ModelReducer {
    /** The state when the app starts, from what is on disk and whether a download is still scheduled. */
    fun initial(installed: Pair<String, Long>?, partBytes: Long, work: WorkPhase, total: Long = ModelSpec.SIZE): ModelState = when {
        installed != null -> ModelState.Installed(installed.first, installed.second)
        work != WorkPhase.NONE && partBytes >= total -> ModelState.Verifying
        work != WorkPhase.NONE -> ModelState.Downloading(partBytes, total, waiting = work == WorkPhase.QUEUED)
        partBytes > 0 -> ModelState.Paused(partBytes.coerceAtMost(total), total)
        else -> ModelState.NotInstalled
    }

    /**
     * Pure. Late messages from a worker that was already paused or cancelled are ignored: [Progress] only counts while
     * Downloading, and the worker's own start message ([WorkerRunning]) is the only one that can wake a paused state.
     */
    fun reduce(s: ModelState, e: ModelEvent, total: Long = ModelSpec.SIZE): ModelState = when (e) {
        is ModelEvent.Start -> if (s is ModelState.Installed || s is ModelState.Verifying) s else ModelState.Downloading(e.bytes, total)
        is ModelEvent.WorkerRunning -> if (s is ModelState.Installed) s else ModelState.Downloading(e.bytes, total)
        is ModelEvent.Progress -> if (s is ModelState.Downloading) ModelState.Downloading(e.bytes, total) else s
        is ModelEvent.Waiting -> if (s is ModelState.Downloading) s.copy(waiting = !e.online, retrying = e.online) else s
        ModelEvent.Pause -> if (s is ModelState.Downloading) ModelState.Paused(s.bytes, s.total) else s
        ModelEvent.Cancel -> if (s is ModelState.Installed) s else ModelState.NotInstalled
        ModelEvent.Downloaded -> if (s is ModelState.Downloading) ModelState.Verifying else s
        is ModelEvent.Verified -> if (s is ModelState.Downloading || s is ModelState.Verifying) ModelState.Installed(e.name, e.size) else s
        is ModelEvent.Error -> if (s is ModelState.Installed || s is ModelState.NotInstalled) s else ModelState.Failed(e.message, e.needBytes)
        ModelEvent.Deleted -> ModelState.NotInstalled
    }
}

object Checksum {
    /** Lower-case hex SHA-256 of [input]; [onBytes] sees the running total so a caller can stop early (by throwing). */
    fun sha256Hex(input: InputStream, onBytes: (Long) -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            total += n
            onBytes(total)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Case-insensitive compare of two hex digests. */
    fun matches(actualHex: String, expectedHex: String = ModelSpec.SHA256) = actualHex.trim().equals(expectedHex.trim(), ignoreCase = true)
}

object Sizes {
    /** "1,114 MB" (decimal megabytes, like the download's own "2.6 GB"). */
    fun mb(bytes: Long): String = "%,d MB".format(bytes / 1_000_000)

    /** "2.6 GB", or "640 MB" under a gigabyte. */
    fun human(bytes: Long): String =
        if (bytes >= 1_000_000_000L) "%.1f GB".format(bytes / 1e9) else mb(bytes)

    fun percent(bytes: Long, total: Long): Int = if (total <= 0) 0 else (bytes * 100 / total).toInt().coerceIn(0, 100)
}
