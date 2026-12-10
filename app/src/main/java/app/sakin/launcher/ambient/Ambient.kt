package app.sakin.launcher.ambient

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos

enum class Sky { CLEAR, PARTLY, OVERCAST, FOG, DRIZZLE, RAIN, STORM }

/** Everything the living background reacts to. Times are minutes since local midnight. */
data class Ambient(
    val sky: Sky = Sky.CLEAR,
    /** 0..1 */
    val cloudCover: Float = 0f,
    val windKmh: Float = 8f,
    /** Meteorological direction the wind comes FROM, degrees. */
    val windFromDeg: Float = 300f,
    /** Saharan dust near the ground, µg/m³ (khamaseen days go well past 200). */
    val dust: Float = 0f,
    val tempC: Float = 20f,
    val sunriseMin: Int = approxSunrise(LocalDate.now()),
    val sunsetMin: Int = approxSunset(LocalDate.now()),
    val fetchedAt: Long = 0,
)

/**
 * Weather for the background from Open-Meteo (free, no key). Uses Cairo's city-centre coordinates —
 * never the phone's location — refreshed at most every 30 minutes and cached for offline use.
 */
class AmbientSource(context: Context) {
    private val prefs = context.getSharedPreferences("ambient", Context.MODE_PRIVATE)

    fun cached(): Ambient = prefs.getString("json", null)?.let { runCatching { parse(JSONObject(it)) }.getOrNull() }
        ?: Ambient()

    suspend fun refresh(force: Boolean = false): Ambient = withContext(Dispatchers.IO) {
        val old = cached()
        if (!force && System.currentTimeMillis() - old.fetchedAt < 30 * 60_000L) return@withContext old
        runCatching {
            val wx = JSONObject(get(
                "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
                    "&current=weather_code,cloud_cover,wind_speed_10m,wind_direction_10m,temperature_2m" +
                    "&daily=sunrise,sunset&timezone=auto&forecast_days=1"
            ))
            val dust = runCatching {
                JSONObject(get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$LAT&longitude=$LON&current=dust"))
                    .getJSONObject("current").optDouble("dust", 0.0)
            }.getOrDefault(0.0)
            val c = wx.getJSONObject("current")
            val d = wx.getJSONObject("daily")
            val out = JSONObject()
                .put("code", c.optInt("weather_code"))
                .put("cloud", c.optDouble("cloud_cover", 0.0))
                .put("wind", c.optDouble("wind_speed_10m", 8.0))
                .put("windDir", c.optDouble("wind_direction_10m", 300.0))
                .put("temp", c.optDouble("temperature_2m", 20.0))
                .put("dust", dust)
                .put("sunrise", d.getJSONArray("sunrise").getString(0))
                .put("sunset", d.getJSONArray("sunset").getString(0))
                .put("at", System.currentTimeMillis())
            prefs.edit().putString("json", out.toString()).apply()
            parse(out)
        }.getOrDefault(old)
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 5000; conn.readTimeout = 5000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun parse(j: JSONObject): Ambient {
        fun minutes(iso: String) = LocalTime.parse(iso.substringAfter('T')).let { it.hour * 60 + it.minute }
        val today = LocalDate.now()
        val sameDay = j.optString("sunrise").startsWith(today.toString())
        return Ambient(
            sky = skyFor(j.optInt("code")),
            cloudCover = (j.optDouble("cloud") / 100.0).toFloat().coerceIn(0f, 1f),
            windKmh = j.optDouble("wind").toFloat(),
            windFromDeg = j.optDouble("windDir").toFloat(),
            dust = j.optDouble("dust").toFloat(),
            tempC = j.optDouble("temp").toFloat(),
            // Yesterday's cached times drift by a minute a day at most; recompute if stale.
            sunriseMin = if (sameDay) minutes(j.getString("sunrise")) else approxSunrise(today),
            sunsetMin = if (sameDay) minutes(j.getString("sunset")) else approxSunset(today),
            fetchedAt = j.optLong("at"),
        )
    }

    companion object {
        // Downtown Cairo. Coarse on purpose: good enough for sun and weather, says nothing about you.
        const val LAT = 30.04
        const val LON = 31.24

        fun skyFor(code: Int) = when (code) {
            0, 1 -> Sky.CLEAR
            2 -> Sky.PARTLY
            3 -> Sky.OVERCAST
            45, 48 -> Sky.FOG
            51, 53, 55, 56, 57 -> Sky.DRIZZLE
            61, 63, 65, 66, 67, 80, 81, 82, 71, 73, 75, 77, 85, 86 -> Sky.RAIN
            95, 96, 97, 99 -> Sky.STORM
            else -> Sky.CLEAR
        }
    }
}

// Offline fallback for Cairo (EET): sunrise ~06:45 / sunset ~17:00 in December, ~05:55 / ~19:00 in June.
private fun seasonal(date: LocalDate): Double = cos(2 * PI * (date.dayOfYear - 172) / 365.0) // 1 = mid-June
fun approxSunrise(date: LocalDate) = (6 * 60 + 20 - 25 * seasonal(date)).toInt()
fun approxSunset(date: LocalDate) = (18 * 60 + 0 + 60 * seasonal(date)).toInt()
