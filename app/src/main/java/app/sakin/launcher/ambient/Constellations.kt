package app.sakin.launcher.ambient

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * A constellation as drawn on a star chart: stars at normalised positions (0..1 in both axes of its
 * own bounding box, y down, as seen facing the sky), and line segments between them, listed in the
 * order a pen would trace them.
 *
 * @param aspect height / width of the bounding box on the sky.
 * @param size per-star brightness, 0 (faint) .. 1 (brightest).
 * @param lines pairs of star indices.
 */
class Constellation(
    val name: String,
    val aspect: Float,
    val xs: FloatArray,
    val ys: FloatArray,
    val size: FloatArray,
    val lines: IntArray,
) {
    val segments get() = lines.size / 2

    /** For each star, the first segment that touches it; the star appears just before the pen gets there. */
    val firstSegment: IntArray = IntArray(xs.size) { star ->
        (0 until segments).firstOrNull { lines[it * 2] == star || lines[it * 2 + 1] == star } ?: 0
    }
}

private fun constellation(name: String, aspect: Float, stars: List<Triple<Float, Float, Float>>, vararg path: Int): Constellation =
    Constellation(
        name, aspect,
        FloatArray(stars.size) { stars[it].first }, FloatArray(stars.size) { stars[it].second }, FloatArray(stars.size) { stars[it].third },
        path,
    )

private fun s(x: Float, y: Float, m: Float) = Triple(x, y, m)

object Constellations {
    val ORION = constellation(
        "Orion", 1.5f,
        listOf(
            s(0.50f, 0.00f, 0.30f), // 0 Meissa
            s(0.22f, 0.14f, 1.00f), // 1 Betelgeuse
            s(0.80f, 0.18f, 0.70f), // 2 Bellatrix
            s(0.36f, 0.50f, 0.70f), // 3 Alnitak
            s(0.50f, 0.48f, 0.75f), // 4 Alnilam
            s(0.64f, 0.46f, 0.65f), // 5 Mintaka
            s(0.18f, 0.94f, 0.55f), // 6 Saiph
            s(0.84f, 1.00f, 1.00f), // 7 Rigel
        ),
        0, 1, 0, 2, 1, 3, 2, 5, 3, 4, 4, 5, 3, 6, 5, 7,
    )

    val CASSIOPEIA = constellation(
        "Cassiopeia", 0.5f,
        listOf(
            s(0.00f, 0.35f, 0.70f), // 0 Caph
            s(0.24f, 0.88f, 0.85f), // 1 Schedar
            s(0.50f, 0.42f, 0.80f), // 2 Gamma Cas
            s(0.76f, 1.00f, 0.60f), // 3 Ruchbah
            s(1.00f, 0.00f, 0.50f), // 4 Segin
        ),
        0, 1, 1, 2, 2, 3, 3, 4,
    )

    val URSA_MAJOR = constellation(
        "Ursa Major", 0.55f,
        listOf(
            s(0.00f, 0.38f, 0.65f), // 0 Alkaid
            s(0.21f, 0.20f, 0.70f), // 1 Mizar
            s(0.40f, 0.30f, 0.80f), // 2 Alioth
            s(0.56f, 0.48f, 0.55f), // 3 Megrez
            s(0.64f, 1.00f, 0.60f), // 4 Phecda
            s(1.00f, 0.88f, 0.65f), // 5 Merak
            s(0.96f, 0.00f, 0.85f), // 6 Dubhe
        ),
        0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 3,
    )

    val CYGNUS = constellation(
        "Cygnus", 1.15f,
        listOf(
            s(0.50f, 0.00f, 1.00f), // 0 Deneb
            s(0.50f, 0.42f, 0.75f), // 1 Sadr
            s(0.50f, 1.00f, 0.65f), // 2 Albireo
            s(0.00f, 0.60f, 0.55f), // 3 Gienah (left wing)
            s(1.00f, 0.30f, 0.50f), // 4 Delta Cygni (right wing)
        ),
        0, 1, 1, 2, 3, 1, 1, 4,
    )

    val SCORPIUS = constellation(
        "Scorpius", 1.55f,
        listOf(
            s(0.74f, 0.00f, 0.55f), // 0 Graffias
            s(0.62f, 0.14f, 0.60f), // 1 Dschubba
            s(0.52f, 0.22f, 0.45f), // 2 Pi Sco
            s(0.46f, 0.36f, 1.00f), // 3 Antares
            s(0.40f, 0.48f, 0.50f), // 4 Tau Sco
            s(0.28f, 0.60f, 0.55f), // 5 Epsilon Sco
            s(0.18f, 0.72f, 0.45f), // 6 Mu Sco
            s(0.20f, 0.86f, 0.50f), // 7 Zeta Sco
            s(0.38f, 0.95f, 0.50f), // 8 Theta Sco
            s(0.58f, 1.00f, 0.60f), // 9 Iota Sco
            s(0.78f, 0.90f, 0.85f), // 10 Shaula
            s(0.86f, 0.78f, 0.60f), // 11 Lesath
        ),
        0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11,
    )

    val LEO = constellation(
        "Leo", 0.8f,
        listOf(
            s(0.26f, 0.86f, 1.00f), // 0 Regulus
            s(0.28f, 0.66f, 0.50f), // 1 Eta Leonis
            s(0.34f, 0.44f, 0.70f), // 2 Algieba
            s(0.28f, 0.24f, 0.50f), // 3 Zeta Leonis
            s(0.12f, 0.10f, 0.45f), // 4 Mu Leonis
            s(0.00f, 0.00f, 0.50f), // 5 Epsilon Leonis
            s(0.72f, 0.28f, 0.60f), // 6 Zosma
            s(1.00f, 0.38f, 0.75f), // 7 Denebola
            s(0.72f, 0.62f, 0.45f), // 8 Chertan
        ),
        0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 2, 6, 6, 7, 7, 8, 8, 0, 8, 6,
    )

