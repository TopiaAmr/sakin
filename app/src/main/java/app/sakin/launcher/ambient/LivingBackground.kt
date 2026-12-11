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
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

internal const val TAU = (2 * PI).toFloat()
/**
 * The home background: reads the chosen [SkyStyle] and words from settings (live) and draws the
 * shared sky plus that style's feature layer. See [SkyScene].
 */
@Composable
fun LivingBackground(ambientIn: Ambient, animate: Boolean, modifier: Modifier = Modifier) {
    val prefs = rememberSkyPrefs()
    SkyScene(prefs.effectiveStyle, prefs.words, ambientIn, animate, modifier)
}

/** Where in a style's cycle a preview tile starts, so it opens on the finished picture rather than an empty sky. */
private fun previewStart(style: SkyStyle): Pair<Float, Float>? = when (style) { // (cycle length, seconds into the cycle)
    SkyStyle.STARS_WORDS -> PHASE to 9f
    SkyStyle.CONSTELLATIONS -> ConstellationTimeline.PHASE to 8f
    else -> null
}

/** A tile stays inside the finished picture: its clock loops over [PREVIEW_LOOP] seconds of the hold instead of the whole cycle. */
private const val PREVIEW_LOOP = 3f

internal fun previewTime(style: SkyStyle, t: Float): Float {
    val (cycle, start) = previewStart(style) ?: return t
    val base = floor(t / cycle) * cycle
    val u = t - base
    return base + start + ((u - start) % PREVIEW_LOOP + PREVIEW_LOOP) % PREVIEW_LOOP
}

/**
 * "Written in the stars" and its siblings.
 *
 * A sky that follows the real sun over Cairo and the live weather (the shared layer: gradient, stars,
 * moon, sun, clouds, rain, dust), plus one feature layer per [SkyStyle]. In the default style every
 * 30 s a few hundred stars leave their places and, left to right behind a glowing pen, write a word
 * in the empty band between the Claude card and the apps; they hold, breathe, then drift home.
 *
 * Cost: the sky gradient and background stars are rendered to a half-resolution bitmap at most once
 * a minute; glows are one pre-rendered sprite; the composable has its own render layer so UI moving
 * above it never re-rasterises it; it animates at 30 fps (15 for the slow styles) only while Home is
 * visible and uncovered, and not at all for [SkyStyle.OFF]. Nothing is allocated per frame.
 *
 * [preview] draws a miniature: sizes scale with the tile, the clock starts mid-cycle.
 */
