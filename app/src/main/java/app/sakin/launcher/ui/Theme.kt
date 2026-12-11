package app.sakin.launcher.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import app.sakin.launcher.settings.ThemeMode
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.sakin.launcher.settings.SakinSettings
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Every colour Sakin draws with, for one mode. There are two palettes ([SakinDark], [SakinLight]) plus two
 * derived ones for Home (see [SakinLightOnHomeGlass] and [OnGlass]). Read them as `Sakin.ink`, `Sakin.glass`, ...
 *
 * Roles, not looks:
 *  - text: [ink], [inkSoft], [inkFaint]
 *  - surfaces: [glass] is the outermost card or field, [control] anything nested inside a card (chips, track bars,
 *    segmented controls), [page] the background of the Expenses, Inbox and AI Today pages, [sheet] the app drawer,
 *    [sheetCard] the Quick-actions sheets, [card] dialogs and the Capture pop-up, [row] and [raised] Inbox rows and snackbar
 *  - accent: [claude] a terracotta fill that carries only an icon, [claudeButton] a fill that carries text,
 *    [onClaude] what is drawn on either, [accent] terracotta used as text, icon or cursor on a surface
 */
@Immutable
data class SakinColors(
    val dark: Boolean,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val glass: Color,
    val glassStroke: Color,
    val control: Color,
    val sheet: Color,
    val sheetCard: Color,
    val card: Color,
    val page: Color,
    val row: Color,
    val rowStroke: Color,
    val raised: Color,
    val scrim: Color,
    val claude: Color,
    val accent: Color,
    val claudeButton: Color,
    val onClaude: Color,
    val positive: Color,
    val onPositive: Color,
    val bar: Color,
    val danger: Color,
    val recordRed: Color,
    val chipOn: Color,
    val onChipOn: Color,
) {
    /** Text styles in this palette; built once with the palette, so reading them costs nothing. */
    val type = SakinType(this)

    /** The palette for content drawn on Home's frosted glass: in the light theme the glass is light, so text is dark. */
    val onHomeGlass: SakinColors get() = if (dark) this else SakinLightOnHomeGlass
}

class SakinType(c: SakinColors) {
    val clock = TextStyle(fontSize = 88.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-2).sp, color = c.ink)
    val date = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, color = c.inkSoft)
    val label = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp, color = c.inkFaint)
    val appRow = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Light, color = c.ink)
    val body = TextStyle(fontSize = 16.sp, color = c.ink)
    val small = TextStyle(fontSize = 13.sp, color = c.inkSoft)
    val big = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp, color = c.ink)
}

private val DarkInk = Color(0xFFF2EDE4) // warm off-white for text over the wallpaper

/** Unchanged from before the light theme existed. Also the palette of everything Home draws straight on the star sky. */
val SakinDark = SakinColors(
    dark = true,
    ink = DarkInk,
    inkSoft = DarkInk.copy(alpha = 0.68f),
    inkFaint = DarkInk.copy(alpha = 0.42f),
    glass = Color.White.copy(alpha = 0.08f),
    glassStroke = Color.White.copy(alpha = 0.12f),
    control = Color.White.copy(alpha = 0.08f),
    sheet = Color(0xF20C1214),
    sheetCard = Color(0xF20C1214),
    card = Color(0xFF151C1F),
    page = Color(0xF20C1214).copy(alpha = 0.72f),
    row = Color(0xFF141B1E),
    rowStroke = Color.Transparent,
    raised = Color(0xFF232C30),
    scrim = Color(0x99000000),
    claude = Color(0xFFD97757),
    accent = Color(0xFFD97757),
    claudeButton = Color(0xFFD97757),
    onClaude = DarkInk,
    positive = Color(0xFF9CCFB4),
    onPositive = Color.Black,
    bar = Color(0xFFBFD3D6),
    danger = Color(0xFFC96A6A),
    recordRed = Color(0xFFD9695F),
    chipOn = DarkInk,
    onChipOn = Color(0xFF151C1F),
)

private val LightInk = Color(0xFF1B1F22)
private val LightAccent = Color(0xFFA64825)

/** Warm off-white pages, white cards, near-black text. Contrast figures are in the README. */
val SakinLight = SakinColors(
    dark = false,
    ink = LightInk,
    inkSoft = Color(0xFF4B535A),
    inkFaint = Color(0xFF5F676D),
    glass = Color.White,
    glassStroke = Color(0x1A000000),
    control = Color(0x0F000000),
    sheet = Color(0xFFF6F3EE),
    sheetCard = Color.White,
    card = Color.White,
    page = Color(0xFFF6F3EE),
    row = Color.White,
    rowStroke = Color(0x1A000000),
    raised = Color.White,
    scrim = Color(0x99000000), // same as dark: the pop-up's bar icons are light in both modes
    claude = Color(0xFFD97757),
    accent = LightAccent,
    claudeButton = LightAccent,
    onClaude = Color.White,
    positive = Color(0xFF2A7553),
    onPositive = Color.White,
    bar = Color(0xFF55808A),
    danger = Color(0xFFC96A6A),
    recordRed = Color(0xFFC23B2E),
    chipOn = LightInk,
    onChipOn = Color.White,
)

/**
 * Light theme on Home's glass: the glass is white at 80% over the dark sky (about #CDCDCE at its darkest),
 * so text and icons on it are dark, with the secondary tones one step darker than on a page to hold 4.5:1 there.
 */
