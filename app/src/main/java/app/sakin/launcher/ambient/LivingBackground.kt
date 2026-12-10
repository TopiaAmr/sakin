package app.sakin.launcher.ambient

import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/** Lets debug builds preview any time of day / weather (see MainActivity's dev hook). */
object AmbientPreview {
    val minute = mutableStateOf<Int?>(null)
    val ambient = mutableStateOf<Ambient?>(null)
}

private const val TAU = (2 * PI).toFloat()
/** The sky alternates between these, each star flying from its place in one word to the next. */
private val WORDS = listOf("Topia", "Asia")

/**
 * "Written in the stars".
 *
 * A starfield whose sky follows the real sun over Cairo and the live weather. Every 30 s a few
 * hundred of its stars leave their places and, left to right behind a glowing pen, write "Topia"
 * in the empty band between the Claude card and the apps; they hold, breathe, then drift home.
 *
 * Cost: the sky gradient and background stars are rendered to a half-resolution bitmap at most once
 * a minute; glows are one pre-rendered sprite; the composable has its own render layer so UI moving
 * above it never re-rasterises it; it animates at 30 fps only while Home is visible and uncovered.
 */
@Composable
fun LivingBackground(ambientIn: Ambient, animate: Boolean, modifier: Modifier = Modifier) {
    val t = rememberAnimationSeconds(fps = 30, enabled = animate)
    val minuteNow = remember { mutableIntStateOf(currentMinute()) }
    LaunchedEffect(Unit) { while (true) { minuteNow.intValue = currentMinute(); delay(20_000) } }
    val ambient = AmbientPreview.ambient.value ?: ambientIn
    val minute = AmbientPreview.minute.value ?: minuteNow.intValue
    val seeds = remember { Seeds(Random(1979)) }
    val scene = rememberUpdatedState(Scene(minute, ambient))

    Box(
        modifier.fillMaxSize()
            .graphicsLayer() // own RenderNode: UI moving above doesn't redraw us
            .drawWithCache {
                val frame = Frame(scene.value, size, density) // state read → rebuilt when time/weather change
                val staticLayer = renderStatic(frame, seeds, layoutDirection)
                val glow = glowSprite()
                val cloud = cloudSprite()
                val moonClip = Path()
                onDrawBehind {
                    drawImage(staticLayer, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
                    drawLive(t.value, frame, seeds, glow, cloud, moonClip)
                }
            }
    )
}

private data class Scene(val minute: Int, val ambient: Ambient)

@Composable
private fun rememberAnimationSeconds(fps: Int, enabled: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf(clockSeconds()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, enabled) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val frameNs = 1_000_000_000L / fps
            var last = 0L
            while (true) withFrameNanos { now -> if (now - last >= frameNs) { last = now; t.floatValue = clockSeconds() } }
        }
    }
    return t
}

private fun clockSeconds() = (SystemClock.elapsedRealtime() % 10_000_000L) / 1000f
private fun currentMinute() = LocalTime.now().let { it.hour * 60 + it.minute }

// ---- the name, as points -----------------------------------------------------------------------

/** Points sampled from the name set in a script face, sorted left → right (the order the pen writes). */
private class Word(val xs: FloatArray, val ys: FloatArray, val aspect: Float, val spanPx: Float) {
    val size get() = xs.size
}