@Composable
internal fun SkyScene(
    style: SkyStyle,
    words: List<String>,
    ambientIn: Ambient,
    animate: Boolean,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    val minuteNow = remember { mutableIntStateOf(currentMinute()) }
    LaunchedEffect(Unit) { while (true) { minuteNow.intValue = currentMinute(); delay(20_000) } }
    val ambient = AmbientPreview.ambient.value ?: ambientIn
    val minute = AmbientPreview.minute.value ?: minuteNow.intValue
    // Sampling a word renders a bitmap: off the main thread. The previous word stays until the new one is ready.
    val wordsKey = if (style == SkyStyle.STARS_WORDS) words else null
    val wordSet by produceState<WordSet?>(null, wordsKey) {
        value = if (wordsKey == null) null else withContext(Dispatchers.Default) { WordSet(wordsKey.map { cachedWord(it) }) }
    }
    val defaultHomes by produceState<Int?>(null) {
        value = withContext(Dispatchers.Default) { SkyWords.DEFAULT.maxOf { cachedWord(it).size } }
    }
    val homeCount = max(defaultHomes ?: HOME_FALLBACK, wordSet?.stars0 ?: 0)
    val seeds = remember(homeCount) { Seeds(Random(1979), homeCount) }
    val scene = rememberUpdatedState(Scene(minute, ambient))

    val raining = ambient.sky == Sky.DRIZZLE || ambient.sky == Sky.RAIN || ambient.sky == Sky.STORM
    val fps = when {
        preview -> 20
        style == SkyStyle.GRADIENT -> 15
        style == SkyStyle.AURORA -> if (raining) 30 else 15 // rain streaks judder at 15
        else -> 30
    }
    val offset = remember(style, preview) {
        val ps = if (preview) previewStart(style) else null
        if (ps == null) 0f else ((ps.second - clockSeconds()) % ps.first + ps.first) % ps.first
    }
    val t = rememberAnimationSeconds(fps, animate && style != SkyStyle.OFF, offset)

    Box(
        modifier.fillMaxSize()
            .graphicsLayer() // own RenderNode: UI moving above doesn't redraw us
            .drawWithCache {
                val dens = if (preview) size.width / 411f else density // a tile is a phone in miniature
                val frame = Frame(scene.value, size, dens) // state read → rebuilt when time/weather change
                val staticLayer = renderStatic(frame, seeds, layoutDirection, stars = style != SkyStyle.GRADIENT)
                val glow = glowSprite()
                val cloud = cloudSprite()
                val moonClip = Path()
                val rig: Any? = when (style) {
                    SkyStyle.AURORA -> AuroraRig(frame)
                    SkyStyle.CONSTELLATIONS -> ConstellationRig(frame)
                    SkyStyle.GRADIENT -> GradientRig(frame)
                    else -> null
                }
                onDrawBehind {
                    drawImage(staticLayer, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
                    val time = if (style == SkyStyle.OFF) STILL_T else if (preview) previewTime(style, t.value) else t.value
                    drawLive(style, time, frame, seeds, wordSet, glow, cloud, moonClip, rig)
                }
            }
    )
}

/** The moment OFF freezes the weather at: no lightning flash, clouds mid-drift. */
private const val STILL_T = 5f

internal data class Scene(val minute: Int, val ambient: Ambient)

@Composable
private fun rememberAnimationSeconds(fps: Int, enabled: Boolean, offset: Float = 0f): State<Float> {
    val t = remember { mutableFloatStateOf(clockSeconds() + offset) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, enabled, fps, offset) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val frameNs = 1_000_000_000L / fps - 2_000_000L // vsync jitter must not halve the rate
            var last = 0L
            while (true) withFrameNanos { now -> if (now - last >= frameNs) { last = now; t.floatValue = clockSeconds() + offset } }
        }
    }
    return t
}

internal fun clockSeconds() = (SystemClock.elapsedRealtime() % 10_000_000L) / 1000f
private fun currentMinute() = LocalTime.now().let { it.hour * 60 + it.minute }

// ---- the name, as points -----------------------------------------------------------------------

/** Points sampled from the name set in a script face, sorted left → right (the order the pen writes). */
private class Word(val xs: FloatArray, val ys: FloatArray, val aspect: Float, val spanPx: Float) {
    val size get() = xs.size
}

private val wordCache = object : LinkedHashMap<String, Word>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Word>?) = size > 16
}

/** Sampling renders a 1400x560 bitmap; remember the last few words so previews and the home share the work. */
private fun cachedWord(text: String): Word = synchronized(wordCache) { wordCache.getOrPut(text) { sampleWord(text) } }

/** True when every letter is Latin: the cursive face can draw those ("Hello", "World"); anything else uses the sans face. */
internal fun isLatinScript(text: String) = text.all { !it.isLetter() || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }

private fun isRtl(text: String) = text.any {
    val d = Character.getDirectionality(it)
    d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
}

/**
 * Cursive script for Latin. The cursive face has no Arabic glyphs, so Arabic (or anything it
 * can't draw) uses a bold sans, whose fallback chain does; the pen then writes right to left.
 */
private fun sampleWord(text: String, want: Int = 330): Word {
    val cursive = Typeface.create("cursive", Typeface.BOLD)
    val sans = Typeface.create("sans-serif", Typeface.BOLD)
    val first = if (isLatinScript(text)) cursive else sans
    val w = sampleWord(text, first, want)
    return if (w.size == 0 && first !== sans) sampleWord(text, sans, want) else w
}

