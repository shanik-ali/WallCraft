package com.promaxx.wallpaper.live

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * The weather for the {weather} caption, from Open-Meteo (free, no account). The person picks a city once; only its name and its
 * latitude/longitude are stored and sent. No location permission is used. Network only while a caption asks for {weather}, at most once an hour.
 */
object WeatherStore {
    class Place(val name: String, val lat: Double, val lon: Double)

    private fun prefs(c: Context) = c.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun text(c: Context): String = prefs(c).getString("text", "") ?: ""
    fun placeName(c: Context): String = prefs(c).getString("place", "") ?: ""
    fun hasPlace(c: Context): Boolean = prefs(c).contains("lat") && prefs(c).contains("lon")

    fun setPlace(c: Context, p: Place) {
        if (!WeatherOps.validPlace(p.lat, p.lon)) return
        prefs(c).edit().putString("place", p.name).putString("lat", p.lat.toString()).putString("lon", p.lon.toString())
            .remove("text").putLong("fetchedAt", 0L).putLong("failedAt", 0L).apply()
    }

    fun clearPlace(c: Context) { prefs(c).edit().clear().apply() }

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 8000; requestMethod = "GET"
                setRequestProperty("User-Agent", "wallcraft-weather")
            }
            if (conn.responseCode != 200) return null
            val out = ByteArrayOutputStream()
            val ok = conn.inputStream.use { ShareOps.copyLimited(it, out, 128L * 1024, ShareOps.Budget()) }
            if (ok) out.toString("UTF-8") else null
        } catch (e: Exception) { null } finally { conn?.disconnect() }
    }

    /** Finds cities by name. Call off the main thread. Empty on any problem. */
    fun search(name: String): List<Place> {
        val q = name.trim().take(60)
        if (q.length < 2) return emptyList()
        val body = get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name=" + URLEncoder.encode(q, "UTF-8")) ?: return emptyList()
        return try {
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<Place>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("latitude", Double.NaN); val lon = o.optDouble("longitude", Double.NaN)
                if (!WeatherOps.validPlace(lat, lon)) continue
                val label = listOf(o.optString("name", ""), o.optString("admin1", ""), o.optString("country", "")).filter { it.isNotBlank() }.distinct().joinToString(", ")
                if (label.isNotBlank()) out.add(Place(label.take(80), lat, lon))
            }
            out
        } catch (e: Exception) { emptyList() }
    }

    /** Refreshes the cached text when it is old. Off the main thread. True when the text changed. */
    @Synchronized
    fun refreshIfNeeded(c: Context): Boolean {
        val p = prefs(c)
        if (!hasPlace(c)) return false
        val now = System.currentTimeMillis()
        if (!WeatherOps.isStale(now, p.getLong("fetchedAt", 0L))) return false
        val failedAt = p.getLong("failedAt", 0L)
        if (failedAt > 0L && now >= failedAt && now - failedAt < WeatherOps.RETRY_MS) return false
        val lat = p.getString("lat", null)?.toDoubleOrNull() ?: return false
        val lon = p.getString("lon", null)?.toDoubleOrNull() ?: return false
        if (!WeatherOps.validPlace(lat, lon)) return false
        val url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code", lat, lon)
        val body = get(url)
        val text = try {
            val cur = JSONObject(body ?: "").optJSONObject("current")
            if (cur == null) "" else WeatherOps.format(cur.optDouble("temperature_2m", Double.NaN), cur.optInt("weather_code", -1))
        } catch (e: Exception) { "" }
        if (text.isEmpty()) { p.edit().putLong("failedAt", now).apply(); return false }
        val changed = text != p.getString("text", "")
        p.edit().putString("text", text).putLong("fetchedAt", now).putLong("failedAt", 0L).apply()
        return changed
    }
}
