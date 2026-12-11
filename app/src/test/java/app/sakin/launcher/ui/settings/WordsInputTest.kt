package app.sakin.launcher.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordsInputTest {
    @Test fun splitsOnSpacesCommasAndBarsThenSanitizes() {
        assertEquals("Hello|World", wordsFromInput("Hello World"))
        assertEquals("a|b|c", wordsFromInput("a, b | c d"))
        assertEquals("abcdefghij", wordsFromInput("abcdefghijklmnop"))
        assertEquals("سكون|هدوء", wordsFromInput("سكون، هدوء"))
    }

    @Test fun nothingUsableIsNull() {
        assertNull(wordsFromInput("  , | "))
        assertNull(wordsFromInput(""))
    }
}