private fun sampleWord(text: String, want: Int = 330): Word {
    val bw = 1400; val bh = 560
    val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("cursive", Typeface.BOLD); textSize = 380f; textAlign = Paint.Align.CENTER; color = android.graphics.Color.WHITE
    }
    val fm = paint.fontMetrics
    android.graphics.Canvas(bmp).drawText(text, bw / 2f, bh / 2f - (fm.ascent + fm.descent) / 2f, paint)
    val px = IntArray(bw * bh).also { bmp.getPixels(it, 0, bw, 0, 0, bw, bh) }
    bmp.recycle()
    val cand = ArrayList<Long>()
    for (y in 0 until bh step 4) for (x in 0 until bw step 4) if ((px[y * bw + x] ushr 24) > 160) cand += (x.toLong() shl 32) or y.toLong()
    cand.shuffle(Random(7))
    // Greedy blue-noise pick: evenly spread, never clumped.
    val ax = ArrayList<Float>(); val ay = ArrayList<Float>()
    for (minD in intArrayOf(15)) { // one spacing for every word, so they look alike
        val m2 = (minD * minD).toFloat()
        for (c in cand) {
            if (ax.size >= want) break
            val x = (c ushr 32).toFloat(); val y = (c and 0xffffffffL).toFloat()
            var ok = true
            for (i in ax.indices) { val dx = ax[i] - x; val dy = ay[i] - y; if (dx * dx + dy * dy < m2) { ok = false; break } }
            if (ok) { ax += x; ay += y }
        }
        if (ax.size >= want * 0.8f) break
    }
    if (ax.isEmpty()) return Word(FloatArray(0), FloatArray(0), 0.3f, 1f)
    val minX = ax.min(); val maxX = ax.max(); val minY = ay.min(); val maxY = ay.max()
    val span = (maxX - minX).coerceAtLeast(1f)
    val order = ax.indices.sortedBy { ax[it] }
    return Word(
        FloatArray(order.size) { (ax[order[it]] - minX) / span },
        FloatArray(order.size) { (ay[order[it]] - minY) / span },
        (maxY - minY) / span,
        span,
    )
}

// ---- seeds -----------------------------------------------------------------------------------

private class Seeds(r: Random) {
    val words = WORDS.map { sampleWord(it) }
    val stars0 = words.maxOf { it.size }
    val maxSpan = words.maxOf { it.spanPx }
    /** Per word-star: home x, home y, drift phase, twinkle speed. */
    val homes = List(stars0) { floatArrayOf(r.nextFloat(), 0.04f + r.nextFloat() * 0.6f, r.nextFloat() * TAU, 0.8f + r.nextFloat() * 1.6f) }
    val stars = List(220) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 0.6f, 0.6f + r.nextFloat() * 1.5f) }
    val twinkle = List(30) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.7f + r.nextFloat() * 1.6f, r.nextFloat() * TAU) }
    val clouds = List(8) { floatArrayOf(r.nextFloat(), 0.06f + r.nextFloat() * 0.5f, 0.75f + r.nextFloat() * 0.7f, r.nextFloat()) }
    val drops = List(200) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.8f + r.nextFloat() * 0.6f, 0.6f + r.nextFloat() * 0.8f) }
    val grains = List(70) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat(), r.nextFloat() * TAU) }
}

// ---- palette & sun ---------------------------------------------------------------------------

private val claude = Color(0xFFD97757)
private val ink = Color(0xFFF2EDE4)
private val dustOchre = Color(0xFFB8905E)
private val stormGrey = Color(0xFF3A4048)

/** (sun elevation → top, middle, low sky). Deep even at noon, so stars and white text always read. */
private val skyKeys = listOf(
    -1.00f to Triple(Color(0xFF03050B), Color(0xFF070D18), Color(0xFF0D1522)),
    -0.25f to Triple(Color(0xFF050A16), Color(0xFF101A31), Color(0xFF212843)),
    -0.08f to Triple(Color(0xFF0A1329), Color(0xFF232A4B), Color(0xFF543C50)),
    0.00f to Triple(Color(0xFF0E1934), Color(0xFF332D4C), Color(0xFF94584A)),
    0.12f to Triple(Color(0xFF12203D), Color(0xFF3A3A58), Color(0xFF8E6455)),
    0.35f to Triple(Color(0xFF0F2440), Color(0xFF213F5B), Color(0xFF526A75)),
    1.00f to Triple(Color(0xFF0E2540), Color(0xFF1E4260), Color(0xFF4C6C7C)),
)

private fun skyAt(e: Float): Triple<Color, Color, Color> {
    val i = skyKeys.indexOfLast { it.first <= e }.coerceIn(0, skyKeys.size - 2)
    val (a, ca) = skyKeys[i]; val (b, cb) = skyKeys[i + 1]
    val f = ((e - a) / (b - a)).coerceIn(0f, 1f)
    return Triple(lerp(ca.first, cb.first, f), lerp(ca.second, cb.second, f), lerp(ca.third, cb.third, f))
}

/** Elevation: +1 noon, 0 at sunrise/sunset, −1 middle of the night; plus progress through day/night. */
private fun sunState(minute: Int, rise: Int, set: Int): Pair<Float, Float> = if (minute in rise..set) {
    val d = (minute - rise).toFloat() / (set - rise); sin(PI.toFloat() * d) to d
} else {
    val d = ((minute - set + 1440) % 1440).toFloat() / (1440 - (set - rise)); -sin(PI.toFloat() * d) to d
}