private fun sampleWord(text: String, face: Typeface, want: Int): Word {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 380f; textAlign = Paint.Align.CENTER; color = android.graphics.Color.WHITE }
    val bw = max(1400, paint.measureText(text).toInt() + 120).coerceAtMost(4600); val bh = 560
    val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
    val fm = paint.fontMetrics
    android.graphics.Canvas(bmp).drawText(text, bw / 2f, bh / 2f - (fm.ascent + fm.descent) / 2f, paint)
    val px = IntArray(bw * bh).also { bmp.getPixels(it, 0, bw, 0, 0, bw, bh) }
    bmp.recycle()
    val cand = ArrayList<Long>()
    for (y in 0 until bh step 4) for (x in 0 until bw step 4) if ((px[y * bw + x] ushr 24) > 160) cand += (x.toLong() shl 32) or y.toLong()
    cand.shuffle(Random(7))
    // Greedy blue-noise pick: evenly spread, never clumped.
    val ax = ArrayList<Float>(); val ay = ArrayList<Float>()
    val m2 = (15 * 15).toFloat() // one spacing for every word, so they look alike
    for (c in cand) {
        if (ax.size >= want) break
        val x = (c ushr 32).toFloat(); val y = (c and 0xffffffffL).toFloat()
        var ok = true
        for (i in ax.indices) { val dx = ax[i] - x; val dy = ay[i] - y; if (dx * dx + dy * dy < m2) { ok = false; break } }
        if (ok) { ax += x; ay += y }
    }
    if (ax.isEmpty()) return Word(FloatArray(0), FloatArray(0), 0.3f, 1f)
    val minX = ax.min(); val maxX = ax.max(); val minY = ay.min(); val maxY = ay.max()
    val span = (maxX - minX).coerceAtLeast(1f)
    // The pen writes in reading order: left to right, or right to left for Arabic.
    val order = if (isRtl(text)) ax.indices.sortedByDescending { ax[it] } else ax.indices.sortedBy { ax[it] }
    return Word(
        FloatArray(order.size) { (ax[order[it]] - minX) / span },
        FloatArray(order.size) { (ay[order[it]] - minY) / span },
        (maxY - minY) / span,
        span,
    )
}

/** The words the sky writes in turn. */
private class WordSet(val words: List<Word>) {
    val stars0 = words.maxOfOrNull { it.size } ?: 0
    val maxSpan = words.maxOfOrNull { it.spanPx } ?: 1f
}

// ---- seeds -----------------------------------------------------------------------------------

/** Before the default words have been sampled: the most stars a word can use (sampleWord's `want`). */
private const val HOME_FALLBACK = 330

/**
 * [homeCount] homes are drawn first, then the rest, exactly as before the styles were added: the default scene
 * (home count = the default words' star count) keeps its old stars, twinkles, clouds, rain and dust.
 */
private class Seeds(r: Random, val homeCount: Int) {
    /** Per word-star: home x, home y, drift phase, twinkle speed. */
    val homes = List(homeCount) { floatArrayOf(r.nextFloat(), 0.04f + r.nextFloat() * 0.6f, r.nextFloat() * TAU, 0.8f + r.nextFloat() * 1.6f) }
    val stars = List(220) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 0.6f, 0.6f + r.nextFloat() * 1.5f) }
    val twinkle = List(30) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.7f + r.nextFloat() * 1.6f, r.nextFloat() * TAU) }
    val clouds = List(8) { floatArrayOf(r.nextFloat(), 0.06f + r.nextFloat() * 0.5f, 0.75f + r.nextFloat() * 0.7f, r.nextFloat()) }
    val drops = List(200) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.8f + r.nextFloat() * 0.6f, 0.6f + r.nextFloat() * 0.8f) }
    val grains = List(70) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat(), r.nextFloat() * TAU) }
}

// ---- palette & sun ---------------------------------------------------------------------------

