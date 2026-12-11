package app.sakin.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ModelDownloadTest {
    private val total = ModelSpec.SIZE
    private fun run(s: ModelState, vararg e: ModelEvent) = e.fold(s) { acc, ev -> ModelReducer.reduce(acc, ev) }

    @Test fun happyPath() {
        val s = run(ModelState.NotInstalled, ModelEvent.Start(0), ModelEvent.Progress(500), ModelEvent.Progress(total),
            ModelEvent.Downloaded, ModelEvent.Verified("m.litertlm", total))
        assertEquals(ModelState.Installed("m.litertlm", total), s)
    }

    @Test fun pauseKeepsBytesAndResumeContinues() {
        val paused = run(ModelState.NotInstalled, ModelEvent.Start(0), ModelEvent.Progress(700), ModelEvent.Pause)
        assertEquals(ModelState.Paused(700, total), paused)
        assertEquals(ModelState.Downloading(700, total), run(paused, ModelEvent.Start(700)))
    }

    @Test fun lateProgressAfterPauseOrCancelIsIgnored() {
        val paused = ModelState.Paused(700, total)
        assertEquals(paused, run(paused, ModelEvent.Progress(900)))
        assertEquals(ModelState.NotInstalled, run(paused, ModelEvent.Cancel, ModelEvent.Progress(900), ModelEvent.Pause))
    }

    @Test fun workerStartWakesAPausedStateAfterARestart() {
        assertEquals(ModelState.Downloading(100, total), run(ModelState.Paused(100, total), ModelEvent.WorkerRunning(100)))
    }

    @Test fun waitingAndErrors() {
        val d = run(ModelState.NotInstalled, ModelEvent.Start(0), ModelEvent.Waiting())
        assertEquals(ModelState.Downloading(0, total, waiting = true), d)
        assertEquals(ModelState.Downloading(5, total), run(d, ModelEvent.Progress(5))) // progress clears "waiting"
        assertEquals(ModelState.Failed("x"), run(d, ModelEvent.Error("x")))
        assertEquals(ModelState.Downloading(0, total), run(ModelState.Failed("x"), ModelEvent.Start(0)))
    }

    @Test fun installedIsNotDisturbed() {
        val i = ModelState.Installed("m", 1)
        assertEquals(i, run(i, ModelEvent.Progress(1), ModelEvent.Pause, ModelEvent.Error("x"), ModelEvent.Cancel, ModelEvent.Start(0)))
        assertEquals(ModelState.NotInstalled, run(i, ModelEvent.Deleted))
    }

    @Test fun initialFromDiskAndWork() {
        assertEquals(ModelState.Installed("m", 9), ModelReducer.initial("m" to 9L, 5, WorkPhase.RUNNING))
        assertEquals(ModelState.NotInstalled, ModelReducer.initial(null, 0, WorkPhase.NONE))
        assertEquals(ModelState.Paused(100, total), ModelReducer.initial(null, 100, WorkPhase.NONE))
        assertEquals(ModelState.Downloading(100, total), ModelReducer.initial(null, 100, WorkPhase.RUNNING))
        assertEquals(ModelState.Downloading(100, total, waiting = true), ModelReducer.initial(null, 100, WorkPhase.QUEUED))
        assertEquals(ModelState.Verifying, ModelReducer.initial(null, total, WorkPhase.RUNNING))
    }

    @Test fun sha256KnownAnswersAndMatching() {
        val abc = Checksum.sha256Hex(ByteArrayInputStream("abc".toByteArray()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", abc)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Checksum.sha256Hex(ByteArrayInputStream(ByteArray(0))))
        assertTrue(Checksum.matches(abc.uppercase(), abc))
        assertFalse(Checksum.matches(abc, ModelSpec.SHA256))
        assertEquals(64, ModelSpec.SHA256.length)
    }

    @Test fun checksumReportsBytes() {
        var seen = 0L
        Checksum.sha256Hex(ByteArrayInputStream(ByteArray(3_000_000))) { seen = it }
        assertEquals(3_000_000L, seen)
    }

    @Test fun partFileNeverLooksLikeAModel() {
        assertFalse(ModelSpec.PART_NAME.endsWith(".litertlm"))
        assertTrue(ModelSpec.FILE_NAME.endsWith(".litertlm"))
    }

    @Test fun freeSpaceNeededShrinksAsTheFileGrows() {
        assertEquals(ModelSpec.SIZE + ModelSpec.FREE_MARGIN, ModelSpec.requiredFreeBytes(0))
        assertEquals(ModelSpec.FREE_MARGIN, ModelSpec.requiredFreeBytes(ModelSpec.SIZE))
        assertTrue(ModelSpec.requiredFreeBytes(0) in 2_650_000_000L..2_800_000_000L) // "about 2.7 GB"
    }

    @Test fun sizes() {
        assertEquals(50, Sizes.percent(1_000, 2_000))
        assertEquals(0, Sizes.percent(5, 0))
        assertEquals("2.6 GB", Sizes.human(ModelSpec.SIZE))
    }
}