private fun moonPhase(): Float {
    val knownNew = 947_182_440L // 2000-01-06 18:14 UTC
    val days = (LocalDate.now().atStartOfDay().toEpochSecond(ZoneOffset.UTC) + 43_200 - knownNew) / 86_400.0
    return ((days / 29.530588) % 1.0).toFloat()
}

/** Everything derived from time + weather; constant between minute ticks. */
private class Frame(s: Scene, size: Size, val density: Float) {
    val a = s.ambient
    val w = size.width; val h = size.height
    val elev: Float; val progress: Float
    init { sunState(s.minute, a.sunriseMin, a.sunsetMin).let { elev = it.first; progress = it.second } }
    val night = (-elev * 2.2f).coerceIn(0f, 1f)
    val overcast = when (a.sky) {
        Sky.OVERCAST, Sky.RAIN, Sky.STORM -> 0.55f; Sky.DRIZZLE, Sky.FOG -> 0.4f; Sky.PARTLY -> 0.15f; Sky.CLEAR -> 0f
    } * max(a.cloudCover, 0.5f)
    val dust = ((a.dust - 60f) / 260f).coerceIn(0f, 0.75f)
    val fog = if (a.sky == Sky.FOG) 0.55f else 0f
    val windSign = (-sign(sin(a.windFromDeg * PI.toFloat() / 180f))).let { if (it == 0f) 1f else it }
    val top: Color; val mid: Color; val low: Color
    init {
        var (t0, m0, l0) = skyAt(elev)
        val grey = lerp(stormGrey, m0, 0.35f)
        t0 = lerp(t0, lerp(stormGrey, t0, 0.5f), overcast); m0 = lerp(m0, grey, overcast); l0 = lerp(l0, grey, overcast * 0.8f)
        m0 = lerp(m0, dustOchre, dust * 0.4f); l0 = lerp(l0, dustOchre, dust * 0.6f)
        top = t0; mid = m0; low = l0
    }
    /** Sun by day, moon by night, on an arc low behind the apps up to the top. */
    val orb = Offset(w * (0.12f + 0.76f * progress), h * 0.62f - h * 0.48f * sin(PI.toFloat() * progress))
    /** Background-star visibility: always a few, full at night, hidden by cloud and dust. */
    val starVis = (0.22f + 0.78f * night) * (1f - overcast * 1.4f).coerceIn(0f, 1f) * (1f - dust)
    fun skyColorAt(y: Float): Color {
        val f = y / h
        return if (f < 0.5f) lerp(top, mid, f / 0.5f) else lerp(mid, low, (f - 0.5f) / 0.5f)
    }
}

// ---- static layer (rebuilt at most once a minute) ----------------------------------------------

private fun Density.renderStatic(f: Frame, s: Seeds, dir: LayoutDirection): ImageBitmap {
    val scale = 0.5f // smooth gradients don't need full resolution
    val bw = (f.w * scale).toInt().coerceAtLeast(1); val bh = (f.h * scale).toInt().coerceAtLeast(1)
    val bmp = ImageBitmap(bw, bh)
    CanvasDrawScope().draw(this, dir, Canvas(bmp), Size(bw.toFloat(), bh.toFloat())) {
        val w = size.width; val h = size.height
        drawRect(Brush.verticalGradient(0f to f.top, 0.5f to f.mid, 1f to f.low))
        // Faint milky band across the sky.
        drawRect(Brush.linearGradient(
            0f to Color.Transparent, 0.45f to ink.copy(alpha = 0.035f * f.starVis), 0.55f to ink.copy(alpha = 0.05f * f.starVis), 1f to Color.Transparent,
            start = Offset(0f, h * 0.05f), end = Offset(w, h * 0.55f),
        ))
        // Warm glow low in the sky around sunrise / sunset.
        val warm = (1f - (f.elev * 3f).coerceIn(0f, 1f)) * (1f - f.night) * (1f - f.overcast)
        if (warm > 0.01f) drawRect(Brush.radialGradient(listOf(claude.copy(alpha = 0.3f * warm), Color.Transparent), Offset(f.orb.x * scale, h), w * 0.8f))
        if (f.starVis > 0.01f) for (st in s.stars) {
            drawCircle(ink.copy(alpha = f.starVis * st[2] * (0.4f + 0.6f * (1f - st[1]))), st[3] * density * 0.3f, Offset(st[0] * w, st[1] * h))
        }
        val haze = max(f.fog, f.dust)
        if (haze > 0f) {
            val hc = if (f.dust >= f.fog) dustOchre else lerp(lerp(stormGrey, f.mid, 0.35f), ink, 0.25f)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.45f to hc.copy(alpha = haze * 0.35f), 1f to hc.copy(alpha = haze * 0.6f)))
        }
    }
    return bmp
}