    /** The order they appear in, one every [ConstellationTimeline.PHASE] seconds. */
    val ALL = listOf(ORION, CASSIOPEIA, URSA_MAJOR, CYGNUS, SCORPIUS, LEO)
}

/** The life of one constellation. Pure maths of seconds, so it can be unit tested. */
object ConstellationTimeline {
    /** Seconds each constellation is on the sky, rest included. */
    const val PHASE = 17f
    const val DRAW_START = 1.2f
    /** The pen traces every line in this long. */
    const val DRAW_SPAN = 5.5f
    const val HOLD_END = 12.5f
    const val FADE_END = 15.5f
    const val STAR_FADE = 0.7f

    fun index(t: Float, count: Int): Int = ((floor(t / PHASE).toInt() % count) + count) % count

    /** Seconds into the current constellation's turn, 0 until [PHASE]. */
    fun local(t: Float): Float = t - floor(t / PHASE) * PHASE

    /** 0..1: how much of segment [seg] (of [count]) is drawn at [u]. Segments are drawn one after another. */
    fun lineProgress(u: Float, seg: Int, count: Int): Float = ((u - DRAW_START) / DRAW_SPAN * count - seg).coerceIn(0f, 1f)

    /** 0..1: a star fades in just before the first line that touches it starts. */
    fun starIn(u: Float, firstSegment: Int, count: Int): Float {
        val start = DRAW_START + firstSegment.toFloat() / count * DRAW_SPAN - 0.4f
        return ((u - start) / STAR_FADE).coerceIn(0f, 1f)
    }

    /** 1 while drawing and holding, falling to 0 between [HOLD_END] and [FADE_END]. */
    fun fadeOut(u: Float): Float = 1f - ((u - HOLD_END) / (FADE_END - HOLD_END)).coerceIn(0f, 1f)

    /** The label appears once most lines are drawn. */
    fun labelIn(u: Float): Float = ((u - (DRAW_START + DRAW_SPAN * 0.6f)) / 1.2f).coerceIn(0f, 1f)
}

/** Per-minute resources for the constellation layer (a text paint); nothing here changes per frame. */
internal class ConstellationRig(f: Frame) {
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textSize = 11f * f.density
        letterSpacing = 0.16f
        textAlign = Paint.Align.CENTER
        color = android.graphics.Color.WHITE
    }
}

/**
 * One real constellation at a time in the band where the words and planets sit: stars fade in,
 * lines are drawn between them one after another, it holds, then fades. By day the stars are
 * bigger, whiter and haloed so they read against the blue.
 */
internal fun DrawScope.drawConstellations(t: Float, f: Frame, rig: ConstellationRig, glow: ImageBitmap) {
    val all = Constellations.ALL
    val k = ConstellationTimeline.index(t, all.size)
    val c = all[k]
    val u = ConstellationTimeline.local(t)
    val out = ConstellationTimeline.fadeOut(u)
    if (out <= 0f) return
    val w = f.w; val h = f.h; val d = f.density
    val vis = (1f - f.overcast * 0.6f) * (1f - f.dust * 0.5f) * out
    val day = 1f - f.night

    val bw = min(w * 0.6f, h * 0.14f / c.aspect); val bh = bw * c.aspect
    val left = w * 0.5f + sin(k * 2.4f) * w * 0.08f - bw / 2f
    val top = h * WORD_CY - bh / 2f
    val segs = c.segments

    val lineColor = lerp(ink, Color.White, day)
    val lineAlpha = (0.3f + 0.22f * day) * vis
    for (i in 0 until segs) {
        val p = ConstellationTimeline.lineProgress(u, i, segs)
        if (p <= 0f) continue
        val a = c.lines[i * 2]; val b = c.lines[i * 2 + 1]
        val ax = left + c.xs[a] * bw; val ay = top + c.ys[a] * bh
        val bx = left + c.xs[b] * bw; val by = top + c.ys[b] * bh
        drawLine(lineColor.copy(alpha = lineAlpha), Offset(ax, ay), Offset(ax + (bx - ax) * p, ay + (by - ay) * p), (0.9f + 0.5f * day) * d, StrokeCap.Round)
    }

    val warm = lerp(ink, claude, 0.45f)
    for (i in c.xs.indices) {
        val inn = ConstellationTimeline.starIn(u, c.firstSegment[i], segs)
        if (inn <= 0f) continue
        val p = Offset(left + c.xs[i] * bw, top + c.ys[i] * bh)
        val tw = 0.8f + 0.2f * sin(t * 1.3f + i * 1.7f)
        val r = (1.1f + 1.7f * c.size[i] + 0.7f * day) * d
        if (c.size[i] > 0.5f || day > 0.3f) sprite(glow, p, r * 4.5f, claude, (0.16f + 0.3f * day) * inn * vis)
        drawCircle(lerp(Color.White, warm, 0.3f * (1f - day)).copy(alpha = (inn * tw * vis).coerceIn(0f, 1f)), r, p)
    }

    val la = ConstellationTimeline.labelIn(u) * vis * (0.42f + 0.2f * day)
    if (la > 0.02f) {
        rig.label.alpha = (la * 255f).toInt().coerceIn(0, 255)
        drawContext.canvas.nativeCanvas.drawText(c.name, w * 0.5f + sin(k * 2.4f) * w * 0.08f, top + bh + 18f * d, rig.label)
    }
}
