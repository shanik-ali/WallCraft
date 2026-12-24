package com.promaxx.wallpaper.live

/** Pure helpers for the {weather} caption (no Android classes). The network part is in WeatherStore. */
object WeatherOps {
    /** How long a fetched answer is reused. One small request per hour at most, and only while a caption uses {weather}. */
    const val REFRESH_MS = 60L * 60L * 1000L

    /** After a failed fetch, wait this long before trying again (so a bad network cannot cause a request every minute). */
    const val RETRY_MS = 10L * 60L * 1000L

    /** Words for the WMO weather codes Open-Meteo returns. Unknown codes give "". */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Showers"
        85, 86 -> "Snow showers"
        in 95..99 -> "Thunderstorm"
        else -> ""
    }

    /** "28°C Partly cloudy". A temperature that is not a sensible number gives "" (nothing is shown rather than nonsense). */
    fun format(tempC: Double, code: Int): String {
        if (!tempC.isFinite() || tempC < -90.0 || tempC > 60.0) return ""
        val t = Math.round(tempC).toInt()
        val words = describe(code)
        return if (words.isEmpty()) "$t°C" else "$t°C $words"
    }

    fun validPlace(lat: Double, lon: Double): Boolean = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

    /** True when the cached answer is too old to show again (or the clock jumped back). */
    fun isStale(nowMs: Long, fetchedAtMs: Long, maxAgeMs: Long = REFRESH_MS): Boolean =
        fetchedAtMs <= 0L || nowMs < fetchedAtMs || nowMs - fetchedAtMs >= maxAgeMs

    /** Does any of these caption texts contain {weather}? Then (and only then) the app may use the network. */
    fun wanted(texts: List<String>): Boolean = texts.any { it.contains("{weather}", ignoreCase = true) }
}