private fun Density.glowSprite(): ImageBitmap {
    val n = 64; val bmp = ImageBitmap(n, n)
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(bmp), Size(n.toFloat(), n.toFloat())) {
        drawCircle(Brush.radialGradient(0f to Color.White, 0.2f to Color.White.copy(alpha = 0.5f), 1f to Color.Transparent, center = center, radius = n / 2f))
    }
    return bmp
}

private fun Density.cloudSprite(): ImageBitmap {
    val w = 256; val h = 112; val bmp = ImageBitmap(w, h)
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
        val puffs = listOf(Triple(0.22f, 0.62f, 0.2f), Triple(0.45f, 0.45f, 0.27f), Triple(0.7f, 0.58f, 0.22f), Triple(0.36f, 0.66f, 0.2f), Triple(0.58f, 0.68f, 0.2f))
        for ((x, y, r) in puffs) {
            val c = Offset(w * x, h * y); val rr = w * r
            drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.9f), 0.6f to Color.White.copy(alpha = 0.45f), 1f to Color.Transparent, center = c, radius = rr), rr, c)
        }
    }
    return bmp
}

// ---- live layer (30 fps) ---------------------------------------------------------------------

private val tintCache = HashMap<Color, ColorFilter>()
private fun tint(c: Color) = tintCache.getOrPut(c) { ColorFilter.tint(c, BlendMode.SrcIn) }

private fun DrawScope.sprite(img: ImageBitmap, c: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.005f) return
    val r = radius.toInt().coerceAtLeast(1)
    drawImage(img, dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()), dstSize = IntSize(r * 2, r * 2),
        alpha = alpha.coerceIn(0f, 1f), colorFilter = tint(color), filterQuality = FilterQuality.Low)
}

private fun DrawScope.drawLive(t: Float, f: Frame, s: Seeds, glow: ImageBitmap, cloud: ImageBitmap, moonClip: Path) {
    val w = f.w; val h = f.h; val d = f.density
    val flash = if (f.a.sky == Sky.STORM) ((t + 3.1f) % 9.7f / 9.7f).let { if (it < 0.04f) (0.04f - it) / 0.04f else 0f } else 0f

    if (f.starVis > 0.02f) for (st in s.twinkle) {
        val tw = 0.5f + 0.5f * sin(t * st[2] + st[3])
        drawCircle(ink.copy(alpha = f.starVis * tw * 0.9f), 1.1f * d, Offset(st[0] * w, st[1] * h * 0.9f))
    }

    // The solar system's Sun is the sun now; the moon still rises at night.
    if (f.night > 0.02f) drawMoon(f, moonClip, glow)

    drawSolarSystem(t, f, glow)
    drawName(t, f, s, glow)

    // Clouds drifting with the wind.
    val cloudCount = when (f.a.sky) {
        Sky.CLEAR -> (f.a.cloudCover * 4).toInt(); Sky.PARTLY -> 3 + (f.a.cloudCover * 3).toInt(); else -> 5 + (f.a.cloudCover * 3).toInt()
    }.coerceAtMost(s.clouds.size)
    if (cloudCount > 0) {
        val tint = lerp(lerp(ink, f.low, 0.5f), Color(0xFF1B2230), f.night)
        val speed = (4f + f.a.windKmh * 0.9f) * d
        val alpha = ((0.18f + 0.3f * f.overcast) * (1f - f.night * 0.4f)).coerceIn(0f, 1f)
        for (i in 0 until cloudCount) {
            val c = s.clouds[i]; val cw = w * 0.5f * c[2]; val span = w + 2 * cw
            val x = ((c[0] * span + f.windSign * t * speed * (0.6f + c[3])) % span + span) % span - cw
            drawImage(cloud, dstOffset = IntOffset(x.toInt(), (h * c[1]).toInt()), dstSize = IntSize(cw.toInt(), (cw * 0.44f).toInt()),
                alpha = alpha, colorFilter = tint(tint))
        }
    }

    if (f.dust > 0.05f) for (g in s.grains) {
        val x = ((g[0] * w + f.windSign * t * (30f + f.a.windKmh * 3f) * d * g[2]) % w + w) % w
        val y = h * 0.35f + g[1] * h * 0.65f + sin(t * g[2] + g[3]) * 6 * d
        drawCircle(dustOchre.copy(alpha = f.dust * 0.5f), 1.1f * d * g[2], Offset(x, y))
    }

    val rain = when (f.a.sky) { Sky.DRIZZLE -> 0.3f; Sky.RAIN -> 0.7f; Sky.STORM -> 1f; else -> 0f }
    if (rain > 0f) {
        val n = (s.drops.size * rain).toInt(); val slant = f.windSign * (f.a.windKmh / 45f).coerceAtMost(0.6f)
        val col = ink.copy(alpha = 0.12f + 0.1f * rain)
        for (i in 0 until n) {
            val dr = s.drops[i]; val y = ((dr[1] * h + t * h * 0.9f * dr[2]) % (h * 1.1f)) - h * 0.05f
            val x = ((dr[0] * w + y * slant) % w + w) % w; val len = 14f * d * dr[3]
            drawLine(col, Offset(x, y), Offset(x + slant * len, y + len), 1.1f * d, StrokeCap.Round)
        }
        if (flash > 0f) drawRect(ink.copy(alpha = flash * 0.22f), blendMode = BlendMode.Plus)
    }
}

