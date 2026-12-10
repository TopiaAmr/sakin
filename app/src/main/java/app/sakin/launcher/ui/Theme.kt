package app.sakin.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Sakin {
    val ink = Color(0xFFF2EDE4)          // warm off-white for text over the wallpaper
    val inkSoft = ink.copy(alpha = 0.68f)
    val inkFaint = ink.copy(alpha = 0.42f)
    val glass = Color.White.copy(alpha = 0.08f)
    val glassStroke = Color.White.copy(alpha = 0.12f)
    val sheet = Color(0xF20C1214)         // app drawer / expenses backdrop
    val claude = Color(0xFFD97757)       // Claude's terracotta
    val positive = Color(0xFF9CCFB4)
    val bar = Color(0xFFBFD3D6)
}

private val scheme = darkColorScheme(
    primary = Sakin.ink,
    onPrimary = Color.Black,
    surface = Color(0xFF151C1F),
    onSurface = Sakin.ink,
    background = Color.Transparent,
    onBackground = Sakin.ink,
)

@Composable
fun SakinTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

object Type {
    val clock = TextStyle(fontSize = 88.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-2).sp, color = Sakin.ink)
    val date = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, color = Sakin.inkSoft)
    val label = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp, color = Sakin.inkFaint)
    val appRow = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Light, color = Sakin.ink)
    val body = TextStyle(fontSize = 16.sp, color = Sakin.ink)
    val small = TextStyle(fontSize = 13.sp, color = Sakin.inkSoft)
    val big = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp, color = Sakin.ink)
}