internal val claude = Color(0xFFD97757)
internal val ink = Color(0xFFF2EDE4)
internal val dustOchre = Color(0xFFB8905E)
internal val stormGrey = Color(0xFF3A4048)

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

internal fun skyAt(e: Float): Triple<Color, Color, Color> {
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
internal class Frame(s: Scene, size: Size, val density: Float) {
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

private fun Density.renderStatic(f: Frame, s: Seeds, dir: LayoutDirection, stars: Boolean = true): ImageBitmap {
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
        if (stars && f.starVis > 0.01f) for (st in s.stars) {
            drawCircle(ink.copy(alpha = f.starVis * st[2] * (0.4f + 0.6f * (1f - st[1]))), st[3] * f.density * 0.3f, Offset(st[0] * w, st[1] * h))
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
internal fun tint(c: Color): ColorFilter {
    if (tintCache.size > 256) tintCache.clear() // colours drift with the minute; never let the cache grow for days
    return tintCache.getOrPut(c) { ColorFilter.tint(c, BlendMode.SrcIn) }
}

internal fun DrawScope.sprite(img: ImageBitmap, c: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.005f) return
    val r = radius.toInt().coerceAtLeast(1)
    drawImage(img, dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()), dstSize = IntSize(r * 2, r * 2),
        alpha = alpha.coerceIn(0f, 1f), colorFilter = tint(color), filterQuality = FilterQuality.Low)
}

private fun DrawScope.drawLive(
    style: SkyStyle, t: Float, f: Frame, s: Seeds, ws: WordSet?, glow: ImageBitmap, cloud: ImageBitmap, moonClip: Path, rig: Any?,
) {
    val w = f.w; val h = f.h; val d = f.density
    val flash = if (f.a.sky == Sky.STORM) ((t + 3.1f) % 9.7f / 9.7f).let { if (it < 0.04f) (0.04f - it) / 0.04f else 0f } else 0f

    if (f.starVis > 0.02f) for (st in s.twinkle) {
        val tw = 0.5f + 0.5f * sin(t * st[2] + st[3])
        drawCircle(ink.copy(alpha = f.starVis * tw * 0.9f), 1.1f * d, Offset(st[0] * w, st[1] * h * 0.9f))
    }

    // In the two solar-system styles the Sun is the sun; elsewhere a soft one crosses the sky. The moon always rises at night.
    if (style != SkyStyle.STARS_WORDS && style != SkyStyle.SOLAR) drawSun(f, glow)
    if (f.night > 0.02f) drawMoon(f, moonClip, glow)

    when (style) {
        SkyStyle.STARS_WORDS -> { drawSolarSystem(t, f, glow); if (ws != null) drawName(t, f, s, ws, glow) }
        SkyStyle.SOLAR -> drawSolarSystem(t, f, glow, SOLO_SCALE)
        SkyStyle.AURORA -> drawAurora(t, f, rig as AuroraRig)
        SkyStyle.CONSTELLATIONS -> drawConstellations(t, f, rig as ConstellationRig, glow)
        SkyStyle.GRADIENT -> drawGradientGlows(t, f, rig as GradientRig, glow)
        SkyStyle.OFF -> {}
    }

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

/** The solar system on its own is drawn this much larger than behind the words. */
private const val SOLO_SCALE = 1.15f

private fun DrawScope.drawSun(f: Frame, glow: ImageBitmap) {
    val a = (f.elev * 4f + 0.2f).coerceIn(0f, 1f) * (1f - f.overcast * 1.2f).coerceIn(0f, 1f) * (1f - f.dust * 0.5f)
    if (a < 0.02f) return
    val d = f.density
    sprite(glow, f.orb, 64 * d, claude, 0.2f * a)
    sprite(glow, f.orb, 24 * d, Color(0xFFF6C98E), 0.5f * a)
    drawCircle(Color(0xFFFFE3B8).copy(alpha = 0.85f * a), 4.5f * d, f.orb)
}

private val moonDisc = Path()
private val moonShadow = Path()

private fun DrawScope.drawMoon(f: Frame, clip: Path, glow: ImageBitmap) {
    val alpha = f.night * (1f - f.overcast * 1.6f).coerceIn(0f, 1f)
    val p = moonPhase(); val lit = (1 - cos(TAU * p)) / 2f
    if (alpha * lit < 0.04f) return // new moon, or hidden by cloud
    val c = f.orb; val r = 10f * f.density
    sprite(glow, c, r * 5, ink, 0.14f * alpha * (0.3f + lit))
    // The lit part is the disc minus the shadow's disc, filled with the moon colour. (A shadow painted in the sky colour
    // left a dark dot wherever the sky behind was not exactly that colour, as on the small preview tiles.)
    moonDisc.reset(); moonDisc.addOval(Rect(c, r))
    moonShadow.reset(); moonShadow.addOval(Rect(Offset(c.x + 2 * r * lit * (if (p < 0.5f) -1 else 1), c.y), r * 1.04f))
    clip.op(moonDisc, moonShadow, PathOperation.Difference)
    drawPath(clip, Color(0xFFEDE6D8).copy(alpha = 0.92f * alpha))
}

// ---- the name ------------------------------------------------------------------------------

// One word's life: written from the sky (0.5–7.8 s), held, returned home (12.5–16.7 s), a quiet beat.
/** Vertical centre of the words and the solar system: the empty band between the Quick actions and "For now". */
internal const val WORD_CY = 0.512f
private const val PHASE = 18.5f
private const val WRITE_START = 0.5f
private const val WRITE_SPAN = 5.5f   // the pen crosses the word in this long
private const val FLIGHT = 1.8f       // each star's flight to its place
private const val LEAVE_START = 12.5f
private const val LEAVE_SPAN = 2f     // stars leave left → right over this long
private const val LEAVE_FLIGHT = 2.2f

internal fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).let { it * it * it } / 2 }

/**
 * Stars leave their places to write a word behind a glowing pen, hold it, drift back home and
 * rest for a moment; then the pen writes the next word. Stars a shorter word doesn't need stay home.
 */
private fun DrawScope.drawName(t: Float, f: Frame, s: Seeds, ws: WordSet, glow: ImageBitmap) {
    if (ws.stars0 == 0) return
    val w = f.w; val h = f.h; val d = f.density
    val k = floor(t / PHASE).toInt()
    val nw = ws.words.size
    val word = ws.words[((k % nw) + nw) % nw]
    val n = word.size
    val u = t - k * PHASE
    val vis = (1f - f.overcast * 0.6f) * (1f - f.dust * 0.5f)
    val warm = lerp(ink, claude, 0.45f)
    val day = 1f - f.night // against a blue sky the word needs bigger, whiter, haloed stars
    val ww = w * 0.68f * word.spanPx / ws.maxSpan // same letter size for every word
    val cx = w * 0.5f; val top = h * WORD_CY - word.aspect * ww * 0.5f

    fun place(i: Int, uu: Float, tt: Float, out: FloatArray) {
        val hm = s.homes[i]
        val hx = hm[0] * w + sin(tt * 0.05f + hm[2]) * 14 * d
        val hy = hm[1] * h + cos(tt * 0.04f + hm[2]) * 10 * d
        if (i >= n) { out[0] = hx; out[1] = hy; out[2] = 0f; return }
        val ord = i.toFloat() / max(1, n - 1)
        val inE = ease((uu - WRITE_START - ord * WRITE_SPAN) / FLIGHT)
        val outE = ease((uu - LEAVE_START - ord * LEAVE_SPAN) / LEAVE_FLIGHT)
        val e = inE * (1f - outE)
        val tx = cx + (word.xs[i] - 0.5f) * ww
        val ty = top + word.ys[i] * ww + sin(tt * 0.6f + ord * 6f) * 1.5f * d
        val arc = sin(PI.toFloat() * e) * 40 * d // swoop up on the way
        out[0] = hx + (tx - hx) * e; out[1] = hy + (ty - hy) * e - arc; out[2] = e
    }

    val now = FloatArray(3); val prev = FloatArray(3)
    for (i in 0 until ws.stars0) {
        place(i, u, t, now)
        val e = now[2]
        val p = Offset(now[0], now[1])
        val tw = (0.75f + 0.17f * day) + (0.25f - 0.17f * day) * sin(t * s.homes[i][3] + s.homes[i][2])
        val base = f.starVis.coerceAtLeast(0.25f)
        val a = (base * 0.7f * (1f - e) + e * 0.95f) * tw * vis
        val col = lerp(Color.White, warm, e * 0.5f * (1f - 0.7f * day))
        if (e in 0.04f..0.96f) {
            // In flight: a short comet tail.
            place(i, u - 0.12f, t - 0.12f, prev)
            drawLine(col.copy(alpha = a * 0.45f), Offset(prev[0], prev[1]), p, (1f + e) * d, StrokeCap.Round)
        }
        if (e > 0.5f && (i % 2 == 0 || day > 0.3f)) sprite(glow, p, (7f + 4f * day) * d, claude, (0.28f + 0.37f * day) * e * vis)
        drawCircle(col.copy(alpha = a.coerceIn(0f, 1f)), (0.9f + (0.7f + 0.8f * day) * e) * d, p)
    }

    // The pen: a bright point leading the writing, left to right.
    val pen = (u - WRITE_START - FLIGHT * 0.85f) / WRITE_SPAN
    if (pen in 0f..1f && n > 0) {
        val i = (pen * (n - 1)).toInt().coerceIn(0, n - 1)
        val p = Offset(cx + (word.xs[i] - 0.5f) * ww, top + word.ys[i] * ww)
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
private fun DrawScope.drawSolarSystem(t: Float, f: Frame, glow: ImageBitmap, k: Float = 1f) {
    val w = f.w; val h = f.h; val d = f.density
    val c = Offset(w * 0.5f, h * WORD_CY)
    val vis = (1f - f.overcast * 0.7f).coerceIn(0.25f, 1f) * (1f - f.dust * 0.5f)
    val ringCol = lerp(ink, f.mid, 0.3f)
    rotate(PLANE_DEG, c) {
        // Orbits.
        for (p in PLANETS) {
            val rx = p.orbit * w * k; val ry = rx * TILT_Y
            drawOval(ringCol.copy(alpha = (0.05f + 0.05f * f.night) * vis), Offset(c.x - rx, c.y - ry), Size(rx * 2, ry * 2), style = androidx.compose.ui.graphics.drawscope.Stroke(0.8f * d))
        }
        // Back half first, then the Sun, then the front half.
        for (front in listOf(false, true)) {
            if (front) {
                // Kept soft: the word is written right over it.
                sprite(glow, c, 70 * d * k, claude, 0.12f * vis)
                sprite(glow, c, 18 * d * k, Color(0xFFF6C98E), 0.45f * vis)
                drawCircle(Color(0xFFFFE3B8).copy(alpha = 0.7f * vis), 3.4f * d * k, c)
            }
            for (p in PLANETS) {
                val ang = p.phase + t * TAU / (EARTH_YEAR_S * kotlin.math.sqrt(p.years))
                val depth = sin(ang) // +1 nearest the viewer
                if ((depth >= 0f) != front) continue
                val rx = p.orbit * w * k
                val pos = Offset(c.x + cos(ang) * rx, c.y + sin(ang) * rx * TILT_Y)
                val scale = 0.8f + 0.25f * depth
                val r = p.size * d * scale * PLANET_SCALE * k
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
                    drawCircle(Color(0xFFE2DDD5).copy(alpha = 0.95f * a), 1.4f * d, pos + Offset(cos(ma) * 10f * d * k, sin(ma) * 10f * d * k * 0.5f))
                }
            }
        }
    }
}