private fun DrawScope.drawMoon(f: Frame, clip: Path, glow: ImageBitmap) {
    val alpha = f.night * (1f - f.overcast * 1.6f).coerceIn(0f, 1f)
    val p = moonPhase(); val lit = (1 - cos(TAU * p)) / 2f
    if (alpha * lit < 0.04f) return // new moon, or hidden by cloud
    val c = f.orb; val r = 10f * f.density
    sprite(glow, c, r * 5, ink, 0.14f * alpha * (0.3f + lit))
    drawCircle(Color(0xFFEDE6D8).copy(alpha = 0.92f * alpha), r, c)
    clip.reset(); clip.addOval(Rect(c, r))
    // The shadow must be exactly the sky behind the moon, or it shows as a grey disc.
    clipPath(clip) { drawCircle(f.skyColorAt(c.y), r * 1.04f, Offset(c.x + 2 * r * lit * (if (p < 0.5f) -1 else 1), c.y)) }
}

// ---- the name ------------------------------------------------------------------------------

private const val PHASE = 15f        // each word is on screen this long
private const val WRITE_START = 0.5f
private const val WRITE_SPAN = 5.5f   // the pen crosses the word in this long
private const val FLIGHT = 1.8f       // each star's flight to its new place

private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).let { it * it * it } / 2 }

/**
 * Stars that write a word, hold it, then re-form into the next word, led by a glowing pen.
 * Star i is point i of each word (points are sorted left → right), so the morph flows across.
 * Stars a word doesn't need wait at their home in the sky.
 */
