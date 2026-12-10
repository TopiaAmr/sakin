package app.sakin.launcher.voice

import app.sakin.launcher.items.ItemKind
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceJsonTest {
    @Test fun parsesCompactArray() {
        val p = VoiceJson.parse("""[{"kind":"TASK","text":"Call Ahmed","time_phrase":"tomorrow at 5"},{"kind":"NOTE","text":"فكرة: نعمل تطبيق","time_phrase":null}]""")!!
        assertEquals(2, p.size)
        assertEquals(ItemKind.TASK, p[0].kind); assertEquals("tomorrow at 5", p[0].timePhrase)
        assertEquals("فكرة: نعمل تطبيق", p[1].text); assertNull(p[1].timePhrase)
    }

    @Test fun stripsFencesAndDedupes() {
        val p = VoiceJson.parse("```json\n[{\"kind\":\"NOTE\",\"text\":\"a\"},{\"kind\":\"NOTE\",\"text\":\"A\"}]\n```")!!
        assertEquals(1, p.size)
    }

    @Test fun garbageIsNull() {
        assertNull(VoiceJson.parse("Sure! here you go"))
        assertNull(VoiceJson.parse("[{\"kind\":\"NOTE\",\"text\":\"cut off"))
    }

    @Test fun emptyArrayMeansNothingSaid() = assertEquals(0, VoiceJson.parse("[]")!!.size)

    @Test fun timeComesFromTimeParser() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val parsed = VoiceJson.parse("""[{"kind":"NOTE","text":"Call Ahmed","time_phrase":"tomorrow at 5pm"}]""")!!
        val items = VoiceJson.toItems(parsed, now, "recordings/x.wav", zone)
        assertEquals(ItemKind.TASK, items[0].item.kind)
        assertNotNull(items[0].item.dueAt)
        assertEquals("recordings/x.wav", items[0].item.recordingPath)
    }

    @Test fun contentIsAnAliasForText() {
        val p = VoiceJson.parse("""[{"kind":"NOTE","content":"buy milk"}]""")!!
        assertEquals("buy milk", p[0].text)
    }

    @Test fun nonEmptyArrayWithNothingUsableIsNull() {
        assertNull(VoiceJson.parse("""[{"foo":"bar"},{"text":"  "}]"""))
        assertNull(VoiceJson.parse("""[1,2]"""))
    }

    @Test fun timePhraseMakesATaskWithoutKind() {
        val p = VoiceJson.parse("""[{"text":"Call Ahmed","time_phrase":"tomorrow at 5"}]""")!!
        assertEquals(ItemKind.TASK, p[0].kind)
    }
}
