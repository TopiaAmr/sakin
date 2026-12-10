package app.sakin.launcher.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** WCAG contrast of the light theme's text, icon and graphic pairs: 4.5:1 for text, 3:1 for icons and graphics. */
class ThemeContrastTest {
    private fun lin(c: Float) = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)

    private fun ratio(fg: Color, bg: Color): Double {
        val a = luminance(fg.compositeOver(bg)); val b = luminance(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun atLeast(min: Double, name: String, fg: Color, bg: Color) {
        val r = ratio(fg, bg)
        assertTrue("$name is %.2f:1, needs $min:1".format(r), r >= min)
    }

    private val l = SakinLight

    @Test fun textOnPages() {
        val surfaces = mapOf(
            "page" to l.page, "card" to l.card, "sheet" to l.sheet, "row" to l.row, "raised" to l.raised,
            "control on page" to l.control.compositeOver(l.page), "control on card" to l.control.compositeOver(l.card),
        )
        surfaces.forEach { (s, bg) ->
            atLeast(4.5, "ink on $s", l.ink, bg)
            atLeast(4.5, "inkSoft on $s", l.inkSoft, bg)
            atLeast(4.5, "inkFaint on $s", l.inkFaint, bg)
            atLeast(4.5, "accent on $s", l.accent, bg)
            // Income amounts are text on pages and rows only, never on a control fill.
            if (!s.startsWith("control")) atLeast(4.5, "positive on $s", l.positive, bg)
            atLeast(3.0, "positive graphic on $s", l.positive, bg)
            atLeast(3.0, "bar on $s", l.bar, bg)
        }
    }

    @Test fun filledControls() {
        atLeast(4.5, "onClaude on claudeButton", l.onClaude, l.claudeButton)
        atLeast(3.0, "onClaude on claude (icon only)", l.onClaude, l.claude)
        atLeast(4.5, "onClaude on recordRed", l.onClaude, l.recordRed)
        atLeast(3.0, "recordRed on card", l.recordRed, l.card)
        atLeast(4.5, "onChipOn on chipOn", l.onChipOn, l.chipOn)
        atLeast(4.5, "onPositive on positive", l.onPositive, l.positive)
        // Tinted chips: text is ink, icon is accent.
        val chip = l.claude.copy(alpha = 0.28f).compositeOver(l.card)
        atLeast(4.5, "ink on tinted time chip", l.ink, chip)
        atLeast(3.0, "accent icon on tinted time chip", l.accent, chip)
        // Swipe backgrounds in the Inbox carry an ink icon.
        atLeast(3.0, "ink on complete swipe", l.ink, l.positive.copy(alpha = 0.35f).compositeOver(l.page))
        atLeast(3.0, "ink on delete swipe", l.ink, l.danger.copy(alpha = 0.45f).compositeOver(l.page))
    }

    /** Home's glass is white at 80% over the sky: the darkest sky (night) and the brightest (dusk horizon) both count. */
    @Test fun homeGlass() {
        val g = SakinLightOnHomeGlass
        listOf(Color(0xFF03050B), Color(0xFF94584A)).forEach { sky ->
            val glass = g.glass.compositeOver(sky)
            val control = g.control.compositeOver(glass)
            listOf("glass" to glass, "control" to control).forEach { (n, bg) ->
                atLeast(4.5, "ink on Home $n over $sky", g.ink, bg)
                atLeast(4.5, "inkSoft on Home $n over $sky", g.inkSoft, bg)
                atLeast(4.5, "inkFaint on Home $n over $sky", g.inkFaint, bg)
                atLeast(4.5, "accent text on Home $n over $sky", g.accent, bg)
            }
            atLeast(3.0, "onClaude on lit torch", g.onClaude, g.claude)
        }
    }

    /** The pop-up's bar icons are light over a 60% scrim, even over a white app. */
    @Test fun popupBarIconsOverScrim() {
        val dimmedWhiteApp = l.scrim.compositeOver(Color.White)
        atLeast(4.5, "light icon over scrim over a white app", Color.White, dimmedWhiteApp)
        org.junit.Assert.assertEquals(SakinDark.scrim, l.scrim)
    }

    @Test fun joinPill() = atLeast(4.5, "Join label", JoinPillText, JoinPillFill)
}
