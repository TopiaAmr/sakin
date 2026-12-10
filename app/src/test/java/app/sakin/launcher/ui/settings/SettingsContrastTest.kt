package app.sakin.launcher.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.sakin.launcher.ui.SakinDark
import app.sakin.launcher.ui.SakinLight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** WCAG contrast of the Settings page: 4.5:1 for text, 3:1 for switches and other graphics, in both themes. */
class SettingsContrastTest {
    private fun lin(c: Float) = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun lum(c: Color) = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    private fun ratio(fg: Color, bg: Color): Double {
        val a = lum(fg.compositeOver(bg)); val b = lum(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
    private fun atLeast(min: Double, name: String, fg: Color, bg: Color) {
        val r = ratio(fg, bg)
        assertTrue("$name is %.2f:1, needs $min:1".format(r), r >= min)
    }

    private val palettes = mapOf("dark" to settingsPalette(SakinDark), "light" to settingsPalette(SakinLight))

    @Test fun textOnPageCardAndControl() = palettes.forEach { (n, p) ->
        val card = p.card.compositeOver(p.background)
        val control = p.control.compositeOver(card)
        mapOf("page" to p.background, "card" to card, "control" to control).forEach { (s, bg) ->
            atLeast(4.5, "$n ink on $s", p.ink, bg)
            atLeast(4.5, "$n inkSoft on $s", p.inkSoft, bg)
            // Accent and destructive text sit on the page and on cards, never inside a recessed field.
            if (s != "control") {
                atLeast(4.5, "$n accent on $s", p.accent, bg)
                atLeast(4.5, "$n destructive on $s", p.destructive, bg)
            }
        }
    }

    @Test fun buttons() = palettes.forEach { (n, p) ->
        atLeast(4.5, "$n label on primary button", p.onPrimary, p.primaryFill)
        atLeast(3.0, "$n primary button on card", p.primaryFill, p.card.compositeOver(p.background))
    }

    @Test fun switches() = palettes.forEach { (n, p) ->
        val card = p.card.compositeOver(p.background)
        atLeast(3.0, "$n checked track on card", p.switchTrackOn, card)
        atLeast(3.0, "$n checked thumb on track", p.switchThumbOn, p.switchTrackOn)
        atLeast(3.0, "$n unchecked outline on card", p.switchOutlineOff, card)
        atLeast(3.0, "$n unchecked thumb on card", p.switchThumbOff, card)
    }

    @Test fun pageIsOpaque() = palettes.values.forEach { assertEquals(1f, it.background.alpha, 0f) }
}