val SakinLightOnHomeGlass = SakinLight.copy(
    glass = Color(0xCCFFFFFF),
    accent = Color(0xFF7E3418), // accent text must hold 4.5:1 on glass and on controls over it
    inkSoft = Color(0xFF3F474D),
    inkFaint = Color(0xFF454D53),
)

/** The palette in force. Home swaps it for [SakinDark] on the sky and back to the real one on glass and in dialogs. */
val LocalSakin = staticCompositionLocalOf { SakinDark }

/** The palette of the current Light/Dark setting, whatever [LocalSakin] has been swapped to underneath. */
val LocalSakinBase = staticCompositionLocalOf { SakinDark }

/**
 * Colours as `Sakin.ink`, `Sakin.glass`, ... read from the palette in force. Cheap: one composition-local read.
 */
object Sakin {
    val dark: Boolean @Composable @ReadOnlyComposable get() = LocalSakin.current.dark
    val ink: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.ink
    val inkSoft: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.inkSoft
    val inkFaint: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.inkFaint
    val glass: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.glass
    val glassStroke: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.glassStroke
    val control: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.control
    val sheet: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.sheet
    val sheetCard: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.sheetCard
    val card: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.card
    val page: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.page
    val row: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.row
    val rowStroke: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.rowStroke
    val raised: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.raised
    val scrim: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.scrim
    val claude: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.claude
    val accent: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.accent
    val claudeButton: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.claudeButton
    val onClaude: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.onClaude
    val positive: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.positive
    val onPositive: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.onPositive
    val bar: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.bar
    val danger: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.danger
    val recordRed: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.recordRed
    val chipOn: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.chipOn
    val onChipOn: Color @Composable @ReadOnlyComposable get() = LocalSakin.current.onChipOn
}

/** Text styles in the palette in force: `Type.body`, `Type.label`, ... */
object Type {
    val clock: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.clock
    val date: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.date
    val label: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.label
    val appRow: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.appRow
    val body: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.body
    val small: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.small
    val big: TextStyle @Composable @ReadOnlyComposable get() = LocalSakin.current.type.big
}

/** Content on Home's glass (Claude card, Quick-action circles, dock): light frosted glass with dark text in the light theme. */
@Composable
fun OnGlass(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSakin provides LocalSakinBase.current.onHomeGlass, content = content)
}

/** Content that must follow the Light/Dark setting even when it is composed under Home's sky palette (dialogs, sheets). */
@Composable
fun OnBase(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSakin provides LocalSakinBase.current, content = content)
}

private val darkScheme = darkColorScheme(
    primary = SakinDark.ink,
    onPrimary = Color.Black,
    surface = Color(0xFF151C1F),
    onSurface = SakinDark.ink,
    background = Color.Transparent,
    onBackground = SakinDark.ink,
)

private val lightScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFF3DDD3),
    onSecondaryContainer = LightInk,
    surface = Color.White,
    onSurface = LightInk,
    onSurfaceVariant = Color(0xFF4B535A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBF9F6),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFF0EDE8),
    outline = Color(0xFF5F676D),
    outlineVariant = Color(0x1A000000),
    background = Color.Transparent,
    onBackground = LightInk,
)

/**
 * Whether the dark palette is in force: the phone's Light/Dark setting, unless Settings > Appearance > Theme overrides it.
 * Read it here (not `isSystemInDarkTheme()`) anywhere that must follow the override.
 */
@Composable
fun rememberAppDark(): Boolean {
    val settings = SakinSettings.get(LocalContext.current)
    val theme by remember(settings) { settings.state.map { it.theme }.distinctUntilChanged() }.collectAsState(settings.value.theme)
    // Pop-up windows (menus, dialogs) and the system bars take their colours from the app's night mode, not from our palette.
    val context = LocalContext.current
    SideEffect {
        context.getSystemService(android.app.UiModeManager::class.java)?.setApplicationNightMode(
            when (theme) {
                ThemeMode.SYSTEM -> android.app.UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> android.app.UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> android.app.UiModeManager.MODE_NIGHT_YES
            }
        )
    }
    return theme.resolve(isSystemInDarkTheme())
}

/** Follows the phone's Light/Dark setting (or the Appearance override). [MainActivity] and the pop-ups handle `uiMode` themselves, so a switch recomposes in place. */
@Composable
fun SakinTheme(dark: Boolean = rememberAppDark(), content: @Composable () -> Unit) {
    val palette = if (dark) SakinDark else SakinLight
    CompositionLocalProvider(LocalSakin provides palette, LocalSakinBase provides palette) {
        MaterialTheme(colorScheme = if (dark) darkScheme else lightScheme, content = content)
    }
}

/** The Join pill on Home (always over the sky palette): terracotta that carries white text at 4.5:1 in both modes. */
val JoinPillFill = SakinLight.claudeButton
val JoinPillText = SakinLight.onClaude

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Status and navigation bar icons: dark ones when [darkIcons] (the bars sit on a light surface), light ones otherwise.
 * Applied after every recomposition that changes it.
 */
@Composable
fun SystemBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = darkIcons
        controller.isAppearanceLightNavigationBars = darkIcons
    }
}

/** Same as [SystemBarIcons] for the window of the Dialog this is composed in (a dialog's own window decides its bar icons). */
@Composable
fun DialogBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    SideEffect {
        if (window == null) return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = darkIcons
        controller.isAppearanceLightNavigationBars = darkIcons
    }
}