private fun DrawScope.drawName(t: Float, f: Frame, s: Seeds, glow: ImageBitmap) {
    if (s.stars0 == 0) return
    val w = f.w; val h = f.h; val d = f.density
    val k = floor(t / PHASE).toInt()
    val nw = s.words.size
    val cur = s.words[((k % nw) + nw) % nw]; val old = s.words[(((k - 1) % nw) + nw) % nw]
    val u = t - k * PHASE
    val vis = (1f - f.overcast * 0.6f) * (1f - f.dust * 0.5f)
    val warm = lerp(ink, claude, 0.45f)
    val day = 1f - f.night // against a blue sky the word needs bigger, whiter, haloed stars
    val cx = w * 0.5f

    fun width(word: Word) = w * 0.68f * word.spanPx / s.maxSpan // same letter size for every word
    fun target(word: Word, i: Int, tt: Float, out: FloatArray) {
        val ww = width(word); val top = h * 0.468f - word.aspect * ww * 0.5f
        out[0] = cx + (word.xs[i] - 0.5f) * ww
        out[1] = top + word.ys[i] * ww + sin(tt * 0.6f + word.xs[i] * 6f) * 1.5f * d
    }
    val a0 = FloatArray(2); val b0 = FloatArray(2)
    /** out = x, y, flight progress, how much it belongs to a word (0 home … 1 word). */
    fun place(i: Int, uu: Float, tt: Float, out: FloatArray) {
        val hm = s.homes[i]
        val hx = hm[0] * w + sin(tt * 0.05f + hm[2]) * 14 * d
        val hy = hm[1] * h + cos(tt * 0.04f + hm[2]) * 10 * d
        val inOld = i < old.size; val inCur = i < cur.size
        if (inOld) target(old, i, tt, a0) else { a0[0] = hx; a0[1] = hy }
        if (inCur) target(cur, i, tt, b0) else { b0[0] = hx; b0[1] = hy }
        val ord = when { inCur -> i.toFloat() / max(1, cur.size - 1); inOld -> i.toFloat() / max(1, old.size - 1); else -> 1f }
        val e = ease((uu - WRITE_START - ord * WRITE_SPAN) / FLIGHT)
        val arc = sin(PI.toFloat() * e) * 40 * d // swoop up on the way
        out[0] = a0[0] + (b0[0] - a0[0]) * e; out[1] = a0[1] + (b0[1] - a0[1]) * e - arc
        out[2] = e
        val w0 = if (inOld) 1f else 0f; val w1 = if (inCur) 1f else 0f
        out[3] = w0 + (w1 - w0) * e
    }

    val now = FloatArray(4); val prev = FloatArray(4)
    for (i in 0 until s.stars0) {
        place(i, u, t, now)
        val e = now[2]; val m = now[3]
        val p = Offset(now[0], now[1])
        val tw = (0.75f + 0.17f * day) + (0.25f - 0.17f * day) * sin(t * s.homes[i][3] + s.homes[i][2])
        val base = f.starVis.coerceAtLeast(0.25f)
        val a = (base * 0.7f * (1f - m) + m * 0.95f) * tw * vis
        val col = lerp(Color.White, warm, m * 0.5f * (1f - 0.7f * day))
        if (e in 0.04f..0.96f) {
            // In flight: a short comet tail.
            place(i, u - 0.12f, t - 0.12f, prev)
            drawLine(col.copy(alpha = a * 0.45f), Offset(prev[0], prev[1]), p, (1f + m) * d, StrokeCap.Round)
        }
        if (m > 0.5f && (i % 2 == 0 || day > 0.3f)) sprite(glow, p, (7f + 4f * day) * d, claude, (0.28f + 0.37f * day) * m * vis)
        drawCircle(col.copy(alpha = a.coerceIn(0f, 1f)), (0.9f + (0.7f + 0.8f * day) * m) * d, p)
    }

    // The pen: a bright point leading the writing, left to right.
    val pen = (u - WRITE_START - FLIGHT * 0.85f) / WRITE_SPAN
    if (pen in 0f..1f && cur.size > 0) {
        target(cur, (pen * (cur.size - 1)).toInt().coerceIn(0, cur.size - 1), t, a0)
        val p = Offset(a0[0], a0[1])
        val fade = (pen * 12f).coerceAtMost(1f) * ((1f - pen) * 12f).coerceAtMost(1f)
        sprite(glow, p, 34 * d, claude, 0.7f * fade * vis)
        sprite(glow, p, 10 * d, ink, 0.9f * fade * vis)
    }
}

// ---- the solar system ----------------------------------------------------------------------

/** radius (× screen width), size (dp), period (years), colour, start angle. */
private class Planet(val orbit: Float, val size: Float, val years: Float, val color: Color, val phase: Float, val ring: Boolean = false, val moon: Boolean = false)

