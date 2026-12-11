package app.sakin.launcher.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyPrefsParsingTest {
    @Test fun styleParsing_defaultsToStarsWords() {
        assertEquals(SkyStyle.STARS_WORDS, SkyStyle.parse(null))
        assertEquals(SkyStyle.STARS_WORDS, SkyStyle.parse("nonsense"))
        assertEquals(SkyStyle.STARS_WORDS, SkyStyle.parse("aurora")) // names are exact
        for (s in SkyStyle.entries) assertEquals(s, SkyStyle.parse(s.name))
    }

    @Test fun sixStylesWithTheNamesTheUiShows() {
        assertEquals(
            listOf("Written in the stars", "Solar system", "Aurora", "Constellations", "Calm gradient", "Off"),
            SkyStyle.entries.map { it.label },
        )
    }

    @Test fun defaultWords() {
        assertEquals(listOf("Sakin"), SkyWords.parse(null))
        assertEquals(listOf("Sakin"), SkyWords.parse("Sakin"))
    }

    @Test fun defaultIsOneValidWord() {
        // The sky cycles through the words; a single word just rewrites itself, so one is a valid default.
        assertEquals(1, SkyWords.DEFAULT.size)
        assertEquals(SkyWords.DEFAULT, SkyWords.parse(SkyWords.DEFAULT_RAW))
        assertEquals(SkyWords.DEFAULT_RAW, SkyWords.encode(SkyWords.DEFAULT))
        for (w in SkyWords.DEFAULT) assertTrue(w.isNotEmpty() && w == SkyWords.sanitizeWord(w))
        assertEquals(listOf("Hello"), SkyWords.parse("Hello"))
        assertEquals(listOf("Hello"), SkyWords.parse("Hello||"))
    }

    @Test fun wordsAreTrimmedAndEmptiesDropped() {
        assertEquals(listOf("a", "b"), SkyWords.parse("  a  | |b||"))
    }

    @Test fun atMostThreeWords() {
        assertEquals(listOf("a", "b", "c"), SkyWords.parse("a|b|c|d|e"))
    }

    @Test fun wordsClampedToTenCharacters() {
        assertEquals(listOf("abcdefghij"), SkyWords.parse("abcdefghijklmnop"))
        assertEquals("abcdefghi", SkyWords.sanitizeWord("abcdefghi   jklm")) // trailing space after the cut is trimmed
    }

    @Test fun clampNeverSplitsASurrogatePair() {
        val s = "a".repeat(9) + "🌙🌙" // nine letters and two emoji (4 UTF-16 units)
        val out = SkyWords.sanitizeWord(s)
        assertEquals("a".repeat(9) + "🌙", out)
    }

    @Test fun arabicWordsSurvive() {
        assertEquals(listOf("ساكن", "World"), SkyWords.parse("ساكن|World"))
    }

    @Test fun emptyOrBlankFallsBackToDefault() {
        assertEquals(SkyWords.DEFAULT, SkyWords.parse(""))
        assertEquals(SkyWords.DEFAULT, SkyWords.parse(" | || "))
    }

    @Test fun controlCharactersAreRemoved() {
        assertEquals(listOf("ab"), SkyWords.parse("a\nb\u0000"))
    }

    @Test fun encodeRoundTrips() {
        assertEquals("Sakin", SkyWords.encode(SkyWords.DEFAULT))
        assertEquals("a|b|c", SkyWords.encode(listOf(" a ", "", "b", "c", "d")))
        assertEquals(SkyWords.DEFAULT_RAW, SkyWords.encode(emptyList()))
        assertEquals(listOf("x", "y"), SkyWords.parse(SkyWords.encode(listOf("x", "y"))))
    }
}

class ConstellationDataTest {
    @Test fun sixConstellationsWithNames() {
        assertEquals(
            listOf("Orion", "Cassiopeia", "Ursa Major", "Cygnus", "Scorpius", "Leo"),
            Constellations.ALL.map { it.name },
        )
    }

    @Test fun everyCoordinateIsNormalised() {
        for (c in Constellations.ALL) {
            assertEquals(c.name, c.xs.size, c.ys.size)
            assertEquals(c.name, c.xs.size, c.size.size)
            for (v in c.xs + c.ys + c.size) assertTrue("${c.name}: $v", v in 0f..1f)
            assertTrue("${c.name} aspect", c.aspect > 0.2f && c.aspect < 3f)
        }
    }

    @Test fun boundingBoxFillsItsLongerAxis() {
        for (c in Constellations.ALL) {
            val long = if (c.aspect >= 1f) c.ys else c.xs
            assertTrue(c.name, long.min() <= 0.02f && long.max() >= 0.98f)
        }
    }

