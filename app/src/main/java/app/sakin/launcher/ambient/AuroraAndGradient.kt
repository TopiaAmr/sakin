package app.sakin.launcher.ambient

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

// ---- aurora ------------------------------------------------------------------------------------

private const val CURTAINS = 3
private const val COLS = 36

/** One soft-edged vertical streak: bright toward its lower edge, fading up, soft at the sides. White; tinted when drawn. */
private val streakSprite: ImageBitmap by lazy {
    val w = 16; val h = 128
    val px = IntArray(w * h)
    for (y in 0 until h) {
        val v = y / (h - 1f)
        val vertical = if (v < 0.88f) (v / 0.88f).pow(1.8f) else ((1f - v) / 0.12f).pow(0.8f)
        for (x in 0 until w) {
            val hp = sin(PI.toFloat() * (x + 0.5f) / w).pow(2f)
            px[y * w + x] = ((vertical * hp * 255f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
        }
    }
    android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private val auroraGreen = Color(0xFF38F2A0)
private val auroraTeal = Color(0xFF2FD3C8)
private val auroraViolet = Color(0xFF8F6BFF)
private val dayTeal = Color(0xFF7FD8D0)
private val dayPeach = Color(0xFFFFB59A)

/**
 * Everything the aurora needs that only changes with the minute: a colour filter per streak (green
 * → teal → violet across the sky at night, soft teal → peach by day), per-curtain strength. Built
 * when the sky is rebuilt, so the frame loop only does arithmetic and `drawImage`.
 */
internal class AuroraRig(f: Frame) {
    val sprite = streakSprite
    val colW = f.w / COLS * 2.6f
    val filters: Array<ColorFilter> = Array(CURTAINS * COLS) { n ->
        val c = n / COLS; val q = ((n % COLS) + 0.5f) / COLS
        val x = (q * 0.8f + 0.1f * c).coerceIn(0f, 1f)
        val night = if (x < 0.5f) lerp(auroraGreen, auroraTeal, x * 2f) else lerp(auroraTeal, auroraViolet, (x - 0.5f) * 2f)
        val day = lerp(dayTeal, dayPeach, q)
        ColorFilter.tint(lerp(day, night, f.night), BlendMode.SrcIn)
    }
    /** Cloud and dust dim it; by day it is a soft wash, at night it glows. */
    private val vis = (1f - f.overcast * 1.2f).coerceIn(0.15f, 1f) * (1f - f.dust * 0.6f)
    val strength = floatArrayOf(1f, 0.75f, 0.55f).let { k -> FloatArray(CURTAINS) { (0.2f + 0.33f * f.night) * vis * k[it] } }
}

/**
 * Two or three layered translucent curtains of vertical streaks, added to the sky. Each streak
 * is the same pre-rendered sprite, positioned by a slow wave, so the cost is ~100 `drawImage`
 * calls and a few hundred sines per frame; nothing is allocated.
 */
internal fun DrawScope.drawAurora(t: Float, f: Frame, rig: AuroraRig) {
    val w = f.w; val h = f.h
    val cw = rig.colW.toInt().coerceAtLeast(1)
    for (c in 0 until CURTAINS) {
        val strength = rig.strength[c]
        if (strength < 0.01f) continue
        val speed = 1f + 0.3f * c
        for (j in 0 until COLS) {
            val q = (j + 0.5f) / COLS
            val x = q * w + sin(t * 0.06f * speed + j * 0.31f + c * 1.9f) * w * 0.025f
            val wave = sin(j * 0.26f + t * 0.16f * speed + c * 2f) * h * 0.03f + sin(j * 0.11f - t * 0.09f + c) * h * 0.02f
            val bottom = h * (0.17f + 0.085f * c) + wave
            val ht = h * (0.2f + 0.04f * c) * (0.72f + 0.28f * sin(j * 0.5f + t * 0.27f + c * 1.7f))
            val streak = 0.62f + 0.38f * sin(t * (0.45f + 0.07f * (j % 5)) + j * 1.3f)
            val edge = 0.4f + 0.6f * sin(PI.toFloat() * q)
            drawImage(
                rig.sprite,
                dstOffset = IntOffset((x - cw / 2f).toInt(), (bottom - ht).toInt()),
                dstSize = IntSize(cw, ht.toInt().coerceAtLeast(1)),
                alpha = (strength * streak * edge).coerceIn(0f, 1f),
                colorFilter = rig.filters[c * COLS + j],
                blendMode = BlendMode.Plus,
                filterQuality = FilterQuality.Low,
            )
        }
    }
}

// ---- calm gradient -----------------------------------------------------------------------------

private val nightPalette = intArrayOf(0xFF3B3F9A.toInt(), 0xFF6A3FA0.toInt(), 0xFF1F6F8F.toInt(), 0xFF2A4A9A.toInt())
private val warmPalette = intArrayOf(0xFFD97757.toInt(), 0xFFFFB38A.toInt(), 0xFFD9658B.toInt(), 0xFF8A5BC0.toInt())
private val dayPalette = intArrayOf(0xFF4F9FC0.toInt(), 0xFF6FB6D8.toInt(), 0xFFE9B89C.toInt(), 0xFF5B8FD0.toInt())
private const val BLOBS = 4

/** The glow colours for this minute's sky: indigo and violet at night, terracotta and rose around dusk, teal and peach by day. */
internal class GradientRig(f: Frame) {
    val filters: Array<ColorFilter>
    val strength: Float
    init {
        val warm = ((1f - (f.elev * 3f).coerceIn(0f, 1f)) * (1f - f.night) * (1f - f.overcast * 0.6f)).coerceIn(0f, 1f)
        filters = Array(BLOBS + 1) { i ->
            val k = if (i < BLOBS) i else 1 // the extra one is the horizon band
            val c = lerp(lerp(Color(dayPalette[k]), Color(warmPalette[k]), warm), Color(nightPalette[k]), f.night)
            ColorFilter.tint(c, BlendMode.SrcIn)
        }
        strength = (1f - f.overcast * 0.5f) * (1f - f.dust * 0.5f)
    }
}

private fun DrawScope.glowRect(img: ImageBitmap, cx: Float, cy: Float, hw: Float, hh: Float, filter: ColorFilter, alpha: Float) {
    if (alpha <= 0.005f) return
    drawImage(img, dstOffset = IntOffset((cx - hw).toInt(), (cy - hh).toInt()), dstSize = IntSize((hw * 2).toInt().coerceAtLeast(1), (hh * 2).toInt().coerceAtLeast(1)),
        alpha = alpha.coerceIn(0f, 1f), colorFilter = filter, filterQuality = FilterQuality.Low)
}

/**
 * Four huge soft glows drifting on slow, unrelated cycles (minutes each) over the time-of-day
 * gradient, plus a breathing band at the horizon. Five `drawImage` calls a frame; slow enough for 15 fps.
 */
internal fun DrawScope.drawGradientGlows(t: Float, f: Frame, rig: GradientRig, glow: ImageBitmap) {
    val w = f.w; val h = f.h
    for (i in 0 until BLOBS) {
        val cx = w * (0.5f + 0.38f * sin(t * (0.021f + 0.007f * i) + i * 1.7f))
        val cy = h * (0.45f + 0.4f * sin(t * (0.017f + 0.005f * i) + i * 2.3f))
        val bw = w * (0.55f + 0.1f * sin(t * 0.03f + i))
        val bh = h * (0.21f + 0.03f * sin(t * 0.025f + i * 3f))
        glowRect(glow, cx, cy, bw, bh, rig.filters[i], (0.3f + 0.07f * sin(t * 0.05f + i)) * rig.strength)
    }
    val hx = w * (0.5f + 0.15f * sin(t * 0.02f))
    glowRect(glow, hx, h * 1.02f, w * 0.85f, h * 0.33f, rig.filters[BLOBS], (0.32f + 0.08f * sin(t * 0.04f)) * rig.strength)
}
