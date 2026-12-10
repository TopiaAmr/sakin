package app.sakin.launcher.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * WCAG contrast of what the Search panel draws, in both themes. The panel's cards are [SakinColors.sheetCard] over the
 * 60% scrim over Home, whose backdrop is anything from the darkest night sky to a bright dusk horizon or a white app.
 */
class SpotlightContrastTest {
    private fun lin(c: Float) = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    private fun ratio(fg: Color, bg: Color): Double {
        val a = luminance(fg.compositeOver(bg)); val b = luminance(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private val backdrops = listOf(Color(0xFF03050B), Color(0xFF94584A), Color.White)

    private fun atLeast(min: Double, name: String, fg: Color, bg: Color) {
        val r = ratio(fg, bg)
        assertTrue("$name is %.2f:1, needs $min:1".format(r), r >= min)
    }

    /** Secondary text in the panel: inkFaint in the light theme, inkSoft in the dark one (see SpotlightPanel.faint). */
    private fun faint(p: SakinColors) = if (p.dark) p.inkSoft else p.inkFaint

    private fun check(name: String, p: SakinColors) {
        backdrops.forEach { sky ->
            val dimmed = p.scrim.compositeOver(sky)
            val card = p.sheetCard.compositeOver(dimmed)
            val control = p.control.compositeOver(card)
            listOf("card" to card, "control" to control).forEach { (n, bg) ->
                val where = "$name on $n over $sky"
                atLeast(4.5, "ink $where", p.ink, bg)
                atLeast(4.5, "inkSoft $where", p.inkSoft, bg)
                atLeast(4.5, "secondary text $where", faint(p), bg)
                atLeast(4.5, "accent $where", p.accent, bg)
            }
            // The scrim itself carries the bar icons over Home; the cards' hairlines are decorative.
            atLeast(4.5, "white status icons over the scrim over $sky", Color.White, dimmed)
        }
    }

    @Test fun lightTheme() = check("light", SakinLight)
    @Test fun darkTheme() = check("dark", SakinDark)

    @Test fun darkInkFaintWouldNotDo() {
        // Why the dark panel uses inkSoft for secondary text: inkFaint is under 4.5:1 there.
        val card = SakinDark.sheetCard.compositeOver(SakinDark.scrim.compositeOver(Color(0xFF03050B)))
        assertTrue(ratio(SakinDark.inkFaint, card) < 4.5)
    }
}
