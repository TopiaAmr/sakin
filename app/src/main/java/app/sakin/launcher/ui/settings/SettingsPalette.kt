package app.sakin.launcher.ui.settings

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.sakin.launcher.ui.SakinColors

/**
 * The colours of the Settings page, derived from the Light or Dark palette in force. Pure, so
 * `SettingsContrastTest` can check every text, icon and switch pair on JVM.
 *
 * The page is opaque (Settings covers Home completely), and secondary text is [inkSoft], never the palette's `inkFaint`,
 * which is under 4.5:1 on a dark card.
 */
@Immutable
class SettingsPalette(
    val dark: Boolean,
    /** Opaque page colour. */
    val background: Color,
    /** The grouped card: translucent in dark (white over [background]), white in light. */
    val card: Color,
    val cardStroke: Color,
    /** A recessed field or chip inside a card. */
    val control: Color,
    val ink: Color,
    val inkSoft: Color,
    /** Section headings and links: terracotta text that holds 4.5:1 on the page and on a card. */
    val accent: Color,
    val primaryFill: Color,
    val onPrimary: Color,
    val destructive: Color,
    val switchTrackOn: Color,
    val switchThumbOn: Color,
    val switchThumbOff: Color,
    val switchOutlineOff: Color,
)

fun settingsPalette(base: SakinColors): SettingsPalette = SettingsPalette(
    dark = base.dark,
    background = if (base.dark) Color(0xFF0C1214) else base.page,
    card = base.glass,
    cardStroke = base.glassStroke,
    control = base.control,
    ink = base.ink,
    inkSoft = base.inkSoft,
    accent = base.accent,
    primaryFill = base.claudeButton,
    onPrimary = if (base.dark) Color(0xFF151C1F) else Color.White,
    destructive = if (base.dark) Color(0xFFE08A84) else Color(0xFFB3261E),
    switchTrackOn = base.claudeButton,
    switchThumbOn = Color.White,
    switchThumbOff = base.inkSoft,
    switchOutlineOff = base.inkSoft,
)