    @Test fun segmentsReferenceValidDistinctStars() {
        for (c in Constellations.ALL) {
            assertTrue("${c.name} pairs", c.lines.size % 2 == 0 && c.segments > 0)
            for (i in 0 until c.segments) {
                val a = c.lines[i * 2]; val b = c.lines[i * 2 + 1]
                assertTrue("${c.name} $a", a in c.xs.indices)
                assertTrue("${c.name} $b", b in c.xs.indices)
                assertTrue("${c.name} self-line", a != b)
            }
        }
    }

    @Test fun noDuplicateSegmentsAndEveryStarIsConnected() {
        for (c in Constellations.ALL) {
            val seen = HashSet<Pair<Int, Int>>()
            val used = HashSet<Int>()
            for (i in 0 until c.segments) {
                val a = c.lines[i * 2]; val b = c.lines[i * 2 + 1]
                assertTrue("${c.name} duplicate $a-$b", seen.add(minOf(a, b) to maxOf(a, b)))
                used += a; used += b
            }
            assertEquals("${c.name} has a loose star", c.xs.size, used.size)
        }
    }

    @Test fun firstSegmentTouchesTheStar() {
        for (c in Constellations.ALL) for (star in c.xs.indices) {
            val seg = c.firstSegment[star]
            assertTrue(c.name, c.lines[seg * 2] == star || c.lines[seg * 2 + 1] == star)
        }
    }

    @Test fun noTwoStarsOnTopOfEachOther() {
        for (c in Constellations.ALL) for (i in c.xs.indices) for (j in i + 1 until c.xs.size) {
            val dx = (c.xs[i] - c.xs[j]) * 1f; val dy = (c.ys[i] - c.ys[j]) * c.aspect
            assertTrue("${c.name} $i/$j", dx * dx + dy * dy > 0.0025f)
        }
    }
}

class ConstellationTimelineTest {
    private val T = ConstellationTimeline

    @Test fun indexCyclesAndHandlesNegativeTime() {
        assertEquals(0, T.index(0f, 6))
        assertEquals(1, T.index(T.PHASE + 0.1f, 6))
        assertEquals(0, T.index(6 * T.PHASE + 1f, 6))
        assertEquals(5, T.index(-1f, 6))
    }

    @Test fun localTimeIsWithinOnePhase() {
        for (t in listOf(0f, 3.3f, 16.99f, 17f, 100f, 9999f)) assertTrue(T.local(t) in 0f..T.PHASE)
        assertEquals(2f, T.local(T.PHASE * 4 + 2f), 0.01f)
    }

    @Test fun linesAreDrawnOneAfterAnotherInOrder() {
        val n = 8
        assertEquals(0f, T.lineProgress(T.DRAW_START, 0, n), 1e-6f)
        for (u in listOf(0f, 3f, 6f, 9f)) for (seg in 0 until n - 1) {
            assertTrue(T.lineProgress(u, seg, n) >= T.lineProgress(u, seg + 1, n))
        }
        assertEquals(1f, T.lineProgress(T.DRAW_START + T.DRAW_SPAN, n - 1, n), 1e-6f)
        // Halfway through, the first half of the segments are complete and the rest not started.
        val mid = T.DRAW_START + T.DRAW_SPAN / 2f
        assertEquals(1f, T.lineProgress(mid, 3, n), 1e-5f)
        assertEquals(0f, T.lineProgress(mid, 4, n), 1e-5f)
    }

    @Test fun starsAppearBeforeTheirLine() {
        val n = 8
        assertEquals(0f, T.starIn(0f, 0, n), 0f)
        assertEquals(1f, T.starIn(T.DRAW_START + T.DRAW_SPAN, n - 1, n), 0f)
        // A star is at least partly visible when its segment begins.
        for (seg in 0 until n) {
            val u = T.DRAW_START + seg.toFloat() / n * T.DRAW_SPAN
            assertTrue(T.starIn(u, seg, n) > 0.3f)
        }
    }

    @Test fun holdsThenFadesThenRests() {
        assertEquals(1f, T.fadeOut(T.HOLD_END - 1f), 0f)
        assertEquals(1f, T.fadeOut(T.HOLD_END), 0f)
        assertEquals(0.5f, T.fadeOut((T.HOLD_END + T.FADE_END) / 2f), 1e-5f)
        assertEquals(0f, T.fadeOut(T.FADE_END), 0f)
        assertEquals(0f, T.fadeOut(T.PHASE), 0f)
        assertTrue(T.FADE_END < T.PHASE) // a quiet beat between constellations
        assertTrue(T.DRAW_START + T.DRAW_SPAN < T.HOLD_END)
    }

    @Test fun labelComesAfterMostOfTheLines() {
        assertEquals(0f, T.labelIn(T.DRAW_START), 0f)
        assertEquals(1f, T.labelIn(T.HOLD_END), 0f)
    }
}