private val PLANETS = listOf(
    Planet(0.13f, 1.6f, 0.241f, Color(0xFFB9B2A8), 0.4f),                // Mercury
    Planet(0.19f, 2.4f, 0.615f, Color(0xFFE8D2A6), 2.1f),                // Venus
    Planet(0.26f, 2.6f, 1.0f, Color(0xFF6FA8DC), 4.0f, moon = true),     // Earth
    Planet(0.33f, 2.0f, 1.881f, Color(0xFFD26B4B), 1.2f),                // Mars
    Planet(0.47f, 5.0f, 11.86f, Color(0xFFD8B48C), 5.3f),                // Jupiter
    Planet(0.62f, 4.2f, 29.46f, Color(0xFFE6CF9A), 3.0f, ring = true),   // Saturn
    Planet(0.78f, 3.2f, 84.0f, Color(0xFF9FD8E0), 0.9f),                 // Uranus
    Planet(0.93f, 3.1f, 164.8f, Color(0xFF5D7FE0), 2.6f),                // Neptune
)

/** Seconds for one Earth year on screen; other planets keep their real ratios, softened by √. */
private const val EARTH_YEAR_S = 22f
private const val TILT_Y = 0.28f       // how flat the orbital plane looks
private const val PLANE_DEG = -11f     // the plane leans a little
private const val PLANET_SCALE = 1.8f  // planets drawn this much larger than their base size

/**
 * A tilted solar system centred behind the words: faint orbit rings, a warm Sun, and the planets
 * at their real order and relative speeds. Planets behind the Sun are smaller and dimmer.
 */
private fun DrawScope.drawSolarSystem(t: Float, f: Frame, glow: ImageBitmap) {
    val w = f.w; val h = f.h; val d = f.density
    val c = Offset(w * 0.5f, h * 0.468f)
    val vis = (1f - f.overcast * 0.7f).coerceIn(0.25f, 1f) * (1f - f.dust * 0.5f)
    val ringCol = lerp(ink, f.mid, 0.3f)
    rotate(PLANE_DEG, c) {
        // Orbits.
        for (p in PLANETS) {
            val rx = p.orbit * w; val ry = rx * TILT_Y
            drawOval(ringCol.copy(alpha = (0.05f + 0.05f * f.night) * vis), Offset(c.x - rx, c.y - ry), Size(rx * 2, ry * 2), style = androidx.compose.ui.graphics.drawscope.Stroke(0.8f * d))
        }
        // Back half first, then the Sun, then the front half.
        for (front in listOf(false, true)) {
            if (front) {
                // Kept soft: the word is written right over it.
                sprite(glow, c, 70 * d, claude, 0.12f * vis)
                sprite(glow, c, 18 * d, Color(0xFFF6C98E), 0.45f * vis)
                drawCircle(Color(0xFFFFE3B8).copy(alpha = 0.7f * vis), 3.4f * d, c)
            }
            for (p in PLANETS) {
                val ang = p.phase + t * TAU / (EARTH_YEAR_S * kotlin.math.sqrt(p.years))
                val depth = sin(ang) // +1 nearest the viewer
                if ((depth >= 0f) != front) continue
                val rx = p.orbit * w
                val pos = Offset(c.x + cos(ang) * rx, c.y + sin(ang) * rx * TILT_Y)
                val scale = 0.8f + 0.25f * depth
                val r = p.size * d * scale * PLANET_SCALE
                val a = ((0.85f + 0.15f * depth.coerceAtLeast(0f)) * vis).coerceIn(0f, 1f)
                sprite(glow, pos, r * 4.5f, p.color, 0.6f * a)
                sprite(glow, pos, r * 1.8f, Color.White, 0.25f * a) // bright core
                drawCircle(p.color.copy(alpha = a), r, pos)
                // Night side, away from the Sun.
                val away = Offset(pos.x - c.x, pos.y - c.y).let { val l = kotlin.math.hypot(it.x, it.y).coerceAtLeast(1f); Offset(it.x / l, it.y / l) }
                drawCircle(Color(0xFF05070C).copy(alpha = 0.3f * a), r * 0.82f, pos + away * (r * 0.45f))
                if (p.ring) drawOval(p.color.copy(alpha = 0.7f * a), Offset(pos.x - r * 2.1f, pos.y - r * 0.6f), Size(r * 4.2f, r * 1.2f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.4f * d))
                if (p.moon) {
                    val ma = t * TAU / 2.5f
                    drawCircle(Color(0xFFE2DDD5).copy(alpha = 0.95f * a), 1.4f * d, pos + Offset(cos(ma) * 10f * d, sin(ma) * 10f * d * 0.5f))
                }
            }
        }
    }
}
