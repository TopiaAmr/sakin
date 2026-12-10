package app.sakin.launcher.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SkyWordsTest {
    @Test fun parsesAndLimits() {
        assertEquals(listOf("Topia", "Asia"), SkyWords.parse("Topia Asia"))
        assertEquals(listOf("a", "b", "c"), SkyWords.parse("a, b | c d"))
        assertEquals(listOf("abcdefghij"), SkyWords.parse("abcdefghijklmnop"))
        assertEquals(emptyList<String>(), SkyWords.parse("  , | "))
    }

    @Test fun storedFormatAndDefault() {
        assertEquals("Topia|Asia", SkyWords.encode(SkyWords.parse("Topia Asia")))
        assertEquals("Topia Asia", SkyWords.display(null))
        assertEquals("Hi", SkyWords.display("Hi"))
        assertEquals("Topia Asia", SkyWords.display("|"))
    }

    @Test fun styleParse() {
        assertEquals(SkyStyle.AURORA, SkyStyle.parse("AURORA"))
        assertEquals(SkyStyle.STARS_WORDS, SkyStyle.parse(null))
        assertEquals(6, SkyStyle.entries.size)
    }
}
